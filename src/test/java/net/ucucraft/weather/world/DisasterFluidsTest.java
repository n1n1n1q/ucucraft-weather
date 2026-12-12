package net.ucucraft.weather.world;

import org.bukkit.Material;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class DisasterFluidsTest {
    @Test void coolingStartsAfterReleaseAndSurvivesReload() {
        var lava = new DisasterFluids.Mark(0, 357, 60_000, 0, 0);
        assertSame(lava, lava.afterEruption(true, 1_000_000, 20));
        assertFalse(lava.due(1_000_000));
        var cooling = DisasterFluids.Mark.read(lava.encode()).afterEruption(false, 1_000_000, 20);
        var resumed = DisasterFluids.Mark.read(cooling.encode()).afterEruption(false, 1_040_000, 19);
        assertEquals(cooling, resumed);
        assertFalse(resumed.due(1_001_519));
        assertTrue(resumed.due(1_001_520));
        assertEquals(Material.BLACKSTONE, resumed.finish(4));
        assertEquals(Material.BASALT, resumed.finish(7));
    }

    @Test void waveRecedesToOriginalAirAfterReload() {
        var water = DisasterFluids.Mark.read(new DisasterFluids.Mark(1_200, 0, 1200, 1, 0).encode());
        assertSame(water, water.afterEruption(false, 10_000, 0));
        assertFalse(water.due(1199));
        assertTrue(water.due(1200));
        assertEquals(Material.CAVE_AIR, water.finish(1));
    }
}
