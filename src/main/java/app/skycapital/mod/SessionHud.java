package app.skycapital.mod;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.util.List;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElement;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;

/**
 * The in-game session box: Bazaar profit, coins per hour and flips since you
 * logged in to Hypixel. SkyCapital does the buy-to-sell matching (over your
 * whole history, so it agrees with the Flip ledger); the mod asks every 30
 * seconds, and soon after a trade.
 */
public final class SessionHud implements HudElement {
    private static final long REFRESH_MS = 30_000;
    /** After a trade line, wait for the uploader (every 10s) before asking again. */
    private static final long AFTER_TRADE_MS = 12_000;
    private static final int GOLD = 0xFFFFAA00, GRAY = 0xFFAAAAAA, WHITE = 0xFFFFFFFF, GREEN = 0xFF55FF55, RED = 0xFFFF5555;

    private final ModConfig config;
    private final Uploader uploader;
    private volatile long sessionStart = 0;
    private volatile long profit = 0;
    private volatile int flips = 0;
    private volatile boolean loaded = false;
    private volatile long nextFetch = 0;
    private volatile boolean fetching = false;

    public SessionHud(ModConfig config, Uploader uploader) {
        this.config = config;
        this.uploader = uploader;
    }

    /** Joined Hypixel: a new session starts. */
    public void start() {
        sessionStart = System.currentTimeMillis();
        profit = 0;
        flips = 0;
        loaded = false;
        nextFetch = sessionStart + 5_000;
    }

    /** Left the server. */
    public void stop() {
        sessionStart = 0;
    }

    public boolean running() {
        return sessionStart > 0;
    }

    /** A Bazaar trade just happened: refresh soon. */
    public void poke() {
        nextFetch = Math.min(nextFetch, System.currentTimeMillis() + AFTER_TRADE_MS);
    }

    /** Called every tick. */
    public void tick() {
        long now = System.currentTimeMillis();
        if (sessionStart == 0 || !config.hud || !config.linked() || fetching || now < nextFetch) return;
        fetching = true;
        nextFetch = now + REFRESH_MS;
        long since = sessionStart;
        uploader.get("/mod/session?since=" + since, config.token).whenComplete((res, err) -> {
            try {
                if (err != null || res.statusCode() != 200 || since != sessionStart) return;
                JsonObject json = JsonParser.parseString(res.body()).getAsJsonObject();
                profit = json.get("profit").getAsLong();
                flips = json.get("flips").getAsInt();
                loaded = true;
            } catch (RuntimeException e) {
                SkyCapitalMod.LOG.debug("SkyCapital: bad session response", e);
            } finally {
                fetching = false;
            }
        });
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor g, DeltaTracker delta) {
        Minecraft mc = Minecraft.getInstance();
        if (sessionStart == 0 || !config.hud || !config.linked()) return;
        long elapsed = System.currentTimeMillis() - sessionStart;
        List<Line> lines = List.of(
            new Line(new Part("SkyCapital.app", GOLD), new Part(" · this session", GRAY)),
            new Line(new Part("Bazaar profit ", WHITE), loaded ? new Part(signed(profit), tone(profit)) : new Part("…", GRAY)),
            new Line(new Part("Per hour ", WHITE),
                loaded && elapsed >= 5 * 60_000 ? new Part(compactSigned(profit * 3_600_000.0 / elapsed), tone(profit)) : new Part("—", GRAY),
                new Part(" · " + duration(elapsed), GRAY)),
            new Line(new Part("Flips ", WHITE), new Part(loaded ? String.valueOf(flips) : "…", WHITE)));

        Font font = mc.font;
        int pad = 4, gap = 2;
        int w = 0;
        for (Line l : lines) w = Math.max(w, l.width(font));
        int h = lines.size() * (font.lineHeight + gap) - gap;
        int boxW = w + pad * 2, boxH = h + pad * 2;
        String corner = config.hudCorner == null ? "tl" : config.hudCorner;
        int x = corner.endsWith("r") ? g.guiWidth() - boxW - 4 : 4;
        int y = corner.startsWith("b") ? g.guiHeight() - boxH - 40 : 4;
        g.fill(x, y, x + boxW, y + boxH, 0x90000000);
        int ty = y + pad;
        for (Line l : lines) {
            int tx = x + pad;
            for (Part p : l.parts()) {
                g.text(font, p.text(), tx, ty, p.colour(), true);
                tx += font.width(p.text());
            }
            ty += font.lineHeight + gap;
        }
    }

    private record Part(String text, int colour) {}

    private record Line(Part... parts) {
        int width(Font font) {
            int w = 0;
            for (Part p : parts) w += font.width(p.text());
            return w;
        }
    }

    private static int tone(double n) {
        return n > 0 ? GREEN : n < 0 ? RED : WHITE;
    }

    static String signed(long n) {
        return (n > 0 ? "+" : n < 0 ? "-" : "") + String.format(java.util.Locale.ENGLISH, "%,d", Math.abs(n));
    }

    /** 1,942,551 -> "+1.94M". Cuts, never rounds up. */
    static String compactSigned(double n) {
        String sign = n > 0 ? "+" : n < 0 ? "-" : "";
        double a = Math.abs(n);
        String[] units = {"", "k", "M", "B"};
        int u = 0;
        while (a >= 1000 && u < units.length - 1) {
            a /= 1000;
            u++;
        }
        double cut = Math.floor(a * 100) / 100;
        String num = u == 0 ? String.valueOf((long) Math.floor(a)) : String.format(java.util.Locale.ENGLISH, "%.2f", cut).replaceAll("\\.?0+$", "");
        return sign + num + units[u];
    }

    static String duration(long ms) {
        long m = ms / 60_000;
        if (m < 60) return m + "m";
        return (m / 60) + "h " + (m % 60) + "m";
    }
}
