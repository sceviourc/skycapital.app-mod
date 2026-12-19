package app.skycapital.mod;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;

import org.junit.jupiter.api.Test;

class SessionHudTest {
    private static SessionHud hud(ModConfig cfg) {
        return new SessionHud(cfg, null);
    }

    @Test
    void draggedSpotScalesWithTheScreen() {
        ModConfig cfg = new ModConfig();
        cfg.hudX = 0.5;
        cfg.hudY = 0.25;
        assertArrayEquals(new int[] {200, 60}, hud(cfg).position(400, 240, 100, 40));
        assertArrayEquals(new int[] {400, 120}, hud(cfg).position(800, 480, 100, 40));
    }

    @Test
    void neverLeavesTheScreen() {
        ModConfig cfg = new ModConfig();
        cfg.hudX = 0.95;
        cfg.hudY = 0.99;
        assertArrayEquals(new int[] {300, 200}, hud(cfg).position(400, 240, 100, 40));
    }

    @Test
    void cornersStillWorkWithoutADraggedSpot() {
        ModConfig cfg = new ModConfig();
        cfg.hudCorner = "tr";
        assertArrayEquals(new int[] {296, 4}, hud(cfg).position(400, 240, 100, 40));
    }
}
