package net.ucucraft.weather.worldevents.events.endstone;

import net.ucucraft.items.api.EnderstoneOres;
import net.ucucraft.weather.worldevents.events.endstone.backup.ChunkBackup;
import org.bukkit.Material;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.entity.ItemDisplay;
import org.bukkit.plugin.Plugin;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.random.RandomGenerator;

final class OreDeposits {
    record Budget(Material material, int low, int high) {}
    record Site(int x, int y, int z) {}
    private OreDeposits() {}

    static List<Budget> budgets(ConfigurationSection settings) {
        List<Budget> budgets = new ArrayList<>();
        for (var standard : List.of(new Budget(Material.DIAMOND_ORE, 4, 5), new Budget(Material.GOLD_ORE, 12, 16),
                new Budget(Material.IRON_ORE, 24, 32), new Budget(Material.REDSTONE_ORE, 10, 14),
                new Budget(Material.COAL_ORE, 18, 24))) {
            String key = standard.material().getKey().getKey().replace("_ore", "");
            List<Integer> count = settings.getIntegerList("ores." + key);
            if (count.size() != 2) budgets.add(standard);
            else {
                int low = Math.clamp(count.getFirst(), 0, 1024);
                budgets.add(new Budget(standard.material(), low, Math.clamp(count.getLast(), low, 1024)));
            }
        }
        return List.copyOf(budgets);
    }

    /** One backed-up surface position per converted column, shuffled once for the whole event. */
    static List<Site> sites(List<ChunkBackup> chunks, RandomGenerator random) {
        List<Site> sites = new ArrayList<>();
        for (ChunkBackup chunk : chunks) {
            int[] tops = new int[256];
            Arrays.fill(tops, -1);
            for (int packed : chunk.positions()) {
                int column = packed >>> 16;
                tops[column] = Math.max(tops[column], packed & 0xffff);
            }
            for (int col = 0; col < tops.length; col++) {
                if (tops[col] >= 0) sites.add(new Site(chunk.chunkX() * 16 + (col >>> 4),
                        chunk.minY() + tops[col], chunk.chunkZ() * 16 + (col & 15)));
            }
        }
        Collections.shuffle(sites, random);
        return sites;
    }

    static List<ItemDisplay> place(Plugin plugin, BlightRun run, List<Site> sites, RandomGenerator random) {
        List<ItemDisplay> displays = new ArrayList<>();
        var candidates = sites.iterator();
        var render = renderer(plugin);
        for (Budget budget : run.settings().ores()) {
            int wanted = random.nextInt(budget.low(), budget.high() + 1);
            int placed = 0;
            while (placed < wanted && candidates.hasNext()) {
                Site s = candidates.next();
                var block = run.world().getBlockAt(s.x(), s.y(), s.z());
                if (block.getType() != run.settings().conversion().block()) continue;
                block.setType(budget.material(), false);
                var display = render.apply(block);
                if (display != null) displays.add(display);
                placed++;
            }
            if (placed < wanted) plugin.getLogger().warning("Blight had space for " + placed + "/" + wanted + " " + budget.material());
        }
        return displays;
    }

    private static java.util.function.Function<org.bukkit.block.Block, ItemDisplay> renderer(Plugin plugin) {
        if (plugin.getServer().getPluginManager().isPluginEnabled("UcucraftItems")) {
            try {
                var api = plugin.getServer().getServicesManager().load(EnderstoneOres.class);
                if (api != null) return block -> api.decorate(block, false);
            } catch (NoClassDefFoundError oldItems) {
                plugin.getLogger().warning("Install updated UcucraftItems for Enderstone ore textures.");
            }
        }
        return block -> null;
    }
}
