package net.ucucraft.weather.events;

import java.util.*;
import java.util.concurrent.ThreadLocalRandom;
import java.util.logging.Logger;
import java.util.random.RandomGenerator;
import net.ucucraft.weather.WeatherService;
import net.ucucraft.weather.event.ActiveEvent;
import net.ucucraft.weather.event.EventManager;
import net.ucucraft.weather.event.EventType;
import net.ucucraft.weather.fx.Displays;
import net.ucucraft.weather.fx.PackBuilder;
import net.ucucraft.weather.model.Shapes;
import net.ucucraft.weather.util.Specs;
import net.ucucraft.weather.util.Specs.SoundSpec;
import net.ucucraft.weather.world.DataStore;
import net.ucucraft.weather.world.FogChoice;
import net.ucucraft.weather.world.WorldWeather;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.entity.*;
import org.bukkit.event.entity.EntityChangeBlockEvent;
import org.bukkit.util.Vector;
import org.joml.Vector3f;

/**
 * At a volcano (built-in list in events.yml, plus /uw volcano add): tremors and gas, then the
 * eruption. A blast, a towering ash plume over a jet of lava (pack models; particles without the
 * pack), lightning in the plume, magma bombs that arc out trailing fire and smoke and burst
 * where they land, ash fog darkening the sky for miles, and heat. Breaks no blocks.
 */
public final class VolcanicEruption extends ActiveEvent {
    public static final class Type extends EventType {
        final double radiusBlocks, ashRadius, temperature, bombsPerSecond, bombDamage, bombDamageRadius, trigger, lightningPerMinute;
        final double[] bombSpeed;
        final long warningTicks;
        final boolean shake, fire;
        final List<DataStore.Volcano> builtIn = new ArrayList<>();
        final Map<DataStore.Volcano, String> builtInWorld = new HashMap<>();
        final SoundSpec blast, bomb, lava, rumble;

        public Type(String key, ConfigurationSection c, Logger log) {
            super(key, c, log);
            radiusBlocks = Math.max(16, c.getDouble("radius", 120));
            ashRadius = Math.max(radiusBlocks, c.getDouble("ash-radius", 600));
            trigger = Math.max(radiusBlocks, c.getDouble("trigger-distance", 600));
            warningTicks = Specs.duration(c, "warning", 30_000) / 50;
            temperature = c.getDouble("temperature", 5);
            shake = c.getBoolean("shake", true);
            lightningPerMinute = Math.max(0, c.getDouble("plume-lightning-per-minute", 6));
            bombsPerSecond = Math.max(0, c.getDouble("bombs.per-second", 3));
            bombSpeed = Specs.range(c.get("bombs.speed"), 1.2);
            bombDamage = c.getDouble("bombs.damage", 6);
            bombDamageRadius = c.getDouble("bombs.damage-radius", 3);
            fire = c.getBoolean("bombs.fire", false);
            for (Map<?, ?> m : c.getMapList("volcanoes"))
                if (m.get("x") instanceof Number x && m.get("z") instanceof Number z) {
                    var v = new DataStore.Volcano(x.intValue(), z.intValue(), m.get("radius") instanceof Number r ? r.doubleValue() : 0);
                    builtIn.add(v);
                    builtInWorld.put(v, m.get("world") == null ? null : String.valueOf(m.get("world")));
                }
            blast = sound("blast", log);
            bomb = sound("bomb", log);
            lava = sound("lava", log);
            rumble = sound("rumble", log);
        }

        @Override
        public double radius() {
            return ashRadius;
        }

        /** Registered volcanoes of a world plus the built-in ones for it. */
        public List<DataStore.Volcano> volcanoes(WeatherService service, String world) {
            var out = new ArrayList<>(service.data().volcanoes(world));
            for (DataStore.Volcano v : builtIn) {
                String w = builtInWorld.get(v);
                if ((w == null || w.equals(world)) && out.stream().noneMatch(o -> Math.hypot(o.x() - v.x(), o.z() - v.z()) < 64)) out.add(v);
            }
            return out;
        }

        @Override
        public Target pickTarget(WeatherService service, WorldWeather world, RandomGenerator random) {
            var options = new ArrayList<DataStore.Volcano>();
            for (DataStore.Volcano v : volcanoes(service, world.world.getName()))
                for (Player p : world.world.getPlayers())
                    if (Math.hypot(p.getLocation().getX() - v.x(), p.getLocation().getZ() - v.z()) <= trigger) {
                        options.add(v);
                        break;
                    }
            if (options.isEmpty()) return null;
            DataStore.Volcano v = options.get(random.nextInt(options.size()));
            return new Target(crater(world, v));
        }

        /** Forced: the nearest volcano within 1000 blocks, else the given spot. */
        @Override
        public Target forcedTarget(WeatherService service, WorldWeather world, Location at) {
            DataStore.Volcano best = null;
            double bestD = 1000;
            for (DataStore.Volcano v : volcanoes(service, world.world.getName())) {
                double d = Math.hypot(at.getX() - v.x(), at.getZ() - v.z());
                if (d < bestD) {
                    bestD = d;
                    best = v;
                }
            }
            return new Target(best != null ? crater(world, best) : at.clone());
        }

        /**
         * The vent: the highest lava within the crater radius if its chunks are loaded (the lava
         * lake), else the surface at the registered point, else y 160.
         */
        static Location crater(WorldWeather world, DataStore.Volcano v) {
            var w = world.world;
            int r = (int) Math.max(8, Math.min(48, v.radius() > 0 ? v.radius() : 32));
            double sx = 0, sz = 0;
            int n = 0, top = Integer.MIN_VALUE;
            for (int dx = -r; dx <= r; dx += 4)
                for (int dz = -r; dz <= r; dz += 4) {
                    int x = v.x() + dx, z = v.z() + dz;
                    if (dx * dx + dz * dz > r * r || !w.isChunkLoaded(x >> 4, z >> 4)) continue;
                    var b = w.getHighestBlockAt(x, z);
                    if (b.getType() != Material.LAVA) continue;
                    if (b.getY() > top) {
                        top = b.getY();
                        sx = sz = n = 0;
                    }
                    if (b.getY() >= top - 1) {
                        sx += x;
                        sz += z;
                        n++;
                    }
                }
            if (n > 0) return new Location(w, sx / n + 0.5, top + 1, sz / n + 0.5);
            int y = w.isChunkLoaded(v.x() >> 4, v.z() >> 4) ? w.getHighestBlockYAt(v.x(), v.z()) + 1 : 160;
            return new Location(w, v.x() + 0.5, y, v.z() + 0.5);
        }

        @Override
        public ActiveEvent create(WeatherService service, WorldWeather world, Target target, long durationTicks) {
            return new VolcanicEruption(this, service, world, target.center(), durationTicks + warningTicks);
        }
    }

    /** A bomb in flight; exploded once it lands or vanishes. */
    private static final class Bomb {
        final FallingBlock entity;
        Location last;
        final long born;

        Bomb(FallingBlock entity, long born) {
            this.entity = entity;
            this.last = entity.getLocation();
            this.born = born;
        }
    }

    private final Type type;
    private final Map<UUID, Bomb> bombs = new HashMap<>();
    private final List<ItemDisplay> plume = new ArrayList<>();
    private ItemDisplay jet;
    private final Set<UUID> shownTo = new HashSet<>();
    private double bombDebt, lightningDebt;
    private boolean blasted;

    VolcanicEruption(Type type, WeatherService service, WorldWeather weather, Location crater, long durationTicks) {
        super(type, service, weather, crater, type.ashRadius, durationTicks);
        this.type = type;
    }

    private boolean erupting() {
        return age >= type.warningTicks;
    }

    /** 0..1 activity: builds over the first 20 s of the eruption, dies down at the end. */
    private double activity() {
        if (!erupting()) return 0;
        double since = age - type.warningTicks;
        return Shapes.smoothstep(0, 400, since) * (1 - Shapes.smoothstep(durationTicks - 400, durationTicks, age));
    }

    @Override
    protected void update(int ticks) {
        var random = ThreadLocalRandom.current();
        double cx = center.getX(), cy = center.getY(), cz = center.getZ(), act = activity();
        List<Player> near = audience();
        if (erupting() && !blasted) {
            blasted = true;
            for (Player p : near) {
                sound(type.blast, p, center);
                p.spawnParticle(Particle.EXPLOSION_EMITTER, cx, cy + 2, cz, 3, 3, 2, 3, 0, null, true);
            }
        }
        for (Player p : near) {
            double d = p.getLocation().distance(center);
            if (type.shake && d < type.radiusBlocks * 2 && random.nextDouble() < (erupting() ? 0.3 * act + 0.1 : 0.12))
                p.sendHurtAnimation(random.nextFloat() * 360);
            if (!erupting() && age % 80 < ticks) sound(type.rumble, p, center);
            if (d > 320) continue;
            if (!erupting()) {
                p.spawnParticle(Particle.CAMPFIRE_SIGNAL_SMOKE, cx, cy + 2, cz, 6, 3, 1, 3, 0.03, null, true);
                continue;
            }
            p.spawnParticle(Particle.CAMPFIRE_SIGNAL_SMOKE, cx, cy + 6, cz, (int) (14 * act) + 2, 5, 4, 5, 0.12, null, true);
            p.spawnParticle(Particle.LARGE_SMOKE, cx, cy + 25, cz, (int) (18 * act), 6, 12, 6, 0.06, null, true);
            p.spawnParticle(Particle.LAVA, cx, cy + 2, cz, (int) (14 * act), 2.5, 1.5, 2.5, 0, null, true);
            p.spawnParticle(Particle.FLAME, cx, cy + 3, cz, (int) (16 * act), 1.2, 5, 1.2, 0.25, null, true);
            if (!pack(p)) p.spawnParticle(Particle.FLAME, cx, cy + 10, cz, (int) (12 * act), 0.8, 8, 0.8, 0.05, null, true);
            if (age % 50 < ticks) sound(type.lava, p, center);
        }
        if (erupting()) {
            models(near, act);
            bombDebt += type.bombsPerSecond * act * ticks / 20.0;
            while (bombDebt >= 1) {
                bombDebt--;
                launchBomb(random);
            }
            lightningDebt += type.lightningPerMinute * act * ticks / 1200.0;
            if (lightningDebt >= 1 && world.isChunkLoaded(center.getBlockX() >> 4, center.getBlockZ() >> 4)) {
                lightningDebt--;
                double a = random.nextDouble(Math.PI * 2), r = random.nextDouble(6, 30);
                world.strikeLightningEffect(center.clone().add(Math.cos(a) * r, random.nextDouble(20, 60), Math.sin(a) * r));
            }
        }
        trackBombs();
    }

    /** The plume (stacked billboard clouds) and the lava jet, for players with the pack. */
    private void models(List<Player> near, double act) {
        var fx = fx();
        if (fx == null || !world.isChunkLoaded(center.getBlockX() >> 4, center.getBlockZ() >> 4)) return;
        if (jet == null) {
            jet = fx.displays().model(center, PackBuilder.LAVA_JET);
            for (int i = 0; i < 5; i++) {
                ItemDisplay d = fx.displays().model(center, PackBuilder.PLUME);
                d.setBillboard(Display.Billboard.CENTER);
                d.setViewRange(16f);
                plume.add(d);
            }
            jet.setViewRange(8f);
        }
        for (Player p : near) {
            boolean wants = pack(p) && p.getLocation().distanceSquared(center) < 600 * 600;
            boolean shown = shownTo.contains(p.getUniqueId());
            if (wants && !shown) {
                fx.displays().show(jet, p);
                plume.forEach(d -> fx.displays().show(d, p));
                shownTo.add(p.getUniqueId());
            } else if (!wants && shown) {
                fx.displays().hide(jet, p);
                plume.forEach(d -> fx.displays().hide(d, p));
                shownTo.remove(p.getUniqueId());
            }
        }
        if (age % 20 >= EventManager.TICK) return;
        double t = age / 20.0, pulse = 0.8 + 0.2 * Math.sin(t * 2.1);
        float jetH = (float) (12 * act * pulse);
        Displays.transform(jet, new Vector3f(0, jetH * 1.5f - 1, 0), (float) (t * 0.3), 0, new Vector3f(2.2f, jetH, 2.2f), 20);
        for (int i = 0; i < plume.size(); i++) {
            double rise = 18 + i * 26 + 6 * Math.sin(t * 0.2 + i), size = (16 + i * 14) * (0.5 + 0.5 * act);
            double drift = i * 4 * Math.sin(t * 0.05);
            Displays.transform(plume.get(i), new Vector3f((float) drift, (float) (rise * (0.4 + 0.6 * act)), (float) (drift * 0.6)),
                0, 0, new Vector3f((float) (size / 3), (float) (size / 3), 1), 20);
        }
    }

    private void launchBomb(ThreadLocalRandom random) {
        if (!world.isChunkLoaded(center.getBlockX() >> 4, center.getBlockZ() >> 4)) return;
        Location at = center.clone().add(random.nextDouble(-1.5, 1.5), 3, random.nextDouble(-1.5, 1.5));
        FallingBlock bomb = world.spawn(at, FallingBlock.class, fb -> {
            fb.setBlockData(Material.MAGMA_BLOCK.createBlockData());
            fb.setDropItem(false);
            fb.setHurtEntities(false);
            fb.setPersistent(false);
        });
        double a = random.nextDouble(Math.PI * 2), speed = Shapes.pick(random, type.bombSpeed);
        bomb.setVelocity(new Vector(Math.cos(a) * speed * 0.55, speed, Math.sin(a) * speed * 0.55));
        bombs.put(bomb.getUniqueId(), new Bomb(bomb, age));
    }

    /** Fire and smoke trails; bombs that vanished without landing (on a slab, in water) burst where last seen. */
    private void trackBombs() {
        var viewers = world.getPlayers().stream().filter(p -> p.getLocation().distanceSquared(center) < 300 * 300).toList();
        for (var it = bombs.values().iterator(); it.hasNext(); ) {
            Bomb b = it.next();
            if (!b.entity.isValid() || age - b.born > 400) {
                it.remove();
                b.entity.remove();
                burst(b.last);
                continue;
            }
            b.last = b.entity.getLocation();
            for (Player p : viewers) {
                p.spawnParticle(Particle.FLAME, b.last, 4, 0.2, 0.2, 0.2, 0.01, null, true);
                p.spawnParticle(Particle.LARGE_SMOKE, b.last, 2, 0.15, 0.15, 0.15, 0.01, null, true);
            }
        }
    }

    @Override
    public void onEntityChangeBlock(EntityChangeBlockEvent event) {
        Bomb b = bombs.remove(event.getEntity().getUniqueId());
        if (b == null) return;
        event.setCancelled(true);
        event.getEntity().remove();
        burst(event.getBlock().getLocation().add(0.5, 0.5, 0.5));
        if (type.fire) {
            var block = event.getBlock();
            if (block.getType().isAir() && block.getRelative(0, -1, 0).getType().isSolid()) block.setType(Material.FIRE);
        }
    }

    private void burst(Location at) {
        if (at == null || !world.isChunkLoaded(at.getBlockX() >> 4, at.getBlockZ() >> 4)) return;
        world.spawnParticle(Particle.EXPLOSION, at, 2, 0.4, 0.3, 0.4, 0, null, true);
        world.spawnParticle(Particle.LAVA, at, 14, 0.8, 0.4, 0.8, 0, null, true);
        world.spawnParticle(Particle.LARGE_SMOKE, at, 16, 0.8, 0.8, 0.8, 0.04, null, true);
        world.spawnParticle(Particle.FLAME, at, 20, 0.6, 0.4, 0.6, 0.08, null, true);
        for (Player p : world.getPlayers()) if (p.getLocation().distanceSquared(at) < 160 * 160) sound(type.bomb, p, at);
        if (type.bombDamage > 0)
            for (Entity n : world.getNearbyEntities(at, type.bombDamageRadius, type.bombDamageRadius, type.bombDamageRadius))
                if (n instanceof LivingEntity le && !(n instanceof Player p && (p.getGameMode() == GameMode.CREATIVE || p.getGameMode() == GameMode.SPECTATOR))) {
                    le.damage(type.bombDamage);
                    le.setFireTicks(Math.max(le.getFireTicks(), 60));
                }
    }

    @Override
    public double temperature(double x, double z) {
        return type.temperature * falloff(x, z) * activity();
    }

    @Override
    public FogChoice fog(double x, double z) {
        if (!erupting()) return null;
        return new FogChoice("ash", Shapes.clamp01(0.95 * falloff(x, z) * activity()), "eruption");
    }

    @Override
    public void end() {
        super.end();
        for (Bomb b : bombs.values()) b.entity.remove();
        bombs.clear();
        if (fx() != null) {
            fx().displays().remove(jet);
            plume.forEach(fx().displays()::remove);
        }
        jet = null;
        plume.clear();
        shownTo.clear();
    }
}
