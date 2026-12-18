package net.ucucraft.weather.world;

import java.util.ArrayDeque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.function.BooleanSupplier;
import java.util.function.IntConsumer;
import org.bukkit.Chunk;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.plugin.Plugin;
import org.bukkit.scheduler.BukkitRunnable;

/** One horizontal BFS, then a vertical pass and exactly one lateral pass per level. */
public final class CraterLake extends BukkitRunnable {
    private record Column(int x, int z) {
        @Override public int hashCode() { return x * 73856093 ^ z * 19349663; }
    }
    private enum Phase { SCAN, RISE, EDGE }

    private final World world;
    private final DisasterFluids fluids;
    private final long owner;
    private final int top;
    private final BooleanSupplier erupting;
    private final IntConsumer surveyed;
    private final Map<Long, CompletableFuture<Chunk>> loading = new HashMap<>();
    private final Set<Long> missing = new HashSet<>();
    private final Set<Column> seen = new HashSet<>();
    private final ArrayDeque<Column> pending = new ArrayDeque<>();
    private final ArrayDeque<Column> next = new ArrayDeque<>();
    private final ArrayDeque<Column> edges = new ArrayDeque<>();
    private Phase phase = Phase.SCAN;
    private int y, pause;
    private boolean reachedTop;

    public CraterLake(Block seed, DisasterFluids fluids, long owner, int top, BooleanSupplier erupting, IntConsumer surveyed) {
        this.world = seed.getWorld();
        this.fluids = fluids;
        this.owner = owner;
        this.y = seed.getY();
        this.top = top;
        this.erupting = erupting;
        this.surveyed = surveyed;
        offer(pending, seed.getX(), seed.getZ());
    }

    public static void preview(Plugin plugin, Block seed, DisasterFluids fluids, IntConsumer surveyed) {
        new CraterLake(seed, fluids, 0, seed.getY(), () -> false, surveyed).runTaskTimer(plugin, 1, 1);
    }

    public boolean reachedTop() { return reachedTop; }

    /** Outermost cell of the completed top layer in the direction of a downhill stream. */
    public Location rim(double heading) {
        double dx = Math.cos(heading), dz = Math.sin(heading);
        Column best = next.getFirst();
        for (Column c : next) {
            if ((c.x - best.x) * dx + (c.z - best.z) * dz > 0) best = c;
        }
        return new Location(world, best.x, top, best.z);
    }

    private void offer(ArrayDeque<Column> queue, int x, int z) {
        Column c = new Column(x, z);
        if (seen.add(c)) queue.addLast(c);
    }

    private void neighbours(ArrayDeque<Column> queue, Column c) {
        offer(queue, c.x + 1, c.z);
        offer(queue, c.x - 1, c.z);
        offer(queue, c.x, c.z + 1);
        offer(queue, c.x, c.z - 1);
    }

    @Override public void run() {
        try {
            step();
        } catch (RuntimeException ex) {
            cancel();
            throw ex;
        } finally {
            fluids.vent.flush();
        }
    }

    private void step() {
        if (pause > 0) { pause--; return; }
        if (phase != Phase.SCAN && (!erupting.getAsBoolean() || fluids.vent.draining(world.getUID()))) return;

        // Spread large lakes over multiple ticks. Never advance past an unfinished level.
        int budget = phase == Phase.SCAN ? 8192 : 2048;
        int deferred = 0;
        while (budget-- > 0 && pending.size() > deferred) {
            Column c = pending.removeFirst();
            int cx = c.x >> 4, cz = c.z >> 4;
            if (!world.isChunkLoaded(cx, cz)) {
                // Wait for existing terrain across view-distance boundaries without generating chunks.
                long key = Chunk.getChunkKey(cx, cz);
                if (missing.contains(key)) continue;
                var request = loading.get(key);
                if (request == null && loading.size() < 8) {
                    request = world.getChunkAtAsync(cx, cz, false);
                    loading.put(key, request);
                }
                if (request == null || !request.isDone()) {
                    pending.addLast(c);
                    deferred++;
                    continue;
                }
                loading.remove(key);
                if (request.join() == null) { missing.add(key); continue; }
                if (!world.isChunkLoaded(cx, cz)) { pending.addLast(c); deferred++; continue; }
            } else if (!loading.isEmpty()) {
                loading.remove(Chunk.getChunkKey(cx, cz));
            }
            Block b = world.getBlockAt(c.x, y, c.z);
            if (phase == Phase.SCAN) {
                if (!fluids.naturalLava(b)) continue;
                neighbours(pending, c);
            } else {
                if (phase == Phase.RISE && b.getRelative(0, -1, 0).getType() != Material.LAVA) continue;
                if (!fluids.raiseLake(b, owner)) continue;
                // Only the vertical pass can add neighbours. Edge cells wait for the next Y.
                if (phase == Phase.RISE) neighbours(edges, c);
            }
            next.addLast(c);
        }
        if (!pending.isEmpty()) return;
        if (phase == Phase.SCAN) {
            surveyed.accept(next.size());
            if (owner == 0) { cancel(); return; }
        } else if (phase == Phase.RISE && !edges.isEmpty()) {
            phase = Phase.EDGE;
            pending.addAll(edges);
            edges.clear();
            return;
        }
        if (next.isEmpty() || y >= top) {
            reachedTop = !next.isEmpty() && y == top;
            cancel();
            return;
        }
        if (phase != Phase.SCAN) pause = 1;
        y++;
        phase = Phase.RISE;
        seen.clear();
        seen.addAll(next);
        pending.addAll(next);
        next.clear();
    }
}
