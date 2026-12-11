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
        final double offset, radiusBlocks, fogDensity;
        final String fogProfile;
        final Set<Belt> belts = EnumSet.noneOf(Belt.class);

        public Type(String key, ConfigurationSection c, Logger log) {
            super(key, c, log);
            offset = c.getDouble("temperature", key.contains("cold") ? -12 : 9);
            radiusBlocks = Math.max(32, c.getDouble("radius", 1500));
            fogProfile = c.getString("fog.profile");
            fogDensity = Math.clamp(c.getDouble("fog.density", 0), 0, 1);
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
            var players = new ArrayList<>(world.world.getPlayers());
            Collections.shuffle(players, new Random(random.nextLong()));
            for (Player p : players) {
                Location l = p.getLocation();
                Belt b = service.climate().at(world.world, l.getBlockX(), l.getBlockY(), l.getBlockZ()).belt();
                if (belts.isEmpty() || belts.contains(b)) return new Target(l.clone());
            }
            return null;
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

    /** Optional haze: heat shimmer for a heat wave, frost haze for a cold snap. */
    @Override
    public net.ucucraft.weather.world.FogChoice fog(double x, double z) {
        if (type.fogProfile == null || type.fogDensity <= 0) return null;
        return new net.ucucraft.weather.world.FogChoice(type.fogProfile, type.fogDensity * falloff(x, z) * envelope(), type.key);
    }

    @Override
    public double temperature(double x, double z) {
        return type.offset * falloff(x, z) * envelope();
    }
}
