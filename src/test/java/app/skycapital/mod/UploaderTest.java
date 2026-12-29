package app.skycapital.mod;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** The uploader against a real local web server that answers whatever each test sets. */
class UploaderTest {
    private static final String LINE = "[Bazaar] Bought 1x Coal for 3 coins!";

    @TempDir Path dir;
    private HttpServer server;
    private volatile int status = 200;
    private volatile String reply = "{}";
    private final List<String> requests = new CopyOnWriteArrayList<>();
    private ModConfig config;
    private Uploader uploader;
    private final List<String> unlinked = new CopyOnWriteArrayList<>();

    @BeforeEach
    void start() throws Exception {
        server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server.createContext("/", ex -> {
            requests.add(ex.getRequestURI() + " " + new String(ex.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            byte[] out = reply.getBytes(StandardCharsets.UTF_8);
            ex.sendResponseHeaders(status, out.length);
            ex.getResponseBody().write(out);
            ex.close();
        });
        server.start();
        config = ModConfig.load(dir);
        config.apiBase = "http://127.0.0.1:" + server.getAddress().getPort();
        config.token = "scm_test";
        uploader = new Uploader(config, dir, "test");
        uploader.onUnlinked(unlinked::add);
    }

    @AfterEach
    void stop() {
        server.stop(0);
    }

    private static Uploader.Event event(int n) {
        return new Uploader.Event(LINE, 1_800_000_000_000L, null, n);
    }

    /** Sends the queue and waits for the answer to be handled. */
    private void flush() throws Exception {
        int before = requests.size();
        uploader.flush();
        for (int i = 0; i < 200 && (requests.size() == before || uploader.sending()); i++) Thread.sleep(10);
        assertEquals(before + 1, requests.size());
        assertFalse(uploader.sending());
    }

    @Test
    void sentTradesLeaveTheQueue() throws Exception {
        uploader.add(event(0));
        uploader.add(event(1));
        flush();
        assertEquals(0, uploader.pendingCount());
        assertTrue(requests.get(0).startsWith("/mod/bazaar-events "));
        assertEquals(0, new Uploader(config, dir, "test").pendingCount());
    }

    @Test
    void keepsTradesWhileTheSiteIsDown() throws Exception {
        uploader.add(event(0));
        // 404 and 403 are what the host answers while the site restarts; 401 without our reason isn't an unlink.
        for (int down : new int[] {401, 403, 404, 408, 429, 500, 502, 503}) {
            status = down;
            reply = "<html>Application not found</html>";
            flush();
            assertEquals(1, uploader.pendingCount(), "status " + down);
        }
        assertTrue(config.linked());
        assertTrue(unlinked.isEmpty());
        // Still there after a restart of the game.
        assertEquals(1, new Uploader(config, dir, "test").pendingCount());
        status = 200;
        reply = "{}";
        flush();
        assertEquals(0, uploader.pendingCount());
    }

    @Test
    void keepsTradesWhenNothingAnswers() throws Exception {
        server.stop(0);
        uploader.add(event(0));
        uploader.flush();
        for (int i = 0; i < 200 && uploader.sending(); i++) Thread.sleep(10);
        assertFalse(uploader.sending());
        assertEquals(1, uploader.pendingCount());
    }

    @Test
    void anAnswerThatStopsHalfwayDoesNotBlockSending() throws Exception {
        try (ServerSocket stalled = new ServerSocket(0, 5, InetAddress.getLoopbackAddress())) {
            Thread answer = new Thread(() -> {
                try {
                    Socket s = stalled.accept();
                    s.getInputStream().read(new byte[8192]);
                    s.getOutputStream().write("HTTP/1.1 200 OK\r\nContent-Length: 20\r\n\r\n{".getBytes(StandardCharsets.UTF_8));
                    s.getOutputStream().flush();
                } catch (IOException e) {
                    // the test is over
                }
            });
            answer.setDaemon(true);
            answer.start();
            String working = config.apiBase;
            config.apiBase = "http://127.0.0.1:" + stalled.getLocalPort();
            uploader.answerTimeoutMs = 500;
            uploader.add(event(0));
            uploader.flush();
            assertTrue(uploader.sending());
            for (int i = 0; i < 500 && uploader.sending(); i++) Thread.sleep(10);
            assertFalse(uploader.sending());
            assertEquals(1, uploader.pendingCount());
            config.apiBase = working;
        }
        uploader.answerTimeoutMs = 30_000;
        flush();
        assertEquals(0, uploader.pendingCount());
    }

    @Test
    void dropsABatchTheSiteCannotRead() throws Exception {
        uploader.add(event(0));
        status = 400;
        flush();
        assertEquals(0, uploader.pendingCount());
    }

    @Test
    void anyRequestNoticesARemovedLink() throws Exception {
        uploader.add(event(0));
        status = 401;
        reply = "{\"error\":\"unlinked\"}";
        uploader.get("/mod/alerts", config.token).get(5, TimeUnit.SECONDS);
        assertFalse(config.linked());
        assertFalse(ModConfig.load(dir).linked());
        assertEquals(1, unlinked.size());
        assertEquals(1, uploader.pendingCount(), "unsent trades wait for the next link");
        // A late answer to the old token must not remove a new link.
        config.token = "scm_new";
        uploader.get("/mod/alerts", "scm_test").get(5, TimeUnit.SECONDS);
        assertEquals("scm_new", config.token);
        assertEquals(1, unlinked.size());
    }

    @Test
    void unlinkingInGameTellsTheSite() throws Exception {
        uploader.revoke("scm_old");
        for (int i = 0; i < 200 && requests.isEmpty(); i++) Thread.sleep(10);
        assertEquals("/mod/unlink {}", requests.get(0));
        uploader.revoke(null);
        assertTrue(config.linked(), "only the given token is given up");
    }

    @Test
    void aBrokenTokenFailsTheRequestInsteadOfTheGame() {
        assertTrue(uploader.get("/mod/alerts", "bad\ntoken").isCompletedExceptionally());
        assertTrue(uploader.post("/mod/prices", new JsonObject(), "bad\ntoken").isCompletedExceptionally());
    }

    @Test
    void skipsDamagedSavedTrades() throws Exception {
        Files.writeString(dir.resolve("pending.json"), "[null,{\"at\":1},{\"line\":\"" + LINE + "\",\"at\":1,\"n\":0}]");
        assertEquals(1, new Uploader(config, dir, "test").pendingCount());
    }

    @Test
    void readsTheOrdersScreenOnHypixelOnly() {
        // No game to look at here: off Hypixel it must not even ask which screen is open.
        OrderScreenReader reader = new OrderScreenReader(config, uploader);
        reader.tick(null, false);
        assertThrows(NullPointerException.class, () -> reader.tick(null, true));
        assertTrue(requests.isEmpty());
    }

    @Test
    void theOrdersScreenSaysWhenItWasRead() {
        assertEquals("{\"at\":1800000000000,\"slots\":[]}", OrderScreenReader.body(new JsonArray(), 1_800_000_000_000L).toString());
    }

    @Test
    void priceRequestsArePacedAndBackOffWhenTheSiteIsDown() throws Exception {
        PriceTooltips tooltips = new PriceTooltips(config, uploader, () -> true);
        long t = 1_000_000;
        reply = "{\"prices\":{\"COAL\":{\"bazaar\":{\"instaBuy\":5,\"instaSell\":4}}}}";
        tooltips.price("COAL", "Coal", t);
        tooltips.tick(t);
        tooltips.price("COAL", "Coal", t); // still hovering while the answer is on its way
        waitFor(tooltips, 1);
        tooltips.tick(t + PriceTooltips.GAP_MS);
        assertEquals(1, requests.size(), "an item is asked for once");
        JsonObject price = tooltips.price("COAL", "Coal", System.currentTimeMillis());
        assertEquals(5, price.getAsJsonObject("bazaar").get("instaBuy").getAsInt());

        // The next item waits its turn, then goes out.
        tooltips.price("IRON", "Iron", t);
        tooltips.tick(t + 250);
        assertEquals(1, requests.size());
        status = 503;
        t += PriceTooltips.GAP_MS;
        tooltips.tick(t);
        waitFor(tooltips, 2);

        // Down: a price that was already known used to be asked for again on every tick.
        long later = System.currentTimeMillis() + 120_000;
        List<Long> ticks = new ArrayList<>();
        for (long ms = 250; ms < PriceTooltips.RETRY_MS; ms += 250) ticks.add(t + ms);
        for (long tick : ticks) {
            assertEquals(price, tooltips.price("COAL", "Coal", later));
            tooltips.tick(tick);
        }
        assertEquals(2, requests.size());
        tooltips.tick(t + PriceTooltips.RETRY_MS);
        waitFor(tooltips, 3);
    }

    private void waitFor(PriceTooltips tooltips, int count) throws Exception {
        for (int i = 0; i < 200 && (requests.size() < count || tooltips.busy()); i++) Thread.sleep(10);
        assertEquals(count, requests.size());
        assertFalse(tooltips.busy());
    }
}
