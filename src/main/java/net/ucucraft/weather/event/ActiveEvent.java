package net.ucucraft.weather.event;

import java.util.ArrayList;
import java.util.List;
import net.ucucraft.weather.WeatherService;
import net.ucucraft.weather.model.Shapes;
import net.ucucraft.weather.model.Vec;
import net.ucucraft.weather.world.FogChoice;
import net.ucucraft.weather.world.WorldWeather;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.entity.Player;
import org.bukkit.event.entity.CreatureSpawnEvent;
import org.bukkit.event.entity.EntityChangeBlockEvent;

/** A running event. Ticked by the EventManager every {@link EventManager#TICK} server ticks. */
public abstract class ActiveEvent {
    protected final EventType type;
    protected final WeatherService service;
    protected final WorldWeather weather;
    public final World world;
    /** Centre, or null for world-wide events. */
    public final Location center;
    public final double radius;
    public final long durationTicks;
    protected long age;
    RegionalSchedule schedule;
    private long lastLoop = Long.MIN_VALUE;
    /** Players told about this event; others are told when they come within reach. */
    private final java.util.Set<java.util.UUID> told = new java.util.HashSet<>();

    protected ActiveEvent(EventType type, WeatherService service, WorldWeather weather, Location center, double radius,
                          long durationTicks) {
        this.type = type;
        this.service = service;
        this.weather = weather;
        this.world = weather.world;
        this.center = center;
        this.radius = radius;
        this.durationTicks = durationTicks;
    }

    public String key() {
        return type.key;
    }

    public long age() {
        return age;
    }

    public long remainingTicks() {
        return Math.max(0, durationTicks - age);
    }

    public boolean finished() {
        return age >= durationTicks;
    }

    /** Announces and plays the start sound to the audience. Override to add more; call super. */
    public void start() {
        for (Player p : audience()) {
            type.announce(p);
            told.add(p.getUniqueId());
            if (type.startSound != null) type.startSound.play(p, soundSource(p), pack(p));
        }
    }

    public final void tick(int ticks) {
        age += ticks;
        // Events run whether or not anyone is near; announce to those who arrive later.
        if (age % 20 < ticks) for (Player p : audience()) if (told.add(p.getUniqueId())) type.announce(p);
        if (type.loopSound != null && type.loopSound.intervalMillis() > 0) {
            long now = System.currentTimeMillis();
            if (lastLoop == Long.MIN_VALUE || now - lastLoop >= type.loopSound.intervalMillis()) {
                lastLoop = now;
                for (Player p : audience()) type.loopSound.play(p, soundSource(p), pack(p));
            }
        }
        update(ticks);
    }

    /** Where this event's sounds come from for a player: the centre, or null for all around. */
    protected Location soundSource(Player p) {
        return center;
    }

    /** The client visual layer, or null in tests. */
    protected net.ucucraft.weather.fx.Fx fx() {
        return service.fx();
    }

    /** Whether a player has the weather resource pack (models and custom sounds). */
    protected boolean pack(Player p) {
        return service.fx() != null && service.fx().hasPack(p);
    }

    /** Plays a sound to a player from a source (null: around them), honouring the pack. */
    protected void sound(net.ucucraft.weather.util.Specs.SoundSpec spec, Player p, Location source) {
        if (spec != null) spec.play(p, source, pack(p));
    }

    /** Do not expand the loaded area to resolve the edge of a terrain blast. */
    protected boolean impactBlast(Location at, float power, boolean fire) {
        if (power <= 0) return true;
        int reach = (int)Math.ceil(power * 2) + 1;
        for (int x = (at.getBlockX() - reach) >> 4; x <= (at.getBlockX() + reach) >> 4; x++)
            for (int z = (at.getBlockZ() - reach) >> 4; z <= (at.getBlockZ() + reach) >> 4; z++)
                if (!world.isChunkLoaded(x, z)) return false;
        return world.createExplosion(at, power, fire, true);
    }

    protected abstract void update(int ticks);

    /** Cleans up. Override to undo changes; call super for the end sound. */
    public void end() {
        if (type.endSound != null) for (Player p : audience()) type.endSound.play(p, soundSource(p), pack(p));
    }

    /** The sky this event gives a player (eclipse darkness, aurora), or null. */
    public net.ucucraft.weather.fx.SkyFx.Look sky(Player p) {
        return null;
    }

    /** Temperature offset this event adds at a point. */
    public double temperature(double x, double z) {
        return 0;
    }

    /** Fog this event brings at a point, or null. */
    public FogChoice fog(double x, double z) {
        return eventFog(falloff(x, z) * envelope());
    }

    protected FogChoice eventFog(double strength) {
        return type.fogProfile == null || type.fogDensity <= 0 ? null
            : new FogChoice(type.fogProfile, type.fogDensity * Shapes.clamp01(strength), type.key);
    }

    /** 0..1 how strongly the event is under way now, for the web map's animation. */
    public double mapStrength() {
        return envelope();
    }

    /** Extra values for this event's web map animation (directions, phases, speeds). */
    public void mapInfo(java.util.Map<String, Object> out) {}

    /** Wind this event adds at a point, or null. */
    public Vec wind(double x, double z) {
        return null;
    }

    public void onCreatureSpawn(CreatureSpawnEvent event) {}

    /** A player tries to sleep in this event's world. */
    public void onBedEnter(org.bukkit.event.player.PlayerBedEnterEvent event) {}

    /** Eclipse level 0..ECLIPSE_LEVELS the server itself should take on (spawning, undead burning). */
    public int serverEclipseLevel() {
        return 0;
    }

    public boolean celestial() {
        return type.celestial();
    }

    public void onEntityChangeBlock(EntityChangeBlockEvent event) {}

    public boolean covers(double x, double z) {
        return center == null || Math.hypot(x - center.getX(), z - center.getZ()) <= radius;
    }

    public boolean covers(Location at) {
        return covers(at.getX(), at.getZ());
    }

    /** 0..1 strength at a point: full inside 70% of the radius, fading to the edge. */
    protected double falloff(double x, double z) {
        if (center == null) return 1;
        double d = Math.hypot(x - center.getX(), z - center.getZ());
        return 1 - Shapes.smoothstep(radius * 0.7, radius, d);
    }

    /** 0..1 over the event's life: ramps over the first and last 10% (at most 60 s each). */
    protected double envelope() {
        double ramp = Math.min(durationTicks * 0.1, 1200);
        if (ramp <= 0) return 1;
        return Math.min(Shapes.smoothstep(0, ramp, age), 1 - Shapes.smoothstep(durationTicks - ramp, durationTicks, age));
    }

    /** Players in the world within 1.2 × radius, or all players in the world for world-wide events. */
    protected List<Player> audience() {
        var out = new ArrayList<Player>();
        double r2 = radius * radius * 1.44;
        for (Player p : world.getPlayers())
            if ((center == null || p.getLocation().distanceSquared(center.clone().add(0, p.getLocation().getY() - center.getY(), 0)) <= r2)
                    && type.suitableAt(service, weather, p.getLocation()))
                out.add(p);
        return out;
    }
}
