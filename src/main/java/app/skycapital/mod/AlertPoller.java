package app.skycapital.mod;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.util.function.BiConsumer;

/** Asks SkyCapital for in-game alerts (outbid Bazaar orders) every 30 seconds while you play. */
public final class AlertPoller {
    private static final long EVERY_MS = 30_000;

    private final ModConfig config;
    private final Uploader uploader;
    private final BiConsumer<String, String> show;
    private volatile long nextAt = 0;
    private volatile boolean busy = false;

    /** show(kind, message) runs off the game thread; it must hop back itself. */
    public AlertPoller(ModConfig config, Uploader uploader, BiConsumer<String, String> show) {
        this.config = config;
        this.uploader = uploader;
        this.show = show;
    }

    public void tick(boolean onHypixel) {
        long now = System.currentTimeMillis();
        if (!onHypixel || !config.linked() || !config.alerts || busy || now < nextAt) return;
        busy = true;
        nextAt = now + EVERY_MS;
        uploader.get("/mod/alerts", config.token).whenComplete((res, err) -> {
            try {
                if (err != null || res.statusCode() != 200) return;
                JsonObject json = JsonParser.parseString(res.body()).getAsJsonObject();
                if (!json.has("alerts")) return;
                for (JsonElement el : json.getAsJsonArray("alerts")) {
                    JsonObject a = el.getAsJsonObject();
                    show.accept(a.get("kind").getAsString(), a.get("message").getAsString());
                }
            } catch (RuntimeException e) {
                SkyCapitalMod.LOG.debug("SkyCapital: bad alerts response", e);
            } finally {
                busy = false;
            }
        });
    }
}
