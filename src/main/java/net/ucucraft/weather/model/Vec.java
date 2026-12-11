package net.ucucraft.weather.model;

/** A horizontal vector in world axes: x east, z south. */
public record Vec(double x, double z) {
    public static final Vec ZERO = new Vec(0, 0);

    /** Unit vector the wind blows toward, for a compass direction it blows from. */
    public static Vec fromCompass(double fromDegrees) {
        double r = Math.toRadians(fromDegrees);
        return new Vec(-Math.sin(r), Math.cos(r));
    }

    public Vec plus(Vec o) {
        return new Vec(x + o.x, z + o.z);
    }

    public Vec times(double k) {
        return new Vec(x * k, z * k);
    }

    public double length() {
        return Math.hypot(x, z);
    }

    public double dot(Vec o) {
        return x * o.x + z * o.z;
    }

    /** Compass degrees the vector points toward (0 north, 90 east). */
    public double heading() {
        double deg = Math.toDegrees(Math.atan2(x, -z));
        return deg < 0 ? deg + 360 : deg;
    }

    public static String compass(double degrees) {
        String[] names = {"N", "NE", "E", "SE", "S", "SW", "W", "NW"};
        return names[(int) Math.floorMod(Math.round(degrees / 45), 8)];
    }
}
