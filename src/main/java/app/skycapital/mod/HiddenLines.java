package app.skycapital.mod;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;

/**
 * Trades are also read from messages another mod hides. Some mods hide a message
 * and post it again themselves, so the same trade comes by twice: once hidden,
 * once shown. A hidden and a shown copy close together count as one. Two shown
 * copies, or two hidden ones, are two trades.
 */
final class HiddenLines {
    /** Half a second: later than a mod posts a line again. */
    static final int PAIR_TICKS = 10;

    private record Seen(String line, boolean hidden, long tick) {}

    /** Lines of the last half second that have no copy yet. */
    private final List<Seen> recent = new ArrayList<>();

    /** True when this is the other copy of a trade that was already counted. */
    boolean isCopy(String line, boolean hidden, long tick) {
        for (Iterator<Seen> it = recent.iterator(); it.hasNext(); ) {
            Seen s = it.next();
            if (tick - s.tick > PAIR_TICKS) {
                it.remove();
            } else if (s.hidden != hidden && s.line.equals(line)) {
                it.remove();
                return true;
            }
        }
        recent.add(new Seen(line, hidden, tick));
        return false;
    }
}
