package net.ucucraft.weather.world;

import java.util.ArrayDeque;
import java.util.BitSet;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import net.ucucraft.weather.WeatherService;
import net.ucucraft.weather.model.Belt;
import org.bukkit.Bukkit;
import org.bukkit.Chunk;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.block.Block;
import org.bukkit.block.data.Levelled;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockFadeEvent;
import org.bukkit.event.block.BlockFormEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.world.ChunkLoadEvent;
import org.bukkit.persistence.PersistentDataType;

/** Only source water directly offshore may freeze. Remember the exact cells we own across unloads. */
public final class ShoreIce implements Listener {
    private static final NamespacedKey KEY = new NamespacedKey("ucucraftweather", "shore_ice");
    private record Tile(UUID world, int x, int z) {}
    private final ArrayDeque<Tile> pending = new ArrayDeque<>();
    private final java.util.Set<Tile> queued = new java.util.HashSet<>();
    private final WeatherService service;

    public ShoreIce(WeatherService service) { this.service = service; }

    public void resume(Chunk chunk) {
        if (!chunk.getPersistentDataContainer().has(KEY)) return;
        Tile tile = new Tile(chunk.getWorld().getUID(), chunk.getX(), chunk.getZ());
        if (queued.add(tile)) pending.addLast(tile);
    }

    public void tick() {
        int count = Math.min(8, pending.size());
        while (count-- > 0) {
            Tile tile = pending.removeFirst();
            queued.remove(tile);
            var world = Bukkit.getWorld(tile.world);
            if (world == null || !world.isChunkLoaded(tile.x, tile.z)) continue;
            Chunk chunk = world.getChunkAt(tile.x, tile.z);
            thaw(chunk, service.of(world));
            resume(chunk);
        }
        if (!service.settings().shoreIce) return;
        var random = ThreadLocalRandom.current();
        int budget = 128;
        var players = new java.util.ArrayList<>(Bukkit.getOnlinePlayers());
        java.util.Collections.shuffle(players);
        for (var player : players) {
            var w = service.of(player.getWorld());
            if (w == null || Math.abs(player.getY() - w.world.getSeaLevel()) > 32) continue;
            for (int i = 0; i < 16; i++) {
                if (--budget < 0) return;
                int x = player.getLocation().getBlockX() + random.nextInt(-24, 25);
                int z = player.getLocation().getBlockZ() + random.nextInt(-24, 25);
                if (w.world.isChunkLoaded(x >> 4, z >> 4)) freeze(w, x, z);
            }
        }
    }

    private void freeze(WorldWeather w, int x, int z) {
        int y = w.world.getSeaLevel() - 1;
        Block block = w.world.getBlockAt(x, y, z);
        if (block.getType() != Material.WATER || !(block.getBlockData() instanceof Levelled water)
                || water.getLevel() != 0 || w.world.getHighestBlockYAt(x, z) != y) return;
        Boolean shore = service.climate().shore(w.world, x, z, 36);
        if (shore == null) {
            String biome = block.getBiome().getKey().getKey();
            shore = biome.contains("beach") || biome.contains("shore");
        }
        if (!shore) return;
        Snapshot s = service.snapshot(w, block.getLocation(), false);
        if (s.local().belt().ordinal() > Belt.COOL_TEMPERATE.ordinal() || s.felt() > -3) return;
        var state = block.getState();
        state.setType(Material.ICE);
        var event = new BlockFormEvent(block, state);
        if (!event.callEvent() || state.getType() != Material.ICE || block.getType() != Material.WATER) return;
        if (!state.update(true, false)) return;
        Chunk chunk = block.getChunk();
        var bits = read(chunk);
        bits.set(index(block));
        save(chunk, bits);
        resume(chunk);
    }

    private void thaw(Chunk chunk, WorldWeather w) {
        var bits = read(chunk);
        if (bits.isEmpty()) { save(chunk, bits); return; }
        int y = chunk.getWorld().getSeaLevel() - 1;
        int start = ThreadLocalRandom.current().nextInt(256);
        int budget = 6;
        boolean changed = false;
        for (int k = 0; k < 256 && budget > 0; k++) {
            int i = (k + start) & 255;
            if (!bits.get(i)) continue;
            budget--;
            Block b = chunk.getBlock(i & 15, y, i >> 4);
            if (b.getType() == Material.ICE) {
                if (w != null && service.settings().shoreIce && service.snapshot(w, b.getLocation(), false).felt() < 2) continue;
                var state = b.getState();
                state.setType(Material.WATER);
                if (!new BlockFadeEvent(b, state).callEvent() || b.getType() != Material.ICE || !state.update(true, false)) continue;
            }
            bits.clear(i);
            changed = true;
        }
        if (changed) save(chunk, bits);
    }

    private static int index(Block b) { return (b.getX() & 15) + ((b.getZ() & 15) << 4); }
    private static BitSet read(Chunk chunk) {
        return BitSet.valueOf(chunk.getPersistentDataContainer().getOrDefault(KEY, PersistentDataType.BYTE_ARRAY, new byte[0]));
    }
    private static void save(Chunk chunk, BitSet bits) {
        var data = chunk.getPersistentDataContainer();
        if (bits.isEmpty()) data.remove(KEY);
        else data.set(KEY, PersistentDataType.BYTE_ARRAY, bits.toByteArray());
    }
    private void release(Block block) {
        if (block.getY() != block.getWorld().getSeaLevel() - 1) return;
        var bits = read(block.getChunk());
        if (!bits.get(index(block))) return;
        bits.clear(index(block));
        save(block.getChunk(), bits);
    }
    @EventHandler public void loaded(ChunkLoadEvent e) { resume(e.getChunk()); }
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void broken(BlockBreakEvent e) { release(e.getBlock()); }
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void placed(BlockPlaceEvent e) { release(e.getBlock()); }
}
