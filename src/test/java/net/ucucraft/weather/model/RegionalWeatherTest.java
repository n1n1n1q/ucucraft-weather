package net.ucucraft.weather.model;

import static org.junit.jupiter.api.Assertions.*;

import java.util.*;
import org.junit.jupiter.api.Test;

class RegionalWeatherTest {
    @Test void reproducibleForecastAndNegativeCoordinates() {
        assertEquals("sector_-1_-2", DailyWeather.region(null, -1, -769));
        var outcomes = EnumSet.noneOf(DailyWeather.class);
        boolean different = false;
        for (int day = -40; day <= 60; day++) {
            var west = DailyWeather.forecast(730, day, DailyWeather.region("westwood", 0, 0), "winter", 1);
            var east = DailyWeather.forecast(730, day, "pyre", "winter", 1);
            assertEquals(west, DailyWeather.forecast(730, day, DailyWeather.region("westwood", 3000, -900), "winter", 1));
            different |= west != east;
            outcomes.add(west);
        }
        assertTrue(different);
        assertTrue(outcomes.containsAll(List.of(DailyWeather.RAINY, DailyWeather.SLIPPERY, DailyWeather.WINDY, DailyWeather.FROSTY)));
        assertFalse(outcomes.contains(DailyWeather.HOT));
    }

    @Test void dailyWeatherPreservesStrongerSystemsAndWindOverrides() {
        var storm = new Atmosphere.Sample(0.9, 0.75, 0.8, 1, new Vec(1.2, 0));
        for (var outlook : DailyWeather.values()) assertEquals(storm, outlook.apply(storm, false));
        assertTrue(DailyWeather.RAINY.apply(Atmosphere.Sample.CLEAR, false).precipitation() > 0.25);
        assertEquals(Vec.ZERO, DailyWeather.WINDY.apply(Atmosphere.Sample.CLEAR, true).wind());
        assertTrue(DailyWeather.WINDY.apply(Atmosphere.Sample.CLEAR, false).windStrength() > 0.65);
    }

    @Test void dryComponentsStaySeparateAcrossSeaAndGridEdges() {
        var map = new Landmasses(new Atmosphere.Bounds(-192, -64, 192, 64), (x, z) -> Math.abs(x) > 64);
        assertEquals(map.at(-180, 50), map.at(-94, -55));
        assertNotEquals(map.at(-180, 50), map.at(180, 50));
        assertEquals("sea", map.at(0, 0));
        assertEquals("unmapped", map.at(-193, 0));
    }

    @Test void glassRoofAndEveryWallMustBeIntact() {
        Greenhouse.Plot room = (x, y, z) -> y == 3 ? Greenhouse.Cell.GLASS
            : Math.abs(x) == 3 || Math.abs(z) == 3 ? Greenhouse.Cell.WALL : Greenhouse.Cell.OPEN;
        assertTrue(Greenhouse.enclosed(room));
        assertFalse(Greenhouse.enclosed((x,y,z) -> y == 3 && x == 1 ? Greenhouse.Cell.OPEN : room.at(x,y,z)));
        assertFalse(Greenhouse.enclosed((x,y,z) -> x == 3 && y == 0 && z == 1 ? Greenhouse.Cell.OPEN : room.at(x,y,z)));
        assertFalse(Greenhouse.enclosed((x,y,z) -> z < -1 ? Greenhouse.Cell.UNKNOWN : room.at(x,y,z)));
        assertFalse(Greenhouse.enclosed((x,y,z) -> y == 3 ? Greenhouse.Cell.GLASS : Greenhouse.Cell.OPEN));
        assertEquals(18, Greenhouse.temperature(2), 1e-9);
    }

    @Test void warningArrivalAndFadingAftershocks() {
        var wave = new SeismicWave(60, 100, 2);
        assertEquals(-1, wave.front(59, 0));
        assertEquals(0, wave.front(60, 0));
        assertEquals(-1, wave.front(109, 100));
        assertEquals(0, wave.front(110, 100));
        assertEquals(1, wave.front(210, 100));
        assertTrue(wave.strength(0, 120, 240) > wave.strength(1, 120, 240));
        assertEquals(0, wave.strength(0, 240, 240));
    }

    @Test void waveCoversEveryColumnOnceAtObliqueAngles() {
        for (double angle : new double[]{0, 0.37, Math.PI / 4, 2.9, -1.1}) {
            var dir = new Vec(Math.cos(angle), Math.sin(angle));
            var seen = new HashSet<String>();
            for (int step = -4; step < 4; step++)
                for (int segment = -2; segment < 2; segment++)
                    Surge.strip(-3.25, 1.75, dir, step * 4.5, (step + 1) * 4.5, segment * 10, (segment + 1) * 10,
                        (x,z,a,s) -> assertTrue(seen.add(x + "," + z)));
            for (int x = -34; x < 34; x++) for (int z = -34; z < 34; z++) {
                double dx = x + 3.75, dz = z - 1.25;
                double a = dx * dir.x() + dz * dir.z(), s = dz * dir.x() - dx * dir.z();
                assertEquals(a > -18 && a <= 18 && s >= -20 && s < 20, seen.contains(x + "," + z));
            }
        }
        assertTrue(Surge.drainMillis(2, 18, 14) < Surge.drainMillis(0, 18, 14));
    }
}
