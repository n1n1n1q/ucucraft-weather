package net.ucucraft.weather.events;

import java.util.*;
import java.util.concurrent.ThreadLocalRandom;
import java.util.logging.Logger;
import java.util.random.RandomGenerator;
import net.ucucraft.weather.WeatherService;
import net.ucucraft.weather.event.ActiveEvent;
import net.ucucraft.weather.event.EventType;
import net.ucucraft.weather.model.Shapes;
import net.ucucraft.weather.util.Specs;
import net.ucucraft.weather.world.DataStore;
import net.ucucraft.weather.world.FogChoice;
import net.ucucraft.weather.world.WorldWeather;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.SoundCategory;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.entity.Entity;
import org.bukkit.entity.FallingBlock;
import org.bukkit.entity.Player;
import org.bukkit.event.entity.EntityChangeBlockEvent;
import org.bukkit.util.Vector;

/**
 * At a registered volcano: a warning of tremors and smoke, then an eruption column, lava
 * bombs (falling magma that never places), ash fall and heat. Breaks no blocks.
 */
public final class VolcanicEruption extends ActiveEvent {
    public static final class Type extends EventType {
        final double radiusBlocks, ashRadius, temperature, bombsPerSecond, bombDamage, bombDamageRadius;
        final double[] bombSpeed;
        final long warningTicks;
        final boolean shake, fire;

        public Type(String key, ConfigurationSection c, Logger log) {
            super(key, c, log);
            radiusBlocks = Math.max(16, c.getDouble("radius", 120));
            ashRadius = Math.max(radiusBlocks, c.getDouble("ash-radius", 400));
            warningTicks = Specs.duration(c, "warning", 30_000) / 50;
            temperature = c.getDouble("temperature", 5);
            shake = c.getBoolean("shake", true);
            bombsPerSecond = Math.max(0, c.getDouble("bombs.per-second", 3));
            bombSpeed = Specs.range(c.get("bombs.speed"), 1.2);
            bombDamage = c.getDouble("bombs.damage", 6);
            bombDamageRadius = c.getDouble("bombs.damage-radius", 3);
            fire = c.getBoolean("bombs.fire", false);
        }

        @Override
        public double radius() {
            return ashRadius;
        }

        @Override
        public Target pickTarget(WeatherService service, WorldWeather world, RandomGenerator random) {
            var options = new ArrayList<DataStore.Volcano>();
            for (DataStore.Volcano v : service.data().volcanoes(world.world.getName())) {
                double reach = (v.radius() > 0 ? v.radius() : radiusBlocks) * 2;
                for (Player p : world.world.getPlayers())
                    if (Math.hypot(p.getLocation().getX() - v.x(), p.getLocation().getZ() - v.z()) <= reach) {
                        options.add(v);
                        break;
                    }
            }
            if (options.isEmpty()) return null;
            DataStore.Volcano v = options.get(random.nextInt(options.size()));
            return new Target(crater(world, v.x(), v.z()));
        }

        /** Forced: the nearest registered volcano within 512 blocks, else the given spot. */
        @Override
        public Target forcedTarget(WeatherService service, WorldWeather world, Location at) {
            DataStore.Volcano best = null;
            double bestD = 512;
            for (DataStore.Volcano v : service.data().volcanoes(world.world.getName())) {
                double d = Math.hypot(at.getX() - v.x(), at.getZ() - v.z());
                if (d < bestD) {
                    bestD = d;
                    best = v;
                }
            }
            return new Target(best != null ? crater(world, best.x(), best.z()) : at.clone());
        }

        private static Location crater(WorldWeather world, int x, int z) {
            int y = world.world.isChunkLoaded(x >> 4, z >> 4) ? world.world.getHighestBlockYAt(x, z) : 120;
            return new Location(world.world, x + 0.5, y + 1, z + 0.5);
        }

        @Override
        public ActiveEvent create(WeatherService service, WorldWeather world, Target target, long durationTicks) {
            return new VolcanicEruption(this, service, world, target.center(), durationTicks + warningTicks);
        }
    }

    private final Type type;
    private final Set<UUID> bombs = new HashSet<>();
    private double bombDebt;

    VolcanicEruption(Type type, WeatherService service, WorldWeather weather, Location crater, long durationTicks) {
        super(type, service, weather, crater, type.ashRadius, durationTicks);
        this.type = type;
    }

    private boolean erupting() {
        return age >= type.warningTicks;
    }

    @Override
    protected void update(int ticks) {
        var random = ThreadLocalRandom.current();
        List<Player> near = audience();
        double cx = center.getX(), cy = center.getY(), cz = center.getZ();
        for (Player p : near) {
            double d = p.getLocation().distance(center);
            if (type.shake && d < type.radiusBlocks * 1.5 && random.nextDouble() < (erupting() ? 0.35 : 0.15))
                p.sendHurtAnimation(random.nextFloat() * 360);
            if (d > 256) continue;
            if (!erupting()) {
                p.spawnParticle(Particle.CAMPFIRE_SIGNAL_SMOKE, cx, cy + 2, cz, 4, 2, 1, 2, 0.02, null, true);
            } else {
                p.spawnParticle(Particle.LAVA, cx, cy + 3, cz, 12, 2.5, 2, 2.5, 0, null, true);
                p.spawnParticle(Particle.LARGE_SMOKE, cx, cy + 10, cz, 20, 3, 8, 3, 0.05, null, true);
                p.spawnParticle(Particle.CAMPFIRE_SIGNAL_SMOKE, cx, cy + 18, cz, 10, 4, 6, 4, 0.03, null, true);
                p.spawnParticle(Particle.FLAME, cx, cy + 2, cz, 10, 1.5, 3, 1.5, 0.15, null, true);
            }
        }
        if (erupting()) {
            bombDebt += type.bombsPerSecond * ticks / 20.0;
            while (bombDebt >= 1) {
                bombDebt--;
                launchBomb(random);
            }
        }
    }

    private void launchBomb(ThreadLocalRandom random) {
        if (!world.isChunkLoaded(center.getBlockX() >> 4, center.getBlockZ() >> 4)) return;
        Location at = center.clone().add(random.nextDouble(-1.5, 1.5), 2, random.nextDouble(-1.5, 1.5));
        FallingBlock bomb = world.spawn(at, FallingBlock.class, fb -> {
            fb.setBlockData(Material.MAGMA_BLOCK.createBlockData());
            fb.setDropItem(false);
            fb.setHurtEntities(false);
            fb.setCancelDrop(true);
        });
        double a = random.nextDouble(Math.PI * 2), speed = Shapes.pick(random, type.bombSpeed);
        bomb.setVelocity(new Vector(Math.cos(a) * speed * 0.6, speed, Math.sin(a) * speed * 0.6));
        bombs.add(bomb.getUniqueId());
    }

    @Override
    public void onEntityChangeBlock(EntityChangeBlockEvent event) {
        Entity e = event.getEntity();
        if (!bombs.remove(e.getUniqueId())) return;
        event.setCancelled(true);
        e.remove();
        Location at = event.getBlock().getLocation().add(0.5, 0.5, 0.5);
        world.spawnParticle(Particle.EXPLOSION, at, 1);
        world.spawnParticle(Particle.LAVA, at, 8, 0.6, 0.3, 0.6, 0);
        world.playSound(at, "minecraft:entity.generic.explode", SoundCategory.WEATHER, 1.2f, 0.8f);
        if (type.bombDamage > 0)
            for (Entity n : world.getNearbyEntities(at, type.bombDamageRadius, type.bombDamageRadius, type.bombDamageRadius))
                if (n instanceof Player p && p.getGameMode() != org.bukkit.GameMode.CREATIVE
                        && p.getGameMode() != org.bukkit.GameMode.SPECTATOR) {
                    p.damage(type.bombDamage);
                    p.setFireTicks(Math.max(p.getFireTicks(), 60));
                }
        if (type.fire) {
            var above = event.getBlock();
            if (above.getType().isAir()) above.setType(Material.FIRE);
        }
    }

    @Override
    public double temperature(double x, double z) {
        return erupting() ? type.temperature * falloff(x, z) * envelope() : 0;
    }

    @Override
    public FogChoice fog(double x, double z) {
        if (!erupting()) return null;
        return new FogChoice("ash", Shapes.clamp01(0.9 * falloff(x, z) * envelope()), "eruption");
    }

    @Override
    public void end() {
        super.end();
        for (UUID id : bombs) {
            Entity e = org.bukkit.Bukkit.getEntity(id);
            if (e != null) e.remove();
        }
        bombs.clear();
    }
}
