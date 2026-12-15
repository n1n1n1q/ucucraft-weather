package net.ucucraft.weather.integration;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import org.bukkit.Location;
import org.bukkit.plugin.Plugin;

/**
 * Running events of the optional UCUCraftWorldEvents plugin, read by reflection. Older builds
 * expose no map bounds; their events come back with null corners.
 */
public final class WorldEventsBridge {
    /** id is the event's key; low and high are opposite corners or null for a server-wide event. */
    public record Running(String id, Location low, Location high) {
        public String label() {
            return id.replaceAll("[^a-zA-Z0-9_-]", "").replace('_', ' ');
        }
    }

    private final Plugin plugin;
    private boolean failed;

    public WorldEventsBridge(Plugin plugin) {
        this.plugin = plugin;
    }

    public List<Running> running() {
        var out = new ArrayList<Running>();
        var other = plugin.getServer().getPluginManager().getPlugin("UCUCraftWorldEvents");
        if (failed || other == null || !other.isEnabled()) return out;
        try {
            Object manager = other.getClass().getMethod("manager").invoke(other);
            for (Object event : (Collection<?>) manager.getClass().getMethod("events").invoke(manager)) {
                if (!Boolean.TRUE.equals(event.getClass().getMethod("running").invoke(event))) continue;
                String id = String.valueOf(event.getClass().getMethod("id").invoke(event));
                Location low = null, high = null;
                try {
                    Object bounds = event.getClass().getMethod("mapBounds").invoke(event);
                    if (bounds instanceof List<?> list && list.size() == 2 && list.getFirst() instanceof Location a
                            && list.getLast() instanceof Location b) {
                        low = a;
                        high = b;
                    }
                } catch (NoSuchMethodException ignored) {
                    // WorldEvents builds predating the optional map hook.
                }
                out.add(new Running(id, low, high));
            }
        } catch (ReflectiveOperationException | RuntimeException ex) {
            failed = true;
            plugin.getLogger().warning("WorldEvents status unavailable: " + ex);
        }
        return out;
    }
}
