package app.skycapital.mod;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.ItemLore;

/**
 * Reads the Bazaar "Manage Orders" screen while the player has it open, so
 * SkyCapital knows fills that happened offline. Read-only: it looks at the item
 * names and tooltips Hypixel shows and never clicks anything. The text is parsed
 * on SkyCapital's server.
 */
public final class OrderScreenReader {
    /** Wait for Hypixel to fill the menu, and for the contents to stop changing. */
    private static final int SETTLE_TICKS = 15;
    private static final long MIN_GAP_MS = 10_000;

    private final ModConfig config;
    private final Uploader uploader;
    private Screen seen;
    private int lastHash;
    private int stableTicks;
    private boolean sentThisScreen;
    private long lastSentAt;

    public OrderScreenReader(ModConfig config, Uploader uploader) {
        this.config = config;
        this.uploader = uploader;
    }

    /** Hypixel titles it "Your Bazaar Orders" (and "Co-op Bazaar Orders"). */
    static boolean isOrdersTitle(String title) {
        return title != null && title.replaceAll("§.", "").contains("Bazaar Orders");
    }

    public void tick(Minecraft mc, boolean onHypixel) {
        if (!onHypixel) {
            seen = null;
            return;
        }
        Screen screen = mc.gui.screen();
        if (!(screen instanceof AbstractContainerScreen<?> container) || !isOrdersTitle(screen.getTitle().getString())) {
            seen = null;
            return;
        }
        if (screen != seen) {
            seen = screen;
            lastHash = 0;
            stableTicks = 0;
            sentThisScreen = false;
        }
        if (sentThisScreen || !config.linked() || config.paused) return;
        List<Slot> slots = new ArrayList<>();
        for (Slot s : container.getMenu().slots) {
            if (s.container instanceof Inventory) continue;
            if (!s.getItem().isEmpty()) slots.add(s);
        }
        // Hypixel opens the menu empty and fills it a moment later. Even with no orders it has a border
        // and a close button, so an empty one is still loading, not "no orders".
        if (slots.isEmpty()) return;
        int hash = 1;
        for (Slot s : slots) hash = hash * 31 + describe(s.getItem()).hashCode();
        if (hash != lastHash) {
            lastHash = hash;
            stableTicks = 0;
            return;
        }
        if (++stableTicks < SETTLE_TICKS || System.currentTimeMillis() - lastSentAt < MIN_GAP_MS) return;
        sentThisScreen = true;
        lastSentAt = System.currentTimeMillis();

        JsonArray out = new JsonArray();
        for (Slot s : slots) {
            ItemStack stack = s.getItem();
            String name = stack.getHoverName().getString();
            if (!name.contains("BUY") && !name.contains("SELL")) continue;
            JsonObject o = new JsonObject();
            o.addProperty("name", name);
            JsonArray lore = new JsonArray();
            ItemLore il = stack.get(DataComponents.LORE);
            if (il != null) for (Component line : il.lines()) lore.add(line.getString());
            o.add("lore", lore);
            out.add(o);
        }
        uploader.post("/mod/order-screen", body(out, lastSentAt), config.token).exceptionally(e -> null);
    }

    /** {@code at} is this computer's clock, the same one that stamps the chat lines the site compares it with. */
    static JsonObject body(JsonArray slots, long at) {
        JsonObject body = new JsonObject();
        body.addProperty("at", at);
        body.add("slots", slots);
        return body;
    }

    private static String describe(ItemStack stack) {
        ItemLore il = stack.get(DataComponents.LORE);
        StringBuilder b = new StringBuilder(stack.getHoverName().getString());
        if (il != null) for (Component line : il.lines()) b.append('\n').append(line.getString());
        return b.toString();
    }
}
