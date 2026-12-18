package net.ucucraft.weather.model;

/**
 * Air temperature in °C:
 * <pre>
 * T = belt mean + region offset
 *   + seasonal swing × cos(year phase)        (hottest mid-summer)
 *   + daily swing × cos(day phase)            (warmest about 14:00)
 *   − lapse × (y − sea level) / 100           (above sea level only)
 *   − rain and storm cooling, + sun on clear days
 *   + active events
 * </pre>
 * then pulled toward a mild indoor value under a roof, and toward the annual mean deep
 * underground.
 */
public final class Temperature {
    public record Settings(double lapsePer100, int seaLevel, double rainCooling, double stormCooling, double sunWarming,
                           double shelterTarget, double shelterBlend, int undergroundDepth, double undergroundBlend) {}

    /**
     * @param surfaceY  generated surface at the column, or Integer.MIN_VALUE if unknown
     * @param exposed   open to the sky
     * @param timeOfDay 0 at sunrise (6:00), 0.25 noon, 0.5 sunset, 0.75 midnight
     * @param swing     seasonal swing, −1 … +1
     */
    public record Input(Belt belt, String region, int y, int surfaceY, boolean exposed, double timeOfDay, double swing,
                        Atmosphere.Sample weather, double eventOffset) {}

    public record Breakdown(double mean, double season, double daily, double altitude, double weather, double events,
                            double shelter, double total) {}

    private Settings settings;
    private Climate climate;

    public Temperature(Settings settings, Climate climate) {
        this.settings = settings;
        this.climate = climate;
    }

    public void configure(Settings settings, Climate climate) {
        this.settings = settings;
        this.climate = climate;
    }

    public Breakdown compute(Input in) {
        return compute(in, 0);
    }

    public Breakdown compute(Input in, double outlookDegrees) {
        Climate.BeltClimate b = climate.belt(in.belt());
        Climate.RegionClimate r = climate.region(in.region());
        double mean = b.baseTemperature() + r.temperatureOffset();
        double season = b.seasonalSwing() * in.swing();
        double daily = b.dailySwing() * r.dailySwing() * Math.cos(2 * Math.PI * (in.timeOfDay() - 1 / 3.0));
        double altitude = -settings.lapsePer100() * Math.max(0, in.y() - settings.seaLevel()) / 100.0;
        double weather = outlookDegrees - settings.rainCooling() * in.weather().precipitation() - settings.stormCooling() * in.weather().storm();
        boolean day = in.timeOfDay() >= 0 && in.timeOfDay() < 0.5;
        if (day && in.exposed())
            weather += settings.sunWarming() * (1 - in.weather().cloud()) * Math.sin(Math.PI * in.timeOfDay() / 0.5);
        double outside = mean + season + daily + altitude + weather + in.eventOffset();
        double total = outside;
        boolean underground = in.surfaceY() != Integer.MIN_VALUE && in.y() < in.surfaceY() - settings.undergroundDepth();
        if (underground) total = outside + (mean + altitude - outside) * settings.undergroundBlend();
        else if (!in.exposed()) total = outside + (settings.shelterTarget() - outside) * settings.shelterBlend();
        return new Breakdown(mean, season, daily, altitude, weather, in.eventOffset(), total - outside, total);
    }
}
