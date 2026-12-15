package net.ucucraft.weather.events;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.logging.Logger;
import net.ucucraft.weather.model.SeismicWave;
import net.ucucraft.weather.util.Specs;
import java.util.random.RandomGenerator;
import net.ucucraft.weather.WeatherService;
import net.ucucraft.weather.event.ActiveEvent;
import net.ucucraft.weather.event.EventType;
import net.ucucraft.weather.world.WorldWeather;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Particle;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.entity.Player;
import org.bukkit.util.Vector;

/** Repeated seismic waves travel outward. Each front rattles loose debris and jolts grounded players once. */
public final class Earthquake extends ActiveEvent {
    public static final class Type extends EventType {
        final double reach, impulse, damage;
        final SeismicWave wave;
        public Type(String key, ConfigurationSection config, Logger log) {
            super(key, config, log);
            damage = Math.clamp(config.getDouble("damage", 4), 0, 20);
            wave = new SeismicWave(Math.max(0, Specs.duration(config, "warning", 3000) / 50),
                Math.max(20, Specs.duration(config, "aftershock-interval", 5000) / 50),
                Math.clamp(config.getDouble("wave-speed", 48), 8, 160) / 20);
            reach = Math.clamp(config.getDouble("radius", 240), 16, 1000);
            impulse = Math.clamp(config.getDouble("impulse", 0.32), 0, 1);
        }
        @Override public double radius() { return reach; }
        /** Anywhere on land across the map, with or without players nearby. */
        @Override public Target pickTarget(WeatherService service, WorldWeather world, RandomGenerator random) {
            var at = randomColumn(service, world, random, 32,
                l -> !service.climate().at(world.world, l.getBlockX(), l.getBlockY(), l.getBlockZ()).openSea());
            return at == null ? null : new Target(at);
        }
        @Override public ActiveEvent create(WeatherService service, WorldWeather world, Target target, long durationTicks) {
            return new Earthquake(this, service, world, target.center(), durationTicks);
        }
    }

    private final Type quake;
    private final Map<UUID, Integer> passed = new HashMap<>();

    Earthquake(Type type, WeatherService service, WorldWeather world, Location center, long durationTicks) {
        super(type, service, world, center, type.reach, durationTicks);
        quake = type;
    }

    @Override public void mapInfo(java.util.Map<String, Object> out) {
        out.put("warning", quake.wave.warning() / 20.0);
        out.put("interval", quake.wave.interval() / 20.0);
        out.put("speed", quake.wave.speed() * 20);
    }

    @Override
    protected void update(int ticks) {
        for (Player p : audience()) {
            Location at = p.getLocation();
            double dx = at.getX() - center.getX(), dz = at.getZ() - center.getZ(), distance = Math.hypot(dx, dz);
            if (distance >= radius || p.getGameMode() == GameMode.SPECTATOR || p.getGameMode() == GameMode.CREATIVE
                    || p.isFlying() || p.isInsideVehicle()) continue;
            int front = quake.wave.front(age, distance);
            if (front < 0 || passed.getOrDefault(p.getUniqueId(), -1) >= front) continue;
            passed.put(p.getUniqueId(), front);
            // Don't hit late arrivals or players jumping over the front.
            if (quake.wave.front(age - ticks, distance) >= front || !p.isOnGround()) continue;
            double power = quake.wave.strength(front, distance, radius);
            if (p.isSneaking()) power *= 0.4;
            double strength = quake.impulse * power;
            var ground = at.clone().subtract(0, 0.2, 0).getBlock();
            int count = (int)Math.round(32 * power * service.settings().particleDensity);
            if (count > 0 && ground.getType().isSolid()) {
                world.spawnParticle(Particle.BLOCK, at, count, 2, 0.16, 2, 0.06, ground.getBlockData(), true);
                world.spawnParticle(Particle.CLOUD, at, 1 + count / 5, 2, 0.1, 2, 0.035);
            }
            p.sendHurtAnimation((float)Math.toDegrees(Math.atan2(dz, dx)));
            if (front == 0 && quake.damage * power >= 0.5) p.damage(quake.damage * power);
            if (distance < 0.01) { dx = 1; dz = 0; distance = 1; }
            p.setVelocity(p.getVelocity().add(new Vector(dx / distance * strength, strength * 0.8, dz / distance * strength)));
        }
    }
}
