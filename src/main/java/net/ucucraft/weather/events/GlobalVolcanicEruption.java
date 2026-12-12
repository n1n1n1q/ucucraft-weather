package net.ucucraft.weather.events;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.concurrent.ThreadLocalRandom;
import java.util.logging.Logger;
import java.util.random.RandomGenerator;
import net.ucucraft.weather.WeatherService;
import net.ucucraft.weather.event.ActiveEvent;
import net.ucucraft.weather.event.EventManager;
import net.ucucraft.weather.event.EventType;
import net.ucucraft.weather.world.WorldWeather;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.entity.BlockDisplay;
import org.bukkit.entity.Player;
import org.bukkit.util.Transformation;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/** A rare world-wide volcanic rockfall that targets spots near active players. */
public final class GlobalVolcanicEruption extends ActiveEvent {
    public static final class Type extends EventType {
        final long warningTicks;
        final long[] interval;
        final float power;

        public Type(String key, ConfigurationSection config, Logger log) {
            super(key, config, log);
            warningTicks = net.ucucraft.weather.util.Specs.duration(config, "warning", 10_000) / 50;
            interval = net.ucucraft.weather.util.Specs.durationRange(config.get("rocks.interval"), 18_000);
            power = (float) Math.clamp(config.getDouble("rocks.explosion-power", 1.0), 0, 2);
        }

        @Override
        public Target pickTarget(WeatherService service, WorldWeather world, RandomGenerator random) {
            return world.world.getPlayers().isEmpty() ? null : new Target(null);
        }

        @Override
        public Target forcedTarget(WeatherService service, WorldWeather world, Location at) {
            return new Target(null);
        }

        @Override
        public ActiveEvent create(WeatherService service, WorldWeather world, Target target, long durationTicks) {
            return new GlobalVolcanicEruption(this, service, world, durationTicks);
        }
    }

    private static final class Rock {
        final Location from, to;
        final int flightTicks;
        final BlockDisplay display;
        int age;

        Rock(Location from, Location to, int flightTicks, BlockDisplay display) {
            this.from = from;
            this.to = to;
            this.flightTicks = flightTicks;
            this.display = display;
        }
    }

    private final Type type;
    private final List<Rock> rocks = new ArrayList<>();
    private long nextRock;

    private GlobalVolcanicEruption(Type type, WeatherService service, WorldWeather weather, long durationTicks) {
        super(type, service, weather, null, 0, durationTicks);
        this.type = type;
        nextRock = type.warningTicks;
    }

    @Override
    protected void update(int ticks) {
        if (age >= nextRock) {
            launchRock(ThreadLocalRandom.current());
            long lo = Math.max(1_000, type.interval[0]), hi = Math.max(lo, type.interval[1]);
            nextRock = age + (hi > lo ? ThreadLocalRandom.current().nextLong(lo, hi + 1) : lo) / 50;
        }

        Iterator<Rock> iterator = rocks.iterator();
        while (iterator.hasNext()) {
            Rock rock = iterator.next();
            rock.age += ticks;
            double progress = Math.min(1, rock.age / (double) rock.flightTicks);
            double arc = Math.sin(progress * Math.PI) * 5;
            Location at = rock.from.clone().add(
                (rock.to.getX() - rock.from.getX()) * progress,
                (rock.to.getY() - rock.from.getY()) * progress + arc,
                (rock.to.getZ() - rock.from.getZ()) * progress);
            rock.display.teleport(at);
            if (progress < 1) {
                world.spawnParticle(Particle.FLAME, at, 2, 0.12, 0.12, 0.12, 0.01, null, true);
                world.spawnParticle(Particle.SMOKE, at, 1, 0.1, 0.1, 0.1, 0.005, null, true);
                continue;
            }
            rock.display.remove();
            world.spawnParticle(Particle.EXPLOSION, rock.to, 1, 0.15, 0.15, 0.15, 0, null, true);
            world.spawnParticle(Particle.LAVA, rock.to, 6, 0.35, 0.2, 0.35, 0, null, true);
            world.playSound(rock.to, Sound.ENTITY_GENERIC_EXPLODE, 0.65f, 1.45f);
            impactBlast(rock.to, type.power, false);
            iterator.remove();
        }
    }

    private void launchRock(ThreadLocalRandom random) {
        List<Player> players = audience();
        if (players.isEmpty()) return;
        Player targetPlayer = players.get(random.nextInt(players.size()));
        Location player = targetPlayer.getLocation();
        double angle = random.nextDouble(Math.PI * 2), distance = random.nextDouble(10, 23);
        int x = player.getBlockX() + (int) Math.round(Math.cos(angle) * distance);
        int z = player.getBlockZ() + (int) Math.round(Math.sin(angle) * distance);
        if (!world.isChunkLoaded(x >> 4, z >> 4)) return;
        int y = world.getHighestBlockYAt(x, z) + 1;
        Location to = new Location(world, x + 0.5, y, z + 0.5);
        Location from = to.clone().add(random.nextDouble(-5, 5), random.nextDouble(26, 38), random.nextDouble(-5, 5));
        BlockDisplay display = world.spawn(from, BlockDisplay.class);
        display.setBlock(Material.MAGMA_BLOCK.createBlockData());
        display.setViewRange(2.5f);
        display.setTeleportDuration(EventManager.TICK);
        display.setTransformation(new Transformation(new Vector3f(-0.25f), new Quaternionf(),
            new Vector3f(0.5f), new Quaternionf()));
        rocks.add(new Rock(from, to, random.nextInt(35, 56), display));
    }

    @Override
    public void end() {
        super.end();
        rocks.forEach(rock -> rock.display.remove());
        rocks.clear();
    }
}
