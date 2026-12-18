package net.ucucraft.weather.integration;

import org.bukkit.Bukkit;
import org.bukkit.Location;

/** Countries claims, when Countries is installed. Weather damage to blocks stays out of claimed land. */
public final class Claims {
    private Claims() {}

    public static boolean claimed(Location at) {
        if (!Bukkit.getPluginManager().isPluginEnabled("Countries")) return false;
        try {
            var api = Bukkit.getServicesManager().load(com.ucucraft.countries.api.CountriesAPI.class);
            return api != null && api.isClaimed(com.ucucraft.countries.api.ChunkPos.of(at));
        } catch (NoClassDefFoundError e) {
            return false;
        }
    }
}
