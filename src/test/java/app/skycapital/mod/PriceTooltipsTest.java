package app.skycapital.mod;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.util.List;
import net.minecraft.network.chat.Component;
import org.junit.jupiter.api.Test;

class PriceTooltipsTest {
    private static List<String> lines(String json) {
        JsonObject price = JsonParser.parseString(json).getAsJsonObject();
        return PriceTooltips.safeDescribe(price, 1, DoublePrices.NONE).stream().map(Component::getString).toList();
    }

    @Test
    void showsThePrices() {
        assertEquals(List.of("SkyCapital", "Insta-buy: 5", "Insta-sell: 4", "You paid: 3"),
            lines("{\"bazaar\":{\"instaBuy\":5,\"instaSell\":4},\"paid\":{\"coins\":3}}"));
        assertEquals(List.of("SkyCapital", "Lowest BIN: 700"), lines("{\"ah\":{\"lowestBin\":700,\"fairValue\":null}}"));
        assertEquals(List.of(), lines("{}"));
    }

    @Test
    void anAnswerItCannotReadShowsNothing() {
        for (String odd : new String[] {"{\"bazaar\":null}", "{\"paid\":null}", "{\"ah\":[]}",
            "{\"ah\":{\"lowestBin\":\"x\"}}", "{\"bazaar\":{\"instaBuy\":5,\"instaSell\":{}}}"}) {
            assertEquals(List.of(), lines(odd), odd);
        }
    }
}
