package net.ucucraft.weather.model;

/** Broad drifting snow showers with a stable local phase across chunk boundaries and restarts. */
public final class Snowfall {
    private Snowfall() {}

    public static double intensity(long worldTicks, long seed, int x, int z, double coverage) {
        if (coverage <= 0) return 0;
        if (coverage >= 1) return 0.75;
        double cycles = worldTicks / 7200.0 + Math.floorMod(seed, 7200) / 7200.0 + x / 2400.0 + z / 4300.0;
        double phase = cycles - Math.floor(cycles);
        double edge = Math.min(0.04, coverage / 3);
        return 0.75 * Shapes.smoothstep(0, edge, phase) * (1 - Shapes.smoothstep(coverage - edge, coverage, phase));
    }
}
