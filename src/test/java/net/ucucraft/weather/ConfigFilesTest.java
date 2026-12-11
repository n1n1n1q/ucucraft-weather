package net.ucucraft.weather;

import static org.junit.jupiter.api.Assertions.*;

import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.*;
import net.ucucraft.weather.model.Belt;
import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;

/** The bundled YAML files are consistent with each other and with the map's region keys. */
class ConfigFilesTest {
    /** Natural Resources / ucucraft-map region keys. */
    static final Set<String> REGIONS = Set.of("heartland", "westwood", "stormcrown", "blackmere", "silverbirch", "glacier",
        "snowpine", "shiverfjord", "sunscar", "dunesea", "emberleaf", "deepeye", "rustreach", "marblehold", "beryl", "verdigris",
        "wreckers", "whisperdeep", "lanternport", "kharadun", "breezespire", "aurum", "pyre", "verdhollow", "coralmere",
        "palehollow", "geodehaven", "mirewood", "mooshroom", "starfall", "floes", "skerry");
    static final Set<String> EVENTS = Set.of("solar_eclipse", "volcanic_eruption", "tsunami", "heat_wave", "cold_snap",
        "sandstorm", "aurora", "meteor_shower");

    static YamlConfiguration load(String name) {
        return YamlConfiguration.loadConfiguration(new InputStreamReader(
            Objects.requireNonNull(ConfigFilesTest.class.getResourceAsStream("/" + name)), StandardCharsets.UTF_8));
    }

    @Test
    void climateFile() {
        var c = load("climate.yml");
        var belts = c.getConfigurationSection("belts").getKeys(false);
        assertEquals(8, belts.size());
        for (String b : belts) assertNotNull(Belt.fromKey(b), b);
        for (String r : c.getConfigurationSection("regions").getKeys(false)) assertTrue(REGIONS.contains(r), "unknown region " + r);
        var systems = c.getConfigurationSection("systems").getKeys(false);
        assertTrue(systems.containsAll(Set.of("shower", "front", "thunderstorm", "cyclone", "fog_bank")));
        var seasons = c.getMapList("seasons");
        assertEquals(4, seasons.size());
        assertTrue(seasons.stream().anyMatch(m -> "summer".equals(m.get("key"))), "summer sets the hot peak");
        for (Map<?, ?> s : seasons) {
            for (Object k : ((Map<?, ?>) s.get("systems")).keySet()) assertTrue(systems.contains(k), "season names system " + k);
            for (Object k : ((Map<?, ?>) s.get("events")).keySet()) assertTrue(EVENTS.contains(k), "season names event " + k);
        }
        for (String key : systems)
            for (String b : c.getStringList("systems." + key + ".belts")) assertNotNull(Belt.fromKey(b), key + " belt " + b);
    }

    @Test
    void eventsFile() {
        var e = load("events.yml");
        var keys = e.getConfigurationSection("events").getKeys(false);
        assertEquals(EVENTS, keys);
        for (String r : e.getStringList("events.sandstorm.regions")) assertTrue(REGIONS.contains(r), r);
        for (String k : List.of("heat_wave", "cold_snap", "aurora"))
            for (String b : e.getStringList("events." + k + ".belts")) assertNotNull(Belt.fromKey(b), k + " belt " + b);
    }

    @Test
    void configFile() {
        var c = load("config.yml");
        var profiles = c.getConfigurationSection("fog.profiles").getKeys(false);
        assertTrue(profiles.containsAll(Set.of("mist", "ash", "sand", c.getString("fog.shore.profile"), c.getString("fog.storm-profile"))),
            "profiles used by code and events exist");
        for (String biome : c.getConfigurationSection("fog.biomes").getKeys(false))
            assertTrue(profiles.contains(c.getString("fog.biomes." + biome + ".profile")), biome);
        assertNotNull(Belt.fromKey(c.getString("fallback-belt")));
    }
}
