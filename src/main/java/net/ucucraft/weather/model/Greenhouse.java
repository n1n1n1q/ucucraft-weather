package net.ucucraft.weather.model;

/** Validate a small, flat-roofed room relative to the crop. Never search outside a bounded plot. */
public final class Greenhouse {
    private Greenhouse() {}
    public enum Cell { OPEN, WALL, GLASS, UNKNOWN }
    public interface Plot { Cell at(int dx, int dy, int dz); }

    public static boolean enclosed(Plot plot) {
        int roof = 1;
        while (roof <= 6 && plot.at(0, roof, 0) == Cell.OPEN) roof++;
        if (roof < 2 || roof > 6 || plot.at(0, roof, 0) != Cell.GLASS) return false;
        int west = wall(plot, -1, 0), east = wall(plot, 1, 0);
        int north = wall(plot, 0, -1), south = wall(plot, 0, 1);
        if (west + east > 12 || north + south > 12) return false;
        for (int x = -west; x <= east; x++) for (int z = -north; z <= south; z++) {
            boolean sideX = x == -west || x == east;
            boolean sideZ = z == -north || z == south;
            if (sideX && sideZ) continue;
            if (!sideX && !sideZ) {
                if (plot.at(x, roof, z) != Cell.GLASS) return false;
            } else for (int y = 0; y < roof; y++)
                if (!closed(plot.at(x, y, z))) return false;
        }
        return true;
    }

    private static boolean closed(Cell c) { return c == Cell.WALL || c == Cell.GLASS; }

    private static int wall(Plot plot, int dx, int dz) {
        for (int i = 1; i <= 11; i++) {
            Cell c = plot.at(i * dx, 1, i * dz);
            if (c == Cell.UNKNOWN) break;
            if (closed(c)) return i;
        }
        return 13;
    }

    public static double temperature(double sheltered) {
        return sheltered + (22 - sheltered) * 0.8;
    }
}
