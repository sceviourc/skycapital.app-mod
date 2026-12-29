package app.skycapital.mod;

import java.util.regex.Pattern;

/**
 * Decides which chat messages leave the player's computer. Only Hypixel's own
 * Bazaar notices ("[Bazaar] ...") and the player's own Auction House notices
 * (purchases, listings, sales, collected coins, won bids; see AUCTION) qualify.
 * Everything else (player chat, party, guild, DMs) is dropped here and never
 * sent. The website does the real parsing (packages/shared/src/bazaarLog.ts and
 * auctionLog.ts), so the formats live in one place.
 */
public final class BazaarLines {
    private static final Pattern COLOUR = Pattern.compile("§.");
    private static final Pattern SPACES = Pattern.compile("\\s+");
    /** " (2)" or " (×2)", put after a repeat by a chat-stacking mod. The log file has it, the live message doesn't. */
    private static final Pattern STACKED = Pattern.compile(" \\((?:×|x)?\\d+\\)$");
    /** Progress and error notices that carry no trade. */
    private static final String[] NOISE = {
        "Submitting ", "Executing ", "Claiming ", "Cancelling ", "Putting goods",
        "Couldn't find any buyers", "Seems like a volatile market", "The Buy Orders for this item changed",
        "The Sell Offers for this item changed", "No items could be matched", "You cannot afford",
        "You don't have enough inventory space",
    };

    private static final Pattern FILLED = Pattern.compile("^\\[Bazaar\\] Your (?:Buy Order|Sell Offer) for .+ was filled!");

    /** Hypixel's own Auction House notices, matched whole so nothing else slips through. */
    private static final Pattern[] AUCTION = {
        Pattern.compile("^You purchased .{1,100} for [\\d,.]+ coins!( \\((?:×|x)?\\d+\\))?$"),
        Pattern.compile("^(?:BIN )?Auction started for .{1,100}!( \\((?:×|x)?\\d+\\))?$"),
        Pattern.compile("^\\[Auction\\] (?:\\[[^\\]]+\\] )?[A-Za-z0-9_]{1,16} bought .{1,100} for [\\d,.]+ coins( CLICK)?( \\((?:×|x)?\\d+\\))?$"),
        Pattern.compile("^You collected [\\d,.]+ coins from selling .{1,100} to (?:\\[[^\\]]+\\] )?[A-Za-z0-9_]{1,16} in an auction!( \\((?:×|x)?\\d+\\))?$"),
        Pattern.compile("^You claimed .{1,100} from (?:\\[[^\\]]+\\] )?[A-Za-z0-9_]{1,16}'s auction!( \\((?:×|x)?\\d+\\))?$"),
    };

    private BazaarLines() {}

    /** True for one of the player's own Auction House notices (already cleaned). */
    public static boolean isAuctionLine(String clean) {
        for (Pattern p : AUCTION) {
            if (p.matcher(clean).matches()) return true;
        }
        return false;
    }

    /** The tidied line if it should be sent, otherwise null. */
    public static String tradeLine(String message) {
        if (message == null) return null;
        String clean = SPACES.matcher(COLOUR.matcher(message).replaceAll("")).replaceAll(" ").trim();
        clean = STACKED.matcher(clean).replaceFirst("");
        if (!clean.startsWith("[Bazaar] ")) return isAuctionLine(clean) ? clean : null;
        String body = clean.substring("[Bazaar] ".length());
        for (String noise : NOISE) {
            if (body.startsWith(noise)) return null;
        }
        return clean;
    }

    /** True for "Your Buy Order for 64x Coal was filled!" and the sell offer one (a line from tradeLine). */
    public static boolean isOrderFilled(String line) {
        return FILLED.matcher(line).find();
    }

    /** True for Hypixel's servers (mc.hypixel.net, alpha.hypixel.net, ...). */
    public static boolean isHypixel(String serverAddress) {
        if (serverAddress == null) return false;
        String host = serverAddress.toLowerCase().trim();
        int colon = host.indexOf(':');
        if (colon >= 0) host = host.substring(0, colon);
        if (host.endsWith(".")) host = host.substring(0, host.length() - 1);
        return host.equals("hypixel.net") || host.endsWith(".hypixel.net");
    }
}
