package net.ucucraft.weather.api;

import java.util.List;
import java.util.Set;
import org.bukkit.Location;
import org.bukkit.World;
import org.jspecify.annotations.Nullable;

/**
 * Read-only access to seasons, local weather and events, registered with Bukkit's
 * ServicesManager: {@code Bukkit.getServicesManager().load(WeatherApi.class)}. Call from the
 * main thread.
 */
public interface WeatherApi {
    /** Season key (spring, summer, …) in a weather world, or null elsewhere. */
    @Nullable String season(World world);

    /** Day number since the calendar began, or −1 outside weather worlds. */
    long day(World world);

    /** Air temperature in °C at a location (felt by a player standing there). NaN outside weather worlds. */
    double temperature(Location location);

    /** Local weather at a location, or null outside weather worlds. */
    @Nullable Local weather(Location location);

    /** Keys of events running in a world. */
    List<String> activeEvents(World world);

    /** Keys of events affecting a location (including world-wide ones). */
    List<String> eventsAt(Location location);

    /**
     * @param precipitation 0..1 (rain or snow shows from about 0.25)
     * @param conditions    condition keys: clear, cloudy, rain, snow, storm, blizzard, fog, windy, heat, cold, day, night
     * @param windFrom      compass degrees the wind blows from
     */
    record Local(double precipitation, double storm, double fog, double windStrength, double windFrom,
                 Set<String> conditions) {}
}
