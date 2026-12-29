package app.skycapital.mod;

import java.util.List;
import java.util.regex.Pattern;
import net.minecraft.network.chat.Component;

/**
 * Which prices another mod already put on a tooltip, so SkyCapital doesn't repeat them.
 * It reads the lines themselves, not the list of installed mods: a mod whose price lines
 * are switched off (or say "No data") hides nothing. Knows Skyblocker's and Firmament's wording.
 */
record DoublePrices(boolean instaBuy, boolean instaSell, boolean lowestBin) {
    static final DoublePrices NONE = new DoublePrices(false, false, false);

    private static final Pattern COLOUR = Pattern.compile("§.");
    // A sell order's price is what buying straight away costs, and a buy order's is what selling straight away pays.
    private static final Pattern INSTA_BUY = Pattern.compile("^Bazaar (?:Buy Price|Insta(?:nt|-)? ?Buy|Sell Order): *\\d", Pattern.CASE_INSENSITIVE);
    private static final Pattern INSTA_SELL = Pattern.compile("^Bazaar (?:Sell Price|Insta(?:nt|-)? ?Sell|Buy Order): *\\d", Pattern.CASE_INSENSITIVE);
    private static final Pattern LOWEST_BIN = Pattern.compile("^Lowest BIN(?: Price)?: *\\d", Pattern.CASE_INSENSITIVE);

    static DoublePrices in(List<Component> lines) {
        return of(lines.stream().map(Component::getString).toList());
    }

    static DoublePrices of(List<String> lines) {
        boolean buy = false, sell = false, bin = false;
        for (String raw : lines) {
            String line = COLOUR.matcher(raw).replaceAll("").trim();
            buy |= INSTA_BUY.matcher(line).find();
            sell |= INSTA_SELL.matcher(line).find();
            bin |= LOWEST_BIN.matcher(line).find();
        }
        return buy || sell || bin ? new DoublePrices(buy, sell, bin) : NONE;
    }
}
