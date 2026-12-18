package net.ucucraft.weather.fx;

import org.bukkit.entity.Player;
import org.bukkit.plugin.Plugin;

/** The client-side visual layer: the pack host, display entities and per-player sky. */
public record Fx(Plugin plugin, PackHost pack, Displays displays, SkyFx sky) {
    /** Whether a player can see the pack's models and hear its sounds. */
    public boolean hasPack(Player p) {
        return pack.has(p);
    }
}
