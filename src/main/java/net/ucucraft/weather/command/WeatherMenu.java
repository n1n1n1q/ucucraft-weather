package net.ucucraft.weather.command;

import net.ucucraft.weather.WeatherPlugin;
import net.ucucraft.weather.world.WorldWeather;
import org.bukkit.entity.Player;

/** Keep Countries classes out of the standalone plugin's class loading path. */
interface WeatherMenu {
    void open(Player player, WorldWeather world, boolean guide);
    default void closeAll() {}

    static WeatherMenu connect(WeatherPlugin plugin) {
        if (plugin.getServer().getPluginManager().isPluginEnabled("Countries")) {
            try {
                WeatherMenu menu = CountriesWeatherMenu.connect(plugin);
                if (menu != null) {
                    plugin.getLogger().info("Weather screens connected to Countries.");
                    return menu;
                }
            } catch (NoClassDefFoundError missingHost) {
                plugin.getLogger().info("Countries has no shared menu host. Using Paper dialogs.");
            }
        }
        return (player, world, guide) -> WeatherDialog.open(plugin, player, world, guide);
    }
}
