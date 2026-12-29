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
    void keepsAuctionHouseNotices() {
        assertEquals("You purchased Hyperion for 812,000,000 coins!",
            BazaarLines.tradeLine("§eYou purchased §6Hyperion §efor §6812,000,000 coins§e!"));
        assertEquals("BIN Auction started for Enchanted Diamond Block!",
            BazaarLines.tradeLine("§aBIN Auction started for §fEnchanted Diamond Block§a!"));
        assertEquals("[Auction] Steve_123 bought Aspect of the End for 120,000 coins CLICK",
            BazaarLines.tradeLine("§6[Auction] §bSteve_123 §ebought §fAspect of the End §efor §6120,000 coins §lCLICK"));
        assertEquals("You collected 980,000 coins from selling Juju Shortbow to [MVP+] Alex in an auction!",
            BazaarLines.tradeLine("§eYou collected §6980,000 coins §efrom selling §fJuju Shortbow §eto §b[MVP+] Alex §ein an auction! (×2)"));
        assertEquals("You claimed Wither Goggles from Bob's auction!",
            BazaarLines.tradeLine("You claimed Wither Goggles from Bob's auction!"));
    }

    @Test
    void dropsTheChatStackCounter() {
        String line = "[Bazaar] Sold 1x Coal for 3 coins!";
        for (String counter : new String[] {"", " (2)", " (x3)", " (×12)", " §7(2)", " (2) "}) {
            assertEquals(line, BazaarLines.tradeLine(line + counter));
        }
        assertEquals("[Bazaar] Your Buy Order for 64x Coal was filled! [Go To Orders]",
            BazaarLines.tradeLine("[Bazaar] Your Buy Order for 64x Coal was filled! [Go To Orders] (2)"));
        assertEquals("You purchased Hyperion for 1 coins!", BazaarLines.tradeLine("You purchased Hyperion for 1 coins! (2)"));
    }

    @Test
    void dropsAuctionLookalikes() {
        assertNull(BazaarLines.tradeLine("Guild > Someone: You purchased Hyperion for 1 coins!"));
        assertNull(BazaarLines.tradeLine("[MVP+] Steve: [Auction] Bob bought Dirt for 1 coins"));
        assertNull(BazaarLines.tradeLine("You purchased Hyperion for 1 coins! and more"));
        assertNull(BazaarLines.tradeLine("Auction started for "));
    }

    @Test
    void knowsAFilledOrder() {
        assertTrue(BazaarLines.isOrderFilled("[Bazaar] Your Sell Offer for 150x Agatha's Coupon was filled! [Go To Orders]"));
        assertTrue(BazaarLines.isOrderFilled("[Bazaar] Your Buy Order for 64x Enchanted Coal was filled!"));
        assertFalse(BazaarLines.isOrderFilled("[Bazaar] Buy Order Setup! 64x Enchanted Coal for 9,000 coins."));
        assertFalse(BazaarLines.isOrderFilled("[Bazaar] Claimed 64x Enchanted Coal worth 9,000 coins bought for 140 each!"));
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
