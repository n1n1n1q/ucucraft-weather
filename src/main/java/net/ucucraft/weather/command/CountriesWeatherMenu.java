package net.ucucraft.weather.command;

import com.ucucraft.ui.paper.MenuHost;
import net.ucucraft.weather.WeatherPlugin;
import net.ucucraft.weather.world.WorldWeather;
import org.bukkit.entity.Player;

record CountriesWeatherMenu(WeatherPlugin plugin, MenuHost host) implements WeatherMenu {
    static WeatherMenu connect(WeatherPlugin plugin) {
        var host = plugin.getServer().getServicesManager().load(MenuHost.class);
        return host == null ? null : new CountriesWeatherMenu(plugin, host);
    }

    @Override public void open(Player player, WorldWeather world, boolean guide) {
        // The panel needs a seat. Sailors, swimmers and players freezing in a blizzard still get a reading.
        if (!host.canOpen(player)) {
            WeatherDialog.open(plugin, player, world, guide);
            return;
        }
        var screen = new WeatherScreen(() -> WeatherReport.read(plugin, player, world));
        var session = host.openMenu(player, screen);
        if (guide && session != null) session.push(screen.guide());
    }

    @Override public void closeAll() {
        for (Player player : plugin.getServer().getOnlinePlayers()) {
            var session = host.currentMenu(player);
            if (session != null && session.top() instanceof WeatherScreen) session.close();
        }
    }
}
