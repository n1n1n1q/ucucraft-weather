package net.ucucraft.weather.events;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.logging.Logger;
import net.kyori.adventure.text.minimessage.MiniMessage;
import net.ucucraft.weather.WeatherService;
import net.ucucraft.weather.event.ActiveEvent;
import net.ucucraft.weather.event.CelestialType;
import net.ucucraft.weather.event.EventType;
import net.ucucraft.weather.fx.SkyFx;
import net.ucucraft.weather.model.Shapes;
import net.ucucraft.weather.world.WorldWeather;
import org.bukkit.Location;
import org.bukkit.NamespacedKey;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.entity.Player;
import org.bukkit.event.entity.CreatureSpawnEvent;
import org.bukkit.event.player.PlayerBedEnterEvent;

/**
 * World-wide, for one whole night. One roll per eligible night (full moon by default) as night
 * falls, outside the weighted pool; it ends at dawn. The moon turns red, the night sky and the
 * moonlight follow, and monsters come in numbers: natural night spawns are buffed and extra ones
 * arrive around players, as natural spawns so other plugins dress them for the blood moon.
 * Nobody can sleep it away.
 */
public final class BloodMoon extends ActiveEvent {
    /** Vanilla moon phases in timeline order: day 0 of each 8-day cycle is a full moon. */
    public static final List<String> PHASES = List.of("full_moon", "waning_gibbous", "third_quarter", "waning_crescent",
        "new_moon", "waxing_crescent", "first_quarter", "waxing_gibbous");

    public static final class Type extends CelestialType {
        final List<Integer> phases = new ArrayList<>();
        final boolean sleep;
        final String sleepMessage;
        final double temperature;
        final EventMobs.Spec mobs;

        public Type(String key, ConfigurationSection c, Logger log) {
            super(key, c, log, "nightly-chance", 0.35, true);
            for (String name : c.getStringList("moon-phases")) {
                int i = PHASES.indexOf(name.toLowerCase(Locale.ROOT));
                if (i < 0) log.warning("events." + key + ".moon-phases: unknown phase " + name + " (" + String.join(", ", PHASES) + ")");
                else phases.add(i);
            }
            sleep = c.getBoolean("sleep", false);
            sleepMessage = c.getString("sleep-message", "<red>The blood moon keeps you awake.");
            temperature = c.getDouble("temperature", 0);
            mobs = EventMobs.Spec.read(key, c, effects("mobs.effects", log), log);
        }

        public static boolean night(WorldWeather w) {
            long t = timeOfDay(w);
            return t >= 12_000 && t < 23_000;
        }

        /** Rolls as night falls: 12500–14500 ticks. */
        @Override public boolean rollWindow(WorldWeather w) {
            long t = timeOfDay(w);
            return t >= 12_500 && t < 14_500;
        }

        /** Forced starts need at least 1000 ticks of night left. */
        @Override public boolean inPeriod(WorldWeather w) {
            long t = timeOfDay(w);
            return t >= 12_000 && t < 22_000;
        }

        /** Ends at sunrise. */
        @Override public long ticksLeft(WorldWeather w) {
            return 23_000 - timeOfDay(w);
        }

        @Override public boolean eligible(WorldWeather w) {
            return phases.isEmpty() || phases.contains((int) Math.floorMod(period(w), PHASES.size()));
        }

        @Override public String per() {
            return phases.isEmpty() ? "per night" : "per " + String.join("/", phases.stream().map(PHASES::get).toList()) + " night";
        }

        @Override
        public boolean suitableAt(WeatherService service, WorldWeather world, Location at) {
            return night(world);
        }

        @Override
        public ActiveEvent create(WeatherService service, WorldWeather world, EventType.Target target, long durationTicks) {
            return new BloodMoon(this, service, world, durationTicks);
        }
    }

    private final Type type;
    private final EventMobs mobs;

    BloodMoon(Type type, WeatherService service, WorldWeather weather, long durationTicks) {
        super(type, service, weather, null, 0, durationTicks);
        this.type = type;
        this.mobs = new EventMobs(type.mobs, new NamespacedKey("ucucraftweather", "blood_moon_mob"),
            CreatureSpawnEvent.SpawnReason.NATURAL, 600);
    }

    /** 0..1: the moon reddens over the first 40 seconds and pales again into the dawn. */
    double strength() {
        long t = CelestialType.timeOfDay(weather);
        double night = Shapes.smoothstep(12_000, 12_800, t) * (1 - Shapes.smoothstep(22_300, 23_000, t));
        return Shapes.smoothstep(0, 800, age) * (1 - Shapes.smoothstep(durationTicks - 200, durationTicks, age)) * night;
    }

    @Override public boolean finished() {
        return super.finished() || !Type.night(weather);
    }

    @Override
    public net.ucucraft.weather.world.FogChoice fog(double x, double z) {
        return eventFog(strength());
    }

    @Override public double mapStrength() {
        return strength();
    }

    @Override
    public SkyFx.Look sky(Player p) {
        double k = strength();
        return k > 0.02 ? new SkyFx.Look(SkyFx.Look.Kind.BLOOD_MOON, k) : null;
    }

    @Override
    protected void update(int ticks) {
        if (strength() > 0.5) mobs.tick(world, age, effectTicks());
    }

    private int effectTicks() {
        return (int) Math.min(Integer.MAX_VALUE, remainingTicks() + 200);
    }

    @Override
    public void onCreatureSpawn(CreatureSpawnEvent event) {
        if (strength() > 0.3) mobs.onSpawn(event, effectTicks());
    }

    @Override
    public void onBedEnter(PlayerBedEnterEvent event) {
        if (type.sleep) return;
        event.setCancelled(true);
        String text = type.text("sleep");
        if (text == null) text = type.sleepMessage;
        if (!text.isBlank()) net.ucucraft.weather.util.ActionBars.send(event.getPlayer(), MiniMessage.miniMessage().deserialize(text));
    }

    @Override
    public double temperature(double x, double z) {
        return type.temperature * strength();
    }

    @Override
    protected Location soundSource(Player p) {
        return null;
    }
}
