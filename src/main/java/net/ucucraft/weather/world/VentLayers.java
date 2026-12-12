package net.ucucraft.weather.world;

import java.util.*;
import org.bukkit.Bukkit;
import org.bukkit.Chunk;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.block.Block;
import org.bukkit.block.data.Levelled;
import org.bukkit.persistence.PersistentDataType;

/** Store a crater's temporary lava by horizontal chunk slice, not a timer per lava block. */
final class VentLayers {
    private static final String PREFIX = "vent_";
    private record Slice(UUID world, int cx, int y, int cz) {
        static Slice of(Block b) {
            return new Slice(b.getWorld().getUID(), b.getX() >> 4, b.getY(), b.getZ() >> 4);
        }

        NamespacedKey key() { return new NamespacedKey("ucucraftweather", PREFIX + y); }
        Chunk loadedChunk() {
            var w = Bukkit.getWorld(world);
            return w != null && w.isChunkLoaded(cx, cz) ? w.getChunkAt(cx, cz) : null;
        }
    }

    private static final class Layer {
        final long owner;
        // First eight bytes store the eruption ID. Each following byte names the original air type.
        final byte[] cells;
        Layer(long owner) {
            this.owner = owner;
            cells = new byte[264];
            java.nio.ByteBuffer.wrap(cells).putLong(owner);
        }
        Layer(byte[] cells) {
            this.cells = cells;
            owner = java.nio.ByteBuffer.wrap(cells).getLong();
        }
    }

    private final Map<Slice, Layer> layers = new HashMap<>();
    private final Map<Long, NavigableMap<Integer, Set<Slice>>> levels = new HashMap<>();
    private final Set<Slice> dirty = new HashSet<>();
    private final Map<Long, Long> drainAt = new HashMap<>();

    private Layer track(Slice s, Layer layer) {
        levels.computeIfAbsent(layer.owner, k -> new TreeMap<>())
            .computeIfAbsent(s.y, k -> new LinkedHashSet<>()).add(s);
        return layer;
    }

    private int index(Block b) { return 8 + (b.getX() & 15) + ((b.getZ() & 15) << 4); }

    boolean remember(Block b, long owner, byte air) {
        Slice s = Slice.of(b);
        Layer layer = layers.computeIfAbsent(s, k -> track(k, new Layer(owner)));
        if (layer.owner != owner) return false;
        layer.cells[index(b)] = air;
        dirty.add(s);
        return true;
    }

    void fill(Block b, long owner) {
        byte air = switch (b.getType()) {
            case CAVE_AIR -> 2;
            case VOID_AIR -> 3;
            default -> 1;
        };
        if (!remember(b, owner, air)) return;
        Levelled data = (Levelled) Material.LAVA.createBlockData();
        data.setLevel(1);
        b.setBlockData(data, false);
    }

    boolean contains(Block b) {
        Layer layer = layers.get(Slice.of(b));
        return layer != null && layer.cells[index(b)] != 0;
    }

    boolean draining(UUID world) {
        for (long owner : drainAt.keySet()) {
            var stack = levels.get(owner);
            if (stack != null && stack.lastEntry().getValue().iterator().next().world.equals(world)) return true;
        }
        return false;
    }

    void release(Block b) {
        Slice s = Slice.of(b);
        Layer layer = layers.get(s);
        if (layer != null && layer.cells[index(b)] != 0) {
            layer.cells[index(b)] = 0;
            save(s, b.getChunk());
        }
    }

    private void save(Slice s, Chunk chunk) {
        chunk.getPersistentDataContainer().set(s.key(), PersistentDataType.BYTE_ARRAY, layers.get(s).cells);
    }

    void flush() {
        for (Slice s : dirty) {
            Chunk chunk = s.loadedChunk();
            if (chunk != null) save(s, chunk);
        }
        dirty.clear();
    }

    void resume(Chunk chunk, NamespacedKey key) {
        if (!key.getNamespace().equals("ucucraftweather") || !key.getKey().startsWith(PREFIX)) return;
        int y = Integer.parseInt(key.getKey().substring(PREFIX.length()));
        Slice s = new Slice(chunk.getWorld().getUID(), chunk.getX(), y, chunk.getZ());
        byte[] cells = chunk.getPersistentDataContainer().get(key, PersistentDataType.BYTE_ARRAY);
        if (cells != null && cells.length == 264) layers.computeIfAbsent(s, k -> track(k, new Layer(cells)));
    }

    void tick(Set<Long> active) {
        long now = System.currentTimeMillis();
        int budget = 8;
        for (var it = levels.entrySet().iterator(); it.hasNext() && budget > 0;) {
            var entry = it.next();
            long owner = entry.getKey();
            if (active.contains(owner) || now < drainAt.computeIfAbsent(owner, k -> now + 1500)) continue;
            var stack = entry.getValue();
            var highest = stack.lastEntry();
            var slices = highest.getValue().iterator();
            while (slices.hasNext() && budget-- > 0) {
                Slice s = slices.next();
                Chunk chunk = s.loadedChunk();
                // Unloaded chunks retain their records and resume on load.
                if (chunk != null) restore(chunk, s, layers.get(s).cells);
                layers.remove(s);
                slices.remove();
            }
            if (highest.getValue().isEmpty()) {
                stack.remove(highest.getKey());
                drainAt.put(owner, now + 250);
            }
            if (stack.isEmpty()) {
                it.remove();
                drainAt.remove(owner);
            }
        }
    }

    private void restore(Chunk chunk, Slice s, byte[] cells) {
        for (int i = 0; i < 256; i++) {
            byte air = cells[i + 8];
            if (air == 0) continue;
            Block b = chunk.getBlock(i & 15, s.y, i >> 4);
            if (b.getType() == Material.LAVA && b.getBlockData() instanceof Levelled level && level.getLevel() == 1)
                b.setType(air == 2 ? Material.CAVE_AIR : air == 3 ? Material.VOID_AIR : Material.AIR, false);
        }
        chunk.getPersistentDataContainer().remove(s.key());
    }
}
