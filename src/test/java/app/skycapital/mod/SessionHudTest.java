package app.skycapital.mod;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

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

    @Test
    void changingIslandsKeepsTheSession() {
        SessionHud h = hud(new ModConfig());
        h.join(1_000);
        h.join(60_000); // Hub to Private Island: Minecraft says "join" again
        assertEquals(1_000, h.sessionStart());
        assertTrue(h.running());
    }

    @Test
    void aShortDisconnectKeepsTheSessionAndALongOneEndsIt() {
        SessionHud h = hud(new ModConfig());
        h.join(1_000);
        h.leave(10_000);
        assertFalse(h.running());
        h.join(10_000 + SessionHud.KEEP_MS - 1);
        assertEquals(1_000, h.sessionStart());
        assertTrue(h.running());
        h.leave(1_000_000);
        long back = 1_000_000 + SessionHud.KEEP_MS;
        h.join(back);
        assertEquals(back, h.sessionStart());
    }
}
