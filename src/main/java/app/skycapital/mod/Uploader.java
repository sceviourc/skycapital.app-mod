package app.skycapital.mod;

import com.google.gson.Gson;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.reflect.TypeToken;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;

/**
 * Queues Bazaar lines and posts them to SkyCapital in small batches. Unsent lines
 * are kept in config/skycapital/pending.json, so a crash or being offline loses
 * nothing. Everything runs off the game thread.
 */
public final class Uploader {
    /**
     * n = how many identical lines came earlier in the same second (chat-stacked repeats), for de-duplication.
     * source = "import" for trades read from old log files, null for live ones.
     */
    public record Event(String line, long at, String mcUuid, int n, String source) {
        public Event(String line, long at, String mcUuid, int n) {
            this(line, at, mcUuid, n, null);
        }
    }

    /** The API takes at most 500 lines per request. */
    private static final int IMPORT_BATCH = 500;

    private static final Gson GSON = new Gson();
    private static final int MAX_BATCH = 50;
    private static final int MAX_PENDING = 5_000;

    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();
    private final ModConfig config;
    private final Path pendingFile;
    private final List<Event> pending = new ArrayList<>();
    private final AtomicBoolean sending = new AtomicBoolean(false);
    private final String userAgent;
    /** Longest wait for a whole answer. Changed only by tests. */
    long answerTimeoutMs = 30_000;
    /** Called (off-thread) when the server says the link was removed. */
    private Consumer<String> onUnlinked = msg -> {};
    /** Called (off-thread) with messages the server sends back, like "Flip logged: ...". */
    private Consumer<String> onMessage = msg -> {};

    public Uploader(ModConfig config, Path dir, String modVersion) {
        this.config = config;
        this.pendingFile = dir.resolve("pending.json");
        this.userAgent = "SkyCapitalMod/" + modVersion;
        loadPending();
    }

    public void onUnlinked(Consumer<String> handler) {
        this.onUnlinked = handler;
    }

    public void onMessage(Consumer<String> handler) {
        this.onMessage = handler;
    }

    public synchronized void add(Event e) {
        pending.add(e);
        while (pending.size() > MAX_PENDING) pending.remove(0);
        savePending();
    }

    public synchronized int pendingCount() {
        return pending.size();
    }

    boolean sending() {
        return sending.get();
    }

    /** Sends the next batch if linked, not paused and nothing is in flight. */
    public void flush() {
        if (!config.linked() || config.paused) return;
        List<Event> batch;
        synchronized (this) {
            if (pending.isEmpty() || !sending.compareAndSet(false, true)) return;
            batch = new ArrayList<>(pending.subList(0, Math.min(MAX_BATCH, pending.size())));
        }
        JsonObject body = eventsBody(batch);
        post("/mod/bazaar-events", body, config.token).whenComplete((res, err) -> {
            try {
                if (err != null) return; // offline: keep and retry later
                if (isDone(res.statusCode())) {
                    synchronized (this) {
                        pending.removeAll(batch);
                        savePending();
                    }
                }
                if (res.statusCode() == 200) showMessages(res.body());
            } finally {
                sending.set(false);
            }
        });
    }

    /**
     * Whether a batch can leave the queue: stored (2xx), or refused by SkyCapital as unreadable, which
     * sending again can't fix. Anything else keeps the trades. That includes 401, 403 and 404: while the
     * site is down or being updated, the servers in front of it answer with those.
     */
    static boolean isDone(int status) {
        return (status >= 200 && status < 300) || status == 400 || status == 413 || status == 422;
    }

    /** True when SkyCapital itself says this mod's link was removed, not just any 401 on the way there. */
    static boolean isUnlinked(int status, String body) {
        if (status != 401 || body == null) return false;
        try {
            JsonObject json = GSON.fromJson(body, JsonObject.class);
            String error = json != null && json.has("error") ? json.get("error").getAsString() : "";
            // The second is its answer to a token that isn't one of ours (a damaged config file).
            return error.equals("unlinked") || error.equals("link the mod first");
        } catch (RuntimeException e) {
            return false;
        }
    }

    /** The link was removed on the site: forget it here too, and say so once. Unsent trades are kept. */
    private void forgetLink(String token) {
        synchronized (this) {
            // An answer to an older token must not undo a newer link.
            if (token == null || !token.equals(config.token)) return;
            config.token = null;
            config.linkedTo = null;
            config.save();
        }
        onUnlinked.accept("This mod was unlinked on SkyCapital. Type /skycapital link to link it again.");
    }

    /**
     * Sends past trades in batches of 500, one after another. Completes with how
     * many were new to SkyCapital (re-running an import never double counts).
     */
    public CompletableFuture<Integer> sendImport(List<Event> events) {
        CompletableFuture<Integer> chain = CompletableFuture.completedFuture(0);
        for (int i = 0; i < events.size(); i += IMPORT_BATCH) {
            List<Event> batch = events.subList(i, Math.min(events.size(), i + IMPORT_BATCH));
            chain = chain.thenCompose(added -> post("/mod/bazaar-events", eventsBody(batch), config.token).thenApply(res -> {
                if (res.statusCode() != 200) throw new IllegalStateException("HTTP " + res.statusCode());
                JsonObject json = GSON.fromJson(res.body(), JsonObject.class);
                return added + (json != null && json.has("added") ? json.get("added").getAsInt() : 0);
            }));
        }
        return chain;
    }

    /**
     * Tells SkyCapital this computer gave its token up, so it stops working and leaves the list in
     * Settings. Best effort: if the site can't be reached, the player can still unlink it there.
     */
    public void revoke(String token) {
        if (token == null || token.isBlank()) return;
        post("/mod/unlink", new JsonObject(), token).exceptionally(e -> null);
    }

    private void showMessages(String body) {
        try {
            JsonObject json = GSON.fromJson(body, JsonObject.class);
            if (json == null || !json.has("messages") || !json.get("messages").isJsonArray()) return;
            for (var el : json.getAsJsonArray("messages")) {
                if (el.isJsonPrimitive()) onMessage.accept(el.getAsString());
            }
        } catch (RuntimeException e) {
            SkyCapitalMod.LOG.debug("SkyCapital: bad events response", e);
        }
    }

    private static JsonObject eventsBody(List<Event> batch) {
        JsonArray events = new JsonArray();
        for (Event e : batch) {
            JsonObject o = new JsonObject();
            o.addProperty("line", e.line());
            o.addProperty("at", e.at());
            o.addProperty("mcUuid", e.mcUuid());
            o.addProperty("n", e.n());
            if (e.source() != null) o.addProperty("source", e.source());
            events.add(o);
        }
        JsonObject body = new JsonObject();
        body.add("events", events);
        return body;
    }

    public CompletableFuture<HttpResponse<String>> get(String path, String token) {
        HttpRequest.Builder req = HttpRequest.newBuilder(URI.create(config.apiBase + path))
            .timeout(Duration.ofSeconds(15))
            .header("User-Agent", userAgent)
            .GET();
        return send(req, token);
    }

    public CompletableFuture<HttpResponse<String>> post(String path, JsonObject body, String token) {
        HttpRequest.Builder req = HttpRequest.newBuilder(URI.create(config.apiBase + path))
            .timeout(Duration.ofSeconds(15))
            .header("Content-Type", "application/json")
            .header("User-Agent", userAgent)
            .POST(HttpRequest.BodyPublishers.ofString(GSON.toJson(body), StandardCharsets.UTF_8));
        return send(req, token);
    }

    private CompletableFuture<HttpResponse<String>> send(HttpRequest.Builder req, String token) {
        try {
            if (token != null) req.header("Authorization", "Bearer " + token);
            // The request's own timeout stops counting once the headers are in; this one covers the body too.
            return http.sendAsync(req.build(), HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8))
                .orTimeout(answerTimeoutMs, TimeUnit.MILLISECONDS).thenApply(res -> {
                if (isUnlinked(res.statusCode(), res.body())) forgetLink(token);
                return res;
            });
        } catch (RuntimeException e) {
            // A token someone edited by hand can't be sent; callers run on the game thread, so never throw there.
            return CompletableFuture.failedFuture(e);
        }
    }

    private void loadPending() {
        try {
            if (!Files.exists(pendingFile)) return;
            List<Event> saved = GSON.fromJson(Files.readString(pendingFile, StandardCharsets.UTF_8), new TypeToken<List<Event>>() {}.getType());
            if (saved != null) for (Event e : saved) if (e != null && e.line() != null) pending.add(e);
        } catch (IOException | RuntimeException e) {
            SkyCapitalMod.LOG.warn("SkyCapital: couldn't read unsent trades", e);
        }
    }

    private void savePending() {
        try {
            SafeFiles.write(pendingFile, GSON.toJson(pending));
        } catch (IOException e) {
            SkyCapitalMod.LOG.warn("SkyCapital: couldn't save unsent trades", e);
        }
    }
}
