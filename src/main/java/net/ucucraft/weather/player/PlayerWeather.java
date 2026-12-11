package net.ucucraft.weather.player;

import java.util.*;
import java.util.concurrent.ThreadLocalRandom;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.ucucraft.weather.Settings;
import net.ucucraft.weather.WeatherService;
import net.ucucraft.weather.model.Conditions;
import net.ucucraft.weather.model.Shapes;
import net.ucucraft.weather.model.Vec;
import net.ucucraft.weather.util.Specs.EffectSpec;
import net.ucucraft.weather.world.FogChoice;
import net.ucucraft.weather.world.Snapshot;
import net.ucucraft.weather.world.WorldWeather;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.NamespacedKey;
import org.bukkit.WeatherType;
import org.bukkit.World;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeInstance;
import org.bukkit.attribute.AttributeModifier;
import org.bukkit.block.Block;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerChangedWorldEvent;
import org.bukkit.event.player.PlayerQuitEvent;

/**
 * Delivers the local weather to each player: rain or snow (per-player weather), snow
 * particles, fog mist, wind streaks and sound, lightning nearby, buffs and debuffs, and the
 * debug HUD. Two cadences: a state update every player-interval ticks, and particle bursts
 * every particle-interval ticks from the cached state (no recomputation).
 */
public final class PlayerWeather implements Listener {
    /** Cached per-player state. */
    static final class State {
        Snapshot snapshot;
        FogChoice fog = FogChoice.NONE;
        FogChoice fogOverride;
        net.ucucraft.weather.fx.SkyFx.Look skyOverride;
        Boolean raining;
        boolean snowing;
        boolean debug;
        double speedModifier;
        long lastWindSound;
        boolean windSounding;
        final WeatherService.ShoreCache shore = new WeatherService.ShoreCache();
    }

    private final WeatherService service;
    private final NamespacedKey windKey;
    private final Map<UUID, State> states = new HashMap<>();

    public PlayerWeather(WeatherService service, NamespacedKey windKey) {
        this.service = service;
        this.windKey = windKey;
    }

    public Snapshot last(Player p) {
        State s = states.get(p.getUniqueId());
        return s == null ? null : s.snapshot;
    }

    public FogChoice lastFog(Player p) {
        State s = states.get(p.getUniqueId());
        return s == null ? null : s.fog;
    }

    public boolean toggleDebug(Player p, Boolean on) {
        State s = states.computeIfAbsent(p.getUniqueId(), k -> new State());
        s.debug = on != null ? on : !s.debug;
        if (!s.debug) p.sendActionBar(Component.empty());
        return s.debug;
    }

    /** Forces a fog profile and density for one player (test aid); null clears it. */
    public void fogOverride(Player p, FogChoice fog) {
        states.computeIfAbsent(p.getUniqueId(), k -> new State()).fogOverride = fog;
    }

    /** Forces an event sky for one player (test aid); null clears it. */
    public void skyOverride(Player p, net.ucucraft.weather.fx.SkyFx.Look look) {
        states.computeIfAbsent(p.getUniqueId(), k -> new State()).skyOverride = look;
    }

    // State update

    public void update() {
        Settings st = service.settings();
        for (Player p : org.bukkit.Bukkit.getOnlinePlayers()) {
            WorldWeather w = service.of(p.getWorld());
            State s = states.computeIfAbsent(p.getUniqueId(), k -> new State());
            if (w == null) {
                reset(p, s);
                continue;
            }
            Location loc = p.getLocation();
            Snapshot snap = service.snapshot(w, loc, true);
            s.snapshot = snap;
            s.fog = s.fogOverride != null ? s.fogOverride : service.fog(w, loc, snap, s.shore);
            var fx = service.fx();
            if (fx != null) fx.sky().apply(p, s.fog, s.skyOverride != null ? s.skyOverride : service.events().sky(p));
            precipitation(p, s, snap, st);
            lightning(p, w, snap, st);
            if (st.effects.enabled()) effects(p, s, snap, st);
            else removeSpeed(p, s);
            windSound(p, s, snap, st);
            if (s.debug) hud(p, s, w);
        }
    }

    private void precipitation(Player p, State s, Snapshot snap, Settings st) {
        boolean wet = snap.weather().precipitation() >= st.thresholds.rain();
        boolean coldEnough = snap.temperature().total() <= st.thresholds.snowBelow();
        // The client draws snow or rain from the biome; where the biome would draw rain but our
        // temperature says snow, show snow particles instead of rain.
        boolean biomeRains = p.getLocation().getBlock().getTemperature() >= 0.15;
        boolean particleSnow = wet && coldEnough && biomeRains;
        boolean downfall = wet && !particleSnow;
        if (s.raining == null || s.raining != downfall) {
            p.setPlayerWeather(downfall ? WeatherType.DOWNFALL : WeatherType.CLEAR);
            s.raining = downfall;
        }
        s.snowing = particleSnow;
    }

    private void lightning(Player p, WorldWeather w, Snapshot snap, Settings st) {
        double storm = snap.weather().storm();
        if (storm < st.thresholds.storm()) return;
        double chance = storm * st.rain.lightningPerMinute() * st.performance.playerInterval() / 1200.0;
        var random = ThreadLocalRandom.current();
        if (random.nextDouble() >= chance) return;
        double a = random.nextDouble(Math.PI * 2), d = Shapes.pick(random, st.rain.lightningDistance());
        int x = p.getLocation().getBlockX() + (int) Math.round(Math.cos(a) * d);
        int z = p.getLocation().getBlockZ() + (int) Math.round(Math.sin(a) * d);
        World world = w.world;
        if (!world.isChunkLoaded(x >> 4, z >> 4)) return;
        Location at = world.getHighestBlockAt(x, z).getLocation().add(0.5, 1, 0.5);
        if (st.rain.realLightning()) world.strikeLightning(at);
        else world.strikeLightningEffect(at);
    }

    private void effects(Player p, State s, Snapshot snap, Settings st) {
        if (p.getGameMode() == GameMode.CREATIVE || p.getGameMode() == GameMode.SPECTATOR) {
            removeSpeed(p, s);
            return;
        }
        int ticks = st.performance.playerInterval() * 2 + 60;
        for (Settings.Rule rule : st.effects.rules()) {
            if (!snap.conditions().containsAll(rule.when())) continue;
            if (rule.exposed() != null && rule.exposed() != snap.exposed()) continue;
            for (EffectSpec e : rule.effects()) e.apply(p, ticks);
            if (rule.freezeTicks() > 0)
                p.setFreezeTicks(Math.min(p.getMaxFreezeTicks() + 40, p.getFreezeTicks() + rule.freezeTicks()));
            if (rule.exhaustion() > 0) p.setExhaustion(p.getExhaustion() + rule.exhaustion());
        }
        speed(p, s, snap, st.effects.windSpeed());
    }

    private void speed(Player p, State s, Snapshot snap, Settings.WindSpeed ws) {
        double value = 0;
        double strength = snap.weather().windStrength();
        if (ws.enabled() && snap.exposed() && strength >= ws.min() && !p.isFlying() && !p.isGliding()) {
            Vec wind = snap.weather().wind().times(1 / strength);
            Vec facing = new Vec(-Math.sin(Math.toRadians(p.getYaw())), Math.cos(Math.toRadians(p.getYaw())));
            double align = facing.dot(wind);
            double scale = Shapes.clamp01((strength - ws.min()) / Math.max(0.01, 1 - ws.min()));
            value = align >= 0 ? ws.tailwind() * align * scale : -ws.headwind() * align * scale;
        }
        if (Math.abs(value - s.speedModifier) < 0.005) return;
        AttributeInstance attr = p.getAttribute(Attribute.MOVEMENT_SPEED);
        if (attr == null) return;
        attr.removeModifier(windKey);
        if (Math.abs(value) >= 0.005)
            attr.addTransientModifier(new AttributeModifier(windKey, value, AttributeModifier.Operation.MULTIPLY_SCALAR_1));
        s.speedModifier = value;
    }

    private void removeSpeed(Player p, State s) {
        if (s.speedModifier == 0) return;
        AttributeInstance attr = p.getAttribute(Attribute.MOVEMENT_SPEED);
        if (attr != null) attr.removeModifier(windKey);
        s.speedModifier = 0;
    }

    /** Wind ambience while exposed and windy; cut off as soon as either stops. */
    private void windSound(Player p, State s, Snapshot snap, Settings st) {
        var sound = st.windFx.sound();
        if (sound == null) return;
        boolean pack = service.fx() != null && service.fx().hasPack(p);
        if (!snap.exposed() || snap.weather().windStrength() < st.windFx.soundMin()) {
            if (s.windSounding) sound.stop(p);
            s.windSounding = false;
            return;
        }
        long now = System.currentTimeMillis();
        if (now - s.lastWindSound < Math.max(1000, sound.intervalMillis())) return;
        s.lastWindSound = now;
        s.windSounding = true;
        // From upwind, a few blocks off, so it has a direction.
        Vec wind = snap.weather().wind().times(-6 / Math.max(0.01, snap.weather().windStrength()));
        sound.play(p, p.getLocation().add(wind.x(), 2, wind.z()), pack);
    }

    private void hud(Player p, State s, WorldWeather w) {
        Snapshot snap = s.snapshot;
        var local = snap.local();
        String where = (local.region() != null ? local.region() : local.openSea() ? "open sea" : "?") + " · " + local.belt().key()
            + (local.mapped() ? "" : "*");
        Vec wind = snap.weather().wind();
        String text = String.format(Locale.ROOT, "%s | %.1f°C | %s | p%.2f s%.2f f%.2f(%s) | wind %.2f→%s | %s d%d%s",
            where, snap.felt(), Conditions.headline(snap.conditions()).key(), snap.weather().precipitation(),
            snap.weather().storm(), s.fog.density(), s.fog.source(), wind.length(), Vec.compass(wind.heading()),
            snap.date().season().key(), snap.date().dayOfSeason() + 1, snap.exposed() ? "" : " (sheltered)");
        p.sendActionBar(Component.text(text, NamedTextColor.AQUA));
    }

    private void reset(Player p, State s) {
        if (s.raining != null) {
            p.resetPlayerWeather();
            s.raining = null;
        }
        s.snowing = false;
        s.snapshot = null;
        s.fog = FogChoice.NONE;
        if (service.fx() != null) service.fx().sky().clear(p);
        removeSpeed(p, s);
    }

    // Particles

    public void particles() {
        Settings st = service.settings();
        var random = ThreadLocalRandom.current();
        for (Player p : org.bukkit.Bukkit.getOnlinePlayers()) {
            State s = states.get(p.getUniqueId());
            if (s == null || s.snapshot == null || p.getGameMode() == GameMode.SPECTATOR) continue;
            Location l = p.getLocation();
            double x = l.getX(), y = l.getY(), z = l.getZ();
            if (s.fog.density() > 0.03 && st.fog.enabled()) {
                // Real fog is drawn by the client (SkyFx); profiles may add accent particles (ash, sand).
                Settings.FogProfile profile = st.fog.profiles().get(s.fog.profile());
                if (profile != null && profile.particle() != null) {
                    int count = (int) Math.round(profile.count() * s.fog.density());
                    Vec ahead = new Vec(-Math.sin(Math.toRadians(l.getYaw())), Math.cos(Math.toRadians(l.getYaw()))).times(profile.spread() * 0.4);
                    if (count > 0) profile.particle().spawn(p, x + ahead.x(), y + 1, z + ahead.z(), count,
                        profile.spread(), profile.height(), profile.spread(), 0);
                }
            }
            Snapshot snap = s.snapshot;
            if (s.snowing && snap.exposed()) {
                int count = (int) Math.round(st.rain.snowCount() * Shapes.clamp01(snap.weather().precipitation() * 1.3));
                st.rain.snow().spawn(p, x, y + 6, z, count, st.rain.snowSpread(), 3, st.rain.snowSpread(), 0);
            }
            double strength = snap.weather().windStrength();
            if (st.windFx.particles() && snap.exposed() && strength >= st.windFx.particleMin()) {
                Vec dir = snap.weather().wind().times(1 / strength);
                double speed = st.windFx.speed() * Math.min(1.6, strength);
                for (int i = 0; i < st.windFx.count(); i++) {
                    double px = x + random.nextDouble(-8, 8) - dir.x() * 6, pz = z + random.nextDouble(-8, 8) - dir.z() * 6;
                    st.windFx.particle().spawn(p, px, y + random.nextDouble(0.2, 3.5), pz, 0, dir.x(), random.nextDouble(-0.05, 0.05), dir.z(), speed);
                }
                if (st.windFx.leaves() && inLeafBiome(p.getLocation().getBlock(), st.windFx.leafBiomes()))
                    st.windFx.leaf().spawn(p, x, y + 4, z, st.windFx.leafCount(), 6, 2, 6, 0);
            }
        }
    }

    private static boolean inLeafBiome(Block block, List<String> words) {
        String key = block.getBiome().getKey().getKey();
        for (String w : words) if (key.contains(w)) return true;
        return false;
    }

    // Lifecycle

    public void clearAll() {
        if (service.fx() != null) service.fx().sky().clearAll(org.bukkit.Bukkit.getOnlinePlayers());
        for (Player p : org.bukkit.Bukkit.getOnlinePlayers()) {
            State s = states.get(p.getUniqueId());
            if (s != null) reset(p, s);
            p.resetPlayerWeather();
        }
        states.clear();
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        State s = states.remove(event.getPlayer().getUniqueId());
        if (s != null) removeSpeed(event.getPlayer(), s);
        if (service.fx() != null) service.fx().sky().forget(event.getPlayer().getUniqueId());
    }

    @EventHandler
    public void onWorldChange(PlayerChangedWorldEvent event) {
        State s = states.get(event.getPlayer().getUniqueId());
        if (s != null && service.of(event.getPlayer().getWorld()) == null) reset(event.getPlayer(), s);
    }
}
