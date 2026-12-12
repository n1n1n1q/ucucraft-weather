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
    static final Set<String> EVENTS = Set.of("earthquake", "solar_eclipse", "volcanic_eruption", "global_volcanic_eruption", "tsunami", "heat_wave", "cold_snap",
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
        var profiles = load("config.yml").getConfigurationSection("fog.profiles").getKeys(false);
        Set<Double> densities = new HashSet<>();
        for (String k : keys) {
            assertTrue(profiles.contains(e.getString("events." + k + ".fog.profile")), k + " fog profile");
            double density = e.getDouble("events." + k + ".fog.density");
            assertTrue(density > 0 && density <= 1 && densities.add(density), k + " distinct peak fog level");
        }
        assertFalse(e.getMapList("events.volcanic_eruption.volcanoes").isEmpty(), "Pyre is built in");
        // Every pack sound named in the files exists in the pack and has a vanilla fallback.
        for (String key : keys) {
            var sounds = e.getConfigurationSection("events." + key + ".sounds");
            if (sounds != null) for (String s : sounds.getKeys(false)) {
                String k = sounds.getString(s + ".key");
                if (k.startsWith("ucucraft_weather:")) {
                    assertTrue(net.ucucraft.weather.fx.Sounds.defines(k), key + " " + s + ": " + k + " not in the pack");
                    assertNotNull(sounds.getString(s + ".fallback"), key + " " + s + " needs a fallback");
                }
            }
        }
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
        var looks = net.ucucraft.weather.fx.FxConfig.looks(c.getConfigurationSection("fog"), w -> fail(w));
        assertEquals(profiles.size(), looks.size(), "every profile is a valid fog look");
        assertTrue(net.ucucraft.weather.fx.Sounds.defines(c.getString("wind.sound.key")));
    }
}
