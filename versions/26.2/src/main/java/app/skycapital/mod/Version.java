package app.skycapital.mod;

import java.net.URI;
import java.util.function.Consumer;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElement;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.ConfirmLinkScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.core.Holder;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.util.Util;

/** The calls that differ between Minecraft versions, as Minecraft 26.2 has them. */
final class Version {
    private Version() {}

    /** A button press that asks before opening the link. */
    static Button.OnPress confirmLink(Screen back, String url) {
        return ConfirmLinkScreen.confirmLink(back, url);
    }

    /** Opens the player's browser. */
    static void openUri(URI uri) {
        Util.getPlatform().openUri(uri);
    }

    static HudElement hudElement(Consumer<GuiGraphicsExtractor> draw) {
        return (g, delta) -> draw.accept(g);
    }

    /** A sound only this player hears, at the volume set for the interface. */
    static SoundInstance uiSound(Holder<SoundEvent> sound, float pitch) {
        return SimpleSoundInstance.forUI(sound.value(), pitch, 1f);
    }
}
