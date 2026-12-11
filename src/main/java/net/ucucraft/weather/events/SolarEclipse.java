package net.ucucraft.weather.events;

import java.util.*;
import java.util.concurrent.ThreadLocalRandom;
import java.util.logging.Logger;
import java.util.random.RandomGenerator;
import net.ucucraft.weather.WeatherService;
import net.ucucraft.weather.event.ActiveEvent;
import net.ucucraft.weather.event.EventManager;
import net.ucucraft.weather.event.EventType;
import net.ucucraft.weather.model.Shapes;
import net.ucucraft.weather.util.Specs;
import net.ucucraft.weather.util.Specs.EffectSpec;
import net.ucucraft.weather.world.WorldWeather;
import org.bukkit.Location;
import org.bukkit.NamespacedKey;
import org.bukkit.block.Block;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Monster;
import org.bukkit.entity.Player;
import org.bukkit.event.entity.CreatureSpawnEvent;

/**
 * World-wide, daytime only. Each player's sky is turned toward midnight (player time) and
 * back, hostile mobs appear near exposed players with buffs, and natural spawns are buffed.
 */
public final class SolarEclipse extends ActiveEvent {
    public static final class Type extends EventType {
        final long darkenTicks;
        final double temperature;
        final boolean mobs, buffNatural;
        final long mobInterval;
        final int perPlayer;
        final double[] distance;
        final List<EntityType> mobTypes = new ArrayList<>();
        final List<EffectSpec> effects;

        public Type(String key, ConfigurationSection c, Logger log) {
            super(key, c, log);
            darkenTicks = Math.max(20, Specs.duration(c, "darken", 20_000) / 50);
            temperature = c.getDouble("temperature", -4);
            mobs = c.getBoolean("mobs.enabled", true);
            buffNatural = c.getBoolean("mobs.buff-natural", true);
            mobInterval = Math.max(EventManager.TICK, Specs.duration(c, "mobs.interval", 20_000) / 50);
            perPlayer = Math.max(0, c.getInt("mobs.per-player", 2));
            distance = Specs.range(c.get("mobs.distance"), 24);
            for (String name : c.getStringList("mobs.types")) {
                try {
                    EntityType t = EntityType.valueOf(name.toUpperCase(Locale.ROOT));
                    if (t.isAlive() && t.isSpawnable()) mobTypes.add(t);
                    else log.warning("events." + key + ".mobs: " + name + " cannot be spawned");
                } catch (IllegalArgumentException e) {
                    log.warning("events." + key + ".mobs: unknown entity " + name);
                }
            }
            effects = effects("mobs.effects", log);
        }

        @Override
        public Target pickTarget(WeatherService service, WorldWeather world, RandomGenerator random) {
            long t = world.world.getTime();
            return t >= 1000 && t <= 9000 ? new Target(null) : null;     // morning to mid-afternoon
        }

        @Override
        public Target forcedTarget(WeatherService service, WorldWeather world, Location at) {
            return new Target(null);
        }

        @Override
        public ActiveEvent create(WeatherService service, WorldWeather world, Target target, long durationTicks) {
            return new SolarEclipse(this, service, world, durationTicks);
        }
    }

    private final Type type;
    private final Set<UUID> darkened = new HashSet<>();
    private final NamespacedKey mark;
    private long nextMobs;

    SolarEclipse(Type type, WeatherService service, WorldWeather weather, long durationTicks) {
        super(type, service, weather, null, 0, durationTicks);
        this.type = type;
        this.mark = new NamespacedKey("ucucraftweather", "eclipse_mob");
        this.nextMobs = type.darkenTicks;
    }

    /** 0..1 darkness: ramps over darkenTicks at both ends. */
    private double darkness() {
        double d = Math.min(type.darkenTicks, durationTicks / 2.0);
        return Math.min(Shapes.smoothstep(0, d, age), 1 - Shapes.smoothstep(durationTicks - d, durationTicks, age));
    }

    @Override
    protected void update(int ticks) {
        double k = darkness();
        long worldTime = world.getTime();
        long toMidnight = Math.floorMod(18000 - worldTime, 24000);
        long sky = worldTime + Math.round(toMidnight * k);
        for (Player p : world.getPlayers()) {
            p.setPlayerTime(sky, false);
            darkened.add(p.getUniqueId());
        }
        if (type.mobs && age >= nextMobs && k > 0.8) {
            nextMobs = age + type.mobInterval;
            spawnMobs();
        }
    }

    private void spawnMobs() {
        if (type.mobTypes.isEmpty() || type.perPlayer == 0) return;
        var random = ThreadLocalRandom.current();
        for (Player p : world.getPlayers()) {
            if (p.getGameMode() == org.bukkit.GameMode.SPECTATOR || p.getGameMode() == org.bukkit.GameMode.CREATIVE) continue;
            Location at = p.getLocation();
            if (at.getBlockY() < world.getHighestBlockYAt(at.getBlockX(), at.getBlockZ())) continue;
            for (int i = 0; i < type.perPlayer; i++) {
                double a = random.nextDouble(Math.PI * 2), d = Shapes.pick(random, type.distance);
                int x = at.getBlockX() + (int) Math.round(Math.cos(a) * d), z = at.getBlockZ() + (int) Math.round(Math.sin(a) * d);
                if (!world.isChunkLoaded(x >> 4, z >> 4)) continue;
                Block ground = world.getHighestBlockAt(x, z);
                if (!ground.getType().isSolid() || ground.isLiquid()) continue;
                Location spawn = ground.getLocation().add(0.5, 1, 0.5);
                EntityType t = type.mobTypes.get(random.nextInt(type.mobTypes.size()));
                world.spawnEntity(spawn, t, CreatureSpawnEvent.SpawnReason.CUSTOM, e -> {
                    if (e instanceof LivingEntity le) buff(le);
                    e.getPersistentDataContainer().set(mark, org.bukkit.persistence.PersistentDataType.BYTE, (byte) 1);
                });
            }
        }
    }

    private void buff(LivingEntity mob) {
        int ticks = (int) Math.min(Integer.MAX_VALUE, remainingTicks() + 200);
        for (EffectSpec e : type.effects) e.apply(mob, ticks);
    }

    @Override
    public void onCreatureSpawn(CreatureSpawnEvent event) {
        if (type.buffNatural && event.getEntity() instanceof Monster m
                && event.getSpawnReason() != CreatureSpawnEvent.SpawnReason.CUSTOM && darkness() > 0.5)
            buff(m);
    }

    @Override
    public double temperature(double x, double z) {
        return type.temperature * darkness();
    }

    @Override
    public void end() {
        super.end();
        for (UUID id : darkened) {
            Player p = org.bukkit.Bukkit.getPlayer(id);
            if (p != null) p.resetPlayerTime();
        }
    }
}
