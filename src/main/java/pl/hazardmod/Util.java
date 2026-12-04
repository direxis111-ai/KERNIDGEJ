package pl.hazardmod;

import java.util.Locale;

public final class Util {
    private Util() { }

    /** Zamienia "1 234,50", "$10.00", "1.5k", "2m" na liczbe. NaN gdy sie nie da. */
    public static double parseMoney(String s) {
        if (s == null) return Double.NaN;
        s = s.trim().toLowerCase(Locale.ROOT);
        double mult = 1;
        if (s.endsWith("k")) { mult = 1e3; s = s.substring(0, s.length() - 1); }
        else if (s.endsWith("m")) { mult = 1e6; s = s.substring(0, s.length() - 1); }
        else if (s.endsWith("b")) { mult = 1e9; s = s.substring(0, s.length() - 1); }
        s = s.replaceAll("[^0-9.,]", "");
        if (s.isEmpty()) return Double.NaN;
        int lc = s.lastIndexOf(','), ld = s.lastIndexOf('.');
        if (lc >= 0 && ld >= 0) {
            char dec = lc > ld ? ',' : '.';
            char th = dec == ',' ? '.' : ',';
            s = s.replace(String.valueOf(th), "").replace(dec, '.');
        } else if (lc >= 0 || ld >= 0) {
            char sep = lc >= 0 ? ',' : '.';
            int last = s.lastIndexOf(sep);
            int cnt = 0;
            for (char ch : s.toCharArray()) if (ch == sep) cnt++;
            int after = s.length() - last - 1;
            if (cnt > 1 || (after == 3 && !s.startsWith("0"))) s = s.replace(String.valueOf(sep), "");
            else s = s.replace(sep, '.');
        }
        try { return Double.parseDouble(s) * mult; } catch (NumberFormatException e) { return Double.NaN; }
    }

    public static String fmt(double d) {
        return String.format(Locale.ROOT, "%,.2f", d).replace(',', ' ');
    }

    public static String pct(double d) { return String.format(Locale.ROOT, "%.1f", d); }

    public static String time(long sec) {
        sec = Math.max(0, sec);
        return String.format(Locale.ROOT, "%d:%02d", sec / 60, sec % 60);
    }

    /** Usuwa kody kolorow typu §a oraz &a. */
    public static String strip(String s) {
        return s == null ? "" : s.replaceAll("(?i)[\u00a7][0-9a-fk-or]", "");
    }
}
