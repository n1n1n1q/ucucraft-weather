package net.ucucraft.weather.integration;

import java.util.Locale;
import me.clip.placeholderapi.expansion.PlaceholderExpansion;
import net.ucucraft.weather.WeatherPlugin;
import net.ucucraft.weather.model.Conditions;
import net.ucucraft.weather.model.Vec;
import net.ucucraft.weather.world.Snapshot;
import net.ucucraft.weather.world.WorldWeather;
import org.bukkit.OfflinePlayer;
import org.bukkit.entity.Player;

/**
 * %climate_season%, _season_name, _season_day, _day, _temperature, _temperature_int,
 * _weather, _conditions, _wind, _wind_from, _region, _belt, _events.
 */
public final class Placeholders extends PlaceholderExpansion {
    private final WeatherPlugin plugin;

    public Placeholders(WeatherPlugin plugin) {
        this.plugin = plugin;
    }

    @Override
    public String getIdentifier() {
        return "climate";
    }

    @Override
    public String getAuthor() {
        return "Ucucraft";
    }

    @Override
    public String getVersion() {
        return plugin.getPluginMeta().getVersion();
    }

    @Override
    public boolean persist() {
        return true;
    }

    @Override
    public String onRequest(OfflinePlayer offline, String params) {
        if (!(offline instanceof Player p)) return "";
        WorldWeather w = plugin.service().of(p.getWorld());
        if (w == null) return "";
        var cal = plugin.service().settings().calendar;
        switch (params.toLowerCase(Locale.ROOT)) {
            case "season": return w.date(cal).season().key();
            case "season_name": return net.ucucraft.weather.Lang.get().season(w.date(cal).season());
            case "season_day": return String.valueOf(w.date(cal).dayOfSeason() + 1);
            case "day": return String.valueOf(w.date(cal).day());
            default: break;
        }
        // Weather placeholders use the player's last update (no extra computation).
        Snapshot s = plugin.players().last(p);
        if (s == null) return "";
        Vec wind = s.weather().wind();
        return switch (params.toLowerCase(Locale.ROOT)) {
            case "temperature" -> String.format(Locale.ROOT, "%.1f", s.felt());
            case "temperature_int" -> String.valueOf(Math.round(s.felt()));
            case "weather" -> Conditions.headline(s.conditions()).key();
            case "conditions" -> String.join(",", s.conditions().stream().map(Conditions::key).toList());
            case "wind" -> String.format(Locale.ROOT, "%.2f", wind.length());
            case "wind_from" -> Vec.compass(wind.heading() + 180);
            case "region" -> s.local().region() != null ? s.local().region() : "";
            case "belt" -> s.local().belt().key();
            case "events" -> String.join(",", plugin.service().events().at(p.getLocation()));
            default -> null;
        };
    }
}
