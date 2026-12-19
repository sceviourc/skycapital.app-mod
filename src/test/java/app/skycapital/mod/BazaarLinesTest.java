package app.skycapital.mod;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class BazaarLinesTest {
    @Test
    void keepsTradeNotices() {
        assertEquals("[Bazaar] Claimed 2x Seagull Shard worth 361,470 coins bought for 180,735 each!",
            BazaarLines.tradeLine("[Bazaar] Claimed 2x Seagull Shard worth 361,470 coins bought for 180,735 each!"));
        assertEquals("[Bazaar] Your Sell Offer for 150x Agatha's Coupon was filled! [Go To Orders]",
            BazaarLines.tradeLine("§6[Bazaar] §eYour §6Sell Offer §efor §a150§7x §aAgatha's Coupon §ewas filled! [Go To Orders]"));
    }

    @Test
    void dropsEverythingElse() {
        assertNull(BazaarLines.tradeLine("Guild > Someone: [Bazaar] Sold 5x Coal for 3 coins!"));
        assertNull(BazaarLines.tradeLine("[Bazaar] Submitting buy order..."));
        assertNull(BazaarLines.tradeLine("[Bazaar] Couldn't find any buyers for Netherrack!"));
        assertNull(BazaarLines.tradeLine("From [MVP+] Friend: hi"));
        assertNull(BazaarLines.tradeLine(null));
    }

    @Test
    void recognisesHypixel() {
        assertTrue(BazaarLines.isHypixel("mc.hypixel.net"));
        assertTrue(BazaarLines.isHypixel("Hypixel.net:25565"));
        assertTrue(BazaarLines.isHypixel("alpha.hypixel.net."));
        assertFalse(BazaarLines.isHypixel("hypixel.net.evil.com"));
        assertFalse(BazaarLines.isHypixel("notHypixel.net"));
        assertFalse(BazaarLines.isHypixel(null));
    }

    @Test
    void formatsSessionNumbers() {
        assertEquals("+2,418,630", SessionHud.signed(2_418_630));
        assertEquals("-41,704", SessionHud.signed(-41_704));
        assertEquals("+1.94M", SessionHud.compactSigned(1_949_999));
        assertEquals("-950k", SessionHud.compactSigned(-950_000));
        assertEquals("+812", SessionHud.compactSigned(812.9));
        assertEquals("1h 15m", SessionHud.duration(75 * 60_000));
    }

    @Test
    void spotsTheOrdersScreen() {
        assertTrue(OrderScreenReader.isOrdersTitle("Your Bazaar Orders"));
        assertTrue(OrderScreenReader.isOrdersTitle("§8Co-op Bazaar Orders"));
        assertFalse(OrderScreenReader.isOrdersTitle("Bazaar ➜ Farming"));
    }
}
