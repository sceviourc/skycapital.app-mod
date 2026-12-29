package app.skycapital.mod;

import net.minecraft.client.Minecraft;
import net.minecraft.sounds.SoundEvents;

/** A short note when a Bazaar order is beaten (low) or filled (high). Only you hear it. */
final class AlertSounds {
    /** Several orders at once make one sound. */
    static final long GAP_MS = 1_500;

    private final ModConfig config;
    private long lastAt = 0;

    AlertSounds(ModConfig config) {
        this.config = config;
    }

    void outbid() {
        play(0.7f);
    }

    void filled() {
        play(1.6f);
    }

    /** True when a sound may play now; one that may not is dropped, never queued. */
    boolean due(long now) {
        if (!config.alertSounds || now - lastAt < GAP_MS) return false;
        lastAt = now;
        return true;
    }

    private void play(float pitch) {
        if (!due(System.currentTimeMillis())) return;
        Minecraft.getInstance().getSoundManager().play(Version.uiSound(SoundEvents.NOTE_BLOCK_PLING, pitch));
    }
}
