package net.ucucraft.weather.model;

/** Rasterise the strip swept by the crest. Half-open edges give each block to exactly one step. */
public final class Surge {
    private Surge() {}

    @FunctionalInterface
    public interface Column {
        void visit(int x, int z, double along, double side);
    }

    public static void strip(double cx, double cz, Vec direction, double from, double to,
                             double left, double right, Column column) {
        double f = (from + to) / 2, side = (left + right) / 2;
        double mx = cx + direction.x() * f - direction.z() * side;
        double mz = cz + direction.z() * f + direction.x() * side;
        double rx = (Math.abs(direction.x()) * (to - from) + Math.abs(direction.z()) * (right - left)) / 2;
        double rz = (Math.abs(direction.z()) * (to - from) + Math.abs(direction.x()) * (right - left)) / 2;
        for (int x = (int)Math.floor(mx - rx); x <= mx + rx; x++)
            for (int z = (int)Math.floor(mz - rz); z <= mz + rz; z++) {
                double dx = x + 0.5 - cx, dz = z + 0.5 - cz;
                double a = dx * direction.x() + dz * direction.z();
                double s = dz * direction.x() - dx * direction.z();
                if (a > from && a <= to && s >= left && s < right) column.visit(x, z, a, s);
            }
    }

    public static long drainMillis(int layer, double speed, double height) {
        // Short-lived crest, longer shallows, then exposed ground.
        return (long)Math.clamp(1000 * (4 + height * 0.85) / speed - layer * 125, 250, 3000);
    }
}
