package net.ucucraft.weather.integration;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import org.bukkit.Location;
import org.bukkit.plugin.Plugin;

/**
 * Running events of the optional UcucraftWorldEvents plugin, read by reflection. Older builds
 * expose no map bounds; their events come back with null corners.
 */
public final class WorldEventsBridge {
    /**
     * id is the event's key; low and high are opposite corners or null for a server-wide event;
     * name is its display name and endsAt its end in epoch milliseconds, 0 when unknown.
     */
    public record Running(String id, Location low, Location high, String name, long endsAt) {
        public Running(String id, Location low, Location high) {
            this(id, low, high, null, 0);
        }

        public String label() {
            return name != null && !name.isBlank() ? name : id.replaceAll("[^a-zA-Z0-9_-]", "").replace('_', ' ');
        }

        /** Inside the bounds, or anywhere for a server-wide event. */
        public boolean covers(Location at) {
            if (low == null || high == null) return true;
            if (at.getWorld() != low.getWorld()) return false;
            return at.getX() >= Math.min(low.getX(), high.getX()) && at.getX() <= Math.max(low.getX(), high.getX())
                && at.getZ() >= Math.min(low.getZ(), high.getZ()) && at.getZ() <= Math.max(low.getZ(), high.getZ());
        }
    }

    private final Plugin plugin;
    private boolean failed;

    public WorldEventsBridge(Plugin plugin) {
        this.plugin = plugin;
    }

    public List<Running> running() {
        var out = new ArrayList<Running>();
        var other = plugin.getServer().getPluginManager().getPlugin("UcucraftWorldEvents");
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
                String name = null;
                long endsAt = 0;
                try {
                    Object display = event.getClass().getMethod("displayName").invoke(event);
                    if (display != null) name = net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer.plainText()
                        .serialize(net.kyori.adventure.text.minimessage.MiniMessage.miniMessage().deserialize(String.valueOf(display)));
                    if (event.getClass().getMethod("endsAt").invoke(event) instanceof java.util.Optional<?> end
                            && end.orElse(null) instanceof java.time.Instant instant) endsAt = instant.toEpochMilli();
                } catch (NoSuchMethodException ignored) {
                    // Older WorldEvents builds: the id stands in for the name and the end is unknown.
                }
                out.add(new Running(id, low, high, name, endsAt));
            }
        } catch (ReflectiveOperationException | RuntimeException ex) {
            failed = true;
            plugin.getLogger().warning("WorldEvents status unavailable: " + ex);
        }
        return out;
    }
}
