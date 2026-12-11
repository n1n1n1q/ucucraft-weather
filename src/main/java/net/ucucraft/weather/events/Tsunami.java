package net.ucucraft.weather.events;

import java.util.*;
import java.util.logging.Logger;
import java.util.random.RandomGenerator;
import net.ucucraft.weather.WeatherService;
import net.ucucraft.weather.event.ActiveEvent;
import net.ucucraft.weather.event.EventType;
import net.ucucraft.weather.model.Vec;
import net.ucucraft.weather.util.Specs;
import net.ucucraft.weather.util.Specs.EffectSpec;
import net.ucucraft.weather.world.WorldWeather;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Particle;
import org.bukkit.SoundCategory;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.entity.Player;
import org.bukkit.util.Vector;

/**
 * A wave on a coast near a low-lying player: the sea "draws back" (warning), then a wall of
 * spray sweeps inland from the sea. Players it reaches below max-height are thrown inland,
 * hurt and slowed. No blocks change.
 */
public final class Tsunami extends ActiveEvent {
    public static final class Type extends EventType {
        final long warningTicks;
        final double radiusBlocks, waveSpeed, knockback, damage;
        final int maxHeight;
        final List<EffectSpec> effects;

        public Type(String key, ConfigurationSection c, Logger log) {
            super(key, c, log);
            warningTicks = Specs.duration(c, "warning", 20_000) / 50;
            radiusBlocks = Math.max(24, c.getDouble("radius", 120));
            maxHeight = c.getInt("max-height", 72);
            waveSpeed = Math.max(4, c.getDouble("wave-speed", 25));
            knockback = c.getDouble("knockback", 1.6);
            damage = c.getDouble("damage", 4);
            effects = effects("effects", log);
        }

        @Override
        public double radius() {
            return radiusBlocks;
        }

        @Override
        public Target pickTarget(WeatherService service, WorldWeather world, RandomGenerator random) {
            var players = new ArrayList<>(world.world.getPlayers());
            Collections.shuffle(players, new Random(random.nextLong()));
            for (Player p : players) {
                Location at = p.getLocation();
                if (at.getBlockY() > maxHeight) continue;
                if (seaward(service, world, at) != null) return new Target(at.clone());
            }
            return null;
        }

        static Vec seaward(WeatherService service, WorldWeather world, Location at) {
            Vec v = service.climate().seaward(world.world, at.getBlockX(), at.getBlockZ(), 64);
            if (v != null) return v;
            // Without the map: look for ocean biomes in loaded chunks around.
            Vec sum = Vec.ZERO;
            for (int i = 0; i < 16; i++) {
                double a = i * Math.PI / 8;
                Vec d = new Vec(Math.cos(a), Math.sin(a));
                int x = at.getBlockX() + (int) Math.round(d.x() * 40), z = at.getBlockZ() + (int) Math.round(d.z() * 40);
                if (!world.world.isChunkLoaded(x >> 4, z >> 4)) continue;
                if (world.world.getBiome(x, at.getBlockY(), z).getKey().getKey().contains("ocean")) sum = sum.plus(d);
            }
            double len = sum.length();
            return len < 1e-6 ? null : sum.times(1 / len);
        }

        @Override
        public ActiveEvent create(WeatherService service, WorldWeather world, Target target, long durationTicks) {
            Vec sea = seaward(service, world, target.center());
            if (sea == null) sea = Vec.fromCompass(270).times(-1);     // no coast found: wave from the west
            long travel = Math.round(radiusBlocks * 2 / waveSpeed * 20);
            return new Tsunami(this, service, world, target.center(), sea, Math.max(durationTicks, warningTicks + travel));
        }
    }

    private final Type type;
    /** Direction the wave travels: inland, away from the sea. */
    private final Vec inland;
    private final Set<UUID> hit = new HashSet<>();

    Tsunami(Type type, WeatherService service, WorldWeather weather, Location center, Vec seaward, long durationTicks) {
        super(type, service, weather, center, type.radiusBlocks, durationTicks);
        this.type = type;
        this.inland = seaward.times(-1);
    }

    /** Signed distance of the wave front from the centre along its travel (starts at −radius out at sea). */
    private double front() {
        return -type.radiusBlocks + Math.max(0, age - type.warningTicks) / 20.0 * type.waveSpeed;
    }

    @Override
    protected void update(int ticks) {
        double cx = center.getX(), cz = center.getZ(), sea = center.getWorld().getSeaLevel();
        List<Player> near = audience();
        if (age < type.warningTicks) {
            // The sea draws back: bubbles and spray along the waterline.
            Vec out = inland.times(-12);
            for (Player p : near)
                p.spawnParticle(Particle.BUBBLE_POP, cx + out.x(), sea, cz + out.z(), 30, 10, 0.5, 10, 0.02, null, true);
            return;
        }
        double f = front();
        if (f > type.radiusBlocks) return;
        Vec across = new Vec(-inland.z(), inland.x());
        double fx = cx + inland.x() * f, fz = cz + inland.z() * f;
        for (Player p : near) {
            // Spray wall: segments along the front, nearest to the player first.
            for (int i = -4; i <= 4; i++) {
                double sx = fx + across.x() * i * 12, sz = fz + across.z() * i * 12;
                if (Math.hypot(sx - p.getLocation().getX(), sz - p.getLocation().getZ()) > 96) continue;
                p.spawnParticle(Particle.SPLASH, sx, sea + 3, sz, 40, 6, 2.5, 6, 0.4, null, true);
                p.spawnParticle(Particle.CLOUD, sx, sea + 5, sz, 6, 6, 1.5, 6, 0.02, null, true);
            }
            Location l = p.getLocation();
            double along = (l.getX() - cx) * inland.x() + (l.getZ() - cz) * inland.z();
            double side = Math.abs((l.getX() - cx) * across.x() + (l.getZ() - cz) * across.z());
            if (hit.contains(p.getUniqueId()) || side > type.radiusBlocks || l.getY() > type.maxHeight
                    || Math.abs(along - f) > 4 || p.getGameMode() == GameMode.SPECTATOR || p.getGameMode() == GameMode.CREATIVE)
                continue;
            hit.add(p.getUniqueId());
            p.setVelocity(p.getVelocity().add(new Vector(inland.x() * type.knockback, 0.45, inland.z() * type.knockback)));
            if (type.damage > 0) p.damage(type.damage);
            p.setFireTicks(0);
            for (EffectSpec e : type.effects) e.apply(p, 100);
            p.playSound(l, "minecraft:entity.generic.splash", SoundCategory.WEATHER, 1.5f, 0.5f);
        }
    }
}
