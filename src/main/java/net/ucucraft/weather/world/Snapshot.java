package net.ucucraft.weather.world;

import java.util.Set;
import net.ucucraft.weather.model.Atmosphere;
import net.ucucraft.weather.model.Calendar;
import net.ucucraft.weather.model.Conditions;
import net.ucucraft.weather.model.Temperature;

/** Everything known about the weather at one spot, at one moment. */
public record Snapshot(ClimateSource.Local local, Atmosphere.Sample weather, Temperature.Breakdown temperature,
                       Set<Conditions> conditions, Calendar.Date date, boolean exposed, double heatSource, boolean aurora,
                       net.ucucraft.weather.model.DailyWeather outlook) {
    /** Temperature felt, including nearby fire. */
    public double felt() {
        return temperature.total() + heatSource;
    }
}
