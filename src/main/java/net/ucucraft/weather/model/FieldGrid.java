package net.ucucraft.weather.model;

import java.util.Base64;
import java.util.List;
import java.util.Locale;

/**
 * Wind and fog sampled on a regular grid over a world's weather bounds, for the web map.
 * Cells are filled in any order (the map layer spreads the work over several ticks), then
 * smoothed and encoded compactly: wind components as signed bytes, fog as unsigned bytes.
 */
public final class FieldGrid {
    /** One sample: wind toward x (east) and z (south), fog density 0..1, fog profile index. */
    public record Cell(double windX, double windZ, double fog, int fogKind) {}

    /** Wind units per byte step; bytes hold ±127, so ±2.54 at this scale. */
    public static final double WIND_SCALE = 50;

    public final double x0, z0, step;
    public final int nx, nz;
    private final float[] u, v, fog;
    private final byte[] kind;

    public FieldGrid(Atmosphere.Bounds bounds, double step) {
        this.step = Math.max(8, step);
        x0 = bounds.minX();
        z0 = bounds.minZ();
        nx = Math.max(1, (int) Math.ceil((bounds.maxX() - bounds.minX()) / this.step));
        nz = Math.max(1, (int) Math.ceil((bounds.maxZ() - bounds.minZ()) / this.step));
        u = new float[nx * nz];
        v = new float[nx * nz];
        fog = new float[nx * nz];
        kind = new byte[nx * nz];
    }

    public int size() {
        return nx * nz;
    }

    /** Block X at the centre of cell column i. */
    public double cellX(int i) {
        return x0 + (i + 0.5) * step;
    }

    /** Block Z at the centre of cell row k. */
    public double cellZ(int k) {
        return z0 + (k + 0.5) * step;
    }

    public void set(int index, Cell c) {
        u[index] = (float) c.windX();
        v[index] = (float) c.windZ();
        fog[index] = (float) Shapes.clamp01(c.fog());
        kind[index] = (byte) Math.clamp(c.fogKind(), 0, 255);
    }

    public double windX(int index) {
        return u[index];
    }

    public double windZ(int index) {
        return v[index];
    }

    public double fog(int index) {
        return fog[index];
    }

    /**
     * Box-blurs wind and fog over 3 × 3 cells, passes times. Belt edges and per-region daily
     * weather change abruptly; the map's streamlines read better across a soft transition.
     * Fog kinds are not blurred.
     */
    public void smooth(int passes) {
        for (int p = 0; p < passes; p++) {
            blur(u);
            blur(v);
            blur(fog);
        }
    }

    private void blur(float[] a) {
        float[] out = new float[a.length];
        for (int k = 0; k < nz; k++)
            for (int i = 0; i < nx; i++) {
                double sum = 0;
                int n = 0;
                for (int dk = -1; dk <= 1; dk++)
                    for (int di = -1; di <= 1; di++) {
                        int ii = i + di, kk = k + dk;
                        if (ii < 0 || kk < 0 || ii >= nx || kk >= nz) continue;
                        sum += a[kk * nx + ii];
                        n++;
                    }
                out[k * nx + i] = (float) (sum / n);
            }
        System.arraycopy(out, 0, a, 0, a.length);
    }

    static byte windByte(double value) {
        return (byte) Math.clamp(Math.round(value * WIND_SCALE), -127, 127);
    }

    static int fogByte(double value) {
        return (int) Math.round(Shapes.clamp01(value) * 255);
    }

    /**
     * JSON for the web map. kinds lists fog profiles as [key, "#rrggbb"]; a cell's fog kind
     * indexes it. Arrays run row by row from the north-west corner.
     */
    public String toJson(String world, long time, double windy, List<String[]> kinds) {
        return toJson(world, time, windy, kinds, "");
    }

    /** @param extra further members, each starting with a comma, inserted as they are */
    public String toJson(String world, long time, double windy, List<String[]> kinds, String extra) {
        byte[] ub = new byte[size()], vb = new byte[size()], fb = new byte[size()];
        for (int i = 0; i < size(); i++) {
            ub[i] = windByte(u[i]);
            vb[i] = windByte(v[i]);
            fb[i] = (byte) fogByte(fog[i]);
        }
        var b64 = Base64.getEncoder();
        var out = new StringBuilder(size() * 6 + 256);
        out.append("{\"world\":\"").append(escape(world)).append('"')
            .append(",\"time\":").append(time)
            .append(",\"x0\":").append(num(x0)).append(",\"z0\":").append(num(z0))
            .append(",\"step\":").append(num(step)).append(",\"nx\":").append(nx).append(",\"nz\":").append(nz)
            .append(",\"scale\":").append(num(WIND_SCALE)).append(",\"windy\":").append(num(windy))
            .append(",\"kinds\":[");
        for (int i = 0; i < kinds.size(); i++) {
            if (i > 0) out.append(',');
            out.append("[\"").append(escape(kinds.get(i)[0])).append("\",\"").append(escape(kinds.get(i)[1])).append("\"]");
        }
        out.append("],\"u\":\"").append(b64.encodeToString(ub))
            .append("\",\"v\":\"").append(b64.encodeToString(vb))
            .append("\",\"fog\":\"").append(b64.encodeToString(fb))
            .append("\",\"kind\":\"").append(b64.encodeToString(kind)).append('"').append(extra).append('}');
        return out.toString();
    }

    private static String num(double d) {
        return d == Math.rint(d) && Math.abs(d) < 1e15 ? Long.toString((long) d) : String.format(Locale.ROOT, "%.4f", d);
    }

    private static String escape(String s) {
        var out = new StringBuilder(s.length());
        for (char c : s.toCharArray()) {
            if (c == '"' || c == '\\') out.append('\\').append(c);
            else if (c < 0x20) out.append(String.format(Locale.ROOT, "\\u%04x", (int) c));
            else out.append(c);
        }
        return out.toString();
    }
}
