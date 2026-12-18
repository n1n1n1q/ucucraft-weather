package net.ucucraft.weather.world;

import java.util.Comparator;
import java.util.PriorityQueue;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;
import org.bukkit.Bukkit;
import org.bukkit.Chunk;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.data.Levelled;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockFromToEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.block.FluidLevelChangeEvent;
import org.bukkit.event.player.PlayerBucketEmptyEvent;
import org.bukkit.event.world.ChunkLoadEvent;
import org.bukkit.persistence.PersistentDataType;

/** A fluid cell and its cleanup record are saved together in the owning chunk.
 * Events advance their own fronts. Vanilla flow would escape those fronts and their cleanup.
 */
public final class DisasterFluids implements Listener {
    private static final String PREFIX = "fluid_";
    private double lavaMultiplier = 1.75;

    public void lavaMultiplier(double multiplier) {
        lavaMultiplier = Math.clamp(multiplier, 1, 5);
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onLava(org.bukkit.event.entity.EntityDamageEvent event) {
        if (event.getCause() != org.bukkit.event.entity.EntityDamageEvent.DamageCause.LAVA || lavaMultiplier == 1) return;
        var entity = event.getEntity();
        var box = entity.getBoundingBox();
        World world = entity.getWorld();
        for (int x = (int)Math.floor(box.getMinX()); x < box.getMaxX(); x++)
            for (int z = (int)Math.floor(box.getMinZ()); z < box.getMaxZ(); z++) {
                if (!world.isChunkLoaded(x >> 4, z >> 4)) continue;
                for (int y = Math.max(world.getMinHeight(), (int)Math.floor(box.getMinY()));
                        y < Math.min(world.getMaxHeight(), box.getMaxY()); y++) {
                    Block block = world.getBlockAt(x, y, z);
                    if (block.getType() == Material.LAVA && managed(block)) {
                        event.setDamage(event.getDamage() * lavaMultiplier);
                        return;
                    }
                }
            }
    }

    private final Set<Long> erupting = new HashSet<>();
    private record Wake(Cell cell, long time) {}
    private final PriorityQueue<Wake> queue = new PriorityQueue<>(Comparator.comparingLong(Wake::time));
    private final Set<Cell> loaded = new HashSet<>();

    private record Cell(UUID world, int x, int y, int z) {
        NamespacedKey key() {
            return new NamespacedKey("ucucraftweather", PREFIX + (x & 15) + "_" + y + "_" + (z & 15));
        }
        static Cell of(Block b) {
            return new Cell(b.getWorld().getUID(), b.getX(), b.getY(), b.getZ());
        }
    }

    record Mark(long deadline, long owner, long delay, long originalAir, long draining) {
        static Mark read(long[] data) {
            return new Mark(data[0], data[1], data[2], data[3], data.length > 4 ? data[4] : 0);
        }
        long[] encode() { return new long[]{deadline, owner, delay, originalAir, draining}; }
        boolean lava() { return owner != 0; }
        Material fluid() { return lava() ? Material.LAVA : Material.WATER; }

        Mark afterEruption(boolean active, long now, int stagger) {
            if (!lava() || active) return this;
            if (draining == 0) return new Mark(now + 1500 + stagger, owner, delay, originalAir, 1);
            return this;
        }

        boolean due(long now) { return deadline != 0 && now >= deadline; }

        Material finish(int variation) {
            if (lava() && draining == 2)
                return originalAir == 1 ? Material.CAVE_AIR : originalAir == 2 ? Material.VOID_AIR : Material.AIR;
            if (lava()) return (variation & 3) == 0 ? Material.BLACKSTONE : Material.BASALT;
            return originalAir == 1 ? Material.CAVE_AIR : originalAir == 2 ? Material.VOID_AIR : Material.AIR;
        }
    }

    public void eruption(long id, boolean active) {
        if (active) erupting.add(id);
        else erupting.remove(id);
    }

    final VentLayers vent = new VentLayers();

    public boolean naturalLava(Block b) {
        return b.getType() == Material.LAVA && !managed(b);
    }

    boolean raiseLake(Block b, long owner) {
        if (b.getType().isAir()) {
            vent.fill(b, owner);
            return b.getType() == Material.LAVA;
        }
        if (b.getType() != Material.LAVA) return false;
        // A bomb can land ahead of the rising surface. Once engulfed, its deposit drains too.
        Cell cell = Cell.of(b);
        if (loaded.contains(cell)) {
            var pdc = b.getChunk().getPersistentDataContainer();
            long[] record = pdc.get(cell.key(), PersistentDataType.LONG_ARRAY);
            if (record != null) {
                Mark mark = Mark.read(record);
                if (mark.owner != owner) return false;
                if (!vent.remember(b, owner, (byte)(mark.originalAir + 1))) return false;
                pdc.remove(cell.key());
            }
        }
        return true;
    }

    /** Accept feet in the lake or one block above it. Never move the seed sideways. */
    public Block lakeSeed(Block feet) {
        if (naturalLava(feet)) return feet;
        if (feet.getY() <= feet.getWorld().getMinHeight()) return null;
        Block below = feet.getRelative(0, -1, 0);
        return naturalLava(below) ? below : null;
    }

    public void drainVents() {
        vent.tick(erupting);
    }

    public void place(Block block, Material fluid, long owner, long delayMillis) {
        if (!block.getType().isAir()) return;
        Cell cell = Cell.of(block);
        var pdc = block.getChunk().getPersistentDataContainer();
        // deadline, eruption id (zero for water), cooling delay, original air material
        long deadline = fluid == Material.WATER ? System.currentTimeMillis() + delayMillis : 0;
        long air = block.getType() == Material.CAVE_AIR ? 1 : block.getType() == Material.VOID_AIR ? 2 : 0;
        pdc.set(cell.key(), PersistentDataType.LONG_ARRAY, new Mark(deadline, owner, delayMillis, air, 0).encode());
        Levelled data = (Levelled) fluid.createBlockData();
        data.setLevel(1);
        block.setBlockData(data, false);
        enqueue(cell, deadline);
    }

    private void enqueue(Cell cell, long time) {
        if (loaded.add(cell)) queue.add(new Wake(cell, time));
    }

    public void resume(Chunk chunk) {
        for (NamespacedKey key : chunk.getPersistentDataContainer().getKeys()) {
            vent.resume(chunk, key);
            if (!key.getNamespace().equals("ucucraftweather") || !key.getKey().startsWith(PREFIX)) continue;
            String[] xyz = key.getKey().substring(PREFIX.length()).split("_");
            if (xyz.length != 3) continue;
            enqueue(new Cell(chunk.getWorld().getUID(), (chunk.getX() << 4) + Integer.parseInt(xyz[0]),
                Integer.parseInt(xyz[1]), (chunk.getZ() << 4) + Integer.parseInt(xyz[2])), 0);
        }
    }

    @EventHandler
    public void onLoad(ChunkLoadEvent e) {
        resume(e.getChunk());
    }

    /** Bound work even when several coasts or volcanoes are active. */
    public void tick() {
        long now = System.currentTimeMillis();
        int budget = 2048;
        while (budget-- > 0 && !queue.isEmpty() && queue.peek().time <= now) {
            Cell c = queue.remove().cell;
            loaded.remove(c);
            World world = Bukkit.getWorld(c.world);
            if (world == null || !world.isChunkLoaded(c.x >> 4, c.z >> 4)) continue;
            Block b = world.getBlockAt(c.x, c.y, c.z);
            var pdc = b.getChunk().getPersistentDataContainer();
            var key = c.key();
            long[] record = pdc.get(key, PersistentDataType.LONG_ARRAY);
            if (record == null) continue;
            Mark previous = Mark.read(record);
            if (b.getType() == previous.fluid() && b.getBlockData() instanceof Levelled level && level.getLevel() == 1) {
                Mark mark = previous.afterEruption(erupting.contains(previous.owner), now, Math.floorMod(c.hashCode(), 5000));
                if (mark != previous) pdc.set(key, PersistentDataType.LONG_ARRAY, mark.encode());
                if (!mark.due(now)) {
                    enqueue(c, mark.deadline == 0 ? now + 500 : mark.deadline);
                    continue;
                }
                if (mark.draining != 0) {
                    Block above = b.getRelative(0, 1, 0);
                    Cell upper = Cell.of(above);
                    long[] upperData = above.getChunk().getPersistentDataContainer().get(upper.key(), PersistentDataType.LONG_ARRAY);
                    if (upperData != null && Mark.read(upperData).owner == mark.owner && above.getType() == Material.LAVA) {
                        enqueue(c, now + 500);
                        continue;
                    }
                    b.setType(mark.finish(c.hashCode()), false);
                    pdc.remove(key);
                    continue;
                }
                b.setType(mark.finish(c.hashCode()), false);
            }
            pdc.remove(key);
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onFlow(BlockFromToEvent e) {
        if (managed(e.getBlock())) e.setCancelled(true);
    }

    @EventHandler(ignoreCancelled = true)
    public void onLevel(FluidLevelChangeEvent e) {
        if (managed(e.getBlock())) e.setCancelled(true);
    }

    private boolean managed(Block b) {
        Cell cell = Cell.of(b);
        return vent.contains(b) || loaded.contains(cell) && b.getChunk().getPersistentDataContainer().has(cell.key(), PersistentDataType.LONG_ARRAY);
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onBucket(PlayerBucketEmptyEvent e) {
        release(e.getBlock());
    }

    private void release(Block b) {
        vent.release(b);
        if (loaded.contains(Cell.of(b))) b.getChunk().getPersistentDataContainer().remove(Cell.of(b).key());
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onPlace(BlockPlaceEvent e) {
        release(e.getBlock());
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onBreak(BlockBreakEvent e) {
        release(e.getBlock());
    }
}
