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
import net.ucucraft.weather.world.CraterLake;
import net.ucucraft.weather.world.DataStore;
import net.ucucraft.weather.world.FogChoice;
import net.ucucraft.weather.world.WorldWeather;
import org.bukkit.GameMode;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.entity.*;
import org.bukkit.util.Vector;
import org.joml.Vector3f;

/**
 * At a volcano (built-in list in events.yml, plus /climate volcano add): tremors and gas, then the
 * eruption. A blast, a towering ash plume over a jet of lava (pack models; particles without the
 * pack), lightning in the plume, magma bombs that arc out trailing fire and smoke and burst
 * where they land, ash fog, heat and lava flows that cool after the eruption.
 */
public final class VolcanicEruption extends ActiveEvent {
    public static final class Type extends EventType {
        final double shakeDistance, ashRadius, temperature, bombsPerSecond, bombDamage, bombDamageRadius, trigger, lightningPerMinute;
        final double[] bombSpeed;
        final long warningTicks;
        final boolean shake, fire;
        final float power, bombSize;
        final int flowLength, steps, streams;
        final long coolingDelay;
        final List<DataStore.Volcano> builtIn = new ArrayList<>();
        final Map<DataStore.Volcano, String> builtInWorld = new HashMap<>();
        final SoundSpec blast, bomb, lava, rumble;

        public Type(String key, ConfigurationSection c, Logger log) {
            super(key, c, log);
            shakeDistance = Math.max(0, c.getDouble("shake-distance", 240));
            ashRadius = Math.max(16, c.getDouble("ash-radius", 600));
            trigger = Math.max(16, c.getDouble("trigger-distance", 600));
            warningTicks = Specs.duration(c, "warning", 30_000) / 50;
            temperature = c.getDouble("temperature", 5);
            shake = c.getBoolean("shake", true);
            lightningPerMinute = Math.max(0, c.getDouble("plume-lightning-per-minute", 6));
            bombsPerSecond = Math.clamp(c.getDouble("bombs.per-second", 0.6), 0, 8);
            bombSpeed = Specs.range(c.get("bombs.speed"), 1.2);
            bombDamage = c.getDouble("bombs.damage", 6);
            bombDamageRadius = c.getDouble("bombs.damage-radius", 3);
            power = (float) Math.clamp(c.getDouble("bombs.explosion-power", 3), 0, 8);
            bombSize = (float) Math.clamp(c.getDouble("bombs.size", 2.6), 1, 6);
            steps = Math.clamp(c.getInt("lava.steps-per-update", 3), 1, 6);
            streams = Math.clamp(c.getInt("lava.streams", 12), 1, 24);
            flowLength = Math.clamp(c.getInt("lava.flow-length", 90), 4, 256);
            coolingDelay = Math.max(0, Specs.duration(c, "lava.cool-after", 60_000));
            fire = c.getBoolean("bombs.fire", false);
            for (Map<?, ?> m : c.getMapList("volcanoes"))
                if (m.get("x") instanceof Number x && m.get("z") instanceof Number z) {
                    var v = DataStore.Volcano.read(m, x.intValue(), z.intValue());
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
            // Any volcano, visited or not: an unvisited crater erupts if an earlier eruption surveyed it.
            var options = new ArrayList<>(volcanoes(service, world.world.getName()));
            while (!options.isEmpty()) {
                var target = crater(service, world.world, options.remove(random.nextInt(options.size())));
                if (target != null) return target;
            }
            return null;
        }

        @Override
        public boolean suitableAt(WeatherService service, WorldWeather world, Location at) {
            var volcanoes = volcanoes(service, world.world.getName());
            if (volcanoes.isEmpty()) return true;
            for (DataStore.Volcano v : volcanoes)
                if (Math.hypot(at.getX() - v.x(), at.getZ() - v.z()) <= trigger) return true;
            return false;
        }

        public Target nearbyTarget(WeatherService service, WorldWeather world, Location at) {
            for (var v : volcanoes(service, world.world.getName())) {
                if (Math.hypot(at.getX() - v.x(), at.getZ() - v.z()) > trigger) continue;
                Target target = crater(service, world.world, v);
                if (target != null) return target;
            }
            return null;
        }

        /** Forced: the nearest volcano within 1000 blocks with a usable lake at the saved bottom. */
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
            return best == null ? null : crater(service, world.world, best);
        }

        private static Target crater(WeatherService service, World w, DataStore.Volcano v) {
            int x = Objects.requireNonNullElse(v.lowerX(), v.x());
            int z = Objects.requireNonNullElse(v.lowerZ(), v.z());
            if (!w.isChunkLoaded(x >> 4, z >> 4)) {
                // The saved survey stands in for the unloaded crater; its lava waits for the chunks to load.
                if (v.lowerX() == null || v.lowerY() == null || v.lowerZ() == null || v.upperY() == null) return null;
                if (v.upperY() <= v.lowerY() || v.upperY() >= w.getMaxHeight() || v.lowerY() < w.getMinHeight()) return null;
                return new Target(new Location(w, v.x() + 0.5, v.upperY(), v.z() + 0.5), v);
            }
            int y = v.lowerY() == null ? w.getHighestBlockYAt(x, z) : v.lowerY();
            if (y < w.getMinHeight() || y >= w.getMaxHeight()) return null;
            Block seed = service.fluids().lakeSeed(w.getBlockAt(x, y, z));
            if (seed == null) return null;
            int bottom = seed.getY();
            Location center = v.upperY() == null ? outlet(w, x, bottom, z)
                : new Location(w, v.x() + 0.5, Math.min(v.upperY(), w.getMaxHeight() - 1), v.z() + 0.5);
            if (center.getBlockY() <= bottom || center.getBlockY() >= w.getMaxHeight()) return null;
            return new Target(center, new DataStore.Volcano(v.x(), v.z(), x, bottom, z, center.getBlockY()));
        }

        /** The lowest loaded spillway around a natural crater lake. */
        private static Location outlet(World world, int cx, int lake, int cz) {
            Location best = new Location(world, cx + 0.5, lake + 1, cz + 0.5);
            int lowestRim = Integer.MAX_VALUE;
            for (int i = 0; i < 16; i++) {
                double angle = i * Math.PI / 8;
                int rim = lake, rx = cx, rz = cz;
                for (int r = 2; ; r += 2) {
                    int x = cx + (int)Math.round(r * Math.cos(angle));
                    int z = cz + (int)Math.round(r * Math.sin(angle));
                    if (!world.isChunkLoaded(x >> 4, z >> 4)) break;
                    int ground = world.getHighestBlockYAt(x, z);
                    if (ground >= rim) { rim = ground; rx = x; rz = z; }
                    if (ground <= rim - 3) {
                        if (rim < lowestRim) {
                            lowestRim = rim;
                            best = new Location(world, rx + 0.5, rim + 1, rz + 0.5);
                        }
                        break;
                    }
                }
            }
            return best;
        }

        @Override
        public ActiveEvent create(WeatherService service, WorldWeather world, Target target, long durationTicks) {
            return new VolcanicEruption(this, service, world, target, durationTicks + warningTicks);
        }
    }

    private record Bomb(Location at, Vector velocity, BlockDisplay display) {}
    private final List<Bomb> bombs = new ArrayList<>();
    private final Type type;
    private final long lavaId = UUID.randomUUID().getLeastSignificantBits() | 1L;
    private final CraterLake lake;
    private final List<Flow> flows = new ArrayList<>();

    private static final class Flow {
        int x, y, z, distance;
        final double heading;
        Flow(Location at, double heading) {
            this.x = at.getBlockX();
            this.y = at.getBlockY();
            this.z = at.getBlockZ();
            this.heading = heading;
        }
    }

    private final List<ItemDisplay> plume = new ArrayList<>();
    private ItemDisplay jet;
    private final Set<UUID> shownTo = new HashSet<>();
    private double bombDebt, lightningDebt;
    private boolean blasted;

    VolcanicEruption(Type type, WeatherService service, WorldWeather weather, EventType.Target target, long durationTicks) {
        super(type, service, weather, target.center(), type.ashRadius, durationTicks);
        var vent = target.volcano();
        this.type = type;
        Block seed = world.getBlockAt(vent.lowerX(), vent.lowerY(), vent.lowerZ());
        lake = new CraterLake(seed, service.fluids(), lavaId, center.getBlockY(), () -> blasted,
            count -> fx().plugin().getLogger().info("Volcano lake at Y " + seed.getY() + ": " + count + " connected lava blocks"));
    }

    @Override
    public void start() {
        super.start();
        lake.runTaskTimer(fx().plugin(), 1, 1);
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
            service.fluids().eruption(lavaId, true);
            for (Player p : near) {
                sound(type.blast, p, center);
                p.spawnParticle(Particle.EXPLOSION_EMITTER, cx, cy + 2, cz, 3, 3, 2, 3, 0, null, true);
            }
        }
        for (Player p : near) {
            double d = p.getLocation().distance(center);
            if (type.shake && d < type.shakeDistance && random.nextDouble() < (erupting() ? 0.3 * act + 0.1 : 0.12))
                p.sendHurtAnimation(random.nextFloat() * 360);
            if (!erupting() && age % 80 < ticks) sound(type.rumble, p, center);
            if (d > type.ashRadius) continue;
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
            if (lake.reachedTop()) advanceFlows();
            bombDebt += type.bombsPerSecond * act * ticks / 20.0;
            while (bombDebt >= 1) {
                bombDebt--;
                launchBomb(random);
            }
            lightningDebt += type.lightningPerMinute * act * ticks / 1200.0;
            if (lightningDebt >= 1 && world.isChunkLoaded(center.getBlockX() >> 4, center.getBlockZ() >> 4)) {
                lightningDebt--;
                double a = random.nextDouble(Math.PI * 2), r = random.nextDouble(6, 30);
                Location bolt = center.clone().add(Math.cos(a) * r, random.nextDouble(20, 60), Math.sin(a) * r);
                if (world.isChunkLoaded(bolt.getBlockX() >> 4, bolt.getBlockZ() >> 4)) world.strikeLightningEffect(bolt);
            }
        }
        trackBombs(ticks);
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

    private void placeLava(int x, int y, int z) {
        if (y < world.getMinHeight() || y >= world.getMaxHeight() || !world.isChunkLoaded(x >> 4, z >> 4)) return;
        service.fluids().place(world.getBlockAt(x, y, z), Material.LAVA, lavaId, type.coolingDelay);
    }

    private void advanceFlows() {
        if (flows.isEmpty()) {
            for (int i = 0; i < type.streams; i++) {
                double heading = i * 2 * Math.PI / type.streams;
                flows.add(new Flow(lake.rim(heading), heading));
            }
        }
        for (int step = 0; step < type.steps; step++) for (Flow flow : flows) {
            if (flow.distance >= type.flowLength) continue;
            if (!world.isChunkLoaded(flow.x >> 4, flow.z >> 4)) continue;
            // Finish the vertical drop in this column before choosing the next downhill step.
            if (flow.distance > 0 && flow.y > world.getMinHeight()
                    && world.getBlockAt(flow.x, flow.y - 1, flow.z).getType().isAir()) {
                for (int i = 0; i < 4 && flow.y > world.getMinHeight(); i++) {
                    if (!world.getBlockAt(flow.x, flow.y - 1, flow.z).getType().isAir()) break;
                    placeLava(flow.x, --flow.y, flow.z);
                }
                continue;
            }
            int bestY = Integer.MAX_VALUE, bestX = flow.x, bestZ = flow.z;
            // Prefer the steepest of three outward paths. Straight ahead wins ties.
            for (int turn : new int[]{0, -1, 1}) {
                double a = flow.heading + turn * Math.PI / 4;
                int x = flow.x + (int) Math.round(Math.cos(a)), z = flow.z + (int) Math.round(Math.sin(a));
                if (!world.isChunkLoaded(x >> 4, z >> 4)) continue;
                int y = world.getHighestBlockYAt(x, z, org.bukkit.HeightMap.MOTION_BLOCKING) + 1;
                if (y < bestY) { bestY = y; bestX = x; bestZ = z; }
            }
            if (bestY > flow.y) continue;
            int bottom = Math.max(bestY, flow.y - 4);
            for (int y = bottom; y <= flow.y; y++) placeLava(bestX, y, bestZ);
            // Join diagonal steps at the upper lip so streams stay connected on a steep face.
            if (bestX != flow.x && bestZ != flow.z) {
                placeLava(flow.x, flow.y, bestZ);
                placeLava(bestX, flow.y, flow.z);
            }
            if (flow.distance % 5 == 0 && service.settings().particleDensity > 0)
                world.spawnParticle(Particle.LAVA, bestX + 0.5, bottom + 1, bestZ + 0.5, 3, 0.4, 0.2, 0.4, 0);
            flow.x = bestX;
            flow.z = bestZ;
            flow.distance++;
            flow.y = bottom;
        }
    }

    private void launchBomb(ThreadLocalRandom random) {
        if (!world.isChunkLoaded(center.getBlockX() >> 4, center.getBlockZ() >> 4)) return;
        Location at = center.clone().add(0, 4, 0);
        double a = random.nextDouble(Math.PI * 2), speed = Math.clamp(Shapes.pick(random, type.bombSpeed), 0.1, 4);
        BlockDisplay display = fx().displays().block(at, Material.MAGMA_BLOCK.createBlockData());
        display.setVisibleByDefault(true);
        display.setViewRange(12);
        display.setTeleportDuration(EventManager.TICK);
        Displays.transform(display, new Vector3f(-type.bombSize / 2), (float)a, 0, new Vector3f(type.bombSize), 0);
        bombs.add(new Bomb(at, new Vector(Math.cos(a) * speed * 1.4, speed + 0.6, Math.sin(a) * speed * 1.4), display));
    }

    private void trackBombs(int ticks) {
        for (var it = bombs.iterator(); it.hasNext();) {
            Bomb b = it.next();
            boolean finished = false;
            for (int i = 0; i < ticks && !finished; i++) {
                b.velocity.setY(b.velocity.getY() - 0.055);
                // Sub-block steps catch a cliff or a thin ridge even at launch speed.
                int steps = Math.max(1, (int)Math.ceil(b.velocity.length() * 2));
                Vector step = b.velocity.clone().multiply(1.0 / steps);
                for (int j = 0; j < steps; j++) {
                    b.at.add(step);
                    if (!world.isChunkLoaded(b.at.getBlockX() >> 4, b.at.getBlockZ() >> 4) || b.at.getY() < world.getMinHeight()) {
                        finished = true;
                        break;
                    }
                    if (b.at.getY() < world.getMaxHeight() && (b.at.getBlock().isLiquid() || !b.at.getBlock().isPassable())) {
                        burst(b.at);
                        finished = true;
                        break;
                    }
                }
            }
            if (finished) {
                fx().displays().remove(b.display);
                it.remove();
            } else {
                b.display.teleport(b.at);
                world.spawnParticle(Particle.FLAME, b.at, 10, 0.6, 0.6, 0.6, 0.02, null, true);
                world.spawnParticle(Particle.CAMPFIRE_COSY_SMOKE, b.at, 3, 0.4, 0.4, 0.4, 0.02, null, true);
            }
        }
    }

    private void burst(Location at) {
        if (at == null || !world.isChunkLoaded(at.getBlockX() >> 4, at.getBlockZ() >> 4)) return;
        if (!impactBlast(at, type.power, type.fire)) return;
        for (int dx = -1; dx <= 1; dx++)
            for (int dz = -1; dz <= 1; dz++) {
                int x = at.getBlockX() + dx, z = at.getBlockZ() + dz;
                if (!world.isChunkLoaded(x >> 4, z >> 4)) continue;
                int y = at.getBlockY();
                while (y > world.getMinHeight() && y > at.getBlockY() - 12 && world.getBlockAt(x, y - 1, z).getType().isAir()) y--;
                placeLava(x, y, z);
            }
        // Pumice and volcanic glass land clear of the lava the bomb leaves.
        double a = ThreadLocalRandom.current().nextDouble(Math.PI * 2);
        int sx = at.getBlockX() + (int) Math.round(Math.cos(a) * 4), sz = at.getBlockZ() + (int) Math.round(Math.sin(a) * 4);
        if (world.isChunkLoaded(sx >> 4, sz >> 4)) {
            var spot = world.getHighestBlockAt(sx, sz);
            if (!spot.isLiquid()) {
                var where = spot.getLocation().add(0.5, 1.2, 0.5);
                net.ucucraft.weather.player.Gear.eventDrop("pumice", "pumice", where);
                net.ucucraft.weather.player.Gear.eventDrop("obsidian-glass", "obsidian_glass", where);
            }
        }
        world.spawnParticle(Particle.EXPLOSION, at, 2, 0.4, 0.3, 0.4, 0, null, true);
        world.spawnParticle(Particle.LAVA, at, 14, 0.8, 0.4, 0.8, 0, null, true);
        world.spawnParticle(Particle.LARGE_SMOKE, at, 16, 0.8, 0.8, 0.8, 0.04, null, true);
        world.spawnParticle(Particle.FLAME, at, 20, 0.6, 0.4, 0.6, 0.08, null, true);
        for (Player p : world.getPlayers()) if (p.getLocation().distanceSquared(at) < type.ashRadius * type.ashRadius) sound(type.bomb, p, at);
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
        return eventFog(falloff(x, z) * activity());
    }

    @Override public double mapStrength() {
        return erupting() ? activity() : Shapes.smoothstep(0, type.warningTicks, age) * 0.4;
    }

    @Override public void mapInfo(Map<String, Object> out) {
        out.put("warning", type.warningTicks / 20.0);
        out.put("erupting", erupting());
    }

    @Override
    public void end() {
        lake.cancel();
        service.fluids().eruption(lavaId, false);
        super.end();
        for (Bomb b : bombs) fx().displays().remove(b.display);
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
