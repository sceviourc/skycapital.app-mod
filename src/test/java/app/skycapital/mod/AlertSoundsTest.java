package app.skycapital.mod;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class AlertSoundsTest {
    @Test
    void severalOrdersAtOnceMakeOneSound() {
        AlertSounds sounds = new AlertSounds(new ModConfig());
        assertTrue(sounds.due(100_000));
        assertFalse(sounds.due(100_200));
        assertTrue(sounds.due(100_000 + AlertSounds.GAP_MS));
    }

    @Test
    void theSwitchTurnsThemOff() {
        ModConfig config = new ModConfig();
        config.alertSounds = false;
        assertFalse(new AlertSounds(config).due(100_000));
    }
}
