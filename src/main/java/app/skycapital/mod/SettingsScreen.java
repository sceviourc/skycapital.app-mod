package app.skycapital.mod;

import java.util.function.Consumer;
import java.util.function.Supplier;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

/**
 * SkyCapital settings: the same switches as the /skycapital commands, as buttons.
 * Opened from Mod Menu (Mods, SkyCapital.app, Configure) or /skycapital settings.
 */
public final class SettingsScreen extends VersionScreen {
    private static final int GOLD = 0xFFFFAA00, GRAY = 0xFFAAAAAA, WHITE = 0xFFFFFFFF;

    private final Screen parent;

    public SettingsScreen(Screen parent) {
        super(Component.literal("SkyCapital.app settings"));
        this.parent = parent;
    }

    private static ModConfig config() {
        return SkyCapitalMod.instance().config();
    }

    @Override
    protected void init() {
        ModConfig c = config();
        int colW = 150, gap = 8, rowH = 24;
        int left = width / 2 - colW - gap / 2, right = width / 2 + gap / 2;
        int y = 52;
        // Left column: the session box.
        toggle(left, y, colW, "Session box", () -> c.hud, v -> c.hud = v);
        toggle(left, y + rowH, colW, "Bazaar section", () -> c.hudBazaar, v -> {
            c.hudBazaar = v;
            if (!v && !c.hudAuction) c.hudAuction = true;
        });
        toggle(left, y + rowH * 2, colW, "Auction House section", () -> c.hudAuction, v -> {
            c.hudAuction = v;
            if (!v && !c.hudBazaar) c.hudBazaar = true;
        });
        addRenderableWidget(Button.builder(Component.literal("Move session box…"), b -> {
            save();
            Minecraft.getInstance().gui.setScreen(new HudEditScreen(c, SkyCapitalMod.instance().hud(), this));
        }).bounds(left, y + rowH * 3, colW, 20).build());

        // Right column: messages and prices.
        toggle(right, y, colW, "Outbid alerts", () -> c.alerts, v -> c.alerts = v);
        toggle(right, y + rowH, colW, "Order sounds", () -> c.alertSounds, v -> c.alertSounds = v);
        toggle(right, y + rowH * 2, colW, "\"Flip logged\" messages", () -> c.flipMessages, v -> c.flipMessages = v);
        toggle(right, y + rowH * 3, colW, "Price tooltips", () -> c.tooltips, v -> c.tooltips = v);
        toggle(right, y + rowH * 4, colW, "Hide double prices", () -> c.hideDoublePrices, v -> c.hideDoublePrices = v);
        toggle(left, y + rowH * 4, colW, "Check for updates", () -> c.updateCheck, v -> c.updateCheck = v);
        toggle(left, y + rowH * 5, colW, "Pause tracking", () -> c.paused, v -> c.paused = v);

        int by = height - 28;
        addRenderableWidget(Button.builder(Component.literal("Open skycapital.app"),
            Version.confirmLink(this, "https://skycapital.app/settings")).bounds(width / 2 - 154, by, 150, 20).build());
        addRenderableWidget(Button.builder(Component.literal("Done"), b -> onClose()).bounds(width / 2 + 4, by, 150, 20).build());
    }

    private void toggle(int x, int y, int w, String label, Supplier<Boolean> get, Consumer<Boolean> set) {
        Button[] self = new Button[1];
        self[0] = Button.builder(text(label, get.get()), b -> {
            set.accept(!get.get());
            save();
            rebuildWidgets();
        }).bounds(x, y, w, 20).build();
        addRenderableWidget(self[0]);
    }

    private static Component text(String label, boolean on) {
        return Component.literal(label + ": " + (on ? "On" : "Off"));
    }

    private static void save() {
        config().save();
    }

    @Override
    protected void drawOver(GuiGraphicsExtractor g) {
        String t = "SkyCapital.app";
        g.text(font, t, (width - font.width(t)) / 2, 16, GOLD, true);
        ModConfig c = config();
        String status = c.linked()
            ? "Linked" + (c.linkedTo == null ? "" : " to " + c.linkedTo) + (c.paused ? " · tracking paused" : "")
            : "Not linked. Type /skycapital link in chat to connect your SkyCapital account.";
        g.text(font, status, (width - font.width(status)) / 2, 30, c.linked() ? WHITE : GRAY, true);
    }

    @Override
    public void onClose() {
        save();
        Minecraft.getInstance().gui.setScreen(parent);
    }
}
