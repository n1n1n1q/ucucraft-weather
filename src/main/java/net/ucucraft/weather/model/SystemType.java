package net.ucucraft.weather.model;

import java.util.Set;

/**
 * A kind of moving weather system.
 *
 * @param precipitation peak precipitation, 0..1 (0.25 and up shows rain or snow)
 * @param storm         peak storm level (lightning, storm effects)
 * @param fog           peak fog density
 * @param wind          extra wind along the system's motion at its core
 * @param spin          cyclone wind around the centre; 0 for non-rotating systems
 * @param speed         motion as a multiple of the steering wind
 * @param poleward      extra drift north, blocks per second (cyclones curving away from the tropics)
 * @param maxCount      most systems of this type alive per world at season multiplier 1
 * @param chance        acceptance chance at a candidate point, before climate multipliers
 * @param climate       which belt multiplier scales spawning: wetness, storminess or fog
 * @param belts         belts it may spawn in; empty for any
 * @param overSea       spawn only over open sea (needs Natural Resources) and weaken over land
 * @param cyclone       eye-and-eyewall profile instead of a flat core
 */
public record SystemType(String key, double[] radius, double[] intensity, double[] lifeMinutes,
                         double precipitation, double storm, double fog, double wind, double spin,
                         double speed, double poleward, int maxCount, double chance, String climate,
                         Set<Belt> belts, boolean overSea, boolean cyclone) {}
