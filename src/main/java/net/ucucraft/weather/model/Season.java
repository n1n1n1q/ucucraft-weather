package net.ucucraft.weather.model;

import java.util.Map;

/**
 * One season of the year.
 *
 * @param days      length in Minecraft days
 * @param systems   spawn multiplier per weather system type key (missing: 1)
 * @param events    weight multiplier per event key (missing: 1)
 * @param fog       multiplier on biome and shore fog
 */
public record Season(String key, String displayName, int days, Map<String, Double> systems,
                     Map<String, Double> events, double fog) {
    public double system(String type) {
        return systems.getOrDefault(type, 1.0);
    }

    public double event(String type) {
        return events.getOrDefault(type, 1.0);
    }
}
