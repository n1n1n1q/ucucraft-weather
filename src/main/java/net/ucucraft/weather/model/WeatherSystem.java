package net.ucucraft.weather.model;

/** A live weather system drifting across the map. */
public final class WeatherSystem {
    private static int nextId = 1;

    public final int id;
    public final SystemType type;
    public double x, z;
    public final double radius, peak, lifeSeconds;
    public double age;
    /** Extra weakening, for example a cyclone over land. */
    public double decay = 1;
    public Vec velocity = Vec.ZERO;

    public WeatherSystem(SystemType type, double x, double z, double radius, double peak, double lifeSeconds) {
        this.id = nextId++;
        this.type = type;
        this.x = x;
        this.z = z;
        this.radius = radius;
        this.peak = peak;
        this.lifeSeconds = lifeSeconds;
    }

    /** Strength now: grows over the first 15% of life and fades over the last 25%. */
    public double strength() {
        double a = age / lifeSeconds;
        return peak * decay * Shapes.smoothstep(0, 0.15, a) * (1 - Shapes.smoothstep(0.75, 1, a));
    }

    /** 0..1 influence at a distance from the centre. */
    public double profile(double distance) {
        if (distance >= radius) return 0;
        double r = distance / radius;
        if (!type.cyclone()) return 1 - Shapes.smoothstep(0.5, 1, r);
        if (r < 0.06) return 0.1;                       // calm eye
        if (r < 0.1) return 0.1 + 0.9 * Shapes.smoothstep(0.06, 0.1, r);
        if (r < 0.25) return 1;                         // eyewall
        return 1 - Shapes.smoothstep(0.25, 1, r);
    }

    public boolean expired() {
        return age >= lifeSeconds || decay < 0.05;
    }
}
