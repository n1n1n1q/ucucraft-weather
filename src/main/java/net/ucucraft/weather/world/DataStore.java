package net.ucucraft.weather.world;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.logging.Logger;
import org.bukkit.configuration.file.YamlConfiguration;

/** data.yml: calendar offsets, registered volcanoes and event cooldowns. */
public final class DataStore {
    public record Volcano(int x, int z, Integer lowerX, Integer lowerY, Integer lowerZ, Integer upperY) {
        public static Volcano read(Map<?, ?> m, int x, int z) {
            return new Volcano(x, z,
                m.get("lower-x") instanceof Number lx ? lx.intValue() : null,
                m.get("lower-y") instanceof Number lo ? lo.intValue() : null,
                m.get("lower-z") instanceof Number lz ? lz.intValue() : null,
                m.get("upper-y") instanceof Number hi ? hi.intValue() : null);
        }

        Map<String, Object> fields() {
            var map = new java.util.LinkedHashMap<String, Object>();
            map.put("x", x);
            map.put("z", z);
            if (lowerX != null) map.put("lower-x", lowerX);
            if (lowerY != null) map.put("lower-y", lowerY);
            if (lowerZ != null) map.put("lower-z", lowerZ);
            if (upperY != null) map.put("upper-y", upperY);
            return map;
        }
    }

    private final File file;
    private final Logger log;
    private YamlConfiguration yaml;
    private boolean dirty;

    public DataStore(File file, Logger log) {
        this.file = file;
        this.log = log;
        this.yaml = YamlConfiguration.loadConfiguration(file);
    }

    public long dayOffset(String world) {
        return yaml.getLong("worlds." + world + ".day-offset", 0);
    }

    public void dayOffset(String world, long offset) {
        yaml.set("worlds." + world + ".day-offset", offset);
        dirty = true;
    }

    public List<Volcano> volcanoes(String world) {
        var out = new ArrayList<Volcano>();
        for (Map<?, ?> m : yaml.getMapList("worlds." + world + ".volcanoes"))
            if (m.get("x") instanceof Number x && m.get("z") instanceof Number z)
                out.add(Volcano.read(m, x.intValue(), z.intValue()));
        return out;
    }

    public void volcanoes(String world, List<Volcano> list) {
        yaml.set("worlds." + world + ".volcanoes", list.stream()
            .map(Volcano::fields).toList());
        dirty = true;
    }

    /** Epoch millis before which an event may not start again in a world. */
    public long cooldownUntil(String world, String key) {
        return yaml.getLong("worlds." + world + ".cooldowns." + key, 0);
    }

    public void cooldownUntil(String world, String key, long until) {
        yaml.set("worlds." + world + ".cooldowns." + key, until);
        dirty = true;
    }

    /** The day or night (world day number) a sky event last rolled in a world. */
    public long rolled(String world, String event) {
        return yaml.getLong(rollPath(world, event), Long.MIN_VALUE);
    }

    public void rolled(String world, String event, long period) {
        yaml.set(rollPath(world, event), period);
        dirty = true;
    }

    private static String rollPath(String world, String event) {
        // Aurora kept its own key in earlier versions.
        return "worlds." + world + (event.equals("aurora") ? ".aurora-night" : ".sky-rolls." + event);
    }

    public long lastEventEnd(String world) {
        return yaml.getLong("worlds." + world + ".last-event-end", 0);
    }

    public void lastEventEnd(String world, long at) {
        yaml.set("worlds." + world + ".last-event-end", at);
        dirty = true;
    }

    public void saveIfDirty() {
        if (!dirty) return;
        try {
            yaml.save(file);
            dirty = false;
        } catch (IOException e) {
            log.severe("Could not save " + file.getName() + ": " + e.getMessage());
        }
    }
}
