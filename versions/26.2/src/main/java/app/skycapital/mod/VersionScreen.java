package app.skycapital.mod;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

/** Minecraft 26.2's way of drawing a screen. Our screens draw under or over the buttons. */
abstract class VersionScreen extends Screen {
    protected VersionScreen(Component title) {
        super(title);
    }

    protected void drawUnder(GuiGraphicsExtractor g) {}

    protected void drawOver(GuiGraphicsExtractor g) {}

    @Override
    public void extractRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float delta) {
        drawUnder(g);
        super.extractRenderState(g, mouseX, mouseY, delta);
        drawOver(g);
    }
}
