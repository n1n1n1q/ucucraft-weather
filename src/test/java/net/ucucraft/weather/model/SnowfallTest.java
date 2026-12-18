package net.ucucraft.weather.model;

import static org.junit.jupiter.api.Assertions.*;
import org.junit.jupiter.api.Test;

class SnowfallTest {
    @Test void snowyBiomesGetFrequentShowersAndClearBreaks() {
        int snow = 0;
        for (int tick = 0; tick < 7200; tick++) {
            double value = Snowfall.intensity(tick, -39175, -500, 42, 0.75);
            if (value >= 0.25) snow++;
            assertEquals(value, Snowfall.intensity(tick + 7200, -39175, -500, 42, 0.75), 1e-10);
        }
        assertTrue(snow > 7200 * 0.7 && snow < 7200 * 0.75);
        assertEquals(0, Snowfall.intensity(100, 1, 0, 0, 0));
        var weather = new Atmosphere.Sample(0.6, 0, 0, 0.8, Vec.ZERO);
        var thresholds = new Conditions.Thresholds(0.25, 0.4, 0.45, 0.65, 0.6, 0.5, 33, -8);
        assertTrue(Conditions.of(weather, 8, 0.25, thresholds, true).contains(Conditions.SNOW));
        assertTrue(Conditions.of(weather, 8, 0.25, thresholds, false).contains(Conditions.RAIN));
    }
}
