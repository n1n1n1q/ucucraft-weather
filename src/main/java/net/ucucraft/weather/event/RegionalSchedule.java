package net.ucucraft.weather.event;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.logging.Logger;
import net.ucucraft.weather.util.Specs;
import net.ucucraft.weather.world.WorldWeather;
import org.bukkit.Location;
import org.bukkit.configuration.ConfigurationSection;

/** An independent natural-start clock. Each named rule owns its cooldown in data.yml. */
public record RegionalSchedule(String id, Set<String> biomes, Set<String> landmasses, Set<String> seasons,
                               long interval, long cooldown, double chance) {
    static List<RegionalSchedule> read(ConfigurationSection event, long fallback, Logger log) {
        var root = event.getConfigurationSection("schedules");
        if (root == null) return List.of();
        var rules = new ArrayList<RegionalSchedule>();
        for (String name : root.getKeys(false)) {
            var c = root.getConfigurationSection(name);
            if (c == null || !name.matches("[a-z0-9_-]+")) {
                log.warning("Invalid event schedule " + name);
                continue;
            }
            rules.add(new RegionalSchedule(name, Set.copyOf(c.getStringList("biomes")),
                Set.copyOf(c.getStringList("landmasses")), Set.copyOf(c.getStringList("seasons")),
                Math.max(1000, Specs.duration(c, "interval", 60000)),
                Math.max(0, Specs.duration(c, "cooldown", fallback)), Math.clamp(c.getDouble("chance", 1), 0, 1)));
        }
        return List.copyOf(rules);
    }

    boolean accepts(String biome, String landmass, String season) {
        return (biomes.isEmpty() || biomes.contains(biome)) && (landmasses.isEmpty() || landmasses.contains(landmass))
            && (seasons.isEmpty() || seasons.contains(season));
    }

    /** Biome rules can only be checked in loaded chunks; landmass and season rules apply anywhere. */
    boolean accepts(WorldWeather w, Location at, String season) {
        String biome = null;
        if (!biomes.isEmpty() && (biome = EventType.loadedBiome(at)) == null) return false;
        return accepts(biome, w.landmass(at.getBlockX(), at.getBlockZ()), season);
    }

    public String key(EventType type) { return type.key + "__" + id; }
}
