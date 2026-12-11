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
 * Builds the weather resource pack in memory: the eclipse corona (the new-moon texture, which
 * the plugin moves onto the sun during totality), item models for display-entity effects
 * (aurora curtains, tsunami wave, eruption plume and lava jet) and sound events. Textures are
 * drawn here, so the pack needs no art files and is rebuilt on every start.
 */
public final class PackBuilder {
    public static final String NS = FxTimeline.NAMESPACE;
    /** Resource pack format of Minecraft 26.4. */
    public static final int RESOURCE_FORMAT = 104;

    /** Item models the plugin puts on display entities. */
    public static final String AURORA_GREEN = "aurora_green", AURORA_VIOLET = "aurora_violet", WAVE = "wave",
        PLUME = "plume", LAVA_JET = "lava_jet";

    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();

    private PackBuilder() {}

    /** Every file of the pack, path → bytes. */
    public static Map<String, byte[]> files() throws IOException {
        var out = new LinkedHashMap<String, byte[]>();
        JsonObject meta = new JsonObject(), pack = new JsonObject();
        pack.addProperty("description", "UCUCraft Weather: eclipse, aurora, waves, eruptions and sounds");
        pack.addProperty("min_format", RESOURCE_FORMAT);
        pack.addProperty("max_format", 999);
        meta.add("pack", pack);
        json(out, "pack.mcmeta", meta);

        out.put("assets/minecraft/textures/environment/celestial/moon/new_moon.png", png(corona(128)));

        texture(out, "aurora_green", aurora(32, 64, 24, 0x39FF9A, 0x2AD6FF, 1), 3);
        texture(out, "aurora_violet", aurora(32, 64, 24, 0xB45CFF, 0xFF5C9E, 2), 3);
        texture(out, "wave", water(32, 16), 3);
        texture(out, "foam", foam(32, 8), 3);
        texture(out, "plume", plume(64, 8), 6);
        texture(out, "lava", lava(16, 16), 2);

        sheet(out, AURORA_GREEN, "aurora_green");
        sheet(out, AURORA_VIOLET, "aurora_violet");
        sheet(out, PLUME, "plume");
        model(out, LAVA_JET, lavaJet());
        model(out, WAVE, wave());
        json(out, "assets/" + NS + "/sounds.json", Sounds.json());
        return out;
    }

    public static byte[] zip() throws IOException {
        var bytes = new ByteArrayOutputStream();
        try (var zip = new ZipOutputStream(bytes)) {
            for (var e : files().entrySet()) {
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
        JsonObject model = base(texture);
        model.get("elements").getAsJsonArray().add(element(new int[]{-16, -16, 8}, new int[]{32, 32, 8}, "#t", "north", "south"));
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

    /** Vertical curtain: bright rays over a soft band, colour shifting upward, drifting sideways. */
    static BufferedImage aurora(int w, int h, int frames, int bottom, int top, long seed) {
        var img = new BufferedImage(w, h * frames, BufferedImage.TYPE_INT_ARGB);
        var noise = new Noise(seed);
        for (int f = 0; f < frames; f++) {
            double t = f / (double) frames;
            for (int y = 0; y < h; y++) {
                double v = 1 - y / (double) (h - 1);                                  // 0 bottom, 1 top
                double band = Math.pow(Math.sin(Math.PI * Math.min(1, v * 1.15)), 1.2) * (v < 0.12 ? v / 0.12 : 1);
                for (int x = 0; x < w; x++) {
                    double u = x / (double) w;
                    double rays = noise.periodic(u * 8 + t * 8, v * 0.6, 8) * 0.7 + noise.periodic(u * 3 - t * 3, 1.7, 3) * 0.5;
                    double i = Math.clamp(band * (0.25 + rays), 0, 1) * edge(Math.abs(u - 0.5) * w, w * 0.5);
                    int rgb = FxTimeline.lerpRgb(bottom, top, Math.pow(v, 1.6));
                    double boost = 0.7 + 0.5 * i;
                    img.setRGB(x, f * h + y, argb(clamp(235 * i), clamp(((rgb >> 16) & 255) * boost),
                        clamp(((rgb >> 8) & 255) * boost), clamp((rgb & 255) * boost)));
                }
            }
        }
        return img;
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
