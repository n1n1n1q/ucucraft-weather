package net.ucucraft.weather.world;

/** A fog profile key and density 0..1, with the source for display. */
public record FogChoice(String profile, double density, String source) {
    public static final FogChoice NONE = new FogChoice(null, 0, "none");

    public FogChoice max(FogChoice other) {
        return other != null && other.density > density ? other : this;
    }
}
