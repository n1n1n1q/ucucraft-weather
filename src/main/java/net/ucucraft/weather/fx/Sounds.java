package net.ucucraft.weather.fx;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Sound events of the weather pack, built from vanilla sound files with new pitches, layers
 * and long reach. Config names them as {@code ucucraft_weather:<key>}; players without the pack
 * hear the {@code fallback} configured next to them instead.
 */
public final class Sounds {
    private Sounds() {}

    /** One file of an event: vanilla path under sounds/, without .ogg. */
    record Layer(String file, double volume, double pitch, int weight) {
        Layer(String file, double volume, double pitch) {
            this(file, volume, pitch, 1);
        }
    }

    /** Event key → layers; one is picked at random each time. */
    static final Map<String, List<Layer>> EVENTS = new LinkedHashMap<>();

    private static void event(String key, Layer... layers) {
        EVENTS.put(key, List.of(layers));
    }

    private static Layer[] numbered(String file, int from, int to, double volume, double pitch) {
        var out = new Layer[to - from + 1];
        for (int i = from; i <= to; i++) out[i - from] = new Layer(file + i, volume, pitch);
        return out;
    }

    static {
        event("ambient.wind", new Layer("item/elytra/elytra_loop", 0.35, 0.55), new Layer("item/elytra/elytra_loop", 0.3, 0.7));
        event("ambient.wind_strong", numbered("ambient/nether/soulsand_valley/wind", 1, 4, 0.9, 0.8));
        event("ambient.storm", numbered("ambient/weather/thunder", 1, 3, 0.5, 0.55));

        event("eclipse.start", new Layer("block/beacon/deactivate", 1, 0.5), new Layer("block/conduit/deactivate", 1, 0.5));
        event("eclipse.ambient", new Layer("block/trial_spawner/ambient_ominous1", 1, 0.5), new Layer("block/trial_spawner/ambient_ominous3", 1, 0.5),
            new Layer("ambient/cave/cave13", 0.8, 0.6), new Layer("ambient/cave/cave17", 0.8, 0.6), new Layer("ambient/nether/soulsand_valley/mood2", 0.9, 0.7));
        event("eclipse.totality", new Layer("ambient/weather/end_flash3", 1, 0.6), new Layer("ambient/weather/end_flash5", 1, 0.6));
        event("eclipse.end", new Layer("block/beacon/activate", 1, 0.7), new Layer("block/conduit/activate", 1, 0.8));

        event("eruption.rumble", new Layer("ambient/underwater/additions/earth_crack", 1, 0.5),
            new Layer("ambient/nether/basalt_deltas/long_debris1", 1, 0.5), new Layer("ambient/nether/basalt_deltas/long_debris2", 1, 0.5),
            new Layer("mob/warden/heartbeat_1", 1, 0.5));
        event("eruption.blast", new Layer("ambient/nether/basalt_deltas/plode1", 1, 0.5), new Layer("ambient/nether/basalt_deltas/plode2", 1, 0.5),
            new Layer("ambient/nether/basalt_deltas/plode3", 1, 0.5), new Layer("item/trident/thunder1", 1, 0.5), new Layer("item/trident/thunder2", 1, 0.5));
        event("eruption.bomb", numbered("random/explode", 1, 4, 1, 0.7));
        event("eruption.lava", new Layer("liquid/lava", 1, 0.6), new Layer("liquid/lavapop", 1, 0.5), new Layer("block/pointed_dripstone/drip_lava3", 1, 0.5));
        event("eruption.end", new Layer("random/fizz", 1, 0.5));

        event("tsunami.warning", numbered("block/bubble_column/whirlpool_ambient", 1, 5, 1, 0.5));
        event("tsunami.roar", new Layer("block/bubble_column/whirlpool_inside", 1, 0.55), new Layer("block/bubble_column/upwards_inside", 1, 0.5),
            new Layer("ambient/weather/rain1", 1, 0.5), new Layer("ambient/weather/rain4", 1, 0.5));
        event("tsunami.crash", new Layer("liquid/heavy_splash", 1, 0.5), new Layer("liquid/splash2", 1, 0.5));
        event("tsunami.end", numbered("ambient/underwater/exit", 1, 3, 1, 0.6));

        event("aurora.shimmer", new Layer("block/amethyst/shimmer", 0.9, 0.5), new Layer("block/amethyst/resonate1", 0.8, 0.5),
            new Layer("block/amethyst/resonate3", 0.8, 0.6), new Layer("block/beacon/ambient", 0.5, 1.6));

        event("meteor.whoosh", new Layer("mob/ghast/fireball4", 0.9, 0.65), new Layer("item/trident/throw1", 1, 0.55));
        event("meteor.impact", numbered("ambient/weather/thunder", 1, 3, 1, 0.65));
        event("meteor.ambient", numbered("ambient/nether/soulsand_valley/wind", 1, 4, 0.4, 1.15));
        event("meteor.boom", new Layer("random/explode1", 1, 0.45), new Layer("item/trident/thunder1", 1, 0.55),
            new Layer("ambient/weather/thunder2", 1, 0.5));

        event("blood_moon.start", new Layer("mob/wither/spawn", 0.6, 0.5), new Layer("event/raid/raidhorn_02", 1, 0.6));
        event("blood_moon.ambient", new Layer("mob/warden/heartbeat_1", 0.9, 0.6), new Layer("mob/warden/heartbeat_2", 0.9, 0.6),
            new Layer("ambient/nether/crimson_forest/mood1", 0.9, 0.6), new Layer("ambient/nether/crimson_forest/mood3", 0.9, 0.6));
        event("blood_moon.end", new Layer("block/beacon/power2", 0.8, 0.6), new Layer("block/respawn_anchor/deplete1", 0.8, 0.7));

        event("sandstorm.wind", numbered("ambient/nether/soulsand_valley/wind", 1, 4, 1, 0.9));
        event("sandstorm.gust", numbered("block/sand/sand", 1, 6, 0.7, 0.6));
        event("tornado.roar", new Layer("ambient/nether/soulsand_valley/wind1", 1, 0.55), new Layer("ambient/nether/soulsand_valley/wind3", 1, 0.5), new Layer("ambient/weather/rain1", 0.8, 0.5));
        event("tornado.start", numbered("ambient/weather/thunder", 1, 3, 1, 0.7));
        event("heat_wave.start", new Layer("fire/fire", 1, 0.6));
        event("cold_snap.start", new Layer("ambient/nether/soulsand_valley/wind1", 1, 1.2));
    }

    /** The pack's sounds.json. */
    static JsonObject json() {
        JsonObject root = new JsonObject();
        EVENTS.forEach((key, layers) -> {
            JsonObject event = new JsonObject();
            JsonArray sounds = new JsonArray();
            for (Layer l : layers) {
                JsonObject s = new JsonObject();
                s.addProperty("name", "minecraft:" + l.file());
                s.addProperty("volume", l.volume());
                s.addProperty("pitch", l.pitch());
                if (l.weight() != 1) s.addProperty("weight", l.weight());
                sounds.add(s);
            }
            event.add("sounds", sounds);
            root.add(key, event);
        });
        return root;
    }

    public static boolean defines(String namespacedKey) {
        String prefix = FxTimeline.NAMESPACE + ":";
        return namespacedKey.startsWith(prefix) && EVENTS.containsKey(namespacedKey.substring(prefix.length()));
    }
}
