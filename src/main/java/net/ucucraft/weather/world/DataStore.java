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
    public record Volcano(int x, int z, double radius) {}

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
                out.add(new Volcano(x.intValue(), z.intValue(), m.get("radius") instanceof Number r ? r.doubleValue() : 0));
        return out;
    }

    public void volcanoes(String world, List<Volcano> list) {
        yaml.set("worlds." + world + ".volcanoes", list.stream()
            .map(v -> Map.of("x", v.x(), "z", v.z(), "radius", v.radius())).toList());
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
