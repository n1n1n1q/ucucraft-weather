package net.ucucraft.weather.worldevents.lang;

import java.io.File;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.List;

import net.kyori.adventure.audience.Audience;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.MiniMessage;
import net.kyori.adventure.text.minimessage.tag.resolver.TagResolver;
import org.bukkit.Bukkit;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.plugin.java.JavaPlugin;

/**
 * Loads {@code world-events/lang/<language>.yml} and renders messages through MiniMessage.
 * Missing keys fall back to the bundled English file and are added to the server copy.
 */
public final class LangManager {

    private static final String DEFAULT_LANGUAGE = "en";
    private static final List<String> BUNDLED = List.of("en", "uk");

    private final JavaPlugin plugin;
    private final File folder;
    private final MiniMessage miniMessage = MiniMessage.miniMessage();

    private YamlConfiguration messages = new YamlConfiguration();
    private YamlConfiguration defaults = new YamlConfiguration();
    private Component prefix = Component.empty();
    private boolean prefixEnabled = true;

    public LangManager(JavaPlugin plugin, File folder) {
        this.plugin = plugin;
        this.folder = folder;
    }

    public void reload(String language, boolean prefixEnabled) {
        saveDefaults();
        this.prefixEnabled = prefixEnabled;
        this.defaults = bundled(DEFAULT_LANGUAGE);

        File file = new File(folder, "lang/" + language + ".yml");
        if (!file.isFile()) {
            plugin.getLogger().warning("Language file 'lang/" + language + ".yml' not found, using "
                    + DEFAULT_LANGUAGE + ".");
            file = new File(folder, "lang/" + DEFAULT_LANGUAGE + ".yml");
        }
        this.messages = YamlConfiguration.loadConfiguration(file);
        addMissingKeys(file, file.getName().replace(".yml", ""));
        this.prefix = miniMessage.deserialize(raw(Msg.PREFIX));
    }

    public String raw(Msg msg) {
        return messages.getString(msg.path(), defaults.getString(msg.path(), msg.path()));
    }

    public Component render(Msg msg, TagResolver... resolvers) {
        return miniMessage.deserialize(raw(msg), resolvers);
    }

    public Component prefixed(Msg msg, TagResolver... resolvers) {
        Component message = render(msg, resolvers);
        return prefixEnabled ? prefix.append(message) : message;
    }

    public void send(Audience audience, Msg msg, TagResolver... resolvers) {
        audience.sendMessage(prefixed(msg, resolvers));
    }

    /** Sends without the prefix, for continuation lines of multi-line output. */
    public void sendRaw(Audience audience, Msg msg, TagResolver... resolvers) {
        audience.sendMessage(render(msg, resolvers));
    }

    public void broadcast(Msg msg, TagResolver... resolvers) {
        Bukkit.getServer().sendMessage(prefixed(msg, resolvers));
    }

    /** Adds keys that the bundled copy has and the server copy lacks; edited values are kept. */
    private void addMissingKeys(File file, String language) {
        YamlConfiguration source = bundled(language);
        if (source.getKeys(true).isEmpty()) return;
        messages.setDefaults(source);
        messages.options().copyDefaults(true);
        try {
            messages.save(file);
        } catch (java.io.IOException e) {
            plugin.getLogger().warning("Could not update " + file + ": " + e.getMessage());
        }
    }

    private void saveDefaults() {
        for (String name : BUNDLED) {
            String path = "lang/" + name + ".yml";
            File target = new File(folder, path);
            if (target.isFile()) continue;
            try (InputStream in = plugin.getResource("world-events/" + path)) {
                if (in == null) continue;
                target.getParentFile().mkdirs();
                java.nio.file.Files.copy(in, target.toPath());
            } catch (java.io.IOException e) {
                plugin.getLogger().warning("Could not write " + target + ": " + e.getMessage());
            }
        }
    }

    private YamlConfiguration bundled(String language) {
        try (InputStream stream = plugin.getResource("world-events/lang/" + language + ".yml")) {
            if (stream == null) {
                return new YamlConfiguration();
            }
            return YamlConfiguration.loadConfiguration(new InputStreamReader(stream, StandardCharsets.UTF_8));
        } catch (Exception e) {
            return new YamlConfiguration();
        }
    }
}
