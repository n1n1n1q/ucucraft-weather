package net.ucucraft.weather.events;

import java.util.*;
import java.util.logging.Logger;
import java.util.random.RandomGenerator;
import net.ucucraft.weather.WeatherService;
import net.ucucraft.weather.event.ActiveEvent;
import net.ucucraft.weather.event.EventManager;
import net.ucucraft.weather.event.EventType;
import net.ucucraft.weather.fx.Displays;
import net.ucucraft.weather.fx.PackBuilder;
import net.ucucraft.weather.model.Shapes;
import net.ucucraft.weather.model.Surge;
import net.ucucraft.weather.model.Vec;
import net.ucucraft.weather.util.Specs;
import net.ucucraft.weather.util.Specs.EffectSpec;
import net.ucucraft.weather.util.Specs.SoundSpec;
import net.ucucraft.weather.world.WorldWeather;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.entity.*;
import org.bukkit.util.Vector;
import org.joml.Vector3f;

/**
 * A wave hits a coast near a low-lying player. Warning: the sea draws back with bubbles and a
 * rising roar while a wall of water builds on the horizon. Then the wave rushes inland: a line
 * of wave segments (pack model; spray walls without the pack) that shrinks as it runs up the
 * shore and breaks against high ground. Everything it reaches below its crest is swept inland:
 * players, mobs, items and boats. Hurt once, fires put out. Water in the moving front drains behind the crest.
 */
public final class Tsunami extends ActiveEvent {
    public static final class Type extends EventType {
        final long warningTicks;
        final double radiusBlocks, waveSpeed, push, damage, height, runUp, startDistance, segment;
        final List<EffectSpec> effects;
        final SoundSpec roar, crash;

        public Type(String key, ConfigurationSection c, Logger log) {
            super(key, c, log);
            warningTicks = Specs.duration(c, "warning", 20_000) / 50;
            radiusBlocks = Math.clamp(c.getDouble("radius", 120), 24, 240);
            height = Math.clamp(c.getDouble("height", 14), 3, 40);
            runUp = Math.max(10, c.getDouble("run-up", 90));
            startDistance = Math.clamp(c.getDouble("start-distance", 110), 30, 150);
            waveSpeed = Math.clamp(c.getDouble("wave-speed", 18), 4, 32);
            segment = Math.clamp(c.getDouble("segment", 10), 4, 24);
            push = c.getDouble("push", 0.9);
            damage = c.getDouble("damage", 4);
            effects = effects("effects", log);
            roar = sound("roar", log);
            crash = sound("crash", log);
        }

        @Override
        public double radius() {
            return radiusBlocks;
        }

        @Override
        /** A low coast anywhere on the map. */
        public Target pickTarget(WeatherService service, WorldWeather world, RandomGenerator random) {
            var at = randomColumn(service, world, random, 96, l -> {
                var local = service.climate().at(world.world, l.getBlockX(), l.getBlockY(), l.getBlockZ());
                return !local.openSea() && suitableAt(service, world, l);
            });
            return at == null ? null : new Target(at);
        }

        @Override
        public boolean suitableAt(WeatherService service, WorldWeather world, Location at) {
            int sea = world.world.getSeaLevel();
            return at.getBlockY() <= sea + height && at.getBlockY() >= sea - 8
                && seaward(service, world, at) != null;
        }

        static Vec seaward(WeatherService service, WorldWeather world, Location at) {
            Vec v = service.climate().seaward(world.world, at.getBlockX(), at.getBlockZ(), 64);
            if (v != null) return v;
            // Without the map: ocean biomes and open water in loaded chunks around.
            Vec sum = Vec.ZERO;
            for (int r = 24; r <= 64; r += 20)
                for (int i = 0; i < 16; i++) {
                    double a = i * Math.PI / 8;
                    Vec d = new Vec(Math.cos(a), Math.sin(a));
                    int x = at.getBlockX() + (int) Math.round(d.x() * r), z = at.getBlockZ() + (int) Math.round(d.z() * r);
                    if (!world.world.isChunkLoaded(x >> 4, z >> 4)) continue;
                    var top = world.world.getHighestBlockAt(x, z);
                    if (world.world.getBiome(x, at.getBlockY(), z).getKey().getKey().contains("ocean")
                            || (top.isLiquid() && top.getY() <= world.world.getSeaLevel())) sum = sum.plus(d);
                }
            double len = sum.length();
            return len < 1e-6 ? null : sum.times(1 / len);
        }

        @Override
        public ActiveEvent create(WeatherService service, WorldWeather world, Target target, long durationTicks) {
            Vec sea = seaward(service, world, target.center());
            if (sea == null) sea = new Vec(-1, 0);                // no coast found: from the west
            long travel = Math.round((startDistance + runUp) / waveSpeed * 20) + 60;
            return new Tsunami(this, service, world, target.center(), sea, Math.max(durationTicks, warningTicks + travel));
        }
    }

    /** One stretch of the wave front. */
    private static final class Segment {
        final double side, width;
        ItemDisplay display;
        boolean broken;
        double crest;                  // world y of the crest this tick; NaN when broken
        Segment(double left, double width) {
            this.width = width;
            this.side = left + width / 2;
        }
    }

    private final Type type;
    private final Vec inland, across;
    private final int sea;
    private final List<Segment> segments = new ArrayList<>();
    private final Set<UUID> hurt = new HashSet<>(), shownTo = new HashSet<>();
    private boolean crashed;
    private double previous;

    Tsunami(Type type, WeatherService service, WorldWeather weather, Location center, Vec seaward, long durationTicks) {
        super(type, service, weather, center, Math.max(type.radiusBlocks, type.startDistance) + 40, durationTicks);
        this.type = type;
        previous = -type.startDistance - 1;
        this.inland = seaward.times(-1);
        this.across = new Vec(-inland.z(), inland.x());
        this.sea = world.getSeaLevel();
        for (double left = -type.radiusBlocks; left < type.radiusBlocks; left += type.segment)
            segments.add(new Segment(left, Math.min(type.segment, type.radiusBlocks - left)));
    }

    @Override public void mapInfo(Map<String, Object> out) {
        out.put("inland", new double[]{inland.x(), inland.z()});
        out.put("warning", type.warningTicks / 20.0);
        out.put("start", type.startDistance);
        out.put("speed", type.waveSpeed);
        out.put("runUp", type.runUp);
        out.put("width", type.radiusBlocks);
    }

    /** Distance of the front from the centre along its travel: out at sea during the warning, then moving in. */
    private double front() {
        return -type.startDistance + Math.max(0, age - type.warningTicks) / 20.0 * type.waveSpeed;
    }

    /** Wave height before the shore: builds up over the warning, falls as it runs inland. */
    private double height(double f) {
        double build = Shapes.smoothstep(0, type.warningTicks * 0.8, age);
        double runUp = f <= 0 ? 1 : Math.max(0, 1 - f / type.runUp);
        double fade = 1 - Shapes.smoothstep(durationTicks - 30, durationTicks, age);
        return type.height * build * Math.sqrt(runUp) * fade;
    }

    private double depth(double h) {
        return Math.max(4, h * 1.4);
    }

    @Override
    protected Location soundSource(Player p) {
        double f = front();
        return center.clone().add(inland.x() * f, 0, inland.z() * f);
    }

    @Override
    protected void update(int ticks) {
        double cx = center.getX(), cz = center.getZ(), f = front(), h = height(f);
        List<Player> near = new ArrayList<>();
        double sight = type.radiusBlocks + 320;
        for (Player p : world.getPlayers())
            if (Math.hypot(p.getX() - cx, p.getZ() - cz) < sight) near.add(p);
        boolean moving = age >= type.warningTicks;
        if (!moving) {
            // The sea draws back: bubbles and churn along the waterline.
            Vec out = inland.times(-14);
            for (Player p : near)
                p.spawnParticle(Particle.BUBBLE_POP, cx + out.x(), sea + 0.2, cz + out.z(), 40, 14, 0.3, 14, 0.04, null, true);
        } else if (age % 40 < ticks) for (Player p : near) sound(type.roar, p, soundSource(p));
        if (moving && !crashed && f >= 0) {
            crashed = true;
            for (Player p : near) sound(type.crash, p, soundSource(p));
        }
        placeSegments(f, h);
        models(near, f);
        spray(near, f);
        if (moving) {
            floodFront(f);
            sweep(f);
            previous = f;
        }
    }

    /** Crest height of each segment over the ground it is crossing (NaN where the wave has broken). */
    private void placeSegments(double f, double h) {
        for (Segment s : segments) {
            double x = center.getX() + inland.x() * f + across.x() * s.side, z = center.getZ() + inland.z() * f + across.z() * s.side;
            int bx = (int) Math.floor(x), bz = (int) Math.floor(z);
            if (s.broken || !world.isChunkLoaded(bx >> 4, bz >> 4) || h < 0.8) {
                s.crest = Double.NaN;
                continue;
            }
            int ground = world.getHighestBlockYAt(bx, bz, org.bukkit.HeightMap.OCEAN_FLOOR);
            double top = sea + h * (0.94 + 0.06 * Math.sin(s.side * 0.16 + age * 0.09));
            if (age >= type.warningTicks) {
                // A ridge between two updates must still stop the wave.
                for (double a = previous; a < f; a += 0.75) {
                    int ix = (int)Math.floor(x + inland.x() * (a - f)), iz = (int)Math.floor(z + inland.z() * (a - f));
                    if (world.isChunkLoaded(ix >> 4, iz >> 4))
                        ground = Math.max(ground, world.getHighestBlockYAt(ix, iz, org.bukkit.HeightMap.OCEAN_FLOOR));
                }
                if (ground >= top - 1) s.broken = true;
            }
            s.crest = s.broken || top - Math.max(sea - 2, ground) < 1 ? Double.NaN : top;
        }
    }

    private void models(List<Player> near, double f) {
        var fx = fx();
        if (fx == null) return;
        float rot = (float) Math.atan2(-inland.x(), -inland.z());
        for (Segment s : segments) {
            double x = center.getX() + inland.x() * f + across.x() * s.side, z = center.getZ() + inland.z() * f + across.z() * s.side;
            int bx = (int) Math.floor(x), bz = (int) Math.floor(z);
            if (!world.isChunkLoaded(bx >> 4, bz >> 4)) continue;
            double base = Double.isNaN(s.crest) ? sea - 2 : Math.max(sea - 2, world.getHighestBlockYAt(bx, bz, org.bukkit.HeightMap.OCEAN_FLOOR) - 1);
            double tall = Double.isNaN(s.crest) ? 0.01 : s.crest - base;
            Location at = new Location(world, x, base, z);
            if (s.display == null || !s.display.isValid()) {
                s.display = fx.displays().model(at, PackBuilder.WAVE);
                s.display.setTeleportDuration(EventManager.TICK);
                s.display.setViewRange(6f);
                for (UUID id : shownTo) {
                    Player p = org.bukkit.Bukkit.getPlayer(id);
                    if (p != null) fx.displays().show(s.display, p);
                }
            } else s.display.teleport(at);
            double d = depth(tall);
            Displays.transform(s.display, new Vector3f(0, (float) (tall / 2), 0), rot, 0,
                new Vector3f((float) (s.width * 1.12 / 3), (float) (tall / 3), (float) (d / 3)), EventManager.TICK);
        }
        for (Player p : near) {
            boolean wants = pack(p), shown = shownTo.contains(p.getUniqueId());
            if (wants == shown) continue;
            for (Segment s : segments) if (s.display != null) {
                if (wants) fx.displays().show(s.display, p);
                else fx.displays().hide(s.display, p);
            }
            if (wants) shownTo.add(p.getUniqueId());
            else shownTo.remove(p.getUniqueId());
        }
    }

    /** Spray off the crest for everyone; a full spray wall for players without the pack. */
    private void spray(List<Player> near, double f) {
        for (Player p : near) {
            boolean model = pack(p) && fx() != null;
            for (Segment s : segments) {
                if (Double.isNaN(s.crest)) continue;
                double x = center.getX() + inland.x() * f + across.x() * s.side, z = center.getZ() + inland.z() * f + across.z() * s.side;
                if (Math.hypot(x - p.getLocation().getX(), z - p.getLocation().getZ()) > 320) continue;
                double density = service.settings().particleDensity * (0.5 + 0.5 * (s.crest - sea) / type.height);
                if (density <= 0) continue;
                p.spawnParticle(Particle.SPLASH, x, s.crest, z, (int)Math.ceil(density * (model ? 12 : 40)), s.width / 2, 0.6, 1.5, 0.3, null, true);
                p.spawnParticle(Particle.CLOUD, x, s.crest + 0.5, z, (int)Math.ceil(density * (model ? 2 : 6)), s.width / 2, 0.5, 1, 0.03, null, true);
                if (!model) p.spawnParticle(Particle.FALLING_WATER, x, (s.crest + sea) / 2, z, (int)Math.ceil(30 * density), s.width / 2, (s.crest - sea) / 2, 1.5, 0, null, true);
            }
        }
    }

    private record Flood(int x, int z, int base, int top) {}

    private void floodFront(double f) {
        var columns = new ArrayList<Flood>();
        for (Segment s : segments) {
            if (Double.isNaN(s.crest)) continue;
            Surge.strip(center.getX(), center.getZ(), inland, previous, f,
                s.side - s.width / 2, s.side + s.width / 2, (x, z, along, side) -> {
                    if (!world.isChunkLoaded(x >> 4, z >> 4)) return;
                    int base = Math.max(sea - 1, world.getHighestBlockYAt(x, z, org.bukkit.HeightMap.OCEAN_FLOOR) + 1);
                    if (base == sea - 1 && !world.getBlockAt(x, base, z).getType().isAir()) base++;
                    int top = Math.min(world.getMaxHeight() - 1, (int)s.crest);
                    if (base <= top) columns.add(new Flood(x, z, base, top));
                });
        }
        // Cover the whole width before spending spare capacity on the higher crest.
        int budget = 2048;
        for (int layer = 0; layer <= 4 && budget > 0; layer++) {
            long delay = Surge.drainMillis(layer, type.waveSpeed, height(f));
            for (var c : columns) {
                if (c.base + layer > c.top) continue;
                if (layer > 0 && Math.floorMod(c.x * 31 + c.z * 17, 6) < layer + 1) continue;
                var block = world.getBlockAt(c.x, c.base + layer, c.z);
                if (!block.getType().isAir() || (layer > 0 && block.getRelative(0, -1, 0).getType() != Material.WATER)) continue;
                service.fluids().place(block, Material.WATER, 0, delay);
                if (--budget == 0) break;
            }
        }
    }

    /** Sweeps everything inside the wave inland. */
    private void sweep(double f) {
        double h = height(f), d = depth(h);
        if (h < 0.8) return;
        Location mid = center.clone().add(inland.x() * f, 0, inland.z() * f);
        mid.setY(sea + h / 2);
        double reach = type.radiusBlocks + d;
        for (Entity e : world.getNearbyEntities(mid, reach, h / 2 + 4, reach)) {
            if (!(e instanceof LivingEntity || e instanceof Item || e instanceof Vehicle) || e instanceof Display) continue;
            if (e instanceof Player p && (p.getGameMode() == GameMode.SPECTATOR || p.getGameMode() == GameMode.CREATIVE)) continue;
            Location l = e.getLocation();
            double along = (l.getX() - center.getX()) * inland.x() + (l.getZ() - center.getZ()) * inland.z();
            double side = (l.getX() - center.getX()) * across.x() + (l.getZ() - center.getZ()) * across.z();
            double behind = f - along;
            if (behind < -1 || behind > Math.max(f - previous, d) || Math.abs(side) > type.radiusBlocks) continue;
            Segment s = segments.get(Math.clamp((int) ((side + type.radiusBlocks) / type.segment), 0, segments.size() - 1));
            if (Double.isNaN(s.crest) || l.getY() > s.crest + 0.5) continue;
            double phase = Shapes.clamp01(behind / d);
            double push = type.push * (1 - 1.35 * Shapes.smoothstep(0.25, 1, phase));
            double lift = (l.getY() < s.crest - 1.5 ? 0.22 : 0.08) * (1 - phase);
            Vector v = e.getVelocity().multiply(0.35).add(new Vector(inland.x() * push, lift, inland.z() * push));
            e.setVelocity(v);
            e.setFireTicks(0);
            if (e instanceof LivingEntity le && hurt.add(e.getUniqueId())) {
                if (type.damage > 0) le.damage(type.damage);
                for (EffectSpec fxSpec : type.effects) fxSpec.apply(le, 100);
                if (le instanceof Player p) p.spawnParticle(Particle.BUBBLE, l.clone().add(0, 1, 0), 30, 0.6, 0.8, 0.6, 0.1);
            }
        }
    }

    @Override
    public void end() {
        super.end();
        if (fx() != null) for (Segment s : segments) fx().displays().remove(s.display);
        segments.forEach(s -> s.display = null);
        shownTo.clear();
    }
}
