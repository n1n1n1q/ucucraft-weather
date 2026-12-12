package net.ucucraft.weather.events;

import java.util.logging.Logger;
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
        final double reach, impulse;
        public Type(String key, ConfigurationSection config, Logger log) {
            super(key, config, log);
            reach = Math.clamp(config.getDouble("radius", 240), 16, 1000);
            impulse = Math.clamp(config.getDouble("impulse", 0.32), 0, 1);
        }
        @Override public double radius() { return reach; }
        @Override public Target pickTarget(WeatherService service, WorldWeather world, RandomGenerator random) {
            var players = world.world.getPlayers();
            return players.isEmpty() ? null : new Target(players.get(random.nextInt(players.size())).getLocation());
        }
        @Override public ActiveEvent create(WeatherService service, WorldWeather world, Target target, long durationTicks) {
            return new Earthquake(this, service, world, target.center(), durationTicks);
        }
    }

    private final Type quake;

    Earthquake(Type type, WeatherService service, WorldWeather world, Location center, long durationTicks) {
        super(type, service, world, center, type.reach, durationTicks);
        quake = type;
    }

    @Override
    protected void update(int ticks) {
        for (Player p : audience()) {
            Location at = p.getLocation();
            double dx = at.getX() - center.getX(), dz = at.getZ() - center.getZ(), distance = Math.hypot(dx, dz);
            long arrival = (long) (distance / 2);
            if (distance > radius || age < arrival || (age - arrival) % 64 >= ticks || !p.isOnGround()) continue;
            if (p.getGameMode() == GameMode.SPECTATOR || p.getGameMode() == GameMode.CREATIVE) continue;
            double strength = quake.impulse * falloff(at.getX(), at.getZ()) * (0.3 + 0.7 * envelope());
            var ground = at.clone().subtract(0, 0.2, 0).getBlock();
            if (ground.getType().isSolid())
                world.spawnParticle(Particle.BLOCK, at, 18, 2, 0.15, 2, 0.04, ground.getBlockData(), true);
            p.sendHurtAnimation((float) Math.toDegrees(Math.atan2(dz, dx)));
            p.setVelocity(p.getVelocity().add(new Vector(dx / Math.max(1, distance) * strength,
                strength * 0.7, dz / Math.max(1, distance) * strength)));
        }
    }
}
