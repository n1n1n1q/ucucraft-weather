package net.ucucraft.weather.fx;

import io.papermc.paper.registry.RegistryAccess;
import io.papermc.paper.registry.RegistryKey;
import io.papermc.paper.world.WorldClock;
import java.util.logging.Logger;
import net.kyori.adventure.key.Key;
import org.bukkit.World;

/**
 * Moves the data pack's event clock ({@link FxTimeline#EVENT_CLOCK}) to the level of the running
 * eclipse, so the server itself darkens: natural monsters spawn and the undead stop burning. The
 * clock is paused, so it stays where it is put, and returns to 0 when nothing needs it. It is saved
 * with the world, so the plugin resets it on start in case the server stopped during an eclipse.
 */
public final class EventClock {
    private final WorldClock clock;
    private int level = -1;

    private EventClock(WorldClock clock) {
        this.clock = clock;
    }

    /** The clock from the loaded data pack, or null when the pack is missing. */
    public static EventClock find(Logger log) {
        try {
            var registry = RegistryAccess.registryAccess().getRegistry(RegistryKey.WORLD_CLOCK);
            WorldClock clock = registry.get(Key.key(FxTimeline.EVENT_CLOCK));
            if (clock != null) return new EventClock(clock);
            log.warning("The event clock " + FxTimeline.EVENT_CLOCK + " is not loaded: eclipses darken skies but not spawning. Restart once.");
        } catch (RuntimeException e) {
            log.warning("Could not look up the event clock " + FxTimeline.EVENT_CLOCK + ": " + e);
        }
        return null;
    }

    /** Sets the eclipse level 0..ECLIPSE_LEVELS. Only touches the clock when the level changes. */
    public void eclipse(World world, int eclipseLevel) {
        int next = Math.clamp(eclipseLevel, 0, FxTimeline.ECLIPSE_LEVELS);
        if (next == level && world.isClockPaused(clock) && world.getFullTime(clock) == FxTimeline.serverTicks(next)) return;
        world.setClockPaused(clock, true);
        world.setFullTime(clock, FxTimeline.serverTicks(next));
        level = next;
    }

    public int level() {
        return Math.max(0, level);
    }
}
