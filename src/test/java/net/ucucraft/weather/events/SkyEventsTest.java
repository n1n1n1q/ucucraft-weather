package net.ucucraft.weather.events;

import static org.junit.jupiter.api.Assertions.*;

import net.ucucraft.weather.fx.FxTimeline;
import org.junit.jupiter.api.Test;

/** The eclipse's day: where the moon stands and how dark the sky gets. */
class SkyEventsTest {
    @Test
    void theMoonCrossesTheSunOverTheDay() {
        assertEquals(-1, SolarEclipse.moon(0, 0.25), 1e-9, "first contact at the start");
        assertEquals(0, SolarEclipse.moon(0.5, 0.25), 1e-9, "centred at midday");
        assertEquals(0, SolarEclipse.moon(0.4, 0.25), 1e-9, "totality lasts its share of the day");
        assertEquals(1, SolarEclipse.moon(1, 0.25), 1e-9, "last contact at dusk");
        assertTrue(SolarEclipse.moon(0.2, 0.25) < 0 && SolarEclipse.moon(0.8, 0.25) > 0, "comes in from one side, leaves by the other");
        double last = -2;
        for (double p = 0; p <= 1; p += 0.01) {
            double m = SolarEclipse.moon(p, 0.25);
            assertTrue(m >= last - 1e-12, "the moon never turns back");
            last = m;
        }
    }

    @Test
    void theSkyDarkensLateAndTotalityIsNight() {
        assertEquals(0, SolarEclipse.darkness(-1), 1e-9);
        assertEquals(1, SolarEclipse.darkness(0), 1e-9);
        assertTrue(SolarEclipse.darkness(-0.5) < 0.15, "half covered is still bright");
        double partial = SolarEclipse.darkness(-0.001);
        assertTrue(Math.ceil(partial * FxTimeline.ECLIPSE_LEVELS) < FxTimeline.TOTALITY,
            "the sun only hides (and the corona shows) once the moon covers it all");
        assertEquals(SolarEclipse.darkness(-0.3), SolarEclipse.darkness(0.3), 1e-9, "symmetric");
    }
}
