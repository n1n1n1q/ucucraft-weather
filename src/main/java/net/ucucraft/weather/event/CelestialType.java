package net.ucucraft.weather.event;

import java.util.logging.Logger;
import java.util.random.RandomGenerator;
import net.ucucraft.weather.WeatherService;
import net.ucucraft.weather.model.Shapes;
import net.ucucraft.weather.world.WorldWeather;
import org.bukkit.Location;
import org.bukkit.configuration.ConfigurationSection;

/**
 * A sky event (eclipse, blood moon, aurora): one roll per eligible day or night, outside the
 * weighted pool. It starts early in its day or night, ends with it, takes no event slot and does
 * not delay other events. At most one runs at a time.
 */
public abstract class CelestialType extends EventType {
    public static final long DAY = 24_000L;
    /** Chance per eligible day or night. */
    public final double chance;
    private final boolean wholePeriod;

    /** @param wholePeriod true to last until the end of the day or night, ignoring {@code duration} */
    protected CelestialType(String key, ConfigurationSection c, Logger log, String chanceKey, double defaultChance,
                            boolean wholePeriod) {
        super(key, c, log);
        this.chance = Shapes.clamp01(c.getDouble(chanceKey, defaultChance));
        this.wholePeriod = wholePeriod;
    }

    /** Whether a natural roll may happen now: early in its day or night. */
    public abstract boolean rollWindow(WorldWeather w);

    /** Whether the event can run now, for forced starts and to end it when the time is skipped. */
    public abstract boolean inPeriod(WorldWeather w);

    /** World ticks from now to the end of its day or night. */
    public abstract long ticksLeft(WorldWeather w);

    /** Extra conditions for a natural roll, such as the moon phase. */
    public boolean eligible(WorldWeather w) {
        return true;
    }

    /** "per eligible day" or "per eligible night", for /climate event list. */
    public abstract String per();

    /** Which day or night this is. Each one gets a single roll. */
    public long period(WorldWeather w) {
        return Math.floorDiv(w.world.getFullTime(), DAY);
    }

    public static long timeOfDay(WorldWeather w) {
        return Math.floorMod(w.world.getTime(), DAY);
    }

    @Override
    public boolean celestial() {
        return true;
    }

    @Override
    public Target pickTarget(WeatherService service, WorldWeather world, RandomGenerator random) {
        return rollWindow(world) && eligible(world) ? new Target(null) : null;
    }

    @Override
    public Target forcedTarget(WeatherService service, WorldWeather world, Location at) {
        return inPeriod(world) ? new Target(null) : null;
    }

    @Override
    public long durationMillis(WorldWeather world, RandomGenerator random) {
        long left = Math.max(EventManager.TICK, ticksLeft(world)) * 50;
        return wholePeriod ? left : Math.min(left, super.durationMillis(world, random));
    }
}
