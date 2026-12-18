package net.ucucraft.weather.events;

import java.util.*;
import java.util.concurrent.ThreadLocalRandom;
import java.util.logging.Logger;
import java.util.random.RandomGenerator;
import net.kyori.adventure.text.minimessage.MiniMessage;
import net.ucucraft.weather.WeatherService;
import net.ucucraft.weather.event.ActiveEvent;
import net.ucucraft.weather.event.EventType;
import net.ucucraft.weather.model.Belt;
import net.ucucraft.weather.world.WorldWeather;
import org.bukkit.Color;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Particle;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.entity.Player;

/**
 * Heat wave or cold snap: a local temperature anomaly around a place in an eligible belt. It only
 * touches ground in its belts, so it stops at a climate border as well as at its edge. Players
 * are told when they walk in and out, and inside it the air shows it: heat shimmer and drifting
 * ash in a heat wave, snowflakes and frosty breath in a cold snap.
 */
public final class TemperatureAnomaly extends ActiveEvent {
    public static final class Type extends EventType {
        final double offset, radiusBlocks;
        final boolean cold;
        final Set<Belt> belts = EnumSet.noneOf(Belt.class);
        final String leave;
        final double particles;

        public Type(String key, ConfigurationSection c, Logger log) {
            super(key, c, log);
            cold = key.contains("cold");
            offset = c.getDouble("temperature", cold ? -12 : 9);
            radiusBlocks = Math.max(32, c.getDouble("radius", 900));
            for (String name : c.getStringList("belts")) {
                Belt b = Belt.fromKey(name);
                if (b == null) log.warning("events." + key + ": unknown belt " + name);
                else belts.add(b);
            }
            leave = c.getString("announce.leave", cold ? "<gray>You leave the cold snap behind." : "<gray>You leave the heat wave behind.");
            particles = Math.clamp(c.getDouble("particles", 1), 0, 3);
        }

        @Override
        public double radius() {
            return radiusBlocks;
        }

        @Override
        public Target pickTarget(WeatherService service, WorldWeather world, RandomGenerator random) {
            var at = randomColumn(service, world, random, 32, l -> suitableAt(service, world, l));
            return at == null ? null : new Target(at);
        }

        @Override
        public boolean suitableAt(WeatherService service, WorldWeather world, Location at) {
            return belts.isEmpty() || belts.contains(service.climate().at(world.world, at.getBlockX(), at.getBlockY(), at.getBlockZ()).belt());
        }

        @Override
        public ActiveEvent create(WeatherService service, WorldWeather world, Target target, long durationTicks) {
            return new TemperatureAnomaly(this, service, world, target.center(), durationTicks);
        }
    }

    private final Type type;
    private final Set<UUID> inside = new HashSet<>();

    TemperatureAnomaly(Type type, WeatherService service, WorldWeather weather, Location center, long durationTicks) {
        super(type, service, weather, center, type.radiusBlocks, durationTicks);
        this.type = type;
    }

    /** Within the radius and on ground of an eligible belt: temperature, fog and "events here" all stop at the border. */
    @Override
    public boolean covers(double x, double z) {
        return super.covers(x, z) && inBelt(x, z);
    }

    private boolean inBelt(double x, double z) {
        if (type.belts.isEmpty()) return true;
        var local = service.climate().at(world, (int) Math.floor(x), world.getSeaLevel(), (int) Math.floor(z));
        return type.belts.contains(local.belt());
    }

    @Override
    protected void update(int ticks) {
        double k = envelope();
        var now = new HashSet<UUID>();
        var random = ThreadLocalRandom.current();
        for (Player p : world.getPlayers()) {
            Location at = p.getLocation();
            if (!covers(at)) continue;
            now.add(p.getUniqueId());
            double strength = k * falloff(at.getX(), at.getZ());
            if (strength > 0.25 && type.particles > 0 && p.getGameMode() != GameMode.SPECTATOR) air(p, at, strength, random);
        }
        // Walking out gets a notice; walking in is announced by ActiveEvent.
        for (UUID id : inside) {
            if (now.contains(id)) continue;
            Player p = org.bukkit.Bukkit.getPlayer(id);
            String leave = type.text("leave");
            if (leave == null) leave = type.leave;
            if (p != null && p.getWorld() == world && !leave.isBlank())
                net.ucucraft.weather.util.ActionBars.send(p, MiniMessage.miniMessage().deserialize(leave));
        }
        inside.clear();
        inside.addAll(now);
    }

    /** What the air looks like to one player inside, under open sky. */
    private void air(Player p, Location at, double strength, ThreadLocalRandom random) {
        if (at.getBlockY() < world.getHighestBlockYAt(at.getBlockX(), at.getBlockZ())) return;
        int n = Math.max(1, (int) Math.round(strength * type.particles * 3));
        if (type.cold) {
            p.spawnParticle(Particle.SNOWFLAKE, at.clone().add(0, 3, 0), n * 3, 7, 3, 7, 0.01);
            // Frosty breath every couple of seconds, seen by everyone near.
            if (random.nextDouble() < 0.12) {
                Location mouth = p.getEyeLocation().add(p.getLocation().getDirection().multiply(0.35)).add(0, -0.15, 0);
                world.spawnParticle(Particle.CLOUD, mouth, 2, 0.03, 0.02, 0.03, 0.01);
            }
        } else {
            p.spawnParticle(Particle.WHITE_ASH, at.clone().add(0, 2, 0), n * 4, 8, 2.5, 8, 0.005);
            // Rising shimmer near the ground: a pale warm dust.
            p.spawnParticle(Particle.DUST, at.clone().add(0, 0.4, 0), n * 2, 5, 0.2, 5, 0.02,
                new Particle.DustOptions(Color.fromRGB(0xFFE2B0), 0.7f));
        }
    }

    @Override
    protected Location soundSource(Player p) {
        return null;
    }

    @Override public void mapInfo(java.util.Map<String, Object> out) {
        out.put("degrees", type.offset);
    }

    @Override
    public double temperature(double x, double z) {
        return type.offset * falloff(x, z) * envelope();
    }
}
