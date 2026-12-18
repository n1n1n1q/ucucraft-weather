package net.ucucraft.weather.fx;

import io.papermc.paper.registry.RegistryAccess;
import io.papermc.paper.registry.RegistryKey;
import io.papermc.paper.world.WorldClock;
import java.util.Locale;
import java.util.logging.Logger;
import net.kyori.adventure.key.Key;
import net.ucucraft.weather.model.Calendar;
import org.bukkit.World;

/**
 * Moves the data pack's season clock ({@link FxTimeline#SEASON_CLOCK}) to the current season code.
 * Every client follows the clock, and the pack's shaders repaint grass, leaves and leaf litter
 * for that season with no pack reload. Over the last days of a season the code steps toward the
 * next season, so the colours fade instead of switching overnight.
 */
public final class SeasonClock {
    private final WorldClock clock;
    private int code = -1;

    private SeasonClock(WorldClock clock) {
        this.clock = clock;
    }

    /** The clock from the loaded data pack, or null when the pack is missing. */
    public static SeasonClock find(Logger log) {
        try {
            var registry = RegistryAccess.registryAccess().getRegistry(RegistryKey.WORLD_CLOCK);
            WorldClock clock = registry.get(Key.key(FxTimeline.SEASON_CLOCK));
            if (clock != null) return new SeasonClock(clock);
            log.warning("The season clock " + FxTimeline.SEASON_CLOCK + " is not loaded: grass and leaves keep their colours. Restart once.");
        } catch (RuntimeException e) {
            log.warning("Could not look up the season clock " + FxTimeline.SEASON_CLOCK + ": " + e);
        }
        return null;
    }

    /** Sets the season code (see {@link #code}). Only touches the clock when the code changes. */
    public void set(World world, int next) {
        long ticks = FxTimeline.seasonTicks(next);
        if (next == code && world.isClockPaused(clock) && world.getFullTime(clock) == ticks) return;
        world.setClockPaused(clock, true);
        world.setFullTime(clock, ticks);
        code = next;
    }

    /** Look of a season key: 0 spring, 1 summer, 2 autumn, 3 winter, -1 for any other key. */
    static int look(String key) {
        return switch (key.toLowerCase(Locale.ROOT)) {
            case "spring" -> 0;
            case "summer" -> 1;
            case "autumn", "fall" -> 2;
            case "winter" -> 3;
            default -> -1;
        };
    }

    /**
     * The season code for a date: look * SEASON_STEPS plus how far the colours have faded toward
     * the next season, over its last {@code fadeDays}. Fades only into the season that follows in
     * the year's order (spring, summer, autumn, winter), as the shader expects.
     */
    public static int code(Calendar calendar, Calendar.Date date, double fadeDays) {
        int look = look(date.season().key());
        if (look < 0) return FxTimeline.SEASON_NONE;
        int days = Math.max(1, date.season().days());
        double fade = Math.min(Math.max(0, fadeDays), days), into = date.dayOfSeason() + date.timeOfDay();
        int step = 0;
        if (fade > 0 && into > days - fade) {
            var seasons = calendar.seasons();
            String next = seasons.get((date.seasonIndex() + 1) % seasons.size()).key();
            if (look(next) == (look + 1) % FxTimeline.SEASON_LOOKS)
                step = Math.clamp((int) ((into - (days - fade)) / fade * FxTimeline.SEASON_STEPS), 0, FxTimeline.SEASON_STEPS - 1);
        }
        return look * FxTimeline.SEASON_STEPS + step;
    }
}
