package net.ucucraft.weather.fx;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.SplittableRandom;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import javax.imageio.ImageIO;

/**
 * Builds the weather resource pack in memory: the eclipse-only corona, item models for display-entity effects
 * (aurora curtains, tsunami wave, eruption plume and lava jet) and sound events. Textures are
 * drawn here, so the pack needs no art files and is rebuilt on every start.
 */
public final class PackBuilder {
    public static final String NS = FxTimeline.NAMESPACE;
    /** Resource pack format of Minecraft 26.4. */
    public static final int RESOURCE_FORMAT = 104;
    public static final int AURORA_PANELS = 48;
    public static final int MAX_AURORA_PANELS = 80;

    /** Item models the plugin puts on display entities. */
    public static final String AURORA_GREEN = "aurora_green", AURORA_VIOLET = "aurora_violet", WAVE = "wave",
        PLUME = "plume", LAVA_JET = "lava_jet", ECLIPSE = "eclipse_corona";

    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();

    private PackBuilder() {}

    /** Every file of the pack, path → bytes. */
    public static Map<String, byte[]> files() throws IOException {
        return files(AURORA_PANELS);
    }

    private static Map<String, byte[]> files(int curtains) throws IOException {
        var out = new LinkedHashMap<String, byte[]>();
        JsonObject meta = new JsonObject(), pack = new JsonObject();
        pack.addProperty("description", "UCUCraft Weather: eclipse, aurora, waves, eruptions and sounds");
        pack.addProperty("min_format", RESOURCE_FORMAT);
        pack.addProperty("max_format", 999);
        meta.add("pack", pack);
        json(out, "pack.mcmeta", meta);

        out.put("assets/" + NS + "/textures/item/" + ECLIPSE + ".png", png(corona(128)));
        sheet(out, ECLIPSE, ECLIPSE);

        // Four adjacent display models crop the same animated sheet. More geometry doesn't
        // require a full animation strip per entity, and neighbouring panels stay in phase.
        for (int layer = 0; layer < 2; layer++) {
            int panels = (curtains + 1 - layer) / 2;
            for (int start = 0; start < panels; start += 4) {
                int count = Math.min(4, panels - start);
                String id = auroraModel(2 * start + layer);
                texture(out, id, aurora(start, count, panels, layer == 1), layer == 1 ? 9 : 7);
                for (int part = 0; part < count; part++) {
                    String model = auroraModel(2 * (start + part) + layer);
                    sheet(out, model, id, 16.0 * part / count, 16.0 * (part + 1) / count);
                }
            }
        }
        texture(out, "wave", water(32, 16), 3);
        texture(out, "foam", foam(32, 8), 3);
        texture(out, "plume", plume(64, 8), 6);
        texture(out, "lava", lava(16, 16), 2);

        sheet(out, PLUME, "plume");
        model(out, LAVA_JET, lavaJet());
        model(out, WAVE, wave());
        json(out, "assets/" + NS + "/sounds.json", Sounds.json());
        return out;
    }

    public static String auroraModel(int index) {
        String base = (index & 1) == 0 ? AURORA_GREEN : AURORA_VIOLET;
        return index < 2 ? base : base + "_" + (index / 2);
    }

    public static byte[] zip() throws IOException {
        return zip(AURORA_PANELS);
    }

    static byte[] zip(int curtains) throws IOException {
        var bytes = new ByteArrayOutputStream();
        try (var zip = new ZipOutputStream(bytes)) {
            for (var e : files(curtains).entrySet()) {
                var entry = new ZipEntry(e.getKey());
                entry.setTime(0);                       // stable hash across rebuilds
                zip.putNextEntry(entry);
                zip.write(e.getValue());
                zip.closeEntry();
            }
        }
        return bytes.toByteArray();
    }

    // Files

    private static void json(Map<String, byte[]> out, String path, Object json) {
        out.put(path, GSON.toJson(json).getBytes(StandardCharsets.UTF_8));
    }

    private static void texture(Map<String, byte[]> out, String name, BufferedImage strip, int frametime) throws IOException {
        out.put("assets/" + NS + "/textures/item/" + name + ".png", png(strip));
        JsonObject anim = new JsonObject(), mcmeta = new JsonObject();
        anim.addProperty("frametime", frametime);
        anim.addProperty("interpolate", true);
        mcmeta.add("animation", anim);
        json(out, "assets/" + NS + "/textures/item/" + name + ".png.mcmeta", mcmeta);
    }

    /** A model and the item definition that names it. */
    private static void model(Map<String, byte[]> out, String id, JsonObject model) {
        json(out, "assets/" + NS + "/models/item/" + id + ".json", model);
        JsonObject def = new JsonObject(), m = new JsonObject();
        m.addProperty("type", "minecraft:model");
        m.addProperty("model", NS + ":item/" + id);
        def.add("model", m);
        json(out, "assets/" + NS + "/items/" + id + ".json", def);
    }

    /** A flat two-sided sheet 3 × 3 blocks at scale 1. */
    private static void sheet(Map<String, byte[]> out, String id, String texture) {
        sheet(out, id, texture, 0, 16);
    }

    private static void sheet(Map<String, byte[]> out, String id, String texture, double left, double right) {
        JsonObject model = base(texture);
        JsonObject plane = element(new int[]{-16, -16, 8}, new int[]{32, 32, 8}, "#t", "north", "south");
        for (String side : new String[]{"north", "south"}) {
            JsonArray uv = new JsonArray();
            uv.add(left);
            uv.add(0);
            uv.add(right);
            uv.add(16);
            plane.getAsJsonObject("faces").getAsJsonObject(side).add("uv", uv);
        }
        model.getAsJsonArray("elements").add(plane);
        model(out, id, model);
    }

    private static JsonObject lavaJet() {
        JsonObject model = base("lava");
        model.get("elements").getAsJsonArray().add(element(new int[]{2, -16, 2}, new int[]{14, 32, 14}, "#t",
            "north", "south", "east", "west", "up"));
        return model;
    }

    /**
     * A breaking wave 3 blocks long (x), facing north (−z): a water body, a forward-leaning crest,
     * a curling foam lip and foam at its foot.
     */
    private static JsonObject wave() {
        JsonObject model = base("wave");
        model.getAsJsonObject("textures").addProperty("f", NS + ":item/foam");
        JsonArray el = model.getAsJsonArray("elements");
        el.add(element(new int[]{-16, -16, 2}, new int[]{32, 6, 32}, "#t", "north", "south", "up", "east", "west"));
        JsonObject crest = element(new int[]{-16, 4, 4}, new int[]{32, 20, 24}, "#t", "north", "south", "up", "east", "west");
        crest.add("rotation", rotation(8, 6, 14, -22.5));
        el.add(crest);
        JsonObject lip = element(new int[]{-16, 16, -8}, new int[]{32, 24, 10}, "#f", "north", "up", "down", "east", "west");
        lip.add("rotation", rotation(8, 20, 2, 45));
        el.add(lip);
        el.add(element(new int[]{-16, -16, -6}, new int[]{32, -9, 3}, "#f", "north", "up", "east", "west"));
        return model;
    }

    private static JsonObject base(String texture) {
        JsonObject model = new JsonObject(), textures = new JsonObject();
        textures.addProperty("t", NS + ":item/" + texture);
        textures.addProperty("particle", NS + ":item/" + texture);
        model.add("textures", textures);
        model.add("elements", new JsonArray());
        return model;
    }

    private static JsonObject element(int[] from, int[] to, String texture, String... faces) {
        JsonObject e = new JsonObject(), fs = new JsonObject();
        e.add("from", ints(from));
        e.add("to", ints(to));
        e.addProperty("shade", false);
        e.addProperty("light_emission", 15);
        for (String face : faces) {
            JsonObject f = new JsonObject();
            f.add("uv", ints(new int[]{0, 0, 16, 16}));
            f.addProperty("texture", texture);
            fs.add(face, f);
        }
        e.add("faces", fs);
        return e;
    }

    private static JsonObject rotation(double x, double y, double z, double angle) {
        JsonObject r = new JsonObject();
        JsonArray origin = new JsonArray();
        origin.add(x);
        origin.add(y);
        origin.add(z);
        r.add("origin", origin);
        r.addProperty("axis", "x");
        r.addProperty("angle", angle);
        return r;
    }

    private static JsonArray ints(int[] values) {
        JsonArray a = new JsonArray();
        for (int v : values) a.add(v);
        return a;
    }

    private static byte[] png(BufferedImage image) throws IOException {
        var out = new ByteArrayOutputStream();
        ImageIO.write(image, "png", out);
        return out.toByteArray();
    }

    // Textures

    /** Eclipse: a black disc ringed by a white-blue corona with streamers and a thin pink chromosphere. */
    static BufferedImage corona(int size) {
        var img = new BufferedImage(size, size, BufferedImage.TYPE_INT_ARGB);
        double c = (size - 1) / 2.0, disc = size * 0.26;
        var noise = new Noise(7);
        for (int y = 0; y < size; y++)
            for (int x = 0; x < size; x++) {
                double dx = x - c, dy = y - c, r = Math.hypot(dx, dy), a = Math.atan2(dy, dx);
                if (r < disc - 0.5) {
                    img.setRGB(x, y, 0xFF000000);
                    continue;
                }
                double out = (r - disc) / (size / 2.0 - disc);                     // 0 at the limb, 1 at the edge
                double streamers = 0.55 + 0.45 * noise.periodic(a / (2 * Math.PI) * 12, out * 1.5, 12);
                double glow = Math.exp(-out * 4.2) * streamers + Math.exp(-out * 14) * 0.8;
                double ring = Math.exp(-Math.pow((r - disc) / 1.2, 2));            // chromosphere
                double i = Math.min(1, glow + ring * 0.6);
                int red = clamp(220 + 35 * i + ring * 30), green = clamp(225 + 30 * i - ring * 60), blue = 255;
                img.setRGB(x, y, argb(clamp(255 * i * edge(r, size / 2.0)), red, green, blue));
            }
        return img;
    }

    /** Sample a continuous band of light in sky coordinates. All motion loops at the last frame. */
    private static BufferedImage aurora(int start, int count, int panels, boolean high) {
        final int size = 96, frames = 36;
        var image = new BufferedImage(size, size * frames, BufferedImage.TYPE_INT_ARGB);
        var noise = new Noise(high ? 73 : 11);
        for (int f = 0; f < frames; f++) {
            double phase = 2 * Math.PI * f / frames;
            for (int x = 0; x < size; x++) {
                double u = (start + count * x / (double)(size - 1)) / panels;
                double a = 2 * Math.PI * u;
                // Long folds travel in one direction while small ripples run along their edge.
                double wave = (high ? 1.35 : 1.85) * a + (high ? -phase + 1.6 : phase);
                double pleat = 4.2 * a + 0.9 * Math.sin(wave) - phase;
                double base = 0.235 + 0.088 * Math.sin(wave) + 0.041 * Math.sin(pleat)
                    + 0.017 * Math.cos(3 * pleat + 0.7 * Math.sin(phase));
                double drift = u + 0.012 * Math.sin(wave) + 0.006 * Math.sin(pleat);
                double activity = noise.periodic(9 * drift, 2.2 + 0.7 * Math.sin(phase + a), 12);
                double pulse = Math.pow(0.5 + 0.5 * Math.cos(2 * a - phase + 0.7 * Math.sin(pleat)), 4);
                double height = 0.22 + 0.23 * activity + 0.17 * pulse;
                double fade = Math.min(1, Math.min(u, 1 - u) * 7);
                double luminosity = fade * fade * (3 - 2 * fade) * (0.53 + 0.36 * activity + 0.24 * pulse);
                double tilt = (0.5 - u) * 0.045 + 0.008 * Math.sin(wave);
                for (int y = 0; y < size; y++) {
                    double v = 1 - y / (double)(size - 1);
                    double dy = v - base;
                    double field = drift - tilt * dy;
                    double streaks = 0.35 * noise.periodic(43 * field, 1.2, 64)
                        + 0.40 * noise.periodic(129 * field, 3.3, 160)
                        + 0.25 * noise.periodic(287 * field, 2.6, 320);
                    double ray = Math.min(1, 2.5 * streaks * streaks * streaks);
                    double altitude = Math.max(0, dy) / height;
                    double rim = gaussian(dy / 0.029);
                    double halo = gaussian(dy / (dy < 0 ? 0.072 : 0.29));
                    double veil = gaussian(dy / (dy < 0 ? 0.036 : height * (0.68 + 0.6 * ray)));
                    double light = 0.17 * halo + 0.35 * rim + veil * (0.20 + 0.74 * ray);
                    double opacity = luminosity * Math.min(1, light) * (high ? 0.68 : 0.94)
                        * Math.min(1, (1 - v) * 6);
                    // A thin pink fringe below the brightest green folds. Diffuse red-violet above.
                    int low = high ? 0x59DFD4 : 0x56FF9E;
                    int mid = high ? 0x8398EF : 0x42DEB8;
                    int rgb = FxTimeline.lerpRgb(low, mid, Math.min(1, altitude * 1.8));
                    rgb = FxTimeline.lerpRgb(rgb, high ? 0xF083AF : 0xAA82EB,
                        Math.clamp((altitude - 0.48) * 1.45, 0, 1));
                    rgb = FxTimeline.lerpRgb(rgb, 0xE9FFF1, 0.37 * rim * (0.45 + ray));
                    rgb = FxTimeline.lerpRgb(rgb, 0xF477AD, (high ? 0.1 : 0.74) * pulse * gaussian((dy + 0.037) / 0.021));
                    image.setRGB(x, f * size + y, (clamp(255 * opacity) << 24) | rgb);
                }
            }
        }
        return image;
    }

    private static double gaussian(double x) {
        return Math.exp(-x * x);
    }

    /** Animated sea water: deep blue with moving light ripples, a little translucent. */
    static BufferedImage water(int s, int frames) {
        var img = new BufferedImage(s, s * frames, BufferedImage.TYPE_INT_ARGB);
        var noise = new Noise(11);
        for (int f = 0; f < frames; f++) {
            double t = f / (double) frames;
            for (int y = 0; y < s; y++)
                for (int x = 0; x < s; x++) {
                    double u = x / (double) s, v = y / (double) s;
                    double n = noise.periodic(u * 4 + t * 4, v * 4 + t * 4, 4) * 0.6 + noise.periodic(u * 8 - t * 8, v * 8, 8) * 0.4;
                    double crest = Math.pow(Math.max(0, n - 0.55) / 0.45, 2);
                    int r = clamp(18 + 40 * n + 150 * crest), g = clamp(78 + 70 * n + 140 * crest), b = clamp(150 + 60 * n + 80 * crest);
                    img.setRGB(x, f * s + y, argb(clamp(205 + 40 * crest), r, g, b));
                }
        }
        return img;
    }

    /** White churning foam with holes. */
    static BufferedImage foam(int s, int frames) {
        var img = new BufferedImage(s, s * frames, BufferedImage.TYPE_INT_ARGB);
        var noise = new Noise(13);
        for (int f = 0; f < frames; f++) {
            double t = f / (double) frames;
            for (int y = 0; y < s; y++)
                for (int x = 0; x < s; x++) {
                    double n = noise.periodic(x / (double) s * 6 + t * 6, y / (double) s * 6, 6);
                    double a = Math.clamp((n - 0.3) / 0.4, 0, 1);
                    int l = clamp(215 + 40 * n);
                    img.setRGB(x, f * s + y, argb(clamp(235 * a), l, l, clamp(l + 8)));
                }
        }
        return img;
    }

    /** Billowing ash cloud, lit orange from below, soft round edge. */
    static BufferedImage plume(int s, int frames) {
        var img = new BufferedImage(s, s * frames, BufferedImage.TYPE_INT_ARGB);
        var noise = new Noise(17);
        double c = (s - 1) / 2.0;
        for (int f = 0; f < frames; f++) {
            double t = f / (double) frames;
            for (int y = 0; y < s; y++)
                for (int x = 0; x < s; x++) {
                    double u = x / (double) s, v = y / (double) s, r = Math.hypot(x - c, y - c) / (s / 2.0);
                    double n = noise.periodic(u * 4, v * 4 - t * 4, 4) * 0.65 + noise.periodic(u * 8 + t * 8, v * 8, 8) * 0.35;
                    double a = Math.clamp((1 - r) * 2.2 + (n - 0.5) * 1.6, 0, 1);
                    double lit = Math.pow(Math.max(0, v - 0.55) / 0.45, 2) * (0.6 + 0.4 * n);
                    int base = clamp(46 + 60 * n);
                    img.setRGB(x, f * s + y, argb(clamp(240 * a), clamp(base + 190 * lit), clamp(base * 0.92 + 80 * lit), clamp(base * 0.85)));
                }
        }
        return img;
    }

    /** Bright flowing lava, opaque. */
    static BufferedImage lava(int s, int frames) {
        var img = new BufferedImage(s, s * frames, BufferedImage.TYPE_INT_ARGB);
        var noise = new Noise(19);
        for (int f = 0; f < frames; f++) {
            double t = f / (double) frames;
            for (int y = 0; y < s; y++)
                for (int x = 0; x < s; x++) {
                    double n = noise.periodic(x / (double) s * 3, y / (double) s * 3 + t * 3, 3);
                    img.setRGB(x, f * s + y, argb(255, 255, clamp(80 + 170 * n), clamp(20 + 90 * Math.pow(n, 3))));
                }
        }
        return img;
    }

    private static double edge(double r, double max) {
        return Math.clamp((max - r) / (max * 0.12), 0, 1);
    }

    private static int clamp(double v) {
        return (int) Math.round(Math.clamp(v, 0, 255));
    }

    private static int argb(int a, int r, int g, int b) {
        return (a << 24) | (r << 16) | (g << 8) | b;
    }

    /** Smooth value noise in 0..1 that tiles every {@code period} units in x and y. */
    static final class Noise {
        private final double[] grid = new double[256];

        Noise(long seed) {
            var random = new SplittableRandom(seed);
            for (int i = 0; i < grid.length; i++) grid[i] = random.nextDouble();
        }

        private double at(int x, int y, int period) {
            x = Math.floorMod(x, period);
            y = Math.floorMod(y, period);
            return grid[(x * 31 + y * 17 + (x * y) % 7) & 255];
        }

        double periodic(double x, double y, int period) {
            int x0 = (int) Math.floor(x), y0 = (int) Math.floor(y);
            double fx = smooth(x - x0), fy = smooth(y - y0);
            double a = at(x0, y0, period), b = at(x0 + 1, y0, period), c = at(x0, y0 + 1, period), d = at(x0 + 1, y0 + 1, period);
            return (a + (b - a) * fx) + ((c + (d - c) * fx) - (a + (b - a) * fx)) * fy;
        }

        private static double smooth(double t) {
            return t * t * (3 - 2 * t);
        }
    }
}
