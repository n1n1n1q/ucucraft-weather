package net.ucucraft.weather.model;

import java.util.List;

/**
 * The year as a sequence of seasons measured in Minecraft days. A day number is the world's
 * full time in days plus a stored offset, so the calendar follows the world clock (sleeping
 * skips days) and admins can move it.
 */
public final class Calendar {
    public static final long TICKS_PER_DAY = 24000;

    /** Where in the year a moment falls. */
    public record Date(long day, int dayOfYear, int seasonIndex, Season season, int dayOfSeason,
                       double yearFraction, double timeOfDay) {}

    private final List<Season> seasons;
    private final int yearLength;
    private final double hotPeak;

    public Calendar(List<Season> seasons) {
        if (seasons.isEmpty()) throw new IllegalArgumentException("at least one season");
        this.seasons = List.copyOf(seasons);
        this.yearLength = seasons.stream().mapToInt(s -> Math.max(1, s.days())).sum();
        // Hottest moment: the middle of the season named summer, else 3/8 of the year.
        double peak = 0.375;
        int start = 0;
        for (Season s : seasons) {
            if (s.key().equalsIgnoreCase("summer")) peak = (start + Math.max(1, s.days()) / 2.0) / yearLength;
            start += Math.max(1, s.days());
        }
        this.hotPeak = peak;
    }

    public List<Season> seasons() {
        return seasons;
    }

    public int yearLength() {
        return yearLength;
    }

    /** Year fraction of the hottest moment. */
    public double hotPeak() {
        return hotPeak;
    }

    public Date date(long fullTimeTicks, long offsetDays) {
        long day = Math.floorDiv(fullTimeTicks, TICKS_PER_DAY) + offsetDays;
        double timeOfDay = Math.floorMod(fullTimeTicks, TICKS_PER_DAY) / (double) TICKS_PER_DAY;
        int dayOfYear = (int) Math.floorMod(day, (long) yearLength);
        int index = 0, start = 0;
        for (int i = 0; i < seasons.size(); i++) {
            int len = Math.max(1, seasons.get(i).days());
            if (dayOfYear < start + len) {
                index = i;
                break;
            }
            start += len;
        }
        return new Date(day, dayOfYear, index, seasons.get(index), dayOfYear - start,
            (dayOfYear + timeOfDay) / yearLength, timeOfDay);
    }

    /** First day of the year (0-based) on which a season starts. */
    public int seasonStart(int index) {
        int start = 0;
        for (int i = 0; i < index; i++) start += Math.max(1, seasons.get(i).days());
        return start;
    }

    /** −1 at the coldest moment of the year, +1 at the hottest. */
    public double seasonalSwing(double yearFraction) {
        return Math.cos(2 * Math.PI * (yearFraction - hotPeak));
    }

    public int indexOf(String key) {
        for (int i = 0; i < seasons.size(); i++) if (seasons.get(i).key().equalsIgnoreCase(key)) return i;
        return -1;
    }
}
