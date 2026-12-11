package net.ucucraft.weather.events;

import java.util.*;
import java.util.logging.Logger;
import java.util.random.RandomGenerator;
import net.ucucraft.weather.WeatherService;
import net.ucucraft.weather.event.ActiveEvent;
import net.ucucraft.weather.event.EventType;
import net.ucucraft.weather.fx.PackBuilder;
import net.ucucraft.weather.fx.SkyFx;
import net.ucucraft.weather.model.Belt;
import net.ucucraft.weather.model.Shapes;
import net.ucucraft.weather.util.Specs;
import net.ucucraft.weather.util.Specs.EffectSpec;
import net.ucucraft.weather.world.WorldWeather;
import org.bukkit.Color;
import org.bukkit.Location;
import org.bukkit.Particle;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.entity.ItemDisplay;
import org.bukkit.entity.Player;
import org.joml.Vector3f;

/**
 * Night-time aurora over cold belts. The night sky turns deep green, the ground takes a green
 * glow and stars brighten (SkyFx). Players with the weather pack see tall animated curtains of
 * light arcing across the northern sky, swaying slowly; others see particle ribbons.
 */
public final class Aurora extends ActiveEvent {
    public static final class Type extends EventType {
        final double radiusBlocks, distance, width, tall;
        final double[] height;
        final int curtains;
        final Set<Belt> belts = EnumSet.noneOf(Belt.class);
        final List<Color> colors = new ArrayList<>();
        final List<EffectSpec> effects;

        public Type(String key, ConfigurationSection c, Logger log) {
            super(key, c, log);
            radiusBlocks = Math.max(64, c.getDouble("radius", 2000));
            height = Specs.range(c.get("height"), 50);
            curtains = Math.clamp(c.getInt("curtains.count", 6), 1, 12);
            distance = Math.clamp(c.getDouble("curtains.distance", 80), 30, 150);
            width = Math.max(10, c.getDouble("curtains.width", 64));
            tall = Math.max(10, c.getDouble("curtains.height", 46));
            for (String name : c.getStringList("belts")) {
                Belt b = Belt.fromKey(name);
                if (b != null) belts.add(b);
                else log.warning("events." + key + ": unknown belt " + name);
            }
            for (String hex : c.getStringList("colors")) colors.add(Specs.color(hex, "events." + key + ".colors", log));
            if (colors.isEmpty()) colors.add(Color.fromRGB(0x5CFFB0));
            effects = effects("effects", log);
        }

        @Override
        public double radius() {
            return radiusBlocks;
        }

        static boolean night(WorldWeather w) {
            long t = w.world.getTime();
            return t >= 13000 && t <= 22500;
        }

        @Override
        public Target pickTarget(WeatherService service, WorldWeather world, RandomGenerator random) {
            if (!night(world)) return null;
            for (Player p : world.world.getPlayers()) {
                Location l = p.getLocation();
                if (belts.isEmpty() || belts.contains(service.climate().at(world.world, l.getBlockX(), l.getBlockY(), l.getBlockZ()).belt()))
                    return new Target(l.clone());
            }
            return null;
        }

        @Override
        public ActiveEvent create(WeatherService service, WorldWeather world, Target target, long durationTicks) {
            return new Aurora(this, service, world, target.center(), durationTicks);
        }
    }

    private final Type type;
    private final List<Particle.DustOptions> dust = new ArrayList<>();
    private final Map<UUID, List<ItemDisplay>> curtains = new HashMap<>();

    Aurora(Type type, WeatherService service, WorldWeather weather, Location center, long durationTicks) {
        super(type, service, weather, center, type.radiusBlocks, durationTicks);
        this.type = type;
        for (Color c : type.colors) dust.add(new Particle.DustOptions(c, 4f));
    }

    /** 0..1 darkness of the sky: the aurora fades out toward dawn and dusk. */
    private double nightFactor() {
        long t = world.getTime();
        return Shapes.smoothstep(12800, 13800, t) * (1 - Shapes.smoothstep(22000, 23000, t));
    }

    private double strength(Player p) {
        Location l = p.getLocation();
        return covers(l.getX(), l.getZ()) ? envelope() * falloff(l.getX(), l.getZ()) * nightFactor() : 0;
    }

    @Override
    public SkyFx.Look sky(Player p) {
        double k = strength(p);
        return k > 0 ? new SkyFx.Look(SkyFx.Look.Kind.AURORA, k) : null;
    }

    @Override
    protected void update(int ticks) {
        var seen = new HashSet<UUID>();
        double t = age / 20.0;
        for (Player p : audience()) {
            double k = strength(p);
            if (k < 0.05) continue;
            if (fx() != null && pack(p)) {
                seen.add(p.getUniqueId());
                curtains(p, k, t, age % 40 < ticks);
            } else if (age % 10 < ticks) ribbons(p, k, t);
        }
        // Curtains of players who left, lost the pack or moved out of the aurora.
        for (var it = curtains.entrySet().iterator(); it.hasNext(); ) {
            var e = it.next();
            if (seen.contains(e.getKey())) continue;
            e.getValue().forEach(fx().displays()::remove);
            it.remove();
        }
        if (!type.effects.isEmpty() && age % 40 < ticks)
            for (Player p : audience()) if (strength(p) > 0.3) for (EffectSpec e : type.effects) e.apply(p, 100);
    }

    /** Keeps a player's curtains on them; every 2 s gives each a new sway, interpolated. */
    private void curtains(Player p, double k, double t, boolean sway) {
        Location at = p.getLocation().clone();
        at.setYaw(0);
        at.setPitch(0);
        List<ItemDisplay> list = curtains.get(p.getUniqueId());
        boolean fresh = list == null;
        if (fresh) {
            list = new ArrayList<>();
            for (int i = 0; i < type.curtains; i++) {
                ItemDisplay d = fx().displays().model(at, i % 3 == 1 ? PackBuilder.AURORA_VIOLET : PackBuilder.AURORA_GREEN);
                d.setTeleportDuration(5);
                d.setViewRange(8f);
                fx().displays().show(d, p);
                list.add(d);
            }
            curtains.put(p.getUniqueId(), list);
        }
        for (int i = 0; i < list.size(); i++) {
            ItemDisplay d = list.get(i);
            if (!d.isValid()) continue;
            if (!fresh) d.teleport(at);
            if (!fresh && !sway) continue;
            double span = Math.toRadians(120), phi = (list.size() == 1 ? 0 : -span / 2 + span * i / (list.size() - 1))
                + Math.toRadians(4) * Math.sin(t * 0.13 + i * 1.7);
            double r = type.distance * (1 + 0.08 * Math.sin(i * 2.3)), mid = (type.height[0] + type.height[1]) / 2;
            double h = mid + (type.height[1] - type.height[0]) / 2 * Math.sin(i * 1.3 + t * 0.07);
            double grow = Math.max(0.05, k) * (0.85 + 0.15 * Math.sin(t * 0.21 + i));
            var translation = new Vector3f((float) (Math.sin(phi) * r), (float) h, (float) (-Math.cos(phi) * r));
            var scale = new Vector3f((float) (type.width / 3), (float) (type.tall / 3 * grow), 1);
            net.ucucraft.weather.fx.Displays.transform(d, translation, (float) -phi, 0, scale, fresh ? 0 : 40);
        }
    }

    /** Fallback without the pack: two wavy dust ribbons to the north. */
    private void ribbons(Player p, double k, double t) {
        Location l = p.getLocation();
        double base = l.getY() + (type.height[0] + type.height[1]) / 2;
        int segments = (int) Math.round(14 * k);
        for (int ribbon = 0; ribbon < 2; ribbon++) {
            double zOff = -30 - ribbon * 18;
            for (int i = 0; i < segments; i++) {
                double x = l.getX() - 70 + i * (140.0 / Math.max(1, segments - 1));
                double wave = Math.sin(i * 0.45 + t * 0.6 + ribbon) * 8;
                double y = base + Math.sin(i * 0.3 - t * 0.4 + ribbon * 2) * 4;
                var color = dust.get((i + ribbon + (int) (t / 3)) % dust.size());
                p.spawnParticle(Particle.DUST, x, y, l.getZ() + zOff + wave, 6, 1.5, 3, 1.5, 0, color, true);
            }
        }
    }

    @Override
    protected org.bukkit.Location soundSource(Player p) {
        return null;                                    // all around: the sky is everywhere
    }

    @Override
    public void end() {
        super.end();
        if (fx() != null) for (var list : curtains.values()) list.forEach(fx().displays()::remove);
        curtains.clear();
    }
}
