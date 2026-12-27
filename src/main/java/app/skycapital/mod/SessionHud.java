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
    /** Back on Hypixel within this long: still the same session. */
    static final long KEEP_MS = 5 * 60_000;
    private static final int GOLD = 0xFFFFAA00, GRAY = 0xFFAAAAAA, WHITE = 0xFFFFFFFF, GREEN = 0xFF55FF55, RED = 0xFFFF5555;

    private final ModConfig config;
    private final Uploader uploader;
    private volatile long sessionStart = 0;
    /** When the player left Hypixel; 0 while on it. */
    private volatile long leftAt = 0;
    private volatile long profit = 0;
    private volatile int flips = 0;
    private volatile long sold = 0;
    private volatile int sales = 0;
    private volatile long ahProfit = 0;
    private volatile int ahFlips = 0;
    private volatile boolean loaded = false;
    private volatile long nextFetch = 0;
    private volatile boolean fetching = false;

    public SessionHud(ModConfig config, Uploader uploader) {
        this.config = config;
        this.uploader = uploader;
    }

    /**
     * Minecraft reports a "join" on every island and lobby change, not only at login, so an
     * open session carries on. So does one the player left moments ago (a kick or a restart).
     */
    public void join() {
        join(System.currentTimeMillis());
    }

    void join(long now) {
        if (sessionStart > 0 && (leftAt == 0 || now - leftAt < KEEP_MS)) {
            leftAt = 0;
            return;
        }
        start(now);
    }

    /** Starts a new session from zero. */
    public void start() {
        start(System.currentTimeMillis());
    }

    private void start(long now) {
        sessionStart = now;
        leftAt = 0;
        profit = 0;
        flips = 0;
        sold = 0;
        sales = 0;
        ahProfit = 0;
        ahFlips = 0;
        loaded = false;
        nextFetch = sessionStart + 5_000;
    }

    /** Left Hypixel: the box hides, and the session ends unless the player is back within KEEP_MS. */
    public void leave() {
        leave(System.currentTimeMillis());
    }

    void leave(long now) {
        if (sessionStart > 0 && leftAt == 0) leftAt = now;
    }

    boolean running() {
        return sessionStart > 0 && leftAt == 0;
    }

    long sessionStart() {
        return sessionStart;
    }

    /** A Bazaar trade just happened: refresh soon. */
    public void poke() {
        nextFetch = Math.min(nextFetch, System.currentTimeMillis() + AFTER_TRADE_MS);
    }

    /** Called every tick. */
    public void tick() {
        long now = System.currentTimeMillis();
        if (!running() || !config.hud || !config.linked() || fetching || now < nextFetch) return;
        fetching = true;
        nextFetch = now + REFRESH_MS;
        long since = sessionStart;
        uploader.get("/mod/session?since=" + since, config.token).whenComplete((res, err) -> {
            try {
                if (err != null || res.statusCode() != 200 || since != sessionStart) return;
                JsonObject json = JsonParser.parseString(res.body()).getAsJsonObject();
                profit = json.get("profit").getAsLong();
                flips = json.get("flips").getAsInt();
                sold = json.has("sold") ? json.get("sold").getAsLong() : 0;
                sales = json.has("sales") ? json.get("sales").getAsInt() : 0;
                ahProfit = json.has("ahProfit") ? json.get("ahProfit").getAsLong() : 0;
                ahFlips = json.has("ahFlips") ? json.get("ahFlips").getAsInt() : 0;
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
        if (!running() || !config.hud || !config.linked()) return;
        // The drag screen draws its own copy.
        if (Minecraft.getInstance().gui.screen() instanceof HudEditScreen) return;
        Font font = Minecraft.getInstance().font;
        List<Line> lines = lines();
        int[] size = size(font, lines);
        int[] pos = position(g.guiWidth(), g.guiHeight(), size[0], size[1]);
        draw(g, font, lines, pos[0], pos[1], size[0], size[1], 0x90000000);
    }

    /** The box's lines right now (shows placeholders before the first numbers arrive). */
    List<Line> lines() {
        long elapsed = sessionStart == 0 ? 0 : System.currentTimeMillis() - sessionStart;
        boolean showRate = loaded && elapsed >= 5 * 60_000;
        java.util.ArrayList<Line> out = new java.util.ArrayList<>();
        out.add(new Line(new Part("SkyCapital.app", GOLD), new Part(" · this session · " + duration(elapsed), GRAY)));
        boolean bazaar = config.hudBazaar, auction = config.hudAuction;
        if (!bazaar && !auction) bazaar = true;
        if (bazaar) {
            out.add(new Line(new Part("Bazaar", GOLD)));
            out.add(profitLine(profit, elapsed, showRate));
            out.add(new Line(new Part(" Flips ", WHITE), new Part(loaded ? String.valueOf(flips) : "…", WHITE),
                new Part(" · Sold ", WHITE), loaded ? new Part(compactSigned(sold).replace("+", ""), WHITE) : new Part("…", GRAY),
                new Part(loaded ? " (" + sales + ")" : "", GRAY)));
        }
        if (auction) {
            out.add(new Line(new Part("Auction House", GOLD)));
            out.add(profitLine(ahProfit, elapsed, showRate));
            out.add(new Line(new Part(" Flips ", WHITE), new Part(loaded ? String.valueOf(ahFlips) : "…", WHITE)));
        }
        return out;
    }

    private Line profitLine(long p, long elapsed, boolean showRate) {
        return new Line(new Part(" Profit ", WHITE), loaded ? new Part(signed(p), tone(p)) : new Part("…", GRAY),
            new Part(" · ", GRAY), showRate ? new Part(compactSigned(p * 3_600_000.0 / elapsed) + "/h", tone(p)) : new Part("—/h", GRAY));
    }

    private static final int PAD = 4, GAP = 2;

    static int[] size(Font font, List<Line> lines) {
        int w = 0;
        for (Line l : lines) w = Math.max(w, l.width(font));
        int h = lines.size() * (font.lineHeight + GAP) - GAP;
        return new int[] {w + PAD * 2, h + PAD * 2};
    }

    /** Top-left of the box: where you dragged it, else the chosen corner. Always kept on screen. */
    int[] position(int screenW, int screenH, int boxW, int boxH) {
        int x, y;
        if (config.hudX != null && config.hudY != null) {
            x = (int) Math.round(config.hudX * screenW);
            y = (int) Math.round(config.hudY * screenH);
        } else {
            String corner = config.hudCorner == null ? "tl" : config.hudCorner;
            x = corner.endsWith("r") ? screenW - boxW - 4 : 4;
            y = corner.startsWith("b") ? screenH - boxH - 40 : 4;
        }
        return new int[] {clamp(x, 0, screenW - boxW), clamp(y, 0, screenH - boxH)};
    }

    static int clamp(int v, int lo, int hi) {
        return Math.max(lo, Math.min(v, Math.max(lo, hi)));
    }

    static void draw(GuiGraphicsExtractor g, Font font, List<Line> lines, int x, int y, int boxW, int boxH, int background) {
        g.fill(x, y, x + boxW, y + boxH, background);
        int ty = y + PAD;
        for (Line l : lines) {
            int tx = x + PAD;
            for (Part p : l.parts()) {
                g.text(font, p.text(), tx, ty, p.colour(), true);
                tx += font.width(p.text());
            }
            ty += font.lineHeight + GAP;
        }
    }

    record Part(String text, int colour) {}

    record Line(Part... parts) {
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
