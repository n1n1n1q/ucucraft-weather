package net.ucucraft.weather.model;

/** Small numeric helpers. */
public final class Shapes {
    private Shapes() {}

    public static double smoothstep(double a, double b, double x) {
        if (x <= a) return 0;
        if (x >= b) return 1;
        double t = (x - a) / (b - a);
        return t * t * (3 - 2 * t);
    }

    public static double clamp01(double v) {
        return Math.max(0, Math.min(1, v));
    }

    /** Uniform value in [range[0], range[1]]. */
    public static double pick(java.util.random.RandomGenerator random, double[] range) {
        return range[1] <= range[0] ? range[0] : random.nextDouble(range[0], range[1]);
    }
}
