package net.ucucraft.weather.fx;

import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import java.util.*;
import java.util.function.IntFunction;

/**
 * Real fog and sky looks for single players, carried by the client's own environment
 * attributes.
 *
 * <p>Since 26.x the client takes fog colour and distance, sky colour, sky light and the sun and
 * moon angles from timelines that follow the overworld clock. The server sets each player's
 * clock with {@code Player#setPlayerTime}, so a datapack timeline that only changes values far
 * in the future ({@link #BASE} onwards) gives every look its own range of clock time, a
 * <em>slot</em>. Shifting one player's clock into a slot shows that look to that player alone.
 * The shift is a multiple of the moon cycle, so time of day and moon phase stay as they are.
 *
 * <p>Two timelines are generated. {@code fx_pre} runs before vanilla {@code day}, so the
 * day-night multipliers still darken fog at night. {@code fx_post} runs after it, for values the
 * day timeline would override: the sun and moon angles (eclipse) and the night sky tint (aurora).
 *
 * <p>Pure Java (Gson only): the bootstrap writes the datapack with it before the server loads,
 * and the plugin maps looks to clock offsets with the same layout.
 */
public final class FxTimeline {
    public static final String NAMESPACE = "ucucraft_weather";
    /** The moon cycle in ticks: shifting by a multiple keeps time of day and moon phase. */
    public static final long PERIOD = 192_000;
    /** First tick of the first slot. Worlds stay far below it (about 2.4 years of uptime). */
    public static final long BASE = 8_000L * PERIOD;
    /** Ticks per slot: one moon cycle plus room to move to another phase. */
    public static final long SLOT = 2 * PERIOD;
    public static final int ECLIPSE_LEVELS = 10, AURORA_LEVELS = 6;
    /** Eclipse levels from here on are totality: the sun hides behind the moon. */
    public static final int TOTALITY = 9;
    /** Day of the 8-day moon cycle on which the moon is new. */
    public static final int NEW_MOON_DAY = 4;
    /** Data pack format of Minecraft 26.4. */
    public static final int DATA_FORMAT = 129;

    /**
     * A fog profile. Colours are RGB ints, null for "leave as is".
     *
     * @param near     fog end distance at full density (blocks)
     * @param far      fog end distance at the lowest density
     * @param darkness how much full density dims sky light (0..1)
     */
    public record FogLook(String key, int fog, Integer sky, Integer clouds, Integer light, double near, double far,
                          double darkness) {
        public FogLook {
            near = Math.max(2, near);
            far = Math.max(near + 1, far);
            darkness = Math.clamp(darkness, 0, 1);
        }
    }

    /** Which look a slot shows and at what level. Fog levels run 1..levels. */
    public record Layout(List<String> fogKeys, int levels) {
        public Layout {
            fogKeys = List.copyOf(fogKeys);
            levels = Math.clamp(levels, 2, 32);
        }

        public int slots() {
            return fogKeys.size() * levels + ECLIPSE_LEVELS + AURORA_LEVELS;
        }

        /** Slot of a fog profile at a level 1..levels, or -1 for an unknown profile. */
        public int fogSlot(String key, int level) {
            int i = fogKeys.indexOf(key);
            return i < 0 ? -1 : i * levels + Math.clamp(level, 1, levels) - 1;
        }

        public int eclipseSlot(int level) {
            return fogKeys.size() * levels + Math.clamp(level, 1, ECLIPSE_LEVELS) - 1;
        }

        public int auroraSlot(int level) {
            return fogKeys.size() * levels + ECLIPSE_LEVELS + Math.clamp(level, 1, AURORA_LEVELS) - 1;
        }

        /** Density 0..1 to a level 0..levels (0 means no fog). */
        public int fogLevel(double density) {
            return (int) Math.round(Math.clamp(density, 0, 1) * levels);
        }
    }

    /**
     * The client clock for a slot: same time of day and (unless {@code dayShift}) moon phase as
     * {@code fullTime}, inside the slot.
     *
     * @param dayShift whole days added, 0..7, to show another moon phase
     */
    public static long clientTime(long fullTime, int slot, int dayShift) {
        return BASE + slot * SLOT + Math.floorMod(fullTime, PERIOD) + Math.floorMod(dayShift, 8) * 24_000L;
    }

    /** Days to add to {@code fullTime} so the client's moon is new. */
    public static int daysToNewMoon(long fullTime) {
        int day = (int) Math.floorMod(fullTime / 24_000, 8L);
        return Math.floorMod(NEW_MOON_DAY - day, 8);
    }

    private final Layout layout;
    private final Map<String, FogLook> looks;

    public FxTimeline(List<FogLook> fogs, int levels) {
        var map = new LinkedHashMap<String, FogLook>();
        for (FogLook f : fogs) map.put(f.key(), f);
        this.looks = Collections.unmodifiableMap(map);
        this.layout = new Layout(List.copyOf(map.keySet()), levels);
        long last = BASE + layout.slots() * SLOT;
        if (last > Integer.MAX_VALUE) throw new IllegalArgumentException("too many fog profiles or levels: " + layout.slots() + " slots");
    }

    public Layout layout() {
        return layout;
    }

    // Values per slot

    private FogLook fogAt(int slot) {
        int i = slot / layout.levels();
        return slot < layout.fogKeys().size() * layout.levels() ? looks.get(layout.fogKeys().get(i)) : null;
    }

    private double fogDensity(int slot) {
        return (slot % layout.levels() + 1) / (double) layout.levels();
    }

    private int eclipseLevel(int slot) {
        int s = slot - layout.fogKeys().size() * layout.levels();
        return s >= 0 && s < ECLIPSE_LEVELS ? s + 1 : 0;
    }

    private int auroraLevel(int slot) {
        int s = slot - layout.fogKeys().size() * layout.levels() - ECLIPSE_LEVELS;
        return s >= 0 && s < AURORA_LEVELS ? s + 1 : 0;
    }

    /** Fog end distance of a profile at density d: geometric from far to near. */
    static double fogEnd(FogLook f, double d) {
        return f.far() * Math.pow(f.near() / f.far(), d);
    }

    /** Fog start as a share of the end: a soft edge when light, nether-like when thick. */
    static double fogStart(FogLook f, double d) {
        return fogEnd(f, d) * (0.4 - 0.32 * d);
    }

    // Generation

    /** Datapack files, path → contents. */
    public Map<String, String> datapack(String description) {
        var gson = new GsonBuilder().disableHtmlEscaping().create();
        var out = new LinkedHashMap<String, String>();
        JsonObject meta = new JsonObject(), pack = new JsonObject();
        pack.addProperty("description", description);
        pack.addProperty("min_format", DATA_FORMAT);
        pack.addProperty("max_format", 999);
        meta.add("pack", pack);
        out.put("pack.mcmeta", gson.toJson(meta));

        // Replace the overworld tag to place fx_pre before the vanilla day timeline.
        JsonObject tag = new JsonObject();
        tag.addProperty("replace", true);
        JsonArray values = new JsonArray();
        values.add("#minecraft:universal");
        values.add(NAMESPACE + ":fx_pre");
        values.add("minecraft:day");
        values.add("minecraft:moon");
        values.add("minecraft:early_game");
        values.add(NAMESPACE + ":fx_post");
        tag.add("values", values);
        out.put("data/minecraft/tags/timeline/in_overworld.json", gson.toJson(tag));
        out.put("data/" + NAMESPACE + "/timeline/fx_pre.json", gson.toJson(pre()));
        out.put("data/" + NAMESPACE + "/timeline/fx_post.json", gson.toJson(post()));
        return out;
    }

    private JsonObject pre() {
        var tracks = new LinkedHashMap<String, JsonObject>();
        tracks.put("minecraft:visual/fog_color", track("alpha_blend", "#00000000", slot -> {
            FogLook f = fogAt(slot);
            if (f != null) return argb(0.3 + 0.7 * fogDensity(slot), f.fog());
            int e = eclipseLevel(slot);
            return e > 0 ? argb(0.9 * e / ECLIPSE_LEVELS, 0x0A0D18) : null;
        }));
        tracks.put("minecraft:visual/fog_start_distance", track("add", 0f, slot -> {
            FogLook f = fogAt(slot);
            return f == null ? null : round(fogStart(f, fogDensity(slot)));
        }));
        tracks.put("minecraft:visual/fog_end_distance", track("minimum", 65536f, slot -> {
            FogLook f = fogAt(slot);
            return f == null ? null : round(fogEnd(f, fogDensity(slot)));
        }));
        tracks.put("minecraft:visual/sky_fog_end_distance", track("minimum", 65536f, slot -> {
            FogLook f = fogAt(slot);
            return f == null ? null : round(fogEnd(f, fogDensity(slot)) * 1.2);
        }));
        tracks.put("minecraft:visual/cloud_fog_end_distance", track("minimum", 65536f, slot -> {
            FogLook f = fogAt(slot);
            return f == null ? null : round(fogEnd(f, fogDensity(slot)) * 2.5);
        }));
        tracks.put("minecraft:visual/sky_color", track("alpha_blend", "#00000000", slot -> {
            FogLook f = fogAt(slot);
            if (f != null) {
                double d = fogDensity(slot);
                return f.sky() != null ? argb(0.85 * d, f.sky()) : argb(0.7 * Math.pow(d, 1.5), f.fog());
            }
            int e = eclipseLevel(slot);
            return e > 0 ? argb(0.94 * e / ECLIPSE_LEVELS, 0x0B1020) : null;
        }));
        tracks.put("minecraft:visual/cloud_color", track("multiply", "#ffffffff", slot -> {
            FogLook f = fogAt(slot);
            if (f != null && f.clouds() != null) return "#ff" + hex(lerpRgb(0xFFFFFF, f.clouds(), fogDensity(slot)));
            int e = eclipseLevel(slot);
            return e > 0 ? "#ff" + hex(lerpRgb(0xFFFFFF, 0x1A1C26, e / (double) ECLIPSE_LEVELS)) : null;
        }));
        tracks.put("minecraft:visual/sky_light_color", track("alpha_blend", "#00000000", slot -> {
            FogLook f = fogAt(slot);
            if (f != null && f.light() != null) return argb(0.55 * fogDensity(slot), f.light());
            int e = eclipseLevel(slot);
            return e > 0 ? argb(0.6 * e / ECLIPSE_LEVELS, 0x7A80FF) : null;
        }));
        tracks.put("minecraft:visual/sky_light_factor", track("multiply", 1f, slot -> {
            FogLook f = fogAt(slot);
            if (f != null) return f.darkness() > 0 ? round2(1 - f.darkness() * fogDensity(slot)) : null;
            int e = eclipseLevel(slot);
            return e > 0 ? round2(1 - 0.78 * e / ECLIPSE_LEVELS) : null;
        }));
        tracks.put("minecraft:visual/star_brightness", track("maximum", 0f, slot -> {
            int e = eclipseLevel(slot);
            return e > 0 ? round2(0.55 * e / ECLIPSE_LEVELS) : null;
        }));
        return timeline(tracks);
    }

    private JsonObject post() {
        var tracks = new LinkedHashMap<String, JsonObject>();
        // Totality: the sun goes to the far side and the (new, corona-textured) moon takes its place.
        tracks.put("minecraft:visual/sun_angle", track("add", 0f, slot -> eclipseLevel(slot) >= TOTALITY ? 180f : null));
        tracks.put("minecraft:visual/moon_angle", track("add", 0f, slot -> eclipseLevel(slot) >= TOTALITY ? 180f : null));
        // Aurora: a deep green night sky, green-lit ground and brighter stars. After day, so night does not erase it.
        tracks.put("minecraft:visual/sky_color", track("alpha_blend", "#00000000", slot -> {
            int a = auroraLevel(slot);
            return a > 0 ? argb(0.6 * a / AURORA_LEVELS, 0x0C4A3C) : null;
        }));
        tracks.put("minecraft:visual/fog_color", track("alpha_blend", "#00000000", slot -> {
            int a = auroraLevel(slot);
            return a > 0 ? argb(0.5 * a / AURORA_LEVELS, 0x0B3330) : null;
        }));
        tracks.put("minecraft:visual/sky_light_color", track("alpha_blend", "#00000000", slot -> {
            int a = auroraLevel(slot);
            return a > 0 ? argb(0.7 * a / AURORA_LEVELS, 0x6CFFC0) : null;
        }));
        tracks.put("minecraft:visual/sky_light_factor", track("multiply", 1f, slot -> {
            int a = auroraLevel(slot);
            return a > 0 ? round2(1 + 0.35 * a / AURORA_LEVELS) : null;
        }));
        tracks.put("minecraft:visual/star_brightness", track("maximum", 0f, slot -> {
            int a = auroraLevel(slot);
            return a > 0 ? round2(0.5 + 0.3 * a / AURORA_LEVELS) : null;
        }));
        return timeline(tracks);
    }

    private static JsonObject timeline(Map<String, JsonObject> tracks) {
        JsonObject t = new JsonObject(), tr = new JsonObject();
        t.addProperty("clock", "minecraft:overworld");
        tracks.forEach(tr::add);
        t.add("tracks", tr);
        return t;
    }

    /**
     * A constant-eased track: the neutral value outside the slots and in slots where
     * {@code value} gives null, and the slot's value from its first tick.
     */
    private JsonObject track(String modifier, Object neutral, IntFunction<Object> value) {
        JsonArray keys = new JsonArray();
        Object previous = null;
        int slots = layout.slots();
        for (int slot = -1; slot <= slots; slot++) {
            Object v = slot < 0 || slot == slots ? neutral : Objects.requireNonNullElse(value.apply(slot), neutral);
            if (v.equals(previous)) continue;
            long ticks = slot < 0 ? 0 : BASE + slot * SLOT;
            JsonObject k = new JsonObject();
            k.addProperty("ticks", (int) ticks);
            if (v instanceof Number n) k.addProperty("value", n);
            else k.addProperty("value", v.toString());
            keys.add(k);
            previous = v;
        }
        JsonObject t = new JsonObject();
        t.addProperty("ease", "constant");
        t.addProperty("modifier", modifier);
        t.add("keyframes", keys);
        return t;
    }

    // Helpers

    static String argb(double alpha, int rgb) {
        int a = (int) Math.round(Math.clamp(alpha, 0, 1) * 255);
        return String.format(Locale.ROOT, "#%02x%s", a, hex(rgb));
    }

    static String hex(int rgb) {
        return String.format(Locale.ROOT, "%06x", rgb & 0xFFFFFF);
    }

    static int lerpRgb(int from, int to, double t) {
        int r = (int) Math.round(((from >> 16) & 255) + (((to >> 16) & 255) - ((from >> 16) & 255)) * t);
        int g = (int) Math.round(((from >> 8) & 255) + (((to >> 8) & 255) - ((from >> 8) & 255)) * t);
        int b = (int) Math.round((from & 255) + ((to & 255) - (from & 255)) * t);
        return (r << 16) | (g << 8) | b;
    }

    private static Float round(double v) {
        return (float) Math.round(v * 2) / 2f;
    }

    private static Float round2(double v) {
        return (float) Math.round(v * 100) / 100f;
    }
}
