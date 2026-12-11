package net.ucucraft.weather.api;

import org.bukkit.World;
import org.bukkit.event.Event;
import org.bukkit.event.HandlerList;

/** A weather world entered a new season (by time passing or by command). */
public final class SeasonChangeEvent extends Event {
    private static final HandlerList HANDLERS = new HandlerList();
    private final World world;
    private final String from, to;

    public SeasonChangeEvent(World world, String from, String to) {
        this.world = world;
        this.from = from;
        this.to = to;
    }

    public World getWorld() {
        return world;
    }

    public String getFrom() {
        return from;
    }

    public String getTo() {
        return to;
    }

    @Override
    public HandlerList getHandlers() {
        return HANDLERS;
    }

    public static HandlerList getHandlerList() {
        return HANDLERS;
    }
}
