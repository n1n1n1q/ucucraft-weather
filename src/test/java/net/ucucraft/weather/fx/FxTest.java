package net.ucucraft.weather.fx;

import static org.junit.jupiter.api.Assertions.*;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.ByteArrayInputStream;
import java.util.List;
import java.util.Map;
import javax.imageio.ImageIO;
import net.ucucraft.weather.world.FogChoice;
import org.junit.jupiter.api.Test;

/** The generated data pack and resource pack, and the clock arithmetic behind per-player looks. */
class FxTest {
    static final List<FxTimeline.FogLook> LOOKS = List.of(
        new FxTimeline.FogLook("mist", 0xC4CDD5, null, null, null, 20, 200, 0),
        new FxTimeline.FogLook("ash", 0x3A302B, 0x3D2C25, 0x3A2E2A, 0xFF9A5A, 7, 70, 0.5));

    @Test
    void timelinesAreValidAndOrdered() {
        var t = new FxTimeline(LOOKS, 16);
        Map<String, String> files = t.datapack("test");
        assertTrue(files.containsKey("pack.mcmeta"));
        var tag = JsonParser.parseString(files.get("data/minecraft/tags/timeline/in_overworld.json")).getAsJsonObject();
        var values = tag.getAsJsonArray("values").asList().stream().map(v -> v.getAsString()).toList();
        assertTrue(values.indexOf("ucucraft_weather:fx_pre") < values.indexOf("minecraft:day"), "fog is darkened by night");
        assertTrue(values.indexOf("ucucraft_weather:fx_post") > values.indexOf("minecraft:day"), "angles override day");
        assertTrue(values.containsAll(List.of("#minecraft:universal", "minecraft:moon", "minecraft:early_game")), "vanilla kept");
        for (String name : List.of("fx_pre", "fx_post")) {
            JsonObject tl = JsonParser.parseString(files.get("data/ucucraft_weather/timeline/" + name + ".json")).getAsJsonObject();
            assertFalse(tl.has("period_ticks"), "absolute clock time");
            for (var track : tl.getAsJsonObject("tracks").entrySet()) {
                long last = -1;
                var keys = track.getValue().getAsJsonObject().getAsJsonArray("keyframes");
                assertEquals(0, keys.get(0).getAsJsonObject().get("ticks").getAsLong(), track.getKey() + " starts neutral at 0");
                for (var k : keys) {
                    long ticks = k.getAsJsonObject().get("ticks").getAsLong();
                    assertTrue(ticks > last && ticks <= Integer.MAX_VALUE, track.getKey() + " keyframes increase within int");
                    last = ticks;
                }
                assertEquals(keys.get(0).getAsJsonObject().get("value"), keys.get(keys.size() - 1).getAsJsonObject().get("value"),
                    track.getKey() + " ends neutral");
            }
        }
    }

    @Test
    void celestialSlotsIncludeTheirOwnHaze() {
        var t = new FxTimeline(LOOKS, 16, new FxTimeline.SkyMist("ash", 0.35), new FxTimeline.SkyMist("mist", 0.1));
        var file = t.datapack("test").get("data/ucucraft_weather/timeline/fx_pre.json");
        var keys = JsonParser.parseString(file).getAsJsonObject().getAsJsonObject("tracks")
            .getAsJsonObject("minecraft:visual/fog_end_distance").getAsJsonArray("keyframes");
        for (int slot : List.of(t.layout().eclipseSlot(10), t.layout().auroraSlot(6))) {
            float distance = 65536;
            for (var frame : keys) {
                if (frame.getAsJsonObject().get("ticks").getAsLong() > FxTimeline.clientTime(0, slot)) break;
                distance = frame.getAsJsonObject().get("value").getAsFloat();
            }
            assertEquals(slot == t.layout().eclipseSlot(10) ? FxTimeline.fogEnd(LOOKS.get(1), 0.35)
                : FxTimeline.fogEnd(LOOKS.get(0), 0.1), distance, 0.26);
        }
    }

    @Test
    void fogThickensWithDensity() {
        var ash = LOOKS.get(1);
        assertEquals(7, FxTimeline.fogEnd(ash, 1), 1e-9);
        assertEquals(70, FxTimeline.fogEnd(ash, 0), 1e-9);
        assertTrue(FxTimeline.fogEnd(ash, 0.5) < 70 && FxTimeline.fogEnd(ash, 0.5) > 7);
        assertTrue(FxTimeline.fogStart(ash, 1) < FxTimeline.fogEnd(ash, 1));
    }

    @Test
    void clientTimeKeepsTimeOfDayAndMoon() {
        var layout = new FxTimeline(LOOKS, 16).layout();
        long full = 5_123_456L;
        for (int slot = 0; slot < layout.slots(); slot++) {
            long t = FxTimeline.clientTime(full, slot);
            assertEquals(full % 24_000, t % 24_000, "time of day");
            assertEquals((full / 24_000) % 8, (t / 24_000) % 8, "moon phase");
            assertTrue(t >= FxTimeline.BASE + slot * FxTimeline.SLOT && t < FxTimeline.BASE + (slot + 1) * FxTimeline.SLOT, "inside slot");
        }
    }

    @Test
    void lookChoice() {
        var sky = new SkyFx(new FxTimeline(LOOKS, 16).layout());
        var layout = sky.layout();
        assertEquals(-1, sky.choose(FogChoice.NONE, null));
        assertEquals(layout.fogSlot("ash", 16), sky.choose(new FogChoice("ash", 1, "t"), null));
        assertEquals(-1, sky.choose(new FogChoice("unknown", 1, "t"), null), "profile added after startup");
        var eclipse = new SkyFx.Look(SkyFx.Look.Kind.ECLIPSE, 1);
        assertEquals(layout.eclipseSlot(FxTimeline.ECLIPSE_LEVELS), sky.choose(new FogChoice("ash", 1, "t"), eclipse), "eclipse wins");
        var aurora = new SkyFx.Look(SkyFx.Look.Kind.AURORA, 0.5);
        assertEquals(layout.auroraSlot(3), sky.choose(new FogChoice("mist", 0.2, "t"), aurora));
        assertEquals(layout.fogSlot("mist", 13), sky.choose(new FogChoice("mist", 0.8, "t"), aurora), "thick fog hides the aurora");
        assertEquals(-1, new SkyFx(null).choose(new FogChoice("ash", 1, "t"), eclipse), "no data pack");
    }

    @Test
    void resourcePackBuilds() throws Exception {
        var files = PackBuilder.files();
        var meta = JsonParser.parseString(new String(files.get("pack.mcmeta"))).getAsJsonObject().getAsJsonObject("pack");
        assertEquals(PackBuilder.RESOURCE_FORMAT, meta.get("min_format").getAsInt());
        for (String model : List.of(PackBuilder.AURORA_GREEN, PackBuilder.AURORA_VIOLET, PackBuilder.WAVE, PackBuilder.PLUME, PackBuilder.LAVA_JET)) {
            assertTrue(files.containsKey("assets/ucucraft_weather/items/" + model + ".json"), model);
            assertTrue(files.containsKey("assets/ucucraft_weather/models/item/" + model + ".json"), model);
        }
        for (var e : files.entrySet()) {
            if (e.getKey().endsWith(".json") || e.getKey().endsWith(".mcmeta")) JsonParser.parseString(new String(e.getValue()));
            if (e.getKey().endsWith(".png")) {
                var img = ImageIO.read(new ByteArrayInputStream(e.getValue()));
                assertNotNull(img, e.getKey());
                if (files.containsKey(e.getKey() + ".mcmeta")) assertEquals(0, img.getHeight() % img.getWidth(), e.getKey() + " frames");
            }
        }
        // Models only name textures the pack has.
        for (var e : files.entrySet())
            if (e.getKey().startsWith("assets/ucucraft_weather/models/"))
                for (var tex : JsonParser.parseString(new String(e.getValue())).getAsJsonObject().getAsJsonObject("textures").entrySet()) {
                    String path = tex.getValue().getAsString().replace("ucucraft_weather:", "assets/ucucraft_weather/textures/") + ".png";
                    assertTrue(files.containsKey(path), e.getKey() + " -> " + path);
                }
        assertArrayEquals(PackBuilder.zip(), PackBuilder.zip(), "stable bytes, stable hash");
        assertFalse(files.containsKey("assets/minecraft/textures/environment/celestial/moon/new_moon.png"));
        var corona = ImageIO.read(new ByteArrayInputStream(files.get("assets/ucucraft_weather/textures/item/eclipse_corona.png")));
        assertEquals(0xFF000000, corona.getRGB(corona.getWidth() / 2, corona.getHeight() / 2), "black disc");
    }
}
