package net.ucucraft.weather.world;

import net.ucucraft.weather.model.Atmosphere;
import net.ucucraft.weather.model.Calendar;
import org.bukkit.World;

/** Weather state of one world: its atmosphere, calendar offset and simulation clock. */
public final class WorldWeather {
    public final World world;
    public final Atmosphere atmosphere;
    /** Added to the world's day count; moved by /climate season commands. */
    public long dayOffset;
    /** Simulation seconds (scaled by timescale); drives wind variation. */
    public double seconds;
    public net.ucucraft.weather.model.Landmasses landmasses;

    public String landmass(int x, int z) {
        return landmasses == null ? "unmapped" : landmasses.at(x, z);
    }
    /** Last season index seen, for SeasonChangeEvent; −1 before the first tick. */
    public int seasonIndex = -1;

    public WorldWeather(World world, Atmosphere atmosphere, long dayOffset) {
        this.world = world;
        this.atmosphere = atmosphere;
        this.dayOffset = dayOffset;
    }

    public Calendar.Date date(Calendar calendar) {
        return calendar.date(world.getFullTime(), dayOffset);
    }
}
