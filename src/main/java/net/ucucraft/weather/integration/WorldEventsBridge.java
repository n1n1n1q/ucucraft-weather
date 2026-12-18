package net.ucucraft.weather.integration;

import java.util.ArrayList;
import java.util.List;
import net.kyori.adventure.text.minimessage.MiniMessage;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import net.ucucraft.weather.WeatherPlugin;
import org.bukkit.Location;

/** Running world events (such as the Blight) for the map and the season line. */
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

    private final WeatherPlugin plugin;

    public WorldEventsBridge(WeatherPlugin plugin) {
        this.plugin = plugin;
    }

    public List<Running> running() {
        var out = new ArrayList<Running>();
        var events = plugin.worldEvents();
        if (events == null || events.manager() == null) return out;
        for (var event : events.manager().events()) {
            if (!event.running()) continue;
            Location low = null, high = null;
            var bounds = event.mapBounds();
            if (bounds != null && bounds.size() == 2) {
                low = bounds.getFirst();
                high = bounds.getLast();
            }
            String name = event.displayName() == null ? null
                : PlainTextComponentSerializer.plainText().serialize(MiniMessage.miniMessage().deserialize(event.displayName()));
            long endsAt = event.endsAt().map(java.time.Instant::toEpochMilli).orElse(0L);
            out.add(new Running(event.id(), low, high, name, endsAt));
        }
        return out;
    }
}
