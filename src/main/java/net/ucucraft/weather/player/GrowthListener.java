package net.ucucraft.weather.player;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ThreadLocalRandom;
import net.ucucraft.weather.Settings;
import net.ucucraft.weather.WeatherService;
import net.ucucraft.weather.model.GrowthCurve;
import net.ucucraft.weather.model.Greenhouse;
import net.ucucraft.weather.model.Greenhouse.Cell;
import net.ucucraft.weather.world.WorldWeather;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.data.Directional;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.block.BlockDispenseEvent;
import org.bukkit.event.block.BlockFertilizeEvent;
import org.bukkit.event.block.BlockGrowEvent;
import org.bukkit.event.block.BlockSpreadEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.world.StructureGrowEvent;

/**
 * Temperature controls plant growth and bone meal. A growth tick passes with the plant's
 * growth factor at the block's temperature (greenhouses count: a roof pulls the air toward
 * the shelter temperature). Saplings use f/(2−f) per tree attempt, since their stage step is
 * not evented. Bone meal succeeds with the factor, decided once per use. Temperatures are
 * cached per chunk, exposure and depth for growth-cache-seconds.
 */
public final class GrowthListener implements Listener {
    private static final int REACH_XZ = 8, REACH_Y = 32;

    private final WeatherService service;
    private record Key(java.util.UUID world, int chunkX, int chunkZ, boolean exposed, boolean deep, long day) {}

    private final Map<Key, double[]> cache = new HashMap<>();
    private final List<long[]> bonemeal = new ArrayList<>();
    private World bonemealWorld;

    public GrowthListener(WeatherService service) {
        this.service = service;
    }

    public void clearCache() {
        cache.clear();
    }

    /** Growth factor 0..1 for a block type at a block, or 1 if not ruled. */
    public double factor(Material type, Block block) {
        Settings.Growth g = service.settings().growth;
        if (!g.enabled()) return 1;
        WorldWeather w = service.of(block.getWorld());
        if (w == null) return 1;
        GrowthCurve curve = g.curve(type);
        if (curve == null) return 1;
        return curve.factor(temperature(w, block));
    }

    public boolean greenhouse(Block block) {
        if (!service.settings().greenhouses) return false;
        World world = block.getWorld();
        return Greenhouse.enclosed((dx, dy, dz) -> {
            int x = block.getX() + dx, y = block.getY() + dy, z = block.getZ() + dz;
            if (y >= world.getMaxHeight() || !world.isChunkLoaded(x >> 4, z >> 4)) return Cell.UNKNOWN;
            Block b = world.getBlockAt(x, y, z);
            Material material = b.getType();
            if (material == Material.GLASS || material.name().endsWith("_STAINED_GLASS")) return Cell.GLASS;
            if (material.name().endsWith("_DOOR") && b.getBlockData() instanceof org.bukkit.block.data.Openable door)
                return door.isOpen() ? Cell.OPEN : Cell.WALL;
            return material.isOccluding() || material.name().endsWith("GLASS_PANE") ? Cell.WALL : Cell.OPEN;
        });
    }

    private double temperature(WorldWeather w, Block block) {
        boolean exposed = block.getY() >= block.getWorld().getHighestBlockYAt(block.getX(), block.getZ());
        // Enclosures are block-specific. A neighbouring shed must never inherit the greenhouse bonus.
        if (!exposed && greenhouse(block)) return Greenhouse.temperature(service.temperature(w, block));
        var key = new Key(w.world.getUID(), block.getX() >> 4, block.getZ() >> 4, exposed, block.getY() < 40, w.date(service.settings().calendar).day());
        long now = System.currentTimeMillis();
        double[] hit = cache.get(key);
        if (hit != null && now - (long) hit[1] < service.settings().performance.growthCacheMillis()) return hit[0];
        double t = service.temperature(w, block);
        cache.put(key, new double[]{t, now});
        if (cache.size() > 20_000) cache.entrySet().removeIf(e -> now - (long) e.getValue()[1] > service.settings().performance.growthCacheMillis());
        return t;
    }

    // Bone meal context: its grow events are decided by the fertilize event.

    @EventHandler(priority = EventPriority.LOWEST)
    public void onInteract(PlayerInteractEvent event) {
        if (event.getAction() == Action.RIGHT_CLICK_BLOCK && event.getClickedBlock() != null
                && event.getItem() != null && event.getItem().getType() == Material.BONE_MEAL)
            mark(event.getClickedBlock());
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onDispense(BlockDispenseEvent event) {
        if (event.getItem().getType() == Material.BONE_MEAL && event.getBlock().getBlockData() instanceof Directional d)
            mark(event.getBlock().getRelative(d.getFacing()));
    }

    private void mark(Block block) {
        long tick = Bukkit.getCurrentTick();
        bonemeal.removeIf(m -> m[0] != tick);
        if (!block.getWorld().equals(bonemealWorld)) bonemeal.clear();
        bonemealWorld = block.getWorld();
        bonemeal.add(new long[]{tick, block.getX(), block.getY(), block.getZ()});
    }

    private boolean fromBonemeal(Block block) {
        if (bonemeal.isEmpty() || !block.getWorld().equals(bonemealWorld)) return false;
        long tick = Bukkit.getCurrentTick();
        for (long[] m : bonemeal)
            if (m[0] == tick && Math.abs(block.getX() - m[1]) <= REACH_XZ && Math.abs(block.getY() - m[2]) <= REACH_Y
                    && Math.abs(block.getZ() - m[3]) <= REACH_XZ) return true;
        return false;
    }

    // Growth

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onGrow(BlockGrowEvent event) {
        Block b = event.getBlock();
        if (fromBonemeal(b)) return;
        Material type = event.getNewState().getType();
        if (!service.settings().growth.curves().containsKey(type)) type = b.getType().isAir() ? type : b.getType();
        if (denied(factor(type, b))) event.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onSpread(BlockSpreadEvent event) {
        // Spreading is ruled only for listed plants (kelp, bamboo, vines): grass, fire and the like are left alone.
        Material type = event.getNewState().getType();
        if (!service.settings().growth.curves().containsKey(type)) type = event.getSource().getType();
        if (!service.settings().growth.curves().containsKey(type) || fromBonemeal(event.getBlock())) return;
        if (denied(factor(type, event.getBlock()))) event.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onTree(StructureGrowEvent event) {
        Block at = event.getLocation().getBlock();
        if (event.isFromBonemeal() || fromBonemeal(at)) return;
        double f = factor(at.getType(), at);
        if (denied(f >= 1 ? 1 : f / (2 - f))) event.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onFertilize(BlockFertilizeEvent event) {
        Block b = event.getBlock();
        if (b.getType() == Material.GRASS_BLOCK || b.getType() == Material.MOSS_BLOCK) return;
        if (denied(factor(b.getType(), b))) event.setCancelled(true);
    }

    private static boolean denied(double factor) {
        return factor < 1 && ThreadLocalRandom.current().nextDouble() >= factor;
    }
}
