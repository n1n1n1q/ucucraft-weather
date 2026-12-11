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
import net.ucucraft.weather.world.WorldWeather;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.SoundCategory;
import org.bukkit.block.Block;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

/** World-wide, at night: streaks across every player's sky; now and then one lands nearby and drops loot. */
public final class MeteorShower extends ActiveEvent {
    record Loot(Material material, int min, int max, double weight) {}

    public static final class Type extends EventType {
        final double streaksPerSecond, impactChancePerMinute, damage;
        final double[] impactDistance;
        final List<Loot> loot = new ArrayList<>();

        public Type(String key, ConfigurationSection c, Logger log) {
            super(key, c, log);
            streaksPerSecond = Math.max(0, c.getDouble("streaks-per-second", 2));
            impactChancePerMinute = Shapes.clamp01(c.getDouble("impacts.chance-per-minute", 0.15));
            impactDistance = Specs.range(c.get("impacts.distance"), 40);
            damage = c.getDouble("impacts.damage", 0);
            for (Map<?, ?> m : c.getMapList("impacts.loot")) {
                Material mat = Material.matchMaterial(String.valueOf(m.get("material")));
                if (mat == null || !mat.isItem()) {
                    log.warning("events." + key + ".impacts.loot: unknown material " + m.get("material"));
                    continue;
                }
                double[] amount = Specs.range(m.get("amount"), 1);
                double weight = m.get("weight") instanceof Number n ? n.doubleValue() : 1;
                if (weight > 0) loot.add(new Loot(mat, (int) amount[0], (int) amount[1], weight));
            }
        }

        @Override
        public Target pickTarget(WeatherService service, WorldWeather world, RandomGenerator random) {
            return Aurora.Type.night(world) ? new Target(null) : null;
        }

        @Override
        public Target forcedTarget(WeatherService service, WorldWeather world, Location at) {
            return new Target(null);
        }

        @Override
        public ActiveEvent create(WeatherService service, WorldWeather world, Target target, long durationTicks) {
            return new MeteorShower(this, service, world, durationTicks);
        }
    }

    private final Type type;
    private double streakDebt;

    MeteorShower(Type type, WeatherService service, WorldWeather weather, long durationTicks) {
        super(type, service, weather, null, 0, durationTicks);
        this.type = type;
    }

    @Override
    protected void update(int ticks) {
        var random = ThreadLocalRandom.current();
        streakDebt += type.streaksPerSecond * ticks / 20.0 * envelope();
        int streaks = (int) streakDebt;
        streakDebt -= streaks;
        double impact = type.impactChancePerMinute * ticks / 1200.0;
        for (Player p : world.getPlayers()) {
            Location l = p.getLocation();
            for (int i = 0; i < streaks; i++) {
                double x = l.getX() + random.nextDouble(-60, 60), z = l.getZ() + random.nextDouble(-60, 60), y = l.getY() + random.nextDouble(45, 70);
                double a = random.nextDouble(Math.PI * 2);
                streak(p, x, y, z, Math.cos(a), -0.45, Math.sin(a));
            }
            if (!type.loot.isEmpty() && random.nextDouble() < impact) impact(p, random);
        }
    }

    private static void streak(Player p, double x, double y, double z, double dx, double dy, double dz) {
        // Several moving sparks along one path read as a streak.
        for (int j = 0; j < 4; j++)
            p.spawnParticle(Particle.FIREWORK, x - dx * j * 1.2, y - dy * j * 1.2, z - dz * j * 1.2, 0, dx, dy, dz, 1.6, null, true);
        p.spawnParticle(Particle.FLAME, x, y, z, 0, dx, dy, dz, 1.2, null, true);
    }

    private void impact(Player p, ThreadLocalRandom random) {
        double a = random.nextDouble(Math.PI * 2), d = Shapes.pick(random, type.impactDistance);
        int x = p.getLocation().getBlockX() + (int) Math.round(Math.cos(a) * d);
        int z = p.getLocation().getBlockZ() + (int) Math.round(Math.sin(a) * d);
        if (!world.isChunkLoaded(x >> 4, z >> 4)) return;
        Block ground = world.getHighestBlockAt(x, z);
        if (ground.isLiquid()) return;
        Location at = ground.getLocation().add(0.5, 1, 0.5);
        // A bright streak down onto the spot, then the impact a second later.
        for (Player viewer : world.getPlayers())
            if (viewer.getLocation().distanceSquared(at) < 160 * 160) streak(viewer, at.getX() - 20, at.getY() + 40, at.getZ(), 0.45, -0.9, 0);
        org.bukkit.Bukkit.getScheduler().runTaskLater(org.bukkit.plugin.java.JavaPlugin.getProvidingPlugin(MeteorShower.class), () -> {
            world.spawnParticle(Particle.EXPLOSION, at, 2, 0.5, 0.3, 0.5, 0);
            world.spawnParticle(Particle.LAVA, at, 10, 0.8, 0.4, 0.8, 0);
            world.spawnParticle(Particle.LARGE_SMOKE, at, 20, 1, 1.5, 1, 0.03);
            world.playSound(at, "minecraft:entity.generic.explode", SoundCategory.WEATHER, 1.5f, 1.2f);
            Loot pick = pick(random);
            int amount = pick.max() > pick.min() ? random.nextInt(pick.min(), pick.max() + 1) : pick.min();
            if (amount > 0) world.dropItemNaturally(at, new ItemStack(pick.material(), amount));
            if (type.damage > 0)
                for (Entity e : world.getNearbyEntities(at, 3, 3, 3)) if (e instanceof Player hit) hit.damage(type.damage);
        }, 20);
    }

    private Loot pick(ThreadLocalRandom random) {
        double total = type.loot.stream().mapToDouble(Loot::weight).sum(), r = random.nextDouble(total);
        for (Loot l : type.loot) if ((r -= l.weight()) < 0) return l;
        return type.loot.getLast();
    }
}
