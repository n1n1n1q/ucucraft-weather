package net.ucucraft.weather.events;

import java.util.*;
import java.util.logging.Logger;
import java.util.random.RandomGenerator;
import net.ucucraft.weather.WeatherService;
import net.ucucraft.weather.event.ActiveEvent;
import net.ucucraft.weather.event.EventType;
import net.ucucraft.weather.model.Belt;
import net.ucucraft.weather.util.Specs;
import net.ucucraft.weather.util.Specs.EffectSpec;
import net.ucucraft.weather.world.WorldWeather;
import org.bukkit.Color;
import org.bukkit.Location;
import org.bukkit.Particle;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.entity.Player;

/** Night-time ribbons of coloured light high above players in cold belts. Visual, optional buffs. */
public final class Aurora extends ActiveEvent {
    public static final class Type extends EventType {
        final double radiusBlocks;
        final double[] height;
        final Set<Belt> belts = EnumSet.noneOf(Belt.class);
        final List<Color> colors = new ArrayList<>();
        final List<EffectSpec> effects;

        public Type(String key, ConfigurationSection c, Logger log) {
            super(key, c, log);
            radiusBlocks = Math.max(64, c.getDouble("radius", 2000));
            height = Specs.range(c.get("height"), 40);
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

    Aurora(Type type, WeatherService service, WorldWeather weather, Location center, long durationTicks) {
        super(type, service, weather, center, type.radiusBlocks, durationTicks);
        this.type = type;
        for (Color c : type.colors) dust.add(new Particle.DustOptions(c, 4f));
    }

    @Override
    protected void update(int ticks) {
        if (age % 10 >= ticks) return;                       // every 10 ticks
        double t = age / 20.0, k = envelope();
        if (k < 0.05) return;
        int segments = (int) Math.round(14 * k);
        for (Player p : audience()) {
            Location l = p.getLocation();
            double base = l.getY() + (type.height[0] + type.height[1]) / 2;
            for (int ribbon = 0; ribbon < 2; ribbon++) {
                double zOff = -30 - ribbon * 18;                  // to the north of the player
                for (int i = 0; i < segments; i++) {
                    double x = l.getX() - 70 + i * (140.0 / Math.max(1, segments - 1));
                    double wave = Math.sin(i * 0.45 + t * 0.6 + ribbon) * 8;
                    double y = base + Math.sin(i * 0.3 - t * 0.4 + ribbon * 2) * 4;
                    var color = dust.get((i + ribbon + (int) (t / 3)) % dust.size());
                    p.spawnParticle(Particle.DUST, x, y, l.getZ() + zOff + wave, 6, 1.5, 3, 1.5, 0, color, true);
                }
            }
            if (age % 40 < ticks) p.spawnParticle(Particle.END_ROD, l.getX(), base + 4, l.getZ() - 40, 8, 50, 4, 10, 0.01, null, true);
        }
        if (!type.effects.isEmpty() && age % 40 < ticks)
            for (Player p : audience()) for (EffectSpec e : type.effects) e.apply(p, 100);
    }
}
