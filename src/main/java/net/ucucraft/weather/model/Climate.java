package net.ucucraft.weather.model;

import java.util.EnumMap;
import java.util.Map;

/** Per-belt climate and per-region adjustments. */
public final class Climate {
    /**
     * @param baseTemperature annual mean, °C
     * @param seasonalSwing   half the summer–winter range, °C
     * @param dailySwing      half the day–night range, °C
     * @param wetness         multiplier on rain systems spawning and on precipitation
     * @param storminess      multiplier on thunderstorms and cyclones
     * @param fog             multiplier on fog systems
     * @param windFrom        prevailing wind, compass degrees it blows from (0 north, 90 east)
     * @param windStrength    prevailing wind, 0 calm … 1 strong
     * @param monsoon         0..1: how much wetness rises in the hot season and falls in the cold
     */
    public record BeltClimate(double baseTemperature, double seasonalSwing, double dailySwing, double wetness,
                              double storminess, double fog, double windFrom, double windStrength, double monsoon) {}

    /** Region adjustments; identity values leave the belt unchanged. */
    public record RegionClimate(double temperatureOffset, double wetness, double storminess, double fog,
                                double dailySwing, double wind) {
        public static final RegionClimate NONE = new RegionClimate(0, 1, 1, 1, 1, 1);
    }

    private final EnumMap<Belt, BeltClimate> belts;
    private final Map<String, RegionClimate> regions;

    public Climate(Map<Belt, BeltClimate> belts, Map<String, RegionClimate> regions) {
        this.belts = new EnumMap<>(Belt.class);
        this.belts.putAll(belts);
        for (Belt b : Belt.values())
            this.belts.putIfAbsent(b, new BeltClimate(10, 8, 5, 1, 1, 1, 270, 0.4, 0));
        this.regions = Map.copyOf(regions);
    }

    public BeltClimate belt(Belt belt) {
        return belts.get(belt);
    }

    public RegionClimate region(String key) {
        return key == null ? RegionClimate.NONE : regions.getOrDefault(key, RegionClimate.NONE);
    }
}
