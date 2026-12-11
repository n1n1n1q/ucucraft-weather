package net.ucucraft.weather.api;

import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.event.Event;
import org.bukkit.event.HandlerList;
import org.jspecify.annotations.Nullable;

/** A weather event ended (ran out, or stopped by command or reload). */
public final class WeatherEventEndEvent extends Event {
    private static final HandlerList HANDLERS = new HandlerList();
    private final World world;
    private final String key;
    private final @Nullable Location center;

    public WeatherEventEndEvent(World world, String key, @Nullable Location center) {
        this.world = world;
        this.key = key;
        this.center = center;
    }

    public World getWorld() {
        return world;
    }

    public String getKey() {
        return key;
    }

    public @Nullable Location getCenter() {
        return center == null ? null : center.clone();
    }

    @Override
    public HandlerList getHandlers() {
        return HANDLERS;
    }

    public static HandlerList getHandlerList() {
        return HANDLERS;
    }
}
