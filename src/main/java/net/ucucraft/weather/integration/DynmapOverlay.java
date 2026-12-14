package net.ucucraft.weather.integration;

import java.util.*;
import net.ucucraft.weather.WeatherPlugin;
import net.ucucraft.weather.WeatherService;
import net.ucucraft.weather.model.Conditions;
import net.ucucraft.weather.model.Vec;
import net.ucucraft.weather.world.WorldWeather;
import org.bukkit.Location;
import org.dynmap.DynmapAPI;
import org.dynmap.markers.*;

/** Main-thread, nonpersistent map layers. Marker IDs survive refreshes so existing shapes can move. */
public final class DynmapOverlay implements Runnable {
    private final WeatherPlugin plugin;
    private final WeatherService service;
    private final int spacing;
    private final Map<String, MarkerSet> layers = new HashMap<>();
    private final Set<String> live = new HashSet<>();
    private boolean failed, worldEventsFailed;

    public DynmapOverlay(WeatherPlugin plugin) {
        this.plugin = plugin;
        service = plugin.service();
        spacing = Math.max(128, plugin.getConfig().getInt("dynmap.grid-spacing", 896));
    }

    private MarkerSet layer(MarkerAPI api, String id, String label, boolean hidden) {
        return layers.computeIfAbsent(id, key -> {
            String name = "ucucraft.weather." + id;
            var set = api.getMarkerSet(name);
            if (set == null) set = api.createMarkerSet(name, label, null, false);
            if (set != null) set.setHideByDefault(hidden);
            return set;
        });
    }

    @Override public void run() {
        if (failed) return;
        try {
            var provider = plugin.getServer().getPluginManager().getPlugin("dynmap");
            if (!(provider instanceof DynmapAPI dynmap) || !provider.isEnabled()) { layers.clear(); return; }
            var api = dynmap.getMarkerAPI();
            if (api == null) return;
            var events = layer(api, "events", "World events", false);
            var winds = layer(api, "winds", "Wind and cyclones", true);
            var weather = layer(api, "conditions", "Regional weather", true);
            if (events == null || winds == null || weather == null) return;
            live.clear();
            var external = worldEvents();
            for (var w : service.worlds()) render(w, events, winds, weather, external);
            for (var layer : layers.values()) {
                prune(layer.getCircleMarkers());
                prune(layer.getAreaMarkers());
                prune(layer.getPolyLineMarkers());
            }
        } catch (RuntimeException | LinkageError ex) {
            failed = true;
            plugin.getLogger().warning("Dynmap weather overlay stopped until reload: " + ex);
            clear();
        }
    }

    private void prune(Collection<? extends GenericMarker> markers) {
        for (var marker : List.copyOf(markers))
            if (!live.contains(marker.getMarkerID())) marker.deleteMarker();
    }

    public void clear() {
        for (var set : layers.values()) {
            try { set.deleteMarkerSet(); }
            catch (RuntimeException | LinkageError ex) { plugin.getLogger().warning("Dynmap layer cleanup: " + ex); }
        }
        layers.clear();
    }

    // Optional sibling plugin. Older versions provide event status without geographic bounds.
    private record External(String name, Location low, Location high) {}

    private External external(Object event) throws ReflectiveOperationException {
        String id = String.valueOf(event.getClass().getMethod("id").invoke(event));
        String label = id.replaceAll("[^a-zA-Z0-9_-]", "").replace('_', ' ');
        try {
            Object bounds = event.getClass().getMethod("mapBounds").invoke(event);
            if (bounds instanceof List<?> list && list.size() == 2 && list.getFirst() instanceof Location low
                    && list.getLast() instanceof Location high) return new External(label, low, high);
        } catch (NoSuchMethodException ignored) {
            // WorldEvents builds predating the optional map hook.
        }
        return new External("Server event · " + label, null, null);
    }

    private List<External> worldEvents() {
        var other = plugin.getServer().getPluginManager().getPlugin("UCUCraftWorldEvents");
        var names = new ArrayList<External>();
        if (worldEventsFailed || other == null || !other.isEnabled()) return names;
        try {
            Object manager = other.getClass().getMethod("manager").invoke(other);
            for (Object event : (Collection<?>)manager.getClass().getMethod("events").invoke(manager)) {
                if (Boolean.TRUE.equals(event.getClass().getMethod("running").invoke(event))) {
                    names.add(external(event));
                }
            }
        } catch (ReflectiveOperationException | RuntimeException ex) {
            worldEventsFailed = true;
            plugin.getLogger().warning("WorldEvents status unavailable: " + ex);
        }
        return names;
    }

    private void render(WorldWeather w, MarkerSet events, MarkerSet winds, MarkerSet weather, List<External> external) {
        String world = w.world.getName(), prefix = w.world.getUID() + "_";
        var bounds = service.settings().bounds(world);
        var global = new ArrayList<String>();
        int index = 0;
        for (var event : external) {
            if (event.low == null) global.add(event.name);
            else if (event.low.getWorld() == w.world)
                box(events, prefix + "worldevent_" + index++, event.name + " · area bounds", world,
                    event.low.getX(), event.low.getZ(), event.high.getX(), event.high.getZ(), 0xd178ff, 0.36);
        }
        for (var e : service.events().active(w.world)) {
            String label = e.key().replace('_', ' ') + " · " + (e.remainingTicks() + 19) / 20 + "s";
            if (e.center == null) global.add(label);
            else circle(events, prefix + "event_" + index++, label, world, e.center.getX(), e.center.getZ(), e.radius, 0xff6036);
        }
        if (!global.isEmpty()) box(events, prefix + "global", String.join(" / ", global), world,
            bounds.minX(), bounds.minZ(), bounds.maxX(), bounds.maxZ(), 0xffae36, 0.05);
        for (var system : w.atmosphere.systems()) {
            if (!system.type.cyclone()) continue;
            String id = prefix + "cyclone_" + system.id;
            circle(winds, id, "Cyclone · " + Math.round(system.strength() * 100) + "%", world,
                system.x, system.z, system.radius, 0xbb66ff);
            circle(winds, id + "_eye", "Eye", world, system.x, system.z, system.radius * 0.06, 0xf5dfff);
            arrow(winds, id + "_drift", "Cyclone travel", world, system.x, system.z, system.velocity, system.radius * 0.5);
        }

        double dx = bounds.maxX() - bounds.minX(), dz = bounds.maxZ() - bounds.minZ();
        double step = Math.max(spacing, Math.max(dx, dz) / 20);
        int nx = (int)Math.ceil(dx / step), nz = (int)Math.ceil(dz / step);
        for (int i = 0; i < nx; i++) for (int k = 0; k < nz; k++) {
            double x0 = bounds.minX() + dx * i / nx, z0 = bounds.minZ() + dz * k / nz;
            double x1 = x0 + dx / nx, z1 = z0 + dz / nz;
            double x = (x0 + x1) / 2, z = (z0 + z1) / 2;
            var local = service.climate().at(w.world, (int)Math.floor(x), w.world.getSeaLevel(), (int)Math.floor(z));
            int y = Math.clamp(Math.max(w.world.getSeaLevel(), local.surfaceY() + 1), w.world.getMinHeight(), w.world.getMaxHeight() - 1);
            var snap = service.surfaceSnapshot(w, new Location(w.world, x, y, z));
            var wind = snap.weather().wind();
            String id = prefix + i + "_" + k;
            var headline = Conditions.headline(snap.conditions());
            String area = local.region() == null ? local.openSea() ? "Sea" : local.belt().displayName() : local.region();
            String label = area + " · " + snap.date().season().displayName() + " · today " + snap.outlook().name().toLowerCase(Locale.ROOT)
                + " · now " + headline.key() + (snap.conditions().contains(Conditions.SLIPPERY) ? ", slippery" : "")
                + " · " + Math.round(snap.felt()) + "°C";
            int color = switch (headline) {
                case STORM, BLIZZARD -> 0x7c61c8;
                case SNOW -> 0xd4faff;
                case RAIN -> 0x267ae5;
                case FOG, CLOUDY -> 0x96a7b5;
                case WINDY -> 0x42c6bd;
                default -> snap.felt() < 0 ? 0x87dfff : snap.felt() > 30 ? 0xf1783a : 0xffd968;
            };
            box(weather, id + "_sky", label, world, x0, z0, x1, z1, color, 0.24);
            arrow(winds, id + "_wind", "Wind toward " + Vec.compass(wind.heading()) + " · " + Math.round(100 * wind.length()) + "%",
                world, x, z, wind, Math.min(dx / nx, dz / nz) * Math.min(0.43, 0.15 + wind.length() * 0.23));
        }
    }

    private void circle(MarkerSet layer, String id, String label, String world, double x, double z, double r, int color) {
        live.add(id);
        var marker = layer.findCircleMarker(id);
        if (marker == null) marker = layer.createCircleMarker(id, label, false, world, x, 64, z, r, r, false);
        if (marker == null) return;
        marker.setCenter(world, x, 64, z);
        marker.setRadius(r, r);
        marker.setLabel(label);
        marker.setLineStyle(2, 0.95, color);
        marker.setFillStyle(0.16, color);
    }

    private void box(MarkerSet layer, String id, String label, String world, double x0, double z0, double x1, double z1,
                     int color, double opacity) {
        live.add(id);
        var marker = layer.findAreaMarker(id);
        double[] xs = {x0, x1, x1, x0}, zs = {z0, z0, z1, z1};
        if (marker == null) marker = layer.createAreaMarker(id, label, false, world, xs, zs, false);
        else if (id.contains("_worldevent_")) marker.setCornerLocations(xs, zs);
        if (marker == null) return;
        marker.setLabel(label);
        marker.setLineStyle(1, opacity, color);
        marker.setFillStyle(opacity, color);
    }

    private void arrow(MarkerSet layer, String id, String label, String world, double x, double z, Vec wind, double length) {
        if (wind.length() < 0.01) return;
        live.add(id);
        var d = wind.times(length / wind.length());
        double tx = x + d.x(), tz = z + d.z();
        double hx = x + 0.7 * d.x(), hz = z + 0.7 * d.z();
        double[] xs = {x, tx, hx - d.z() * 0.2, tx, hx + d.z() * 0.2};
        double[] zs = {z, tz, hz + d.x() * 0.2, tz, hz - d.x() * 0.2};
        double[] ys = {64, 64, 64, 64, 64};
        var marker = layer.findPolyLineMarker(id);
        if (marker == null) marker = layer.createPolyLineMarker(id, label, false, world, xs, ys, zs, false);
        if (marker == null) return;
        marker.setCornerLocations(xs, ys, zs);
        marker.setLabel(label);
        marker.setLineStyle(2, 0.95, wind.length() > 0.8 ? 0xff713b : 0x16b9f5);
    }
}
