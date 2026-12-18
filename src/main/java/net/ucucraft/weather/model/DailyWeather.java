package net.ucucraft.weather.model;

import java.util.SplittableRandom;

/** One reproducible outlook per authored region and calendar day, independent of visit order. */
public enum DailyWeather {
    FAIR, RAINY, SLIPPERY, WINDY, MISTY, HOT, FROSTY;

    public static String region(String name, int x, int z) {
        return name != null ? name : "sector_" + Math.floorDiv(x, 768) + "_" + Math.floorDiv(z, 768);
    }

    public static DailyWeather forecast(long seed, long day, String region, String season, double wetness) {
        var random = new SplittableRandom(seed ^ day * 0x9e3779b97f4a7c15L ^ region.hashCode());
        double roll = random.nextDouble();
        if (roll < 0.19) return switch (season) {
            case "winter" -> FROSTY;
            case "summer" -> HOT;
            case "spring" -> wetness >= 0.5 ? RAINY : FAIR;
            case "autumn" -> WINDY;
            default -> FAIR;
        };
        if (roll < 0.32) return WINDY;
        if (roll < 0.42) return MISTY;
        if (roll < 0.51 && wetness >= 0.5) return SLIPPERY;
        if (roll < 0.51 + 0.19 * Math.clamp(wetness, 0, 1.8)) return RAINY;
        return FAIR;
    }

    public double degrees() {
        return this == HOT ? 4 : this == FROSTY ? -5 : 0;
    }

    public Atmosphere.Sample apply(Atmosphere.Sample base, boolean fixedWind) {
        double rain = this == RAINY ? Math.max(0.46, base.precipitation()) : base.precipitation();
        double fog = this == MISTY ? Math.max(0.53, base.fog()) : base.fog();
        Vec wind = base.wind();
        if (this == WINDY && !fixedWind && wind.length() < 0.85)
            wind = wind.length() < 0.001 ? new Vec(0.85, 0) : wind.times(0.85 / wind.length());
        return new Atmosphere.Sample(rain, base.storm(), fog, Math.max(rain, base.cloud()), wind);
    }
}
