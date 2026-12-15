package net.ucucraft.weather.events;

import java.util.*;
import java.util.logging.Logger;
import java.util.random.RandomGenerator;
import net.ucucraft.weather.WeatherService;
import net.ucucraft.weather.event.ActiveEvent;
import net.ucucraft.weather.event.EventType;
import net.ucucraft.weather.model.Belt;
import net.ucucraft.weather.world.WorldWeather;
import org.bukkit.Location;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.entity.Player;

/** Heat wave or cold snap: a temperature offset over a wide area around a player in an eligible belt. */
public final class TemperatureAnomaly extends ActiveEvent {
    public static final class Type extends EventType {
        final double offset, radiusBlocks;
        final Set<Belt> belts = EnumSet.noneOf(Belt.class);

        public Type(String key, ConfigurationSection c, Logger log) {
            super(key, c, log);
            offset = c.getDouble("temperature", key.contains("cold") ? -12 : 9);
            radiusBlocks = Math.max(32, c.getDouble("radius", 1500));
            for (String name : c.getStringList("belts")) {
                Belt b = Belt.fromKey(name);
                if (b == null) log.warning("events." + key + ": unknown belt " + name);
                else belts.add(b);
            }
        }

        @Override
        public double radius() {
            return radiusBlocks;
        }

        @Override
        public Target pickTarget(WeatherService service, WorldWeather world, RandomGenerator random) {
            var at = randomColumn(service, world, random, 32, l -> suitableAt(service, world, l));
            return at == null ? null : new Target(at);
        }

        @Override
        public boolean suitableAt(WeatherService service, WorldWeather world, Location at) {
            return belts.isEmpty() || belts.contains(service.climate().at(world.world, at.getBlockX(), at.getBlockY(), at.getBlockZ()).belt());
        }

        @Override
        public ActiveEvent create(WeatherService service, WorldWeather world, Target target, long durationTicks) {
            return new TemperatureAnomaly(this, service, world, target.center(), durationTicks);
        }
    }

    private final Type type;

    TemperatureAnomaly(Type type, WeatherService service, WorldWeather weather, Location center, long durationTicks) {
        super(type, service, weather, center, type.radiusBlocks, durationTicks);
        this.type = type;
    }

    @Override
    protected void update(int ticks) {}

    @Override
    protected Location soundSource(Player p) {
        return null;
    }

    @Override public void mapInfo(java.util.Map<String, Object> out) {
        out.put("degrees", type.offset);
    }

    @Override
    public double temperature(double x, double z) {
        return type.offset * falloff(x, z) * envelope();
    }
}
