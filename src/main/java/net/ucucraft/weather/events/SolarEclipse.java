package net.ucucraft.weather.events;

import java.util.logging.Logger;
import net.kyori.adventure.text.minimessage.MiniMessage;
import net.ucucraft.weather.WeatherService;
import net.ucucraft.weather.event.ActiveEvent;
import net.ucucraft.weather.event.CelestialType;
import net.ucucraft.weather.event.EventType;
import net.ucucraft.weather.fx.FxTimeline;
import net.ucucraft.weather.fx.SkyFx;
import net.ucucraft.weather.util.Specs.SoundSpec;
import net.ucucraft.weather.world.WorldWeather;
import org.bukkit.Location;
import org.bukkit.NamespacedKey;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.entity.Player;
import org.bukkit.event.entity.CreatureSpawnEvent;
import org.bukkit.event.player.PlayerBedEnterEvent;

/**
 * World-wide, for one whole day. Like the aurora it gets one roll per day (at dawn), outside the
 * weighted pool, and ends at dusk. The moon slides across the square sun all morning (the pack
 * draws it in front of the sun), covers it at midday and leaves in the afternoon. The sky stays
 * nearly bright until most of the sun is hidden, then falls dark for totality: stars come out and
 * the corona shows. The server darkens with it through the event clock, so monsters spawn and the
 * undead stop burning; extra buffed mobs also come for players on land and at sea.
 */
public final class SolarEclipse extends ActiveEvent {
    /** Darkness at the very end of the partial phase; totality jumps to 1. Keep below TOTALITY / 10. */
    static final double PARTIAL_DARKNESS = 0.78;

    public static final class Type extends CelestialType {
        final double totality, temperature;
        final boolean sleep;
        final String sleepMessage;
        final EventMobs.Spec mobs;
        final SoundSpec totalitySound;

        public Type(String key, ConfigurationSection c, Logger log) {
            super(key, c, log, "daily-chance", 0.05, true);
            totality = Math.clamp(c.getDouble("totality", 0.2), 0.02, 0.8);
            temperature = c.getDouble("temperature", -4);
            sleep = c.getBoolean("sleep", false);
            sleepMessage = c.getString("sleep-message", "<gray>You can't sleep while the sun is dark.");
            mobs = EventMobs.Spec.read(key, c, effects("mobs.effects", log), log);
            totalitySound = sound("totality", log);
        }

        /** Rolls at dawn: in the first 1800 ticks of the day. */
        @Override public boolean rollWindow(WorldWeather w) {
            return timeOfDay(w) < 1800;
        }

        /** Forced starts need at least 1000 ticks of daylight left. */
        @Override public boolean inPeriod(WorldWeather w) {
            return timeOfDay(w) < 11_000;
        }

        /** Ends at dusk. */
        @Override public long ticksLeft(WorldWeather w) {
            return 12_000 - timeOfDay(w);
        }

        @Override public String per() {
            return "per day";
        }

        @Override
        public boolean suitableAt(WeatherService service, WorldWeather world, Location at) {
            return timeOfDay(world) < 12_500;
        }

        @Override
        public ActiveEvent create(WeatherService service, WorldWeather world, EventType.Target target, long durationTicks) {
            return new SolarEclipse(this, service, world, durationTicks);
        }
    }

    private final Type type;
    private final EventMobs mobs;
    private boolean total;

    SolarEclipse(Type type, WeatherService service, WorldWeather weather, long durationTicks) {
        super(type, service, weather, null, 0, durationTicks);
        this.type = type;
        this.mobs = new EventMobs(type.mobs, new NamespacedKey("ucucraftweather", "eclipse_mob"),
            CreatureSpawnEvent.SpawnReason.CUSTOM, 0);
    }

    /** Where the moon is: −1 at first contact, 0 centred on the sun (totality), +1 at last contact. */
    double moon() {
        return moon(age / (double) Math.max(1, durationTicks), type.totality);
    }

    static double moon(double progress, double totality) {
        double half = (1 - totality) / 2, p = Math.clamp(progress, 0, 1);
        if (p < half) return -(1 - p / half);
        if (p > 1 - half) return (p - (1 - half)) / half;
        return 0;
    }

    /** Sky darkness 0..1 from how much of the sun is hidden: little until the last sliver, then night. */
    static double darkness(double moon) {
        double coverage = 1 - Math.min(1, Math.abs(moon));
        return coverage >= 1 ? 1 : PARTIAL_DARKNESS * Math.pow(coverage, 2.6);
    }

    double darkness() {
        return darkness(moon());
    }

    @Override public boolean finished() {
        return super.finished() || !type.suitableAt(service, weather, null);
    }

    @Override
    public net.ucucraft.weather.world.FogChoice fog(double x, double z) {
        return eventFog(darkness());
    }

    @Override public double mapStrength() {
        return darkness();
    }

    @Override public void mapInfo(java.util.Map<String, Object> out) {
        out.put("moon", Math.round(moon() * 1000) / 1000.0);
    }

    @Override
    public SkyFx.Look sky(Player p) {
        double moon = moon();
        // Keep a faint look while the moon is on the sun, so the moon is drawn from first contact.
        return Math.abs(moon) >= 1 ? null : new SkyFx.Look(SkyFx.Look.Kind.ECLIPSE, Math.max(0.021, darkness(moon)), moon);
    }

    @Override
    public int serverEclipseLevel() {
        double k = darkness();
        return k < 0.05 ? 0 : (int) Math.ceil(k * FxTimeline.ECLIPSE_LEVELS);
    }

    @Override
    protected void update(int ticks) {
        double k = darkness();
        boolean nowTotal = Math.ceil(k * FxTimeline.ECLIPSE_LEVELS) >= FxTimeline.TOTALITY;
        if (nowTotal != total) {
            total = nowTotal;
            if (type.totalitySound != null) for (Player p : world.getPlayers()) sound(type.totalitySound, p, null);
        }
        if (k > 0.5) mobs.tick(world, age, effectTicks());
    }

    private int effectTicks() {
        return (int) Math.min(Integer.MAX_VALUE, remainingTicks() + 200);
    }

    @Override
    public void onCreatureSpawn(CreatureSpawnEvent event) {
        if (darkness() > 0.4) mobs.onSpawn(event, effectTicks());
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
        return type.temperature * darkness();
    }

    @Override
    protected Location soundSource(Player p) {
        return null;
    }
}
