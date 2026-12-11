package net.ucucraft.weather.fx;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import org.bukkit.configuration.ConfigurationSection;

/** Reads fog profiles (fog.profiles in config.yml) into timeline looks. Shared by the bootstrap and Settings. */
public final class FxConfig {
    private FxConfig() {}

    public static final int DEFAULT_LEVELS = 16;

    public static int levels(ConfigurationSection fog) {
        return fog == null ? DEFAULT_LEVELS : Math.clamp(fog.getInt("levels", DEFAULT_LEVELS), 2, 32);
    }

    public static List<FxTimeline.FogLook> looks(ConfigurationSection fog, Consumer<String> warn) {
        var out = new ArrayList<FxTimeline.FogLook>();
        ConfigurationSection ps = fog == null ? null : fog.getConfigurationSection("profiles");
        if (ps == null) return out;
        for (String key : ps.getKeys(false)) {
            ConfigurationSection c = ps.getConfigurationSection(key);
            if (c == null) continue;
            String where = "fog.profiles." + key;
            Integer color = rgb(c.getString("color"), where + ".color", warn);
            if (color == null) {
                warn.accept(where + ": needs a color such as \"#C8D0D8\"");
                continue;
            }
            List<?> distance = c.getList("distance", List.of(24, 192));
            double near = distance.isEmpty() || !(distance.getFirst() instanceof Number n) ? 24 : n.doubleValue();
            double far = distance.size() < 2 || !(distance.getLast() instanceof Number n) ? 192 : n.doubleValue();
            out.add(new FxTimeline.FogLook(key, color, rgb(c.getString("sky"), where + ".sky", warn),
                rgb(c.getString("clouds"), where + ".clouds", warn), rgb(c.getString("light"), where + ".light", warn),
                Math.min(near, far), Math.max(near, far), c.getDouble("darkness", 0)));
        }
        return out;
    }

    /** "#RRGGBB" to an int, null for blank; warns on bad text. */
    static Integer rgb(String text, String where, Consumer<String> warn) {
        if (text == null || text.isBlank()) return null;
        try {
            return Integer.parseInt(text.startsWith("#") ? text.substring(1) : text, 16) & 0xFFFFFF;
        } catch (NumberFormatException e) {
            warn.accept(where + ": bad color " + text);
            return null;
        }
    }
}
