package net.ucucraft.weather.event;

import java.util.List;
import java.util.random.RandomGenerator;
import java.util.logging.Logger;
import net.kyori.adventure.text.minimessage.MiniMessage;
import net.ucucraft.weather.WeatherService;
import net.ucucraft.weather.util.Specs;
import net.ucucraft.weather.util.Specs.EffectSpec;
import net.ucucraft.weather.util.Specs.SoundSpec;
import net.ucucraft.weather.world.WorldWeather;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.entity.Player;

/** A configured kind of event: decides where it can start and creates running instances. */
public abstract class EventType {
    /** Where an event starts; center null for a world-wide event. */
    public record Target(Location center, net.ucucraft.weather.world.DataStore.Volcano volcano) {
        public Target(Location center) { this(center, null); }
    }

    public final String key;
    protected final ConfigurationSection config;
    public final boolean enabled;
    public final double weight;
    public final long[] duration;
    public final long cooldown;
    public final List<RegionalSchedule> schedules;
    public final String fogProfile;
    public final double fogDensity;
    public final SoundSpec startSound, loopSound, endSound;
    private final String message, title, subtitle;

    protected EventType(String key, ConfigurationSection config, Logger log) {
        this.key = key;
        fogProfile = config.getString("fog.profile");
        fogDensity = Math.clamp(config.getDouble("fog.density", 0), 0, 1);
        this.config = config;
        this.enabled = config.getBoolean("enabled", true);
        this.weight = Math.max(0, config.getDouble("weight", 1));
        this.duration = Specs.durationRange(config.get("duration"), 120_000);
        this.cooldown = Specs.duration(config, "cooldown", 3_600_000);
        this.schedules = RegionalSchedule.read(config, cooldown, log);
        this.startSound = Specs.sound(config, "sounds.start", log);
        this.loopSound = Specs.sound(config, "sounds.loop", log);
        this.endSound = Specs.sound(config, "sounds.end", log);
        this.message = config.getString("announce.message", "");
        this.title = config.getString("announce.title", "");
        this.subtitle = config.getString("announce.subtitle", "");
    }

    /**
     * A random open-sky location inside the world's weather bounds that passes the test, or null
     * after the given number of tries. Natural starts use it so events happen across the whole map,
     * not only where players stand. Never loads chunks: with the Natural Resources map the height
     * comes from the map, otherwise from loaded terrain or sea level.
     */
    public static Location randomColumn(WeatherService service, WorldWeather world, RandomGenerator random, int tries,
                                        java.util.function.Predicate<Location> accept) {
        var bounds = service.settings().bounds(world.world.getName());
        World w = world.world;
        for (int i = 0; i < tries; i++) {
            int x = (int) Math.floor(random.nextDouble(bounds.minX(), bounds.maxX()));
            int z = (int) Math.floor(random.nextDouble(bounds.minZ(), bounds.maxZ()));
            var local = service.climate().at(w, x, w.getSeaLevel(), z);
            int y = local.mapped() ? Math.max(local.surfaceY() + 1, w.getSeaLevel())
                : w.isChunkLoaded(x >> 4, z >> 4) ? w.getHighestBlockYAt(x, z) + 1 : w.getSeaLevel() + 1;
            var at = new Location(w, x + 0.5, Math.clamp(y, w.getMinHeight(), w.getMaxHeight() - 1), z + 0.5);
            if (accept.test(at)) return at;
        }
        return null;
    }

    /** The biome key at a location if its chunk is loaded, else null (an unloaded chunk's biome is unknown). */
    public static String loadedBiome(Location at) {
        World w = at.getWorld();
        if (w == null || !w.isChunkLoaded(at.getBlockX() >> 4, at.getBlockZ() >> 4)) return null;
        return w.getBiome(at.getBlockX(), at.getBlockY(), at.getBlockZ()).getKey().toString();
    }

    /** How long a new instance runs, in milliseconds: a pick from {@code duration}. */
    public long durationMillis(WorldWeather world, RandomGenerator random) {
        return duration[1] > duration[0] ? random.nextLong(duration[0], duration[1] + 1) : duration[0];
    }

    /** Sky events roll once per day or night and take no event slot (see {@link CelestialType}). */
    public boolean celestial() {
        return false;
    }

    /** Target for a natural start now, or null if the event cannot start. */
    public abstract Target pickTarget(WeatherService service, WorldWeather world, RandomGenerator random);

    /** Whether this event's local effects and announcement belong at a player's location. */
    public boolean suitableAt(WeatherService service, WorldWeather world, Location at) {
        return true;
    }

    /** Target for a forced start (command) at a location; world-wide events ignore it. */
    public Target forcedTarget(WeatherService service, WorldWeather world, Location at) {
        return new Target(at);
    }

    public abstract ActiveEvent create(WeatherService service, WorldWeather world, Target target, long durationTicks);

    /** Radius for API and display; 0 for world-wide events. */
    public double radius() {
        return config.getDouble("radius", 0);
    }

    /** The action bar line as a player enters; the language file's events.<key>.announce, else events.yml. */
    public void announce(Player player) {
        var mm = MiniMessage.miniMessage();
        String text = text("announce");
        if (text == null)
            text = !message.isBlank() ? message : title.isBlank() ? subtitle : title + (subtitle.isBlank() ? "" : " <gray>· " + subtitle);
        if (!text.isBlank()) net.ucucraft.weather.util.ActionBars.send(player, mm.deserialize(text));
    }

    /** This event's text from the language file (events.<key>.<name>), or null to use events.yml. */
    public String text(String name) {
        return net.ucucraft.weather.Lang.get().optional("events." + key + "." + name);
    }

    /** An extra named sound of this event (sounds.<name>), or null. */
    protected SoundSpec sound(String name, Logger log) {
        return Specs.sound(config, "sounds." + name, log);
    }

    protected List<EffectSpec> effects(String path, Logger log) {
        return Specs.effects(config.getMapList(path), "events." + key + "." + path, log);
    }
}
