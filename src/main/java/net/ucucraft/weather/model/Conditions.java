package net.ucucraft.weather.model;

import java.util.EnumSet;
import java.util.Locale;
import java.util.Set;

/** Named weather conditions derived from a sample and temperature, used by effects and display. */
public enum Conditions {
    SLIPPERY, CLEAR, CLOUDY, RAIN, SNOW, STORM, BLIZZARD, FOG, WINDY, HEAT, COLD, DAY, NIGHT;

    public record Thresholds(double rain, double storm, double fog, double windy, double blizzardWind, double snowBelow,
                             double heat, double cold) {}

    public static Set<Conditions> of(Atmosphere.Sample w, double celsius, double timeOfDay, Thresholds t) {
        return of(w, celsius, timeOfDay, t, false);
    }

    public static Set<Conditions> of(Atmosphere.Sample w, double celsius, double timeOfDay, Thresholds t, boolean snowyBiome) {
        var set = EnumSet.noneOf(Conditions.class);
        boolean wet = w.precipitation() >= t.rain();
        boolean snowy = wet && (snowyBiome || celsius <= t.snowBelow());
        if (wet) set.add(snowy ? SNOW : RAIN);
        if (w.storm() >= t.storm()) set.add(STORM);
        if (snowy && w.windStrength() >= t.blizzardWind()) set.add(BLIZZARD);
        if (w.fog() >= t.fog()) set.add(FOG);
        if (w.windStrength() >= t.windy()) set.add(WINDY);
        if (!wet && w.cloud() >= 0.4) set.add(CLOUDY);
        if (!wet && w.cloud() < 0.4 && w.fog() < t.fog()) set.add(CLEAR);
        if (celsius >= t.heat()) set.add(HEAT);
        if (celsius <= t.cold()) set.add(COLD);
        set.add(timeOfDay < 0.5 ? DAY : NIGHT);
        return set;
    }

    public String key() {
        return name().toLowerCase(Locale.ROOT);
    }

    /** The headline for display: the most notable condition. */
    public static Conditions headline(Set<Conditions> set) {
        for (Conditions c : new Conditions[]{BLIZZARD, STORM, SNOW, RAIN, FOG, CLOUDY, WINDY, CLEAR})
            if (set.contains(c)) return c;
        return CLEAR;
    }
}
