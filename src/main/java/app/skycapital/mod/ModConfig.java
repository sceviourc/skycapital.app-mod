package app.skycapital.mod;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

/** Saved settings: config/skycapital/config.json. */
public final class ModConfig {
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    public static final String DEFAULT_API = "https://api.skycapital.app";

    public String apiBase = DEFAULT_API;
    /** Device token from /skycapital link. Null until linked. */
    public String token = null;
    /** SkyCapital account email or name shown in /skycapital status. */
    public String linkedTo = null;
    public boolean paused = false;
    /** When this install started tracking live (ms). Past-trade imports stop here so nothing counts twice. */
    public long trackingSince = 0;
    /** True once the player answered the "import your past trades?" question. */
    public boolean importAsked = false;
    /** The in-game session box: shown, and which corner (tl, tr, bl, br). */
    public boolean hud = true;
    public String hudCorner = "tl";
    /** Where you dragged the box: its top-left as a share of the screen (0..1). Null = use hudCorner. */
    public Double hudX = null;
    public Double hudY = null;
    /** Which sections the session box shows. */
    public boolean hudBazaar = true;
    public boolean hudAuction = true;
    /** In-game outbid alerts. */
    public boolean alerts = true;
    /** "Flip logged" chat line when an Auction House flip sells. */
    public boolean flipMessages = true;
    /** SkyCapital prices under item tooltips. */
    public boolean tooltips = true;
    /** True once the one-time "link your account" welcome was shown. */
    public boolean welcomed = false;
    /** Tell the player in chat when a newer mod version is out (once per launch). */
    public boolean updateCheck = true;

    private transient Path file;

    public static ModConfig load(Path dir) {
        Path file = dir.resolve("config.json");
        ModConfig cfg = null;
        try {
            if (Files.exists(file)) cfg = GSON.fromJson(Files.readString(file, StandardCharsets.UTF_8), ModConfig.class);
        } catch (IOException | RuntimeException e) {
            SkyCapitalMod.LOG.warn("SkyCapital: couldn't read config, starting fresh", e);
        }
        if (cfg == null) cfg = new ModConfig();
        // The device token goes to apiBase, so only the real API is accepted. A config edited by
        // someone else (say a modpack) can't send it elsewhere. Developers start the game with
        // -Dskycapital.devApi=http://localhost:8787 instead.
        String devApi = System.getProperty("skycapital.devApi");
        cfg.apiBase = devApi != null && !devApi.isBlank() ? devApi : DEFAULT_API;
        cfg.file = file;
        if (cfg.trackingSince <= 0) {
            cfg.trackingSince = System.currentTimeMillis();
            cfg.save();
        }
        return cfg;
    }

    public void save() {
        try {
            Files.createDirectories(file.getParent());
            Files.writeString(file, GSON.toJson(this), StandardCharsets.UTF_8);
        } catch (IOException e) {
            SkyCapitalMod.LOG.warn("SkyCapital: couldn't save config", e);
        }
    }

    public boolean linked() {
        return token != null && !token.isBlank();
    }
}
