package net.ucucraft.weather.worldevents.config;

import java.time.ZoneId;
import java.util.Set;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;

import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.plugin.java.JavaPlugin;

/** {@code world-events/config.yml} in Weather's folder; the bundled copy fills in missing defaults. */
public final class ConfigManager {

    private static final String RESOURCE = "world-events/config.yml";

    private final JavaPlugin plugin;
    private final File file;
    private FileConfiguration config;

    public ConfigManager(JavaPlugin plugin, File folder) {
        this.plugin = plugin;
        this.file = new File(folder, "config.yml");
    }

    public void reload() {
        if (!file.isFile()) {
            try (InputStream in = plugin.getResource(RESOURCE)) {
                file.getParentFile().mkdirs();
                if (in != null) Files.copy(in, file.toPath(), StandardCopyOption.REPLACE_EXISTING);
            } catch (IOException e) {
                plugin.getLogger().warning("Could not write " + file + ": " + e.getMessage());
            }
        }
        YamlConfiguration loaded = YamlConfiguration.loadConfiguration(file);
        try (InputStream in = plugin.getResource(RESOURCE)) {
            if (in != null) loaded.setDefaults(YamlConfiguration.loadConfiguration(new InputStreamReader(in, StandardCharsets.UTF_8)));
        } catch (IOException ignored) {
            // The bundled defaults are optional.
        }
        config = loaded;
    }

    public void save() {
        try {
            config.save(file);
        } catch (IOException e) {
            plugin.getLogger().warning("Could not save " + file + ": " + e.getMessage());
        }
    }

    public FileConfiguration raw() {
        return config;
    }

    public ConfigurationSection events() {
        ConfigurationSection section = config.getConfigurationSection("events");
        return section != null ? section : config.createSection("events");
    }

    public Set<String> eventIds() {
        return events().getKeys(false);
    }

    public ConfigurationSection event(String id) {
        return events().getConfigurationSection(id);
    }

    public ConfigurationSection schedule(String id) {
        ConfigurationSection event = event(id);
        return event == null ? null : event.getConfigurationSection("schedule");
    }

    /** Schedule section for {@code id}, created if absent. Returns {@code null} for unknown events. */
    public ConfigurationSection orCreateSchedule(String id) {
        ConfigurationSection event = event(id);
        if (event == null) {
            return null;
        }
        ConfigurationSection schedule = event.getConfigurationSection("schedule");
        return schedule != null ? schedule : event.createSection("schedule");
    }

    public int tickInterval() {
        return Math.max(1, config.getInt("core.tick-interval", 20));
    }

    public ZoneId zone() {
        String raw = config.getString("core.timezone", "system");
        if (raw == null || raw.isBlank() || raw.equalsIgnoreCase("system")) {
            return ZoneId.systemDefault();
        }
        try {
            return ZoneId.of(raw.trim());
        } catch (RuntimeException e) {
            plugin.getLogger().warning("Unknown core.timezone '" + raw + "', using system default.");
            return ZoneId.systemDefault();
        }
    }

    public String language() {
        return config.getString("messages.language", "en");
    }

    public boolean prefixEnabled() {
        return config.getBoolean("messages.prefix-enabled", true);
    }
}
