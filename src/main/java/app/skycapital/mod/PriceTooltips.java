package app.skycapital.mod;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.BooleanSupplier;
import net.minecraft.ChatFormatting;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;

/**
 * Adds SkyCapital prices under an item's tooltip: Bazaar insta-buy / insta-sell,
 * or the Auction House lowest BIN, fair value and sales per day, plus what you
 * paid if the mod saw you buy it. Read-only: it only reads the item you hover.
 * Prices come from the site in small batches and are kept for a minute.
 */
public final class PriceTooltips {
    private static final long FRESH_MS = 60_000;
    private static final long EMPTY_MS = 5 * 60_000;
    private static final int BATCH = 40;
    /** The site takes 60 price requests a minute, so sweeping over a chest is sent in batches. */
    static final long GAP_MS = 1_100;
    /** After a failed request, leave the site alone for a while. */
    static final long RETRY_MS = 60_000;
    /** Ids whose value depends on what's inside (pets, books, runes...), not the id. */
    private static final Set<String> SKIP = Set.of("PET", "ENCHANTED_BOOK", "RUNE", "UNIQUE_RUNE", "POTION",
        "NEW_YEAR_CAKE", "SKYBLOCK_MENU", "ATTRIBUTE_SHARD");

    private record Entry(long at, JsonObject price) {}

    private final ModConfig config;
    private final Uploader uploader;
    private final BooleanSupplier onHypixel;
    private final Map<String, Entry> cache = new ConcurrentHashMap<>();
    private final Map<String, String> wanted = new ConcurrentHashMap<>(); // id -> name ("" if none)
    private volatile boolean busy = false;
    private volatile long nextAt = 0;

    public PriceTooltips(ModConfig config, Uploader uploader, BooleanSupplier onHypixel) {
        this.config = config;
        this.uploader = uploader;
        this.onHypixel = onHypixel;
    }

    /** SkyBlock item id from the stack's custom data, or null for vanilla/menu items. */
    static String skyblockId(ItemStack stack) {
        CustomData data = stack.get(DataComponents.CUSTOM_DATA);
        if (data == null || data.isEmpty()) return null;
        CompoundTag tag = data.copyTag();
        String id = tag.getString("id").orElse(null);
        if (id == null) id = tag.getCompoundOrEmpty("ExtraAttributes").getString("id").orElse(null);
        if (id == null || id.isEmpty() || id.length() > 80 || SKIP.contains(id)) return null;
        return id;
    }

    /** ItemTooltipCallback: runs on the game thread every frame the tooltip shows. */
    public void onTooltip(ItemStack stack, List<Component> lines) {
        if (!config.tooltips || !config.linked() || stack.isEmpty() || !onHypixel.getAsBoolean()) return;
        String id = skyblockId(stack);
        if (id == null) return;
        JsonObject price = price(id, stack.getHoverName().getString(), System.currentTimeMillis());
        if (price == null) return;
        lines.addAll(safeDescribe(price, stack.getCount(), config.hideDoublePrices ? DoublePrices.in(lines) : DoublePrices.NONE));
    }

    /** The saved price, or null; asks for a new one when it's missing or old. */
    JsonObject price(String id, String hoverName, long now) {
        Entry e = cache.get(id);
        if (e == null || now - e.at > (e.price == null ? EMPTY_MS : FRESH_MS)) wanted.putIfAbsent(id, cleanName(hoverName));
        return e == null ? null : e.price;
    }

    boolean busy() {
        return busy;
    }

    /** Called every few ticks: fetch whatever was hovered and isn't cached yet. */
    public void tick() {
        tick(System.currentTimeMillis());
    }

    void tick(long started) {
        if (busy || started < nextAt || wanted.isEmpty() || !config.linked()) return;
        nextAt = started + GAP_MS;
        Map<String, String> batch = new LinkedHashMap<>();
        for (var it = wanted.entrySet().iterator(); it.hasNext() && batch.size() < BATCH; ) {
            var en = it.next();
            batch.put(en.getKey(), en.getValue());
            it.remove();
        }
        JsonArray items = new JsonArray();
        batch.forEach((id, name) -> {
            JsonObject o = new JsonObject();
            o.addProperty("id", id);
            if (!name.isEmpty()) o.addProperty("name", name);
            items.add(o);
        });
        JsonObject body = new JsonObject();
        body.add("items", items);
        busy = true;
        uploader.post("/mod/prices", body, config.token).whenComplete((res, err) -> {
            try {
                long now = System.currentTimeMillis();
                // Still hovering while the answer was on its way asked for the same items again.
                wanted.keySet().removeAll(batch.keySet());
                if (err != null || res.statusCode() != 200) {
                    nextAt = started + RETRY_MS;
                    return;
                }
                JsonObject prices = JsonParser.parseString(res.body()).getAsJsonObject().getAsJsonObject("prices");
                for (String id : batch.keySet()) {
                    JsonElement p = prices == null ? null : prices.get(id);
                    cache.put(id, new Entry(now, p != null && p.isJsonObject() ? p.getAsJsonObject() : null));
                }
                if (cache.size() > 2_000) cache.clear();
            } catch (RuntimeException e) {
                SkyCapitalMod.LOG.debug("SkyCapital: bad prices response", e);
            } finally {
                busy = false;
            }
        });
    }

    /** Hover name without colour codes, the stack count or a trailing star count. */
    static String cleanName(String hover) {
        return hover.replaceAll("§.", "").trim();
    }

    /** Nothing for an answer this version can't read: a throw while a tooltip is drawn would crash the game. */
    static List<Component> safeDescribe(JsonObject p, int count, DoublePrices shown) {
        try {
            return describe(p, count, shown);
        } catch (RuntimeException e) {
            SkyCapitalMod.LOG.debug("SkyCapital: bad price", e);
            return List.of();
        }
    }

    static List<Component> describe(JsonObject p, int count, DoublePrices shown) {
        List<Component> out = new java.util.ArrayList<>();
        out.add(Component.literal("SkyCapital").withStyle(ChatFormatting.GOLD));
        if (p.has("bazaar")) {
            JsonObject b = p.getAsJsonObject("bazaar");
            double buy = num(b, "instaBuy");
            double sell = num(b, "instaSell");
            if (buy > 0 && !shown.instaBuy()) out.add(row("Insta-buy", Fmt.coins(buy) + (count > 1 ? "  (×" + count + ": " + Fmt.coins(buy * count) + ")" : "")));
            if (sell > 0 && !shown.instaSell()) out.add(row("Insta-sell", Fmt.coins(sell) + (count > 1 ? "  (×" + count + ": " + Fmt.coins(sell * count) + ")" : "")));
        }
        if (p.has("ah")) {
            JsonObject a = p.getAsJsonObject("ah");
            double bin = num(a, "lowestBin");
            if (bin > 0 && !shown.lowestBin()) out.add(row("Lowest BIN", Fmt.coins(bin)));
            double fair = num(a, "fairValue");
            if (fair > 0) out.add(row("Fair value", Fmt.coins(fair)));
            double perDay = num(a, "perDay");
            if (perDay > 0) out.add(row("Sells", "~" + Fmt.exact((long) perDay) + " a day"));
        }
        if (p.has("paid")) {
            double paid = num(p.getAsJsonObject("paid"), "coins");
            if (paid > 0) out.add(row("You paid", Fmt.coins(paid)));
        }
        return out.size() > 1 ? out : List.of();
    }

    private static Component row(String label, String value) {
        return Component.literal(label + ": ").withStyle(ChatFormatting.GRAY)
            .append(Component.literal(value).withStyle(ChatFormatting.YELLOW));
    }

    private static double num(JsonObject o, String key) {
        JsonElement e = o.get(key);
        return e == null || e.isJsonNull() ? 0 : e.getAsDouble();
    }
}
