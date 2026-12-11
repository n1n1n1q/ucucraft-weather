package net.ucucraft.weather.util;

import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Parses and formats durations such as 90s, 30m, 1h30m and 2d. A bare number is seconds. */
public final class Durations {
    private static final Pattern PART = Pattern.compile("(\\d+)([dhms])");

    private Durations() {}

    /** Milliseconds, or -1 if the text is not a duration. */
    public static long parse(String text) {
        if (text == null) return -1;
        String s = text.trim().toLowerCase(Locale.ROOT);
        if (s.isEmpty()) return -1;
        if (s.chars().allMatch(Character::isDigit)) return Long.parseLong(s) * 1000;
        Matcher m = PART.matcher(s);
        long total = 0;
        int end = 0;
        while (m.find()) {
            if (m.start() != end) return -1;
            long n = Long.parseLong(m.group(1));
            total += n * switch (m.group(2)) {
                case "d" -> 86_400_000L;
                case "h" -> 3_600_000L;
                case "m" -> 60_000L;
                default -> 1000L;
            };
            end = m.end();
        }
        return end == s.length() ? total : -1;
    }

    public static String format(long millis) {
        long s = Math.max(0, Math.round(millis / 1000.0));
        if (s == 0) return "0s";
        var out = new StringBuilder();
        long d = s / 86400, h = s / 3600 % 24, m = s / 60 % 60, sec = s % 60;
        if (d > 0) out.append(d).append('d');
        if (h > 0) out.append(h).append('h');
        if (m > 0) out.append(m).append('m');
        if (sec > 0) out.append(sec).append('s');
        return out.toString();
    }
}
