package net.ucucraft.weather.model;

/** The warning is followed by a main shock and progressively weaker aftershocks. */
public record SeismicWave(long warning, long interval, double speed) {
    public int front(long age, double distance) {
        return (int)Math.floor((age - warning - distance / speed) / interval);
    }

    public double strength(int front, double distance, double radius) {
        if (front < 0 || distance >= radius) return 0;
        return (1 - Shapes.smoothstep(0, radius, distance)) * Math.pow(0.78, front);
    }
}
