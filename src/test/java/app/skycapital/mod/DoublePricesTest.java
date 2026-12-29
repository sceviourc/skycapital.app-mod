package app.skycapital.mod;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.util.List;
import net.minecraft.network.chat.Component;
import org.junit.jupiter.api.Test;

class DoublePricesTest {
    @Test
    void knowsSkyblockersLines() {
        assertEquals(new DoublePrices(true, true, false), DoublePrices.of(List.of("Enchanted Coal", "Bazaar Buy Price:  1,204.5 Coins", "Bazaar Sell Price: 1,180 Coins")));
        assertEquals(new DoublePrices(false, false, true), DoublePrices.of(List.of("§6Lowest BIN Price: §3812,000,000 Coins")));
    }

    @Test
    void knowsFirmamentsLines() {
        // Its default is order prices: a sell order costs what buying straight away does.
        assertEquals(new DoublePrices(true, false, false), DoublePrices.of(List.of("Bazaar Sell Order: 1,204.5 coins")));
        assertEquals(new DoublePrices(false, true, false), DoublePrices.of(List.of("Bazaar Buy Order: 1,180.0 coins")));
        assertEquals(new DoublePrices(true, true, false), DoublePrices.of(List.of("Bazaar Instant Buy: 2.0 coins", "Bazaar Instant Sell: 1.0 coin")));
        assertEquals(DoublePrices.NONE, DoublePrices.of(List.of("AVG Lowest BIN: 5.0 coins")));
    }

    @Test
    void ignoresEverythingElse() {
        assertEquals(DoublePrices.NONE, DoublePrices.of(List.of("Bazaar Buy Price: No data", "Buy price: 1,204 coins", "Sold on the Bazaar", "Estimated Value: 5M", "")));
    }

    @Test
    void keepsWhatOnlySkyCapitalKnows() {
        JsonObject p = JsonParser.parseString("{\"ah\":{\"lowestBin\":100,\"fairValue\":120,\"perDay\":3},\"paid\":{\"coins\":90}}").getAsJsonObject();
        assertEquals(List.of("SkyCapital", "Lowest BIN", "Fair value", "Sells", "You paid"), labels(p, DoublePrices.NONE));
        assertEquals(List.of("SkyCapital", "Fair value", "Sells", "You paid"), labels(p, new DoublePrices(false, false, true)));
        JsonObject bazaar = JsonParser.parseString("{\"bazaar\":{\"instaBuy\":10,\"instaSell\":9}}").getAsJsonObject();
        assertEquals(List.of("SkyCapital", "Insta-sell"), labels(bazaar, new DoublePrices(true, false, false)));
        assertEquals(List.of(), labels(bazaar, new DoublePrices(true, true, false))); // nothing left: no lone heading
    }

    private static List<String> labels(JsonObject p, DoublePrices shown) {
        return PriceTooltips.describe(p, 1, shown).stream().map(Component::getString).map(s -> s.split(":")[0]).toList();
    }
}
