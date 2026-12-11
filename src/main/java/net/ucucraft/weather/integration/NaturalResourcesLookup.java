package net.ucucraft.weather.integration;

import net.ucucraft.naturalresources.api.ClimateMap;
import net.ucucraft.weather.model.Belt;
import net.ucucraft.weather.world.ClimateSource;
import org.bukkit.Bukkit;
import org.bukkit.World;

/** Adapter over the Natural Resources ClimateMap service. Loaded only when that plugin is enabled. */
public final class NaturalResourcesLookup implements ClimateSource.Lookup {
    private final ClimateMap map;

    private NaturalResourcesLookup(ClimateMap map) {
        this.map = map;
    }

    public static ClimateSource.Lookup create() {
        ClimateMap map = Bukkit.getServicesManager().load(ClimateMap.class);
        if (map == null) throw new IllegalStateException("ClimateMap service not registered");
        return new NaturalResourcesLookup(map);
    }

    @Override
    public ClimateSource.Local column(World world, int x, int z) {
        ClimateMap.Column c = map.column(world, x, z);
        if (c == null) return null;
        Belt belt = Belt.fromKey(c.belt());
        return new ClimateSource.Local(belt != null ? belt : Belt.TEMPERATE, c.region(), c.openSea(), c.surfaceY(), true);
    }
}
