package app.skycapital.mod;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

class HiddenLinesTest {
    private static final String LINE = "[Bazaar] Sold 1x Coal for 3 coins!";

    /** How many trades a run of messages counts as: "s" shown, "h" hidden, "." a tick, "_" a long wait. */
    private static int trades(String messages) {
        HiddenLines lines = new HiddenLines();
        long tick = 100;
        int count = 0;
        for (char c : messages.toCharArray()) {
            if (c == '.') tick++;
            else if (c == '_') tick += HiddenLines.PAIR_TICKS + 1;
            else if (!lines.isCopy(LINE, c == 'h', tick)) count++;
        }
        return count;
    }

    @Test
    void everyShownOrHiddenMessageIsATrade() {
        assertEquals(1, trades("s"));
        assertEquals(2, trades("ss"));
        assertEquals(1, trades("h"));
        assertEquals(3, trades("hh.h"));
        assertEquals(2, trades("s_h"));
        assertEquals(2, trades("h_s"));
    }

    @Test
    void aHiddenMessagePostedAgainCountsOnce() {
        assertEquals(1, trades("hs"));
        assertEquals(1, trades("h.s"));
        assertEquals(1, trades("sh")); // posted again before the first copy was hidden
        assertEquals(2, trades("hshs"));
        assertEquals(2, trades("hhss"));
        assertEquals(2, trades("s....hs")); // only the repeat is hidden and posted again
    }

    @Test
    void differentLinesAreNotCopies() {
        HiddenLines lines = new HiddenLines();
        assertEquals(false, lines.isCopy(LINE, true, 1));
        assertEquals(false, lines.isCopy("[Bazaar] Sold 2x Coal for 6 coins!", false, 1));
        assertEquals(true, lines.isCopy(LINE, false, 1));
    }
}
