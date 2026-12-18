package net.ucucraft.weather;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;

/**
 * Every language file has the same keys and placeholders as English, and code only uses known keys.
 * Help and usage lines may translate their argument names, so their placeholders are not compared.
 */
class LangFilesTest {
    private static final String[] LANGUAGES = {"uk"};
    private static final Pattern CODE_KEY = Pattern.compile("(?:lang\\(\\)|lang|L\\(\\))\\.(?:send|line|text|plain|prefixed|raw)\\([a-zA-Z]*,?\\s*\"([a-z][a-z0-9-]*(?:\\.[a-z0-9_-]+)+|[a-z][a-z-]+)\"");
    private static final Pattern TAG = Pattern.compile("<([a-z_]+)>");
    private static final Set<String> STYLE = Set.of("black", "dark_blue", "dark_green", "dark_aqua", "dark_red",
        "dark_purple", "gold", "gray", "grey", "dark_gray", "dark_grey", "blue", "green", "aqua", "red",
        "light_purple", "yellow", "white", "bold", "b", "italic", "i", "em", "underlined", "u", "strikethrough", "st",
        "obfuscated", "obf", "reset", "newline", "br", "rainbow");

    private static YamlConfiguration load(String code) throws IOException {
        var in = LangFilesTest.class.getResourceAsStream("/lang/" + code + ".yml");
        assertTrue(in != null, "missing lang/" + code + ".yml");
        try (var reader = new InputStreamReader(in, StandardCharsets.UTF_8)) {
            return YamlConfiguration.loadConfiguration(reader);
        }
    }

    private static TreeMap<String, Set<String>> placeholders(YamlConfiguration yaml) {
        var out = new TreeMap<String, Set<String>>();
        for (String key : yaml.getKeys(true)) {
            if (yaml.isConfigurationSection(key)) continue;
            var names = new TreeSet<String>();
            Object value = yaml.get(key);
            Matcher m = TAG.matcher(String.valueOf(value));
            while (m.find()) if (!STYLE.contains(m.group(1))) names.add(m.group(1));
            out.put(key, names);
        }
        return out;
    }

    @Test
    void languagesMatchEnglish() throws IOException {
        var english = placeholders(load("en"));
        assertTrue(english.containsKey("prefix"), "en.yml has no prefix");
        for (String code : LANGUAGES) {
            var other = placeholders(load(code));
            assertEquals(english.keySet(), other.keySet(), code + ".yml keys differ from en.yml");
            for (var e : english.entrySet())
                if (!e.getKey().matches("(.*[.-])?(help|usage).*"))
                    assertEquals(e.getValue(), other.get(e.getKey()), code + ".yml placeholders of " + e.getKey());
        }
    }

    @Test
    void codeUsesKnownKeys() throws IOException {
        var english = load("en");
        var missing = new TreeSet<String>();
        try (Stream<Path> files = Files.walk(Path.of("src/main/java"))) {
            // World events keep their own language files (WorldEventsLangFilesTest).
            for (Path file : files.filter(f -> f.toString().endsWith(".java") && !f.toString().contains("/worldevents/")).toList()) {
                Matcher m = CODE_KEY.matcher(Files.readString(file));
                while (m.find()) if (!m.group(1).endsWith("-") && !m.group(1).endsWith(".") && !english.contains(m.group(1))) missing.add(m.group(1) + " (" + file.getFileName() + ")");
            }
        }
        assertTrue(missing.isEmpty(), "keys missing from en.yml: " + missing);
    }
}
