package app.skycapital.mod;

import java.util.Locale;

/** Coin text for the mod's screens. Compact numbers are cut, never rounded up. */
public final class Fmt {
    private Fmt() {}

    /** 18412906551 -> "18,412,906,551". */
    public static String exact(long n) {
        return String.format(Locale.ENGLISH, "%,d", n);
    }

    /** "+412,300,120" / "-5" / "0". */
    public static String signedExact(long n) {
        return (n > 0 ? "+" : n < 0 ? "-" : "") + exact(Math.abs(n));
    }

    /** 1942551 -> "1.94M", 999999 -> "999.99k". */
    public static String compact(double n) {
        double a = Math.abs(n);
        String[] units = {"", "k", "M", "B", "T"};
        int u = 0;
        while (a >= 1000 && u < units.length - 1) {
            a /= 1000;
            u++;
        }
        String num;
        if (u == 0) num = String.valueOf((long) Math.floor(a));
        else num = String.format(Locale.ENGLISH, "%.2f", Math.floor(a * 100) / 100).replaceAll("\\.?0+$", "");
        return (n < 0 ? "-" : "") + num + units[u];
    }

    public static String compactSigned(double n) {
        return (n > 0 ? "+" : "") + compact(n);
    }

    /** 0.02294 -> "2.29%" (cut toward zero). */
    public static String pct(double fraction) {
        double p = Math.abs(fraction) * 100;
        double cut = Math.floor(p * 100) / 100;
        return (fraction < 0 ? "-" : fraction > 0 ? "+" : "") + String.format(Locale.ENGLISH, "%.2f", cut) + "%";
    }
}
