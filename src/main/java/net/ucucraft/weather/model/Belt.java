package net.ucucraft.weather.model;

import java.util.Locale;

/** Climate belts, cold to hot, as in the Sundered Sea worldgen. */
public enum Belt {
    POLAR, SUBARCTIC, BOREAL, COOL_TEMPERATE, TEMPERATE, WARM_TEMPERATE, SUBTROPICAL, TROPICAL;

    public String key() {
        return name().toLowerCase(Locale.ROOT);
    }

    public String displayName() {
        return key().replace('_', ' ');
    }

    public static Belt fromKey(String key) {
        try {
            return key == null ? null : valueOf(key.toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    /**
     * Belt for a vanilla biome temperature (Block#getTemperature, about −0.7 to 2), used where
     * the Sundered Sea map does not apply.
     */
    public static Belt fromBiomeTemperature(double t) {
        if (t < -0.2) return POLAR;
        if (t < 0.15) return SUBARCTIC;
        if (t < 0.35) return BOREAL;
        if (t < 0.55) return COOL_TEMPERATE;
        if (t < 0.85) return TEMPERATE;
        if (t < 1.1) return WARM_TEMPERATE;
        if (t < 1.6) return SUBTROPICAL;
        return TROPICAL;
    }
}
