package net.ucucraft.weather.events;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ThreadLocalRandom;
import java.util.logging.Logger;
import net.ucucraft.weather.event.EventManager;
import net.ucucraft.weather.model.Shapes;
import net.ucucraft.weather.util.Specs;
import net.ucucraft.weather.util.Specs.EffectSpec;
import org.bukkit.GameMode;
import org.bukkit.HeightMap;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.entity.Entity;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Monster;
import org.bukkit.entity.Player;
import org.bukkit.event.entity.CreatureSpawnEvent;
import org.bukkit.persistence.PersistentDataType;

/**
 * Extra hostile mobs of a sky event (eclipse, blood moon) around players: land mobs on the
 * surface, sea mobs in open water next to ships and swimmers. Each mob carries the event's tag.
 * A cap per player stops them piling up, and players deep underground are skipped.
 */
final class EventMobs {
    record Spec(boolean enabled, boolean buffNatural, long interval, int perPlayer, int cap, double[] distance,
                List<EntityType> land, List<EntityType> sea, List<EffectSpec> effects) {
        /** Reads {@code mobs.*} of an event section. */
        static Spec read(String key, ConfigurationSection c, List<EffectSpec> effects, Logger log) {
            return new Spec(c.getBoolean("mobs.enabled", true), c.getBoolean("mobs.buff-natural", true),
                Math.max(EventManager.TICK, Specs.duration(c, "mobs.interval", 20_000) / 50),
                Math.max(0, c.getInt("mobs.per-player", 2)), Math.max(0, c.getInt("mobs.cap", 8)),
                Specs.range(c.get("mobs.distance"), 24),
                types(key, c.getStringList("mobs.types"), log), types(key, c.getStringList("mobs.sea-types"), log), effects);
        }

        private static List<EntityType> types(String key, List<String> names, Logger log) {
            var out = new ArrayList<EntityType>();
            for (String name : names) {
                try {
                    EntityType t = EntityType.valueOf(name.toUpperCase(Locale.ROOT));
                    if (t.isAlive() && t.isSpawnable()) out.add(t);
                    else log.warning("events." + key + ".mobs: " + name + " cannot be spawned");
                } catch (IllegalArgumentException e) {
                    log.warning("events." + key + ".mobs: unknown entity " + name);
                }
            }
            return out;
        }
    }

    private final Spec spec;
    private final NamespacedKey mark;
    private final CreatureSpawnEvent.SpawnReason reason;
    private long next;

    /**
     * @param reason CUSTOM for mobs other plugins should leave alone unless they know the tag,
     *               NATURAL for mobs that should be treated like night spawns (variants, scaling)
     */
    EventMobs(Spec spec, NamespacedKey mark, CreatureSpawnEvent.SpawnReason reason, long firstAt) {
        this.spec = spec;
        this.mark = mark;
        this.reason = reason;
        this.next = firstAt;
    }

    boolean marked(Entity e) {
        return e.getPersistentDataContainer().has(mark, PersistentDataType.BYTE);
    }

    /** Spawns a wave when one is due. */
    void tick(World world, long age, int effectTicks) {
        if (!spec.enabled() || age < next) return;
        next = age + spec.interval();
        if (spec.perPlayer() == 0 || spec.cap() == 0 || (spec.land().isEmpty() && spec.sea().isEmpty())) return;
        var random = ThreadLocalRandom.current();
        for (Player p : world.getPlayers()) {
            if (p.getGameMode() == GameMode.SPECTATOR || p.getGameMode() == GameMode.CREATIVE) continue;
            Location at = p.getLocation();
            // Mobs come on the surface. Under a roof or a tree is fine; a deep cave is not.
            if (at.getBlockY() < world.getHighestBlockYAt(at.getBlockX(), at.getBlockZ(), HeightMap.OCEAN_FLOOR) - 12) continue;
            int room = spec.cap() - nearby(world, at);
            for (int i = 0; i < Math.min(room, spec.perPlayer()); i++) spawn(world, at, random, effectTicks);
        }
    }

    private int nearby(World world, Location at) {
        int n = 0;
        for (Entity e : world.getNearbyEntities(at, 48, 32, 48)) if (e instanceof LivingEntity && marked(e) && !e.isDead()) n++;
        return n;
    }

    private void spawn(World world, Location around, ThreadLocalRandom random, int effectTicks) {
        double a = random.nextDouble(Math.PI * 2), d = Shapes.pick(random, spec.distance());
        int x = around.getBlockX() + (int) Math.round(Math.cos(a) * d), z = around.getBlockZ() + (int) Math.round(Math.sin(a) * d);
        if (!world.isChunkLoaded(x >> 4, z >> 4)) return;
        Block top = world.getHighestBlockAt(x, z, HeightMap.MOTION_BLOCKING_NO_LEAVES);
        Location spawn;
        List<EntityType> pool;
        if (top.getType() == Material.WATER) {
            // Open water: sea mobs a block under the surface, so they swim up to the ship.
            if (spec.sea().isEmpty() || top.getRelative(0, -1, 0).getType() != Material.WATER) return;
            spawn = top.getLocation().add(0.5, -1, 0.5);
            pool = spec.sea();
        } else {
            if (spec.land().isEmpty() || top.isLiquid() || !top.getType().isSolid()) return;
            Block feet = top.getRelative(0, 1, 0), head = top.getRelative(0, 2, 0);
            if (!feet.isPassable() || feet.isLiquid() || !head.isPassable()) return;
            spawn = top.getLocation().add(0.5, 1, 0.5);
            pool = spec.land();
        }
        EntityType t = pool.get(random.nextInt(pool.size()));
        world.spawnEntity(spawn, t, reason, e -> {
            e.getPersistentDataContainer().set(mark, PersistentDataType.BYTE, (byte) 1);
            if (e instanceof LivingEntity le) buff(le, effectTicks);
        });
    }

    void buff(LivingEntity mob, int ticks) {
        for (EffectSpec e : spec.effects()) e.apply(mob, ticks);
    }

    /** Buffs a natural hostile spawn during the event (not our own, which already are). */
    void onSpawn(CreatureSpawnEvent event, int effectTicks) {
        if (spec.buffNatural() && event.getEntity() instanceof Monster m && !marked(m)
                && event.getSpawnReason() == CreatureSpawnEvent.SpawnReason.NATURAL)
            buff(m, effectTicks);
    }
}
