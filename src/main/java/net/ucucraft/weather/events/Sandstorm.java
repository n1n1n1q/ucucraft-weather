package net.ucucraft.weather.events;

import java.util.*;
import java.util.logging.Logger;
import java.util.random.RandomGenerator;
import net.ucucraft.weather.WeatherService;
import net.ucucraft.weather.event.ActiveEvent;
import net.ucucraft.weather.event.EventType;
import net.ucucraft.weather.model.Shapes;
import net.ucucraft.weather.model.Vec;
import net.ucucraft.weather.util.Specs.EffectSpec;
import net.ucucraft.weather.world.FogChoice;
import net.ucucraft.weather.world.WorldWeather;
import org.bukkit.Location;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.entity.Player;

/** Thick sand haze and strong wind over a desert, slowing exposed players. */
public final class Sandstorm extends ActiveEvent {
    public static final class Type extends EventType {
        final double radiusBlocks, wind;
        final Set<String> regions, biomes;
        final List<EffectSpec> effects;

        public Type(String key, ConfigurationSection c, Logger log) {
            super(key, c, log);
            radiusBlocks = Math.max(32, c.getDouble("radius", 600));
            wind = c.getDouble("wind", 1.2);
            regions = Set.copyOf(c.getStringList("regions"));
            biomes = Set.copyOf(c.getStringList("biomes"));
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
                Location l = p.getLocation();
                String region = service.climate().at(world.world, l.getBlockX(), l.getBlockY(), l.getBlockZ()).region();
                if ((region != null && regions.contains(region)) || biomes.contains(l.getBlock().getBiome().getKey().toString()))
                    return new Target(l.clone());
            }
            return null;
        }

        @Override
        public ActiveEvent create(WeatherService service, WorldWeather world, Target target, long durationTicks) {
            return new Sandstorm(this, service, world, target.center(), durationTicks);
        }
    }

    private final Type type;

    Sandstorm(Type type, WeatherService service, WorldWeather weather, Location center, long durationTicks) {
        super(type, service, weather, center, type.radiusBlocks, durationTicks);
        this.type = type;
    }

    @Override
    protected void update(int ticks) {
        if (type.effects.isEmpty() || age % 20 >= ticks) return;
        for (Player p : audience()) {
            Location l = p.getLocation();
            if (falloff(l.getX(), l.getZ()) * envelope() < 0.5) continue;
            if (l.getBlockY() < world.getHighestBlockYAt(l.getBlockX(), l.getBlockZ())) continue;
            for (EffectSpec e : type.effects) e.apply(p, 60);
        }
    }

    @Override
    protected Location soundSource(Player p) {
        return null;                                    // the storm is all around
    }

    @Override
    public FogChoice fog(double x, double z) {
        return new FogChoice("sand", Shapes.clamp01(0.95 * falloff(x, z) * envelope()), "sandstorm");
    }

    @Override
    public Vec wind(double x, double z) {
        // Along the prevailing wind, strengthened.
        Vec base = weather.atmosphere.prevailing(x, z, weather.seconds);
        double len = base.length();
        Vec dir = len < 1e-6 ? new Vec(1, 0) : base.times(1 / len);
        return dir.times(type.wind * falloff(x, z) * envelope());
    }
}
