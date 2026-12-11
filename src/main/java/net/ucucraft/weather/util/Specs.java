package net.ucucraft.weather.util;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.logging.Logger;
import org.bukkit.Color;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Particle;
import org.bukkit.Registry;
import org.bukkit.SoundCategory;
import org.bukkit.block.data.BlockData;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;

/** Config value types shared by weather, fog, effects and events, parsed once at load. */
public final class Specs {
    private Specs() {}

    /** A sound by key (vanilla or resource pack), with an optional repeat interval. */
    public record SoundSpec(String key, float volume, float pitch, long intervalMillis) {
        public void play(Player player, Location at) {
            player.playSound(at, key, SoundCategory.WEATHER, volume, pitch);
        }

        public void play(Player player) {
            play(player, player.getLocation());
        }
    }

    /** A particle with the data it needs, resolved from its data type. */
    public record ParticleSpec(Particle particle, Object data) {
        public void spawn(Player player, double x, double y, double z, int count, double dx, double dy, double dz,
                          double extra) {
            player.spawnParticle(particle, x, y, z, count, dx, dy, dz, extra, data, true);
        }
    }

    /** A potion effect type and amplifier. */
    public record EffectSpec(PotionEffectType type, int amplifier) {
        /** Applies for a duration, unless the entity already has a stronger or longer copy. */
        public void apply(LivingEntity entity, int ticks) {
            PotionEffect current = entity.getPotionEffect(type);
            if (current != null && (current.getAmplifier() > amplifier
                    || (current.getAmplifier() == amplifier && current.getDuration() > ticks + 40) || current.isInfinite()))
                return;
            entity.addPotionEffect(new PotionEffect(type, ticks, amplifier, true, false, true));
        }
    }

    public static SoundSpec sound(ConfigurationSection s, String path, Logger log) {
        if (s == null || !s.isConfigurationSection(path)) return null;
        ConfigurationSection c = s.getConfigurationSection(path);
        String key = c.getString("key");
        if (key == null || key.isBlank()) return null;
        long interval = Durations.parse(c.getString("interval", "0"));
        return new SoundSpec(key, (float) c.getDouble("volume", 1), (float) c.getDouble("pitch", 1), Math.max(0, interval));
    }

    public static ParticleSpec particle(ConfigurationSection c, String where, Logger log) {
        String name = c.getString("particle", "DUST");
        Particle particle;
        try {
            particle = Particle.valueOf(name.toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            log.warning(where + ": unknown particle " + name + "; using DUST");
            particle = Particle.DUST;
        }
        Color color = color(c.getString("color", "#FFFFFF"), where, log);
        Class<?> type = particle.getDataType();
        Object data = null;
        if (type == Particle.DustOptions.class) data = new Particle.DustOptions(color, (float) c.getDouble("size", 2));
        else if (type == Color.class) data = color;
        else if (type == BlockData.class) {
            Material m = Material.matchMaterial(c.getString("block", "SAND"));
            data = (m != null && m.isBlock() ? m : Material.SAND).createBlockData();
        } else if (type == Float.class) data = 0f;
        else if (type == Integer.class) data = 0;
        else if (type != Void.class) {
            log.warning(where + ": particle " + particle + " needs data this plugin cannot configure; using DUST");
            return new ParticleSpec(Particle.DUST, new Particle.DustOptions(color, 2));
        }
        return new ParticleSpec(particle, data);
    }

    public static Color color(String text, String where, Logger log) {
        try {
            String hex = text.startsWith("#") ? text.substring(1) : text;
            return Color.fromRGB(Integer.parseInt(hex, 16) & 0xFFFFFF);
        } catch (RuntimeException e) {
            log.warning(where + ": bad color " + text);
            return Color.WHITE;
        }
    }

    public static List<EffectSpec> effects(List<Map<?, ?>> list, String where, Logger log) {
        var out = new ArrayList<EffectSpec>();
        for (Map<?, ?> m : list) {
            Object name = m.get("type");
            PotionEffectType type = name == null ? null
                : Registry.EFFECT.get(NamespacedKey.minecraft(String.valueOf(name).toLowerCase(Locale.ROOT)));
            if (type == null) {
                log.warning(where + ": unknown effect " + name);
                continue;
            }
            int amp = m.get("amplifier") instanceof Number n ? n.intValue() : 0;
            out.add(new EffectSpec(type, Math.max(0, amp)));
        }
        return out;
    }

    /** [min, max] from a number or a two-element list. */
    public static double[] range(Object value, double fallback) {
        if (value instanceof Number n) return new double[]{n.doubleValue(), n.doubleValue()};
        if (value instanceof List<?> l && !l.isEmpty()) {
            double a = l.get(0) instanceof Number n ? n.doubleValue() : fallback;
            double b = l.get(l.size() - 1) instanceof Number n ? n.doubleValue() : a;
            return new double[]{Math.min(a, b), Math.max(a, b)};
        }
        return new double[]{fallback, fallback};
    }

    /** [min, max] durations in millis from "30s" or ["2m", "4m"]. */
    public static long[] durationRange(Object value, long fallback) {
        if (value instanceof List<?> l && !l.isEmpty()) {
            long a = Durations.parse(String.valueOf(l.get(0))), b = Durations.parse(String.valueOf(l.get(l.size() - 1)));
            if (a < 0) a = fallback;
            if (b < 0) b = a;
            return new long[]{Math.min(a, b), Math.max(a, b)};
        }
        long v = value == null ? -1 : Durations.parse(String.valueOf(value));
        if (v < 0) v = fallback;
        return new long[]{v, v};
    }

    public static long duration(ConfigurationSection c, String path, long fallback) {
        long v = Durations.parse(c.getString(path, ""));
        return v < 0 ? fallback : v;
    }
}
