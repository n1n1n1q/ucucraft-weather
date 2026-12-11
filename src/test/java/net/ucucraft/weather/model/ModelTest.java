package net.ucucraft.weather.model;

import static org.junit.jupiter.api.Assertions.*;

import java.util.*;
import java.util.random.RandomGenerator;
import org.junit.jupiter.api.Test;

class ModelTest {
    static final Season SPRING = new Season("spring", "Spring", 8, Map.of(), Map.of(), 1.2);
    static final Season SUMMER = new Season("summer", "Summer", 8, Map.of("thunderstorm", 2.0), Map.of("heat_wave", 3.0), 0.7);
    static final Season AUTUMN = new Season("autumn", "Autumn", 8, Map.of(), Map.of(), 1.3);
    static final Season WINTER = new Season("winter", "Winter", 8, Map.of("thunderstorm", 0.0), Map.of(), 1.1);
    static final Calendar CAL = new Calendar(List.of(SPRING, SUMMER, AUTUMN, WINTER));

    /** North half (z < 0) cold boreal land, south half tropical; x > 3000 is open sea; region "dry" for x < −3000. */
    static final Atmosphere.Probe PROBE = new Atmosphere.Probe() {
        public Belt belt(double x, double z) {
            return z < 0 ? Belt.BOREAL : Belt.TROPICAL;
        }

        public String region(double x, double z) {
            return x > 3000 ? null : x < -3000 ? "dry" : "green";
        }

        public boolean openSea(double x, double z) {
            return x > 3000;
        }
    };

    static Climate climate() {
        var belts = new EnumMap<Belt, Climate.BeltClimate>(Belt.class);
        belts.put(Belt.BOREAL, new Climate.BeltClimate(1, 14, 5, 1, 0.7, 1.1, 270, 0.5, 0));
        belts.put(Belt.TROPICAL, new Climate.BeltClimate(26, 2, 5, 1.3, 1.5, 0.7, 80, 0.4, 0.7));
        return new Climate(belts, Map.of("dry", new Climate.RegionClimate(3, 0.25, 1, 1, 1.8, 1)));
    }

    static SystemType shower() {
        return new SystemType("shower", new double[]{120, 260}, new double[]{0.5, 0.9}, new double[]{6, 14}, 1, 0, 0.1, 0.1, 0,
            1, 0, 14, 0.5, "wetness", Set.of(), false, false);
    }

    static SystemType thunderstorm() {
        return new SystemType("thunderstorm", new double[]{160, 320}, new double[]{0.7, 1}, new double[]{8, 18}, 1, 1, 0.1, 0.4, 0,
            1.1, 0, 4, 0.35, "storminess", Set.of(), false, false);
    }

    static SystemType cyclone() {
        return new SystemType("cyclone", new double[]{900, 1600}, new double[]{0.8, 1}, new double[]{40, 80}, 1, 0.8, 0.2, 0.4, 1,
            0.5, 0.6, 2, 0.25, "storminess", EnumSet.of(Belt.TROPICAL), true, true);
    }

    static Atmosphere atmosphere() {
        return new Atmosphere(PROBE, climate(), List.of(shower(), thunderstorm(), cyclone()),
            new Atmosphere.WindSettings(25, 90, 0.25, 3), new Atmosphere.Bounds(-6000, -4000, 6000, 4000), 6);
    }

    // Calendar

    @Test
    void calendarWalksSeasonsAndWraps() {
        assertEquals(32, CAL.yearLength());
        assertEquals("spring", CAL.date(0, 0).season().key());
        assertEquals("summer", CAL.date(8 * Calendar.TICKS_PER_DAY, 0).season().key());
        assertEquals("winter", CAL.date(31 * Calendar.TICKS_PER_DAY + 5000, 0).season().key());
        assertEquals("spring", CAL.date(32 * Calendar.TICKS_PER_DAY, 0).season().key());
        assertEquals(3, CAL.date(11 * Calendar.TICKS_PER_DAY, 0).dayOfSeason());
        // An offset shifts the calendar; negative offsets wrap backwards.
        assertEquals("winter", CAL.date(0, -1).season().key());
        assertEquals(31, CAL.date(0, -1).dayOfYear());
        assertEquals(0.25, CAL.date(6000, 0).timeOfDay(), 1e-9);
    }

    @Test
    void hottestInMidSummerColdestInMidWinter() {
        assertEquals(12.0 / 32, CAL.hotPeak(), 1e-9);
        assertEquals(1, CAL.seasonalSwing(12.0 / 32), 1e-9);
        assertEquals(-1, CAL.seasonalSwing(28.0 / 32), 1e-9);
        double springMid = CAL.seasonalSwing(4.0 / 32), autumnMid = CAL.seasonalSwing(20.0 / 32);
        assertTrue(springMid > -0.1 && springMid < 0.8 && autumnMid > -0.1 && autumnMid < 0.8, springMid + " " + autumnMid);
    }

    // Temperature

    static Temperature.Settings tempSettings() {
        return new Temperature.Settings(6, 64, 3, 2, 3, 16, 0.4, 8, 0.8);
    }

    static Temperature.Breakdown temp(Belt belt, String region, int y, int surface, boolean exposed, double tod, double swing,
                                      Atmosphere.Sample w, double events) {
        return new Temperature(tempSettings(), climate())
            .compute(new Temperature.Input(belt, region, y, surface, exposed, tod, swing, w, events));
    }

    @Test
    void temperatureFollowsBeltSeasonDayAndHeight() {
        var clear = Atmosphere.Sample.CLEAR;
        double summerNoon = temp(Belt.BOREAL, "green", 70, 66, true, 1 / 3.0, 1, clear, 0).total();
        double winterNight = temp(Belt.BOREAL, "green", 70, 66, true, 5 / 6.0, -1, clear, 0).total();
        assertTrue(summerNoon > 15 && summerNoon < 25, "boreal summer afternoon " + summerNoon);
        assertTrue(winterNight < -15, "boreal winter night " + winterNight);
        double tropics = temp(Belt.TROPICAL, "green", 70, 66, true, 1 / 3.0, -1, clear, 0).total();
        assertTrue(tropics > 25, "tropical winter afternoon " + tropics);
        double peak = temp(Belt.BOREAL, "green", 264, 260, true, 1 / 3.0, 1, clear, 0).total();
        assertEquals(summerNoon - (264 - 70) * 0.06, peak, 0.01, "6 °C colder per 100 blocks up");
        assertEquals(3, temp(Belt.BOREAL, "dry", 64, 64, false, 0.75, 0, clear, 0).mean()
            - temp(Belt.BOREAL, "green", 64, 64, false, 0.75, 0, clear, 0).mean(), 1e-9, "region offset");
    }

    @Test
    void rainCoolsShelterAndCavesModerate() {
        var rain = new Atmosphere.Sample(1, 1, 0, 1, Vec.ZERO);
        var clear = Atmosphere.Sample.CLEAR;
        double dry = temp(Belt.BOREAL, "green", 70, 66, true, 0.25, 0, clear, 0).total();
        double wet = temp(Belt.BOREAL, "green", 70, 66, true, 0.25, 0, rain, 0).total();
        assertEquals(3 + 2 + 3, dry - wet, 0.01, "rain −3, storm −2, and no sun +3");
        double outside = temp(Belt.BOREAL, "green", 70, 66, true, 5 / 6.0, -1, clear, 0).total();
        double inside = temp(Belt.BOREAL, "green", 70, 66, false, 5 / 6.0, -1, clear, 0).total();
        assertEquals(outside + (16 - outside) * 0.4, inside, 0.01, "a roof pulls 40% toward 16 °C");
        double cave = temp(Belt.BOREAL, "green", 20, 66, false, 5 / 6.0, -1, clear, 0).total();
        assertTrue(Math.abs(cave - 1) < Math.abs(outside - 1) * 0.3, "caves near the annual mean: " + cave);
        assertEquals(-12, temp(Belt.BOREAL, "green", 70, 66, true, 0.25, 0, clear, -12).total()
            - temp(Belt.BOREAL, "green", 70, 66, true, 0.25, 0, clear, 0).total(), 1e-9, "events add directly");
    }

    // Growth, conditions, vectors

    @Test
    void growthCurve() {
        var c = new GrowthCurve(3, 12, 28, 40);
        assertEquals(0, c.factor(2));
        assertEquals(0.5, c.factor(7.5), 1e-9);
        assertEquals(1, c.factor(20));
        assertEquals(0.5, c.factor(34), 1e-9);
        assertEquals(0, c.factor(41));
    }

    @Test
    void conditionsNameTheWeather() {
        var t = new Conditions.Thresholds(0.25, 0.4, 0.45, 0.65, 0.6, 0.5, 33, -8);
        var blizzard = Conditions.of(new Atmosphere.Sample(0.8, 0.1, 0.2, 1, new Vec(0.7, 0)), -10, 0.6, t);
        assertTrue(blizzard.containsAll(EnumSet.of(Conditions.SNOW, Conditions.BLIZZARD, Conditions.WINDY, Conditions.COLD, Conditions.NIGHT)));
        assertEquals(Conditions.BLIZZARD, Conditions.headline(blizzard));
        var storm = Conditions.of(new Atmosphere.Sample(0.9, 0.8, 0.3, 1, Vec.ZERO), 18, 0.2, t);
        assertTrue(storm.contains(Conditions.RAIN) && storm.contains(Conditions.STORM) && !storm.contains(Conditions.SNOW));
        var clear = Conditions.of(Atmosphere.Sample.CLEAR, 36, 0.25, t);
        assertTrue(clear.containsAll(EnumSet.of(Conditions.CLEAR, Conditions.HEAT, Conditions.DAY)));
    }

    @Test
    void compassConventions() {
        // Wind from the west blows east (+x); from the north blows south (+z).
        assertEquals(1, Vec.fromCompass(270).x(), 1e-9);
        assertEquals(1, Vec.fromCompass(0).z(), 1e-9);
        assertEquals("E", Vec.compass(Vec.fromCompass(270).heading()));
        assertEquals("S", Vec.compass(Vec.fromCompass(0).heading()));
    }

    // Atmosphere

    @Test
    void systemProfileAndLifecycle() {
        var s = new WeatherSystem(shower(), 0, 0, 200, 1, 600);
        assertEquals(0, s.strength(), 1e-9, "born at zero");
        s.age = 300;
        assertEquals(1, s.strength(), 1e-9, "full strength mid-life");
        s.age = 599;
        assertTrue(s.strength() < 0.05, "fades at the end");
        assertEquals(1, s.profile(50), 1e-9);
        assertEquals(0, s.profile(200), 1e-9);
        var c = new WeatherSystem(cyclone(), 0, 0, 1000, 1, 3600);
        assertTrue(c.profile(20) < 0.2, "calm eye");
        assertEquals(1, c.profile(150), 1e-9, "eyewall");
    }

    @Test
    void sampleAddsUpSystems() {
        var a = atmosphere();
        var rng = new SplittableRandom(1);
        assertEquals(0, a.sample(0, -1000, 0).precipitation());
        var s = a.add(shower(), 0, -1000, rng);
        s.age = s.lifeSeconds / 2;
        double one = a.sample(0, -1000, 0).precipitation();
        assertTrue(one > 0.4, "under a shower: " + one);
        var s2 = a.add(shower(), 0, -1000, rng);
        s2.age = s2.lifeSeconds / 2;
        assertTrue(a.sample(0, -1000, 0).precipitation() > one, "overlapping showers add up");
        assertEquals(0, a.sample(2000, -1000, 0).precipitation(), "nothing far away");
        // The dry region scales precipitation by 0.25.
        var d = a.add(shower(), -4000, -1000, rng);
        d.age = d.lifeSeconds / 2;
        assertTrue(a.sample(-4000, -1000, 0).precipitation() < 0.26);
    }

    @Test
    void systemsDriftWithTheWind() {
        var a = atmosphere();
        a.windOverride(Vec.fromCompass(270).times(1));             // from the west, strength 1
        var s = a.add(shower(), 0, -1000, new SplittableRandom(2));
        s.age = 10;
        a.step(60, 0);
        assertEquals(180, s.x, 1, "speed 1 × wind 1 × 3 blocks/s × 60 s, eastward");
        assertEquals(-1000, s.z, 1);
    }

    @Test
    void cycloneSpinsCounterClockwise() {
        var a = atmosphere();
        a.windOverride(Vec.ZERO);
        var c = a.add(cyclone(), 4000, 2000, new SplittableRandom(3));
        c.age = c.lifeSeconds / 2;
        // East of the centre, counter-clockwise (north up) winds blow north (−z).
        Vec east = a.sample(4000 + c.radius * 0.18, 2000, 0).wind();
        assertTrue(east.z() < -0.5, "wind east of the eye: " + east);
        Vec north = a.sample(4000, 2000 - c.radius * 0.18, 0).wind();
        assertTrue(north.x() < -0.5, "wind north of the eye blows west: " + north);
    }

    @Test
    void cyclonesFormOverWarmSeaAndWeakenOverLand() {
        var a = atmosphere();
        var rng = new SplittableRandom(4);
        for (int i = 0; i < 200; i++) a.spawn(SUMMER, 1, rng, false);
        var cyclones = a.systems().stream().filter(s -> s.type.cyclone()).toList();
        assertFalse(cyclones.isEmpty(), "cyclones form in the tropics");
        for (var c : cyclones) {
            assertTrue(c.x > 3000 && c.z >= 0, "over tropical sea: " + c.x + " " + c.z);
        }
        var landfall = new WeatherSystem(cyclone(), 0, 2000, 1000, 1, 3600);
        landfall.age = 1800;
        var b = atmosphere();
        b.systems().add(landfall);
        b.windOverride(Vec.ZERO);
        for (int i = 0; i < 10; i++) b.step(60, 0);
        assertTrue(landfall.decay < 0.3, "ten minutes over land: " + landfall.decay);
    }

    @Test
    void seasonsChangeWhatForms() {
        var rng = new SplittableRandom(5);
        var winter = atmosphere();
        for (int i = 0; i < 300; i++) winter.spawn(WINTER, -1, rng, false);
        assertEquals(0, winter.systems().stream().filter(s -> s.type.key().equals("thunderstorm")).count(), "no winter thunderstorms");
        var summer = atmosphere();
        for (int i = 0; i < 300; i++) summer.spawn(SUMMER, 1, rng, false);
        long storms = summer.systems().stream().filter(s -> s.type.key().equals("thunderstorm")).count();
        assertTrue(storms >= 6, "summer doubles the thunderstorm cap: " + storms);
    }

    /**
     * A long simulation: the share of time it rains at a wet spot must beat a dry-region spot,
     * every system must stay within bounds, and the count must stay at or under the caps.
     */
    @Test
    void longRunIsStableAndRegional() {
        var a = atmosphere();
        RandomGenerator rng = new SplittableRandom(6);
        a.spawn(SPRING, 0, rng, true);
        int wet = 0, dry = 0, samples = 0, max = 0;
        double t = 0;
        for (int step = 0; step < 6 * 60 * 24; step++) {           // 24 simulated hours, 10 s steps
            t += 10;
            a.step(10, t);
            a.spawn(SPRING, 0, rng, false);
            max = Math.max(max, a.systems().size());
            if (step % 6 == 0) {
                samples++;
                for (int i = -1; i <= 1; i++) {
                    if (a.sample(-500 + i * 800, 2000, t).precipitation() >= 0.25) wet++;
                    if (a.sample(-4500 + i * 600, 2000, t).precipitation() >= 0.25) dry++;
                }
            }
            for (var s : a.systems()) assertTrue(a.bounds().contains(s.x, s.z, s.radius + 600), "system left the map");
        }
        assertTrue(max <= 14 + 4 + 2, "caps hold: " + max);
        assertTrue(wet > dry * 2, "wet spot rains more than the dry region: " + wet + " vs " + dry + " of " + samples * 3);
        assertTrue(wet > 0);
    }
}
