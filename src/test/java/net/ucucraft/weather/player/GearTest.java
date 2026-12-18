package net.ucucraft.weather.player;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

class GearTest {
    @Test void warmClothesHelpInTheColdButNeverOverheat() {
        assertEquals(8, Gear.shift(-10, 12, 24, 8, 3), 1e-9);
        assertEquals(2, Gear.shift(10, 12, 24, 8, 3), 1e-9);   // only up to the comfort range
        assertEquals(0, Gear.shift(18, 12, 24, 8, 3), 1e-9);   // comfortable: nothing changes
    }

    @Test void lightClothesCoolInTheHeatAndFurMakesItWorse() {
        assertEquals(-5, Gear.shift(35, 12, 24, 0, -5), 1e-9);
        assertEquals(-2, Gear.shift(26, 12, 24, 0, -5), 1e-9);  // only down to the comfort range
        assertEquals(3, Gear.shift(30, 12, 24, 8, 3), 1e-9);    // a fur coat in a heat wave
        assertEquals(0, Gear.shift(-5, 12, 24, 0, -5), 1e-9);   // a linen shirt does nothing in the cold
    }
}
