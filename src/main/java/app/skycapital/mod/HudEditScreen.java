package app.skycapital.mod;

import com.mojang.blaze3d.platform.InputConstants;
import java.util.List;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;

/**
 * /skycapital hud move: drag the session box anywhere, then press Done or Esc.
 * The spot is saved as a share of the screen, so it stays put when the window
 * or GUI scale changes.
 */
public final class HudEditScreen extends VersionScreen {
    private static final int OUTLINE = 0xFFFFAA00;

    private final ModConfig config;
    private final SessionHud hud;
    private int boxX, boxY, boxW, boxH;
    private boolean dragging;
    private double grabDX, grabDY;

    private final Screen parent;

    public HudEditScreen(ModConfig config, SessionHud hud) {
        this(config, hud, null);
    }

    public HudEditScreen(ModConfig config, SessionHud hud, Screen parent) {
        this.parent = parent;
        super(Component.literal("Move the SkyCapital box"));
        this.config = config;
        this.hud = hud;
    }

    @Override
    protected void init() {
        int[] size = SessionHud.size(font, hud.lines());
        boxW = size[0];
        boxH = size[1];
        int[] pos = hud.position(width, height, boxW, boxH);
        boxX = pos[0];
        boxY = pos[1];
        int bw = 90, gap = 6, by = height - 28;
        addRenderableWidget(Button.builder(Component.literal("Reset"), b -> {
            config.hudX = null;
            config.hudY = null;
            config.hudCorner = "tl";
            int[] p = hud.position(width, height, boxW, boxH);
            boxX = p[0];
            boxY = p[1];
        }).bounds(width / 2 - bw - gap / 2, by, bw, 20).build());
        addRenderableWidget(Button.builder(Component.literal("Done"), b -> onClose()).bounds(width / 2 + gap / 2, by, bw, 20).build());
    }

    @Override
    protected void drawOver(GuiGraphicsExtractor g) {
        Font f = font;
        List<SessionHud.Line> lines = hud.lines();
        SessionHud.draw(g, f, lines, boxX, boxY, boxW, boxH, 0xB0000000);
        // Gold outline so it reads as "grab me".
        g.fill(boxX - 1, boxY - 1, boxX + boxW + 1, boxY, OUTLINE);
        g.fill(boxX - 1, boxY + boxH, boxX + boxW + 1, boxY + boxH + 1, OUTLINE);
        g.fill(boxX - 1, boxY, boxX, boxY + boxH, OUTLINE);
        g.fill(boxX + boxW, boxY, boxX + boxW + 1, boxY + boxH, OUTLINE);
        String hint = "Drag the box where you want it. Done or Esc to save.";
        g.text(f, hint, (width - f.width(hint)) / 2, height - 44, 0xFFFFFFFF, true);
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent e, boolean doubleClick) {
        if (e.button() == InputConstants.MOUSE_BUTTON_LEFT && e.x() >= boxX && e.x() < boxX + boxW && e.y() >= boxY && e.y() < boxY + boxH) {
            dragging = true;
            grabDX = e.x() - boxX;
            grabDY = e.y() - boxY;
            return true;
        }
        return super.mouseClicked(e, doubleClick);
    }

    @Override
    public boolean mouseDragged(MouseButtonEvent e, double dx, double dy) {
        if (dragging) {
            boxX = SessionHud.clamp((int) Math.round(e.x() - grabDX), 0, width - boxW);
            boxY = SessionHud.clamp((int) Math.round(e.y() - grabDY), 0, height - boxH);
            return true;
        }
        return super.mouseDragged(e, dx, dy);
    }

    @Override
    public boolean mouseReleased(MouseButtonEvent e) {
        if (dragging && e.button() == InputConstants.MOUSE_BUTTON_LEFT) {
            dragging = false;
            config.hudX = width > 0 ? (double) boxX / width : 0;
            config.hudY = height > 0 ? (double) boxY / height : 0;
            return true;
        }
        return super.mouseReleased(e);
    }

    @Override
    public void onClose() {
        config.hud = true;
        config.save();
        if (parent != null) net.minecraft.client.Minecraft.getInstance().gui.setScreen(parent);
        else super.onClose();
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }
}
