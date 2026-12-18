package net.ucucraft.weather.events;

import java.util.*;
import java.util.logging.Logger;
import java.util.random.RandomGenerator;
import net.ucucraft.weather.WeatherService;
import net.ucucraft.weather.event.ActiveEvent;
import net.ucucraft.weather.event.CelestialType;
import net.ucucraft.weather.event.EventType;
import net.ucucraft.weather.fx.Displays;
import net.ucucraft.weather.fx.PackBuilder;
import net.ucucraft.weather.fx.SkyFx;
import net.ucucraft.weather.model.Belt;
import net.ucucraft.weather.model.Shapes;
import net.ucucraft.weather.util.Specs;
import net.ucucraft.weather.util.Specs.EffectSpec;
import net.ucucraft.weather.world.WorldWeather;
import org.bukkit.Color;
import org.bukkit.entity.Display;
import org.bukkit.entity.TextDisplay;
import org.bukkit.Location;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.entity.Player;
import org.joml.Vector3f;

/**
 * Night-time aurora over cold belts. The night sky turns violet, the ground takes a cool
 * glow and stars brighten (SkyFx). Players with the weather pack see tall animated curtains of
 * light arcing across the northern sky, swaying slowly; others see translucent ribbons.
 */
public final class Aurora extends ActiveEvent {
    public static final class Type extends CelestialType {
        final double distance, width, tall;
        final double[] height;
        final int curtains;
        final Set<Belt> belts = EnumSet.noneOf(Belt.class);
        final List<Color> colors = new ArrayList<>();
        final List<EffectSpec> effects;

        public Type(String key, ConfigurationSection c, Logger log) {
            super(key, c, log, "nightly-chance", 0.85, false);
            height = Specs.range(c.get("height"), 115);
            curtains = Math.clamp(c.getInt("curtains.count", PackBuilder.AURORA_PANELS), 1, PackBuilder.MAX_AURORA_PANELS);
            distance = Math.clamp(c.getDouble("curtains.distance", 160), 30, 320);
            width = Math.max(10, c.getDouble("curtains.width", 64));
            tall = Math.max(10, c.getDouble("curtains.height", 128));
            for (String name : c.getStringList("belts")) {
                Belt b = Belt.fromKey(name);
                if (b != null) belts.add(b);
                else log.warning("events." + key + ": unknown belt " + name);
            }
            for (String hex : c.getStringList("colors")) colors.add(Specs.color(hex, "events." + key + ".colors", log));
            if (colors.isEmpty()) colors.add(Color.fromRGB(0x5CFFB0));
            effects = effects("effects", log);
        }

        public static boolean night(WorldWeather w) {
            long t = w.world.getTime();
            return t >= 13000 && t < 22500;
        }

        /** Every night is a candidate; the lights cover the configured belts whoever is out to see them. */
        @Override public boolean rollWindow(WorldWeather w) {
            return night(w) && w.world.getTime() < 22_200;
        }

        @Override public boolean inPeriod(WorldWeather w) {
            return night(w);
        }

        @Override public long ticksLeft(WorldWeather w) {
            return 22_500 - w.world.getTime();
        }

        @Override public String per() {
            return "per eligible night";
        }

        @Override
        public Target forcedTarget(WeatherService service, WorldWeather world, Location at) {
            return suitableAt(service, world, at) ? new Target(null) : null;
        }

        @Override
        public boolean suitableAt(WeatherService service, WorldWeather world, Location at) {
            return night(world) && (belts.isEmpty()
                || belts.contains(service.climate().at(world.world, at.getBlockX(), at.getBlockY(), at.getBlockZ()).belt()));
        }

        @Override
        public ActiveEvent create(WeatherService service, WorldWeather world, Target target, long durationTicks) {
            return new Aurora(this, service, world, durationTicks);
        }
    }

    private final Type type;
    private final double phaseOffset;
    private final Map<UUID, View> curtains = new HashMap<>();

    /** The two arcs can change anchors independently. A visible arc never follows footsteps. */
    private static final class View {
        final List<Display> panels = new ArrayList<>();
        final Location[] anchors;
        final boolean models;
        final double scale;
        int moving = -1;
        int nextLayer;
        long moveStart;

        View(Location at, boolean models, double scale) {
            this.models = models;
            this.scale = scale;
            anchors = new Location[]{at.clone(), at.clone()};
        }

        void move(int layer, Location at) {
            anchors[layer] = at.clone();
            for (int i = layer; i < panels.size(); i += 2) panels.get(i).teleport(at);
        }

        // Called every ten ticks. Interpolate to zero before moving, then grow at the new site.
        double reposition(Location at, long age, double distance) {
            if (moving < 0) {
                int layers = Math.min(2, panels.size());
                for (int n = 0; n < layers; n++) {
                    int i = (nextLayer + n) % layers;
                    double limit = Math.min(56, distance * scale * (i == 0 ? 0.27 : 0.36));
                    if (anchors[i].distanceSquared(at) < limit * limit) continue;
                    moving = i;
                    nextLayer = (i + 1) % layers;
                    moveStart = age;
                    break;
                }
            }
            if (moving < 0) return 1;
            long elapsed = age - moveStart;
            if (elapsed >= 60) {
                moving = -1;
                return 1;
            }
            if (elapsed == 30) move(moving, at);
            return Shapes.smoothstep(0, 30, Math.abs(elapsed + 10 - 30));
        }
    }

    Aurora(Type type, WeatherService service, WorldWeather weather, long durationTicks) {
        super(type, service, weather, null, 0, durationTicks);
        this.type = type;
        this.phaseOffset = Math.floorMod(world.getFullTime(), 1733) * 2 * Math.PI / 1733;
    }

    @Override public boolean covers(Location at) {
        return type.suitableAt(service, weather, at);
    }

    @Override public double mapStrength() {
        return strength();
    }

    @Override public boolean finished() {
        return super.finished() || !Type.night(weather);
    }

    /** 0..1 darkness of the sky: the aurora fades out toward dawn and dusk. */
    private double nightFactor() {
        long t = world.getTime();
        return Shapes.smoothstep(12700, 13200, t) * (1 - Shapes.smoothstep(22000, 22500, t));
    }

    @Override
    public net.ucucraft.weather.world.FogChoice fog(double x, double z) {
        return eventFog(strength());
    }

    private double strength() {
        return Shapes.smoothstep(0, 100, Math.min(age, remainingTicks())) * nightFactor();
    }

    @Override
    public SkyFx.Look sky(Player p) {
        double k = covers(p.getLocation()) ? strength() : 0;
        return k > 0 ? new SkyFx.Look(SkyFx.Look.Kind.AURORA, k) : null;
    }

    @Override
    protected void update(int ticks) {
        var seen = new HashSet<UUID>();
        double t = age / 20.0;
        double k = strength();
        for (Player p : audience()) {
            if (k < 0.05) continue;
            if (fx() != null) {
                seen.add(p.getUniqueId());
                curtains(p, k, t, age % 10 < ticks);
            }
        }
        // Curtains of players who left, lost the pack or moved out of the aurora.
        for (var it = curtains.entrySet().iterator(); it.hasNext(); ) {
            var e = it.next();
            if (seen.contains(e.getKey())) continue;
            e.getValue().panels.forEach(fx().displays()::remove);
            it.remove();
        }
        if (!type.effects.isEmpty() && age % 40 < ticks)
            for (Player p : audience()) if (k > 0.3) for (EffectSpec e : type.effects) e.apply(p, 100);
    }

    /** Render the wave relative to a stationary point so movement produces natural parallax. */
    private void curtains(Player p, double k, double t, boolean sway) {
        Location at = p.getEyeLocation();
        at.setYaw(0);
        at.setPitch(0);
        boolean models = pack(p);
        View view = curtains.get(p.getUniqueId());
        // A long teleport or a lost display invalidates the scene, even between sway updates.
        if (view != null && (models != view.models || view.anchors[0].getWorld() != world
                || view.anchors[0].distanceSquared(at) > 128 * 128
                || (view.panels.size() > 1 && view.anchors[1].distanceSquared(at) > 128 * 128)
                || view.panels.stream().anyMatch(d -> !d.isValid() || d.getWorld() != world))) {
            view.panels.forEach(fx().displays()::remove);
            view = null;
        }
        boolean fresh = view == null;
        if (!fresh && !sway) return;
        if (fresh) {
            // Keep the far arc within the client's fog range. Scale height and radius together.
            double range = Math.max(48, p.getClientViewDistance() * 11.0);
            view = new View(at, models, Math.min(1, range / type.distance));
            int count = models ? fx().pack().auroraPanels() : Math.min(80, Math.max(30, type.curtains * 4 / 3));
            curtains.put(p.getUniqueId(), view);
            for (int i = 0; i < count; i++) {
                Display d = models ? fx().displays().model(at, PackBuilder.auroraModel(i))
                    : fx().displays().veil(at, ribbonColor(i, count));
                d.setTeleportDuration(0);
                d.setViewRange(8f);
                fx().displays().show(d, p);
                view.panels.add(d);
            }
        }
        List<Display> list = view.panels;
        double fade = view.reposition(at, age, type.distance);
        for (int i = 0; i < list.size(); i++) {
            Display d = list.get(i);
            double brightness = k * ((i & 1) == view.moving ? fade : 1);
            boolean high = (i & 1) != 0;
            int panels = (list.size() + (high ? 0 : 1)) / 2;
            double left = (i / 2) / (double)panels;
            double right = left + 1.0 / panels;
            // Adjacent sections use exactly the same vertex. Rotating each around its own
            // centre would tear the arc open as the folds advance.
            Vector3f a = point(left, high, t, brightness);
            Vector3f b = point(right, high, t, brightness);
            double dx = b.x - a.x, dz = b.z - a.z;
            float yaw = (float)-Math.atan2(dz, dx);
            float width = (float)Math.hypot(dx, dz);
            Vector3f translation = a.lerp(b, 0.5f);
            double height = bandHeight(high, t, brightness);
            Vector3f scale;
            if (models) {
                scale = new Vector3f(width * 1.003f / 3, (float)(height / 3), 1);
            } else {
                // Vanilla clients use overlapping, softly pulsing strips with a tapered silhouette.
                double u = (left + right) / 2;
                double edge = Math.pow(Math.sin(Math.PI * u), 0.65);
                double fold = Math.sin(10 * u + phaseOffset + t * (high ? -0.09 : 0.13));
                double ray = 0.5 + 0.5 * Math.sin(41 * u - t * 0.34 + 1.7 * fold);
                translation.y += (float)(height * (0.12 * fold + 0.045 * ray - 0.22));
                scale = new Vector3f(width * 2.65f, (float)(height * edge * (0.8 + 1.3 * ray)), 1);
                Color c = ribbonColor(i, list.size());
                int alpha = (int)(brightness * edge * (high ? 35 : 59) * (0.55 + 0.45 * ray));
                ((TextDisplay)d).setBackgroundColor(Color.fromARGB(alpha, c.getRed(), c.getGreen(), c.getBlue()));
            }
            translation.mul((float)view.scale);
            scale.mul((float)view.scale);
            // A zero scale breaks client matrix interpolation. Keep the hidden strip subpixel.
            scale.y = Math.max(0.001f, scale.y);
            Displays.transform(d, translation, yaw, 0, scale, fresh ? 0 : 10);
        }
    }

    private Color ribbonColor(int i, int count) {
        int offset = (i & 1) == 0 ? 0 : type.colors.size() / 2;
        return type.colors.get(offset + (i / 2) * type.colors.size() / count);
    }

    private double bandHeight(boolean high, double t, double k) {
        double pulse = Math.sin(phaseOffset + t * (high ? 0.077 : 0.12));
        return type.tall * k * ((high ? 1.05 : 0.94) + 0.09 * pulse);
    }

    /** A bent strip around the world anchor. Keep the lower edge anchored while the rays grow. */
    private Vector3f point(double u, boolean high, double t, double k) {
        double wave = phaseOffset + (high ? 1.8 - 0.063 * t : 0.086 * t);
        double span = Math.min(Math.toRadians(166), (high ? 2.82 : 2.58) * type.width / 68);
        double phi = (u - 0.5) * span + 0.095 * Math.sin(wave) + (high ? 0.055 : -0.035);
        double radius = type.distance * ((high ? 1.09 : 0.91) + 0.06 * Math.cos(7 * u + wave)
            + 0.022 * Math.sin(15 * u - wave));
        double mid = type.height[0] + (type.height[1] - type.height[0]) *
            ((high ? 0.79 : 0.18) + 0.11 * Math.sin(wave));
        double y = mid + 0.265 * (bandHeight(high, t, k) - type.tall);
        return new Vector3f((float)(Math.sin(phi) * radius), (float)y, (float)(-Math.cos(phi) * radius));
    }

    @Override
    protected org.bukkit.Location soundSource(Player p) {
        return null;                                    // all around: the sky is everywhere
    }

    @Override
    public void end() {
        super.end();
        if (fx() != null) for (View view : curtains.values()) view.panels.forEach(fx().displays()::remove);
        curtains.clear();
    }
}
