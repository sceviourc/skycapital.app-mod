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
                if (res.statusCode() == 401) {
                    config.token = null;
                    config.linkedTo = null;
                    config.save();
                    onUnlinked.accept("SkyCapital unlinked this mod. Run /skycapital link with a new code.");
                    return;
                }
                // 2xx: stored. 4xx other than 401: the server rejected the batch for good, so drop it.
                if (res.statusCode() < 500 && res.statusCode() != 429) {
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
        if (token != null) req.header("Authorization", "Bearer " + token);
        return http.sendAsync(req.build(), HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
    }

    public CompletableFuture<HttpResponse<String>> post(String path, JsonObject body, String token) {
        HttpRequest.Builder req = HttpRequest.newBuilder(URI.create(config.apiBase + path))
            .timeout(Duration.ofSeconds(15))
            .header("Content-Type", "application/json")
            .header("User-Agent", userAgent)
            .POST(HttpRequest.BodyPublishers.ofString(GSON.toJson(body), StandardCharsets.UTF_8));
        if (token != null) req.header("Authorization", "Bearer " + token);
        return http.sendAsync(req.build(), HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
    }

    private void loadPending() {
        try {
            if (!Files.exists(pendingFile)) return;
            List<Event> saved = GSON.fromJson(Files.readString(pendingFile, StandardCharsets.UTF_8), new TypeToken<List<Event>>() {}.getType());
            if (saved != null) pending.addAll(saved);
        } catch (IOException | RuntimeException e) {
            SkyCapitalMod.LOG.warn("SkyCapital: couldn't read unsent trades", e);
        }
    }

    private void savePending() {
        try {
            Files.createDirectories(pendingFile.getParent());
            Files.writeString(pendingFile, GSON.toJson(pending), StandardCharsets.UTF_8);
        } catch (IOException e) {
            SkyCapitalMod.LOG.warn("SkyCapital: couldn't save unsent trades", e);
        }
    }
}
