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
    private boolean failed;
    private final WorldEventsBridge bridge;

    public DynmapOverlay(WeatherPlugin plugin) {
        this.plugin = plugin;
        service = plugin.service();
        bridge = new WorldEventsBridge(plugin);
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
            var weather = layer(api, "conditions", "Regional weather", true);
            if (events == null || weather == null) return;
            live.clear();
            var external = worldEvents();
            for (var w : service.worlds()) render(w, events, weather, external);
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

    private List<WorldEventsBridge.Running> worldEvents() {
        return bridge.running();
    }

    private void render(WorldWeather w, MarkerSet events, MarkerSet weather, List<WorldEventsBridge.Running> external) {
        String world = w.world.getName(), prefix = w.world.getUID() + "_";
        var bounds = service.settings().bounds(world);
        var global = new ArrayList<String>();
        int index = 0;
        for (var event : external) {
            if (event.low() == null) global.add("Server event · " + event.label());
            else if (event.low().getWorld() == w.world)
                box(events, prefix + "worldevent_" + index++, event.label() + " · area bounds", world,
                    event.low().getX(), event.low().getZ(), event.high().getX(), event.high().getZ(), 0xd178ff, 0.08);
        }
        for (var e : service.events().active(w.world)) {
            String label = e.key().replace('_', ' ') + " · " + (e.remainingTicks() + 19) / 20 + "s";
            if (e.center == null) global.add(label);
            else circle(events, prefix + "event_" + index++, label, world, e.center.getX(), e.center.getZ(), e.radius, 0xff6036);
        }
        if (!global.isEmpty()) box(events, prefix + "global", String.join(" / ", global), world,
            bounds.minX(), bounds.minZ(), bounds.maxX(), bounds.maxZ(), 0xffae36, 0.02);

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
            box(weather, id + "_sky", label + " · wind toward " + Vec.compass(wind.heading()) + " "
                + Math.round(100 * wind.length()) + "%", world, x0, z0, x1, z1, color, 0.24);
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
        marker.setLineStyle(1, 0.55, color);
        marker.setFillStyle(0.04, color);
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
}
