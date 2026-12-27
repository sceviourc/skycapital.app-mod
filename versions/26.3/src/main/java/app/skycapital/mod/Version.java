package app.skycapital.mod;

import com.mojang.blaze3d.Blaze3D;
import java.net.URI;
import java.util.function.Consumer;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElement;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.ConfirmLinkScreen;
import net.minecraft.client.gui.screens.Screen;

/** The calls that differ between Minecraft versions, as Minecraft 26.3 has them. */
final class Version {
    private Version() {}

    /** A button press that asks before opening the link. */
    static Button.OnPress confirmLink(Screen back, String url) {
        return ConfirmLinkScreen.confirmLink(back, URI.create(url));
    }

    /** Opens the player's browser. */
    static void openUri(URI uri) {
        Blaze3D.openUri(uri);
    }

    static HudElement hudElement(Consumer<GuiGraphicsExtractor> draw) {
        return (g, delta) -> draw.accept(g);
    }
}
