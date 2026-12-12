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
import net.ucucraft.weather.util.Specs.SoundSpec;
import net.ucucraft.weather.world.WorldWeather;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.block.Block;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.entity.BlockDisplay;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.util.Transformation;
import org.bukkit.util.Vector;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * World-wide, at night. Glowing meteors cross every player's sky trailing sparks shared by nearby observers. Now and then a big one falls in near a player: it streaks down, bursts with a
 * shockwave, and leaves a smouldering meteorite for a minute next to its loot. Impacts excavate craters.
 */
public final class MeteorShower extends ActiveEvent {
    record Loot(Material material, int min, int max, double weight) {}

    public static final class Type extends EventType {
        final double streaksPerSecond, impactChancePerMinute, damage;
        final float explosionPower;
        final double[] impactDistance;
        final List<Loot> loot = new ArrayList<>();
        final SoundSpec whoosh, impact;

        public Type(String key, ConfigurationSection c, Logger log) {
            super(key, c, log);
            streaksPerSecond = Math.max(0, c.getDouble("streaks-per-second", 1.5));
            impactChancePerMinute = Shapes.clamp01(c.getDouble("impacts.chance-per-minute", 0.15));
            impactDistance = Specs.range(c.get("impacts.distance"), 40);
            explosionPower = (float) Math.clamp(c.getDouble("impacts.explosion-power", 4), 0, 8);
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
            whoosh = sound("whoosh", log);
            impact = sound("impact", log);
        }

        @Override
        public Target pickTarget(WeatherService service, WorldWeather world, RandomGenerator random) {
            return Aurora.Type.night(world) ? new Target(null) : null;
        }

        @Override
        public boolean suitableAt(WeatherService service, WorldWeather world, Location at) {
            return Aurora.Type.night(world);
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

    /** A meteor in flight: start and end points and the ticks between; a display follows it on the client. */
    private static final class Flight {
        final Location from, to;
        Location last;
        final long born;
        final int ticks;
        final List<Player> viewers;
        final BlockDisplay head;
        final boolean impact;

        Flight(Location from, Location to, long born, int ticks, List<Player> viewers, BlockDisplay head, boolean impact) {
            this.from = from;
            this.last = from;
            this.to = to;
            this.born = born;
            this.ticks = ticks;
            this.viewers = viewers;
            this.head = head;
            this.impact = impact;
        }

        Location at(long age) {
            double t = Math.clamp((age - born) / (double) ticks, 0, 1);
            return from.clone().add(to.clone().subtract(from).toVector().multiply(t));
        }
    }

    private final Type type;
    private final List<Flight> flights = new ArrayList<>();
    private final List<BlockDisplay> remains = new ArrayList<>();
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
        List<Location> anchors = new ArrayList<>();
        for (Player p : world.getPlayers()) {
            Location l = p.getLocation();
            if (anchors.stream().anyMatch(a -> a.distanceSquared(l) < 192 * 192)) continue;
            anchors.add(l);
            var viewers = world.getPlayers().stream().filter(v -> v.getLocation().distanceSquared(l) < 400 * 400)
                .map(v -> (Player)v).toList();
            for (int i = 0; i < streaks; i++) {
                double a = random.nextDouble(Math.PI * 2), r = random.nextDouble(85, 160), heading = random.nextDouble(Math.PI * 2);
                Location from = l.clone().add(Math.cos(a) * r, random.nextDouble(135, 195) + Math.max(0, world.getSeaLevel() - l.getY()), Math.sin(a) * r);
                double len = random.nextDouble(75, 135);
                Location to = from.clone().add(Math.cos(heading) * len, -len * random.nextDouble(0.25, 0.5), Math.sin(heading) * len);
                launch(from, to, random.nextInt(21, 34), viewers, 1.4f, false);
            }
            if (random.nextDouble() < impact) impact(p, random);
        }
        trails();
    }

    private void launch(Location from, Location to, int flightTicks, List<Player> viewers, float size, boolean impact) {
        BlockDisplay head = null;
        var fx = fx();
        if (fx != null && world.isChunkLoaded(viewers.getFirst().getLocation().getBlockX() >> 4, viewers.getFirst().getLocation().getBlockZ() >> 4)) {
            // The display stays near the viewer (so it is tracked); its translation puts the meteor in the sky.
            Location anchor = impact ? to.clone() : viewers.getFirst().getLocation().clone();
            anchor.setYaw(0);
            anchor.setPitch(0);
            Vector start = from.toVector().subtract(anchor.toVector()), end = to.toVector().subtract(anchor.toVector());
            BlockDisplay d = fx.displays().block(anchor, Material.MAGMA_BLOCK.createBlockData());
            d.setTransformation(new Transformation(new Vector3f((float) start.getX() - size / 2, (float) start.getY(), (float) start.getZ() - size / 2),
                new Quaternionf(), new Vector3f(size), new Quaternionf()));
            d.setViewRange(12f);
            d.setGlowing(true);
            d.setGlowColorOverride(org.bukkit.Color.fromRGB(0xFFB347));
            fx.displays().show(d, viewers);
            head = d;
            final BlockDisplay meteor = d;
            Bukkit.getScheduler().runTaskLater(fx.plugin(), () -> {
                if (!meteor.isValid()) return;
                meteor.setInterpolationDelay(0);
                meteor.setInterpolationDuration(flightTicks);
                meteor.setTransformation(new Transformation(new Vector3f((float) end.getX() - size / 2, (float) end.getY(), (float) end.getZ() - size / 2),
                    new Quaternionf().rotateXYZ(2f, 1f, 0.5f), new Vector3f(size * 0.6f), new Quaternionf()));
            }, 2);
        }
        flights.add(new Flight(from, to, age, flightTicks + 2, viewers, head, impact));
        for (Player p : viewers) sound(type.whoosh, p, from);
    }

    /** Sparks behind every meteor; landed or finished meteors are removed (impacts burst). */
    private void trails() {
        for (var it = flights.iterator(); it.hasNext(); ) {
            Flight f = it.next();
            Location at = f.at(age);
            Location hit = f.impact ? contact(f.last, at) : null;
            f.last = at;
            if (hit != null) at = hit;
            Vector back = f.from.toVector().subtract(f.to.toVector()).normalize();
            for (Player p : f.viewers) {
                if (!p.isOnline() || p.getWorld() != world) continue;
                for (int j = 0; j < 5; j++) {
                    Location spark = at.clone().add(back.clone().multiply(j * 1.4));
                    p.spawnParticle(Particle.FIREWORK, spark, 1, 0.15, 0.15, 0.15, 0.01, null, true);
                }
                p.spawnParticle(Particle.FLAME, at, f.impact ? 12 : 3, 0.3, 0.3, 0.3, 0.02, null, true);
                if (f.impact) p.spawnParticle(Particle.LARGE_SMOKE, at, 6, 0.4, 0.4, 0.4, 0.02, null, true);
            }
            if (hit == null && age - f.born < f.ticks) continue;
            it.remove();
            if (f.head != null) fx().displays().remove(f.head);
            if (f.impact) land(at);
        }
    }

    private Location contact(Location from, Location to) {
        Vector delta = to.toVector().subtract(from.toVector());
        int steps = Math.max(1, (int)Math.ceil(delta.length() * 2));
        Vector step = delta.multiply(1.0 / steps);
        Location point = from.clone();
        for (int i = 0; i < steps; i++) {
            point.add(step);
            if (point.getY() < world.getMinHeight() || point.getY() >= world.getMaxHeight()
                    || !world.isChunkLoaded(point.getBlockX() >> 4, point.getBlockZ() >> 4)) continue;
            if (!point.getBlock().isPassable() || point.getBlock().isLiquid()) return point;
        }
        return null;
    }

    private void impact(Player p, ThreadLocalRandom random) {
        double a = random.nextDouble(Math.PI * 2), d = Shapes.pick(random, type.impactDistance);
        int x = p.getLocation().getBlockX() + (int) Math.round(Math.cos(a) * d);
        int z = p.getLocation().getBlockZ() + (int) Math.round(Math.sin(a) * d);
        if (!world.isChunkLoaded(x >> 4, z >> 4)) return;
        Block ground = world.getHighestBlockAt(x, z);
        if (ground.isLiquid()) return;
        Location at = ground.getLocation().add(0.5, 1, 0.5);
        double h = random.nextDouble(-1, 1);
        Location from = at.clone().add(h * 90, 170, (1 - Math.abs(h)) * 90);
        var viewers = world.getPlayers().stream().filter(v -> v.getLocation().distanceSquared(at) < 440 * 440).map(v -> (Player) v).toList();
        if (!viewers.isEmpty()) launch(from, at, 42, viewers, 3.2f, true);
    }

    private void land(Location at) {
        if (!world.isChunkLoaded(at.getBlockX() >> 4, at.getBlockZ() >> 4)) return;
        if (!impactBlast(at, type.explosionPower, false)) return;
        var random = ThreadLocalRandom.current();
        world.spawnParticle(Particle.EXPLOSION_EMITTER, at, 1, 0, 0, 0, 0, null, true);
        world.spawnParticle(Particle.LAVA, at, 24, 1, 0.5, 1, 0, null, true);
        world.spawnParticle(Particle.LARGE_SMOKE, at, 40, 1.5, 2, 1.5, 0.05, null, true);
        world.spawnParticle(Particle.FLASH, at, 1, 0, 0, 0, 0, org.bukkit.Color.WHITE, true);
        for (Player p : world.getPlayers()) if (p.getLocation().distanceSquared(at) < 640 * 640) {
            sound(type.impact, p, at);
            if (p.getLocation().distanceSquared(at) < 48 * 48) p.sendHurtAnimation(0);
        }
        for (Entity e : world.getNearbyEntities(at, 6, 4, 6)) {
            if (!(e instanceof LivingEntity le)) continue;
            Vector push = e.getLocation().toVector().subtract(at.toVector()).setY(0);
            double dist = Math.max(1, push.length());
            e.setVelocity(e.getVelocity().add(push.multiply(3.6 / (dist * dist)).setY(0.4)));
            if (type.damage > 0 && dist < 3) le.damage(type.damage);
        }
        at.setY(world.getHighestBlockYAt(at.getBlockX(), at.getBlockZ()) + 1);
        if (!type.loot.isEmpty()) {
            Loot pick = pick(random);
            int amount = pick.max() > pick.min() ? random.nextInt(pick.min(), pick.max() + 1) : pick.min();
            if (amount > 0) world.dropItemNaturally(at, new ItemStack(pick.material(), amount));
        }
        if (fx() != null) {
            // A smouldering meteorite for a minute (a display: no block is placed).
            BlockDisplay rock = fx().displays().block(at.clone().add(-0.6, -0.4, -0.6), Material.MAGMA_BLOCK.createBlockData());
            rock.setTransformation(new Transformation(new Vector3f(), new Quaternionf().rotateXYZ(0.3f, 0.7f, 0.2f), new Vector3f(1.2f), new Quaternionf()));
            rock.setVisibleByDefault(true);
            remains.add(rock);
            Bukkit.getScheduler().runTaskLater(fx().plugin(), () -> {
                remains.remove(rock);
                fx().displays().remove(rock);
            }, 1200);
        }
    }

    private Loot pick(ThreadLocalRandom random) {
        double total = type.loot.stream().mapToDouble(Loot::weight).sum(), r = random.nextDouble(total);
        for (Loot l : type.loot) if ((r -= l.weight()) < 0) return l;
        return type.loot.getLast();
    }

    @Override
    protected Location soundSource(Player p) {
        return null;
    }

    @Override
    public void end() {
        super.end();
        if (fx() != null) {
            for (Flight f : flights) fx().displays().remove(f.head);
            remains.forEach(fx().displays()::remove);
        }
        flights.clear();
        remains.clear();
    }
}
