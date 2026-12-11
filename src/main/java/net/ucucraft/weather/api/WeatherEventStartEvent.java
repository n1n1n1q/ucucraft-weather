package net.ucucraft.weather.api;

import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.event.Cancellable;
import org.bukkit.event.Event;
import org.bukkit.event.HandlerList;
import org.jspecify.annotations.Nullable;

/** A weather event (eclipse, eruption, tsunami, …) is about to start. Cancel to prevent it. */
public final class WeatherEventStartEvent extends Event implements Cancellable {
    private static final HandlerList HANDLERS = new HandlerList();
    private final World world;
    private final String key;
    private final @Nullable Location center;
    private final double radius;
    private final long durationMillis;
    private boolean cancelled;

    public WeatherEventStartEvent(World world, String key, @Nullable Location center, double radius, long durationMillis) {
        this.world = world;
        this.key = key;
        this.center = center;
        this.radius = radius;
        this.durationMillis = durationMillis;
    }

    public World getWorld() {
        return world;
    }

    /** Event key from events.yml, such as solar_eclipse. */
    public String getKey() {
        return key;
    }

    /** Centre, or null for a world-wide event. */
    public @Nullable Location getCenter() {
        return center == null ? null : center.clone();
    }

    /** Radius in blocks; 0 for a world-wide event. */
    public double getRadius() {
        return radius;
    }

    public long getDurationMillis() {
        return durationMillis;
    }

    @Override
    public boolean isCancelled() {
        return cancelled;
    }

    @Override
    public void setCancelled(boolean cancel) {
        cancelled = cancel;
    }

    @Override
    public HandlerList getHandlers() {
        return HANDLERS;
    }

    public static HandlerList getHandlerList() {
        return HANDLERS;
    }
}
