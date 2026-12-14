package net.ucucraft.weather.event;

import static org.junit.jupiter.api.Assertions.*;

import java.util.logging.Logger;
import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;

class RegionalScheduleTest {
    @Test void separateLandmassClocksAndSeasonFilters() throws Exception {
        var config = new YamlConfiguration();
        config.loadFromString("""
            schedules:
              west:
                biomes: [minecraft:beach]
                landmasses: [land_-4_20]
                seasons: [winter]
                cooldown: 4h
                interval: 90s
                chance: 0.2
              east:
                landmasses: [land_32_0]
            """);
        var rules = RegionalSchedule.read(config, 1234, Logger.getAnonymousLogger());
        assertEquals(2, rules.size());
        var west = rules.getFirst();
        assertEquals(14400000, west.cooldown());
        assertEquals(90000, west.interval());
        assertEquals(0.2, west.chance());
        assertTrue(west.accepts("minecraft:beach", "land_-4_20", "winter"));
        assertFalse(west.accepts("minecraft:beach", "land_-4_20", "spring"));
        assertFalse(west.accepts("minecraft:desert", "land_-4_20", "winter"));
        assertFalse(west.accepts("minecraft:beach", "land_32_0", "winter"));
        assertTrue(rules.getLast().accepts("minecraft:beach", "land_32_0", "winter"));
        assertEquals(1234, rules.getLast().cooldown());
    }
}
