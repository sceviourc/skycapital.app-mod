package app.skycapital.mod;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

class FmtTest {
    @Test
    void compactCutsNeverRoundsUp() {
        assertEquals("999.99k", Fmt.compact(999_999));
        assertEquals("1.94M", Fmt.compact(1_942_551));
        assertEquals("18.41B", Fmt.compact(18_412_906_551L));
        assertEquals("950", Fmt.compact(950));
        assertEquals("-22.9M", Fmt.compact(-22_900_000));
        assertEquals("+1M", Fmt.compactSigned(1_000_000));
    }

    @Test
    void exactAndPercent() {
        assertEquals("18,412,906,551", Fmt.exact(18_412_906_551L));
        assertEquals("+412,300,120", Fmt.signedExact(412_300_120));
        assertEquals("+2.29%", Fmt.pct(0.022999));
        assertEquals("-0.50%", Fmt.pct(-0.005));
    }

    @Test
    void coinsAreExactAndCut() {
        assertEquals("1,234.5", Fmt.coins(1234.56));
        assertEquals("812,000,000", Fmt.coins(812_000_000));
        assertEquals("0.9", Fmt.coins(0.99));
        assertEquals("150,000", Fmt.coins(150_000.7));
    }
}
