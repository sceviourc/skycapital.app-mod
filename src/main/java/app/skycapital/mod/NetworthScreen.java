package app.skycapital.mod;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.ConfirmLinkScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

/**
 * /skycapital networth: a read-only SkyCapital panel over the game. Net worth
 * with a 1D/7D/30D chart, where it sits, most valuable items and this week's
 * Bazaar and Auction House flips. Same data the free site shows on Home. Esc closes it.
 */
public final class NetworthScreen extends Screen {
    private static final String[] WINDOWS = {"1d", "7d", "30d"};
    private static final int PANEL = 0xF00C1420, RULE = 0xFF2A3546, TRACK = 0xFF1B2636;
    private static final int TEXT = 0xFFEEF1F5, MUTED = 0xFF9AA4B1, GOLD = 0xFFF2B01E, GREEN = 0xFF5FD3A6, RED = 0xFFEF7B6E;

    private final Uploader uploader;
    private final ModConfig config;
    private volatile Data data;
    private volatile String error;
    private String window = "7d";
    private int px, py, pw, ph;
    private final List<Button> tabs = new ArrayList<>();

    record Window(Long change, Double pct, long[] points) {}

    record Data(String name, String profile, long total, List<Row> categories, List<Row> topItems,
                java.util.Map<String, Window> windows, long weekProfit, int weekFlips, Long ahProfit, Integer ahFlips,
                Integer rank, Integer of, long updatedAt) {}

    record Row(String label, long value) {}

    public NetworthScreen(ModConfig config, Uploader uploader) {
        super(Component.literal("SkyCapital net worth"));
        this.config = config;
        this.uploader = uploader;
        load();
    }

    private void load() {
        UUID me = Minecraft.getInstance().getUser().getProfileId();
        String q = me == null ? "" : "?uuid=" + me.toString().replace("-", "");
        uploader.get("/mod/networth" + q, config.token).whenComplete((res, err) -> {
            if (err != null) {
                error = "Couldn't reach SkyCapital. Try again in a minute.";
                return;
            }
            try {
                JsonObject json = JsonParser.parseString(res.body()).getAsJsonObject();
                if (res.statusCode() == 401) error = "This mod isn't linked any more. Run /skycapital link with a new code.";
                else if (res.statusCode() == 409) error = "Link your Minecraft account on skycapital.app first.";
                else if (res.statusCode() != 200) error = "Net worth isn't available right now. Try again soon.";
                else data = parse(json);
            } catch (RuntimeException e) {
                SkyCapitalMod.LOG.debug("SkyCapital: bad networth response", e);
                error = "Net worth isn't available right now. Try again soon.";
            }
        });
    }

    static Data parse(JsonObject j) {
        java.util.Map<String, Window> windows = new java.util.HashMap<>();
        JsonObject w = j.getAsJsonObject("windows");
        for (String k : WINDOWS) {
            if (w == null || !w.has(k)) continue;
            JsonObject o = w.getAsJsonObject(k);
            JsonArray pts = o.getAsJsonArray("points");
            long[] points = new long[pts == null ? 0 : pts.size()];
            for (int i = 0; i < points.length; i++) points[i] = pts.get(i).getAsLong();
            windows.put(k, new Window(
                o.get("change").isJsonNull() ? null : o.get("change").getAsLong(),
                o.get("pct").isJsonNull() ? null : o.get("pct").getAsDouble(),
                points));
        }
        JsonObject week = j.getAsJsonObject("week");
        JsonElement rank = j.get("rank");
        return new Data(
            str(j, "name"), str(j, "profile"), j.get("total").getAsLong(),
            rows(j.getAsJsonArray("categories"), "label"), rows(j.getAsJsonArray("topItems"), "name"),
            windows,
            week == null ? 0 : week.get("bazaarProfit").getAsLong(),
            week == null ? 0 : week.get("bazaarFlips").getAsInt(),
            week == null || !week.has("auctionProfit") || week.get("auctionProfit").isJsonNull() ? null : week.get("auctionProfit").getAsLong(),
            week == null || !week.has("auctionFlips") || week.get("auctionFlips").isJsonNull() ? null : week.get("auctionFlips").getAsInt(),
            rank == null || rank.isJsonNull() ? null : rank.getAsJsonObject().get("rank").getAsInt(),
            rank == null || rank.isJsonNull() ? null : rank.getAsJsonObject().get("of").getAsInt(),
            j.has("updatedAt") ? j.get("updatedAt").getAsLong() : System.currentTimeMillis());
    }

    private static String str(JsonObject j, String k) {
        return j.has(k) && !j.get(k).isJsonNull() ? j.get(k).getAsString() : null;
    }

    private static List<Row> rows(JsonArray arr, String labelKey) {
        List<Row> out = new ArrayList<>();
        if (arr == null) return out;
        for (JsonElement el : arr) {
            JsonObject o = el.getAsJsonObject();
            out.add(new Row(o.get(labelKey).getAsString(), o.get("value").getAsLong()));
        }
        return out;
    }

    @Override
    protected void init() {
        pw = Math.min(width - 16, 420);
        ph = Math.min(height - 16, 240);
        px = (width - pw) / 2;
        py = (height - ph) / 2;
        tabs.clear();
        int bx = px + pw - 10 - 3 * 30 - 4;
        for (String w : WINDOWS) {
            Button b = Button.builder(Component.literal(w.toUpperCase(Locale.ROOT)), btn -> select(w)).bounds(bx, py + 10, 30, 16).build();
            tabs.add(addRenderableWidget(b));
            bx += 32;
        }
        addRenderableWidget(Button.builder(Component.literal("Open on skycapital.app"),
            ConfirmLinkScreen.confirmLink(this, "https://skycapital.app/home")).bounds(px + pw - 10 - 124, py + ph - 24, 124, 16).build());
        select(window);
    }

    private void select(String w) {
        window = w;
        for (int i = 0; i < tabs.size(); i++) tabs.get(i).active = !WINDOWS[i].equals(w);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float delta) {
        g.fill(px - 2, py - 2, px + pw + 2, py + ph + 2, 0xFF000000);
        g.fill(px, py, px + pw, py + ph, PANEL);
        Font f = font;
        int x = px + 10, y = py + 10;
        Data d = data;
        if (d == null) {
            g.text(f, "SkyCapital.app", x, y, GOLD, true);
            g.text(f, error != null ? error : "Loading your net worth…", x, y + 20, error != null ? RED : MUTED, true);
            super.extractRenderState(g, mouseX, mouseY, delta);
            return;
        }

        String head = "Net worth" + (d.name() != null ? " · " + d.name() : "") + (d.profile() != null ? " · " + d.profile() : "");
        g.text(f, f.plainSubstrByWidth(head, pw - 140), x, y, MUTED, true);
        String total = Fmt.exact(d.total());
        g.pose().pushMatrix();
        g.pose().translate(x, y + 12);
        g.pose().scale(2f, 2f);
        g.text(f, total, 0, 0, TEXT, true);
        g.pose().popMatrix();
        Window w = d.windows().get(window);
        int cx = x + f.width(total) * 2 + 8;
        if (w != null && w.change() != null) {
            String label = switch (window) { case "1d" -> " today"; case "30d" -> " this month"; default -> " this week"; };
            String pct = w.pct() != null ? " (" + Fmt.pct(w.pct()) + ")" : "";
            g.text(f, Fmt.signedExact(w.change()) + pct + label, cx, y + 19, w.change() >= 0 ? GREEN : RED, true);
        } else {
            g.text(f, "Tracking since recently", cx, y + 19, MUTED, true);
        }

        int chartTop = y + 34, chartH = Math.max(24, Math.min(50, ph / 5));
        g.fill(x, chartTop - 3, px + pw - 10, chartTop - 2, RULE);
        if (w != null) drawLine(g, w.points(), x, chartTop, pw - 20, chartH);

        int colTop = chartTop + chartH + 10;
        int colW = (pw - 20 - 2 * 12) / 3;
        int c1 = x, c2 = x + colW + 12, c3 = x + 2 * (colW + 12);
        g.text(f, "Where it sits", c1, colTop, MUTED, true);
        g.text(f, "Most valuable", c2, colTop, MUTED, true);
        g.text(f, "This week", c3, colTop, MUTED, true);
        int rowY = colTop + 13, step = f.lineHeight + 4;
        int maxRows = Math.max(1, (py + ph - 30 - rowY) / step);

        long max = d.categories().stream().mapToLong(Row::value).max().orElse(1);
        for (int i = 0; i < Math.min(maxRows, d.categories().size()); i++) {
            Row r = d.categories().get(i);
            String v = Fmt.compact(r.value());
            int vw = f.width(v);
            g.text(f, f.plainSubstrByWidth(r.label(), colW / 2), c1, rowY + i * step, TEXT, true);
            int barX = c1 + colW / 2 + 2, barW = colW - colW / 2 - vw - 8;
            if (barW > 6) {
                g.fill(barX, rowY + i * step + 2, barX + barW, rowY + i * step + 6, TRACK);
                g.fill(barX, rowY + i * step + 2, barX + Math.max(1, (int) (barW * (double) r.value() / max)), rowY + i * step + 6, GOLD);
            }
            g.text(f, v, c1 + colW - vw, rowY + i * step, TEXT, true);
        }
        for (int i = 0; i < Math.min(maxRows, d.topItems().size()); i++) {
            Row r = d.topItems().get(i);
            String v = Fmt.compact(r.value());
            g.text(f, f.plainSubstrByWidth(r.label(), colW - f.width(v) - 6), c2, rowY + i * step, TEXT, true);
            g.text(f, v, c2 + colW - f.width(v), rowY + i * step, TEXT, true);
        }
        int wi = 0;
        statRow(g, f, "Bazaar profit", Fmt.compactSigned(d.weekProfit()), d.weekProfit() > 0 ? GREEN : d.weekProfit() < 0 ? RED : TEXT, c3, rowY + (wi++) * step, colW);
        statRow(g, f, "Bazaar flips", String.valueOf(d.weekFlips()), TEXT, c3, rowY + (wi++) * step, colW);
        if (d.ahProfit() != null && wi < maxRows) {
            statRow(g, f, "Auction profit", Fmt.compactSigned(d.ahProfit()), d.ahProfit() > 0 ? GREEN : d.ahProfit() < 0 ? RED : TEXT, c3, rowY + (wi++) * step, colW);
        }
        if (d.ahFlips() != null && wi < maxRows) {
            statRow(g, f, "Auction flips", String.valueOf(d.ahFlips()), TEXT, c3, rowY + (wi++) * step, colW);
        }
        if (d.rank() != null && wi < maxRows) {
            statRow(g, f, "Net worth rank", "#" + String.format(Locale.ENGLISH, "%,d", d.rank()), TEXT, c3, rowY + (wi++) * step, colW);
            if (wi < maxRows) {
                double top = Math.max(0.1, Math.ceil(1000.0 * d.rank() / Math.max(1, d.of())) / 10.0);
                statRow(g, f, "Top", (top >= 10 ? String.valueOf((int) Math.ceil(top)) : String.valueOf(top)) + "%", TEXT, c3, rowY + wi * step, colW);
            }
        }

        long mins = Math.max(0, (System.currentTimeMillis() - d.updatedAt()) / 60_000);
        g.text(f, "Updated " + ago(mins), x, py + ph - 20, MUTED, true);
        super.extractRenderState(g, mouseX, mouseY, delta);
    }

    /** "just now", "4 min ago", "2 h ago". */
    static String ago(long mins) {
        if (mins < 1) return "just now";
        if (mins < 60) return mins + " min ago";
        return (mins / 60) + " h ago";
    }

    private static void statRow(GuiGraphicsExtractor g, Font f, String label, String value, int colour, int x, int y, int w) {
        g.text(f, label, x, y, TEXT, true);
        g.text(f, value, x + w - f.width(value), y, colour, true);
    }

    /** A gold line through the points, scaled to fit the box. */
    private static void drawLine(GuiGraphicsExtractor g, long[] pts, int x, int y, int w, int h) {
        if (pts.length == 0) return;
        long lo = Long.MAX_VALUE, hi = Long.MIN_VALUE;
        for (long p : pts) {
            lo = Math.min(lo, p);
            hi = Math.max(hi, p);
        }
        double span = Math.max(1, hi - lo);
        int prevY = -1;
        for (int i = 0; i <= w; i++) {
            double t = pts.length == 1 ? 0 : (double) i / w * (pts.length - 1);
            int a = (int) Math.floor(t), b = Math.min(pts.length - 1, a + 1);
            double v = pts[a] + (pts[b] - pts[a]) * (t - a);
            int py = y + h - 1 - (int) Math.round((v - lo) / span * (h - 2));
            int top = prevY < 0 ? py : Math.min(py, prevY), bottom = prevY < 0 ? py : Math.max(py, prevY);
            g.fill(x + i, top, x + i + 1, bottom + 2, GOLD);
            prevY = py;
        }
    }
}
