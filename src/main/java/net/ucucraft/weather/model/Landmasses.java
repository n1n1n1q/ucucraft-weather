package net.ucucraft.weather.model;

import java.util.function.BiPredicate;

/** Connected components of dry terrain. IDs use each island's first sample in north-to-south order. */
public final class Landmasses {
    private final int x0, z0, step, width, height;
    private final int[] labels;

    public Landmasses(Atmosphere.Bounds bounds, BiPredicate<Integer, Integer> land) {
        x0 = (int)Math.floor(bounds.minX());
        z0 = (int)Math.floor(bounds.minZ());
        double dx = bounds.maxX() - x0, dz = bounds.maxZ() - z0;
        step = Math.max(32, (int)Math.ceil(Math.max(dx, dz) / 600));
        width = (int)Math.ceil(dx / step);
        height = (int)Math.ceil(dz / step);
        labels = new int[width * height];
        for (int i = 0; i < labels.length; i++)
            if (land.test(x(i), z(i))) labels[i] = -1;
        int[] queue = new int[labels.length];
        for (int i = 0; i < labels.length; i++) {
            if (labels[i] != -1) continue;
            int tail = add(queue, 0, i, i + 1);
            for (int head = 0; head < tail; head++) {
                int k = queue[head];
                if (k % width > 0) tail = add(queue, tail, k - 1, i + 1);
                if (k % width + 1 < width) tail = add(queue, tail, k + 1, i + 1);
                if (k >= width) tail = add(queue, tail, k - width, i + 1);
                if (k + width < labels.length) tail = add(queue, tail, k + width, i + 1);
            }
        }
    }

    private int add(int[] queue, int tail, int k, int label) {
        if (labels[k] == -1) {
            labels[k] = label;
            queue[tail++] = k;
        }
        return tail;
    }

    private int x(int k) { return x0 + k % width * step + step / 2; }
    private int z(int k) { return z0 + k / width * step + step / 2; }

    public String at(int x, int z) {
        int col = Math.floorDiv(x - x0, step), row = Math.floorDiv(z - z0, step);
        if (col < 0 || col >= width || row < 0 || row >= height) return "unmapped";
        // A beach may fall just off a dry sample. Use the nearest land within one cell.
        int best = -1;
        double distance = step;
        for (int r = Math.max(0, row - 1); r <= Math.min(height - 1, row + 1); r++)
            for (int c = Math.max(0, col - 1); c <= Math.min(width - 1, col + 1); c++) {
                int k = r * width + c;
                if (labels[k] == 0) continue;
                double d = Math.hypot(x(k) - x, z(k) - z);
                if (d <= distance) { distance = d; best = labels[k] - 1; }
            }
        return best < 0 ? "sea" : "land_" + x(best) + "_" + z(best);
    }
}
