package net.ucucraft.weather;

import java.io.File;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import net.ucucraft.weather.api.WeatherApi;
import net.ucucraft.weather.command.WeatherCommand;
import net.ucucraft.weather.player.GrowthListener;
import net.ucucraft.weather.player.PlayerWeather;
import net.ucucraft.weather.world.ClimateSource;
import net.ucucraft.weather.world.DataStore;
import org.bukkit.NamespacedKey;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.weather.ThunderChangeEvent;
import org.bukkit.event.weather.WeatherChangeEvent;
import org.bukkit.event.world.WorldLoadEvent;
import org.bukkit.plugin.ServicePriority;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scheduler.BukkitTask;

public final class WeatherPlugin extends JavaPlugin implements Listener {
    private WeatherService service;
    private PlayerWeather players;
    private GrowthListener growth;
    private final List<BukkitTask> tasks = new ArrayList<>();

    @Override
    public void onEnable() {
        saveDefaultConfig();
        for (String name : List.of("climate.yml", "events.yml"))
            if (!new File(getDataFolder(), name).exists()) saveResource(name, false);
        Settings settings = load();
        var climate = ClimateSource.create(getLogger(), settings.fallbackBelt);
        service = new WeatherService(settings, climate, new DataStore(new File(getDataFolder(), "data.yml"), getLogger()), getLogger());
        players = new PlayerWeather(service, new NamespacedKey(this, "wind"));
        growth = new GrowthListener(service);
        var pm = getServer().getPluginManager();
        pm.registerEvents(players, this);
        pm.registerEvents(growth, this);
        pm.registerEvents(service.events(), this);
        pm.registerEvents(this, this);
        var command = new WeatherCommand(this);
        var cmd = getCommand("uweather");
        if (cmd != null) {
            cmd.setExecutor(command);
            cmd.setTabCompleter(command);
        }
        getServer().getServicesManager().register(WeatherApi.class, new ApiImpl(service), this, ServicePriority.Normal);
        if (pm.isPluginEnabled("PlaceholderAPI")) {
            new net.ucucraft.weather.integration.Placeholders(this).register();
            getLogger().info("PlaceholderAPI placeholders registered (%ucweather_...%).");
        }
        service.loadWorlds();
        schedule();
    }

    private Settings load() {
        reloadConfig();
        return new Settings(getConfig(), yaml("climate.yml"), yaml("events.yml"), getLogger());
    }

    /** Loads a data-folder file, with the bundled copy as defaults for missing keys. */
    private YamlConfiguration yaml(String name) {
        var yaml = YamlConfiguration.loadConfiguration(new File(getDataFolder(), name));
        var bundled = getResource(name);
        if (bundled != null) yaml.setDefaults(YamlConfiguration.loadConfiguration(new InputStreamReader(bundled, StandardCharsets.UTF_8)));
        return yaml;
    }

    private void schedule() {
        tasks.forEach(BukkitTask::cancel);
        tasks.clear();
        Settings.Performance perf = service.settings().performance;
        var scheduler = getServer().getScheduler();
        tasks.add(scheduler.runTaskTimer(this, service::tickAtmosphere, perf.atmosphereInterval(), perf.atmosphereInterval()));
        tasks.add(scheduler.runTaskTimer(this, players::update, 5, perf.playerInterval()));
        tasks.add(scheduler.runTaskTimer(this, players::particles, 7, perf.particleInterval()));
        tasks.add(scheduler.runTaskTimer(this, service.events()::tick, 3, net.ucucraft.weather.event.EventManager.TICK));
    }

    public void reload() {
        service.reload(load());
        growth.clearCache();
        schedule();
    }

    @Override
    public void onDisable() {
        tasks.forEach(BukkitTask::cancel);
        if (service != null) {
            service.events().stopAll();
            service.data().saveIfDirty();
        }
        if (players != null) players.clearAll();
    }

    public WeatherService service() {
        return service;
    }

    public PlayerWeather players() {
        return players;
    }

    public GrowthListener growth() {
        return growth;
    }

    @EventHandler
    public void onWorldLoad(WorldLoadEvent event) {
        service.loadWorlds();
    }

    /** Global weather stays clear in simulated worlds; players see local weather instead. */
    @EventHandler(ignoreCancelled = true)
    public void onWeather(WeatherChangeEvent event) {
        if (service.settings().controlWorldWeather && event.toWeatherState() && service.of(event.getWorld()) != null
                && event.getCause() != WeatherChangeEvent.Cause.COMMAND)
            event.setCancelled(true);
    }

    @EventHandler(ignoreCancelled = true)
    public void onThunder(ThunderChangeEvent event) {
        if (service.settings().controlWorldWeather && event.toThunderState() && service.of(event.getWorld()) != null
                && event.getCause() != ThunderChangeEvent.Cause.COMMAND)
            event.setCancelled(true);
    }
}
