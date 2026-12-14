package net.ucucraft.weather;

import java.util.*;
import java.util.concurrent.ThreadLocalRandom;
import java.util.logging.Logger;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.ucucraft.weather.api.SeasonChangeEvent;
import net.ucucraft.weather.event.EventManager;
import net.ucucraft.weather.model.*;
import net.ucucraft.weather.model.Calendar;
import net.ucucraft.weather.world.*;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Biome;
import org.bukkit.block.Block;

/** Owns the weather of every configured world and computes the weather at any point. */
public final class WeatherService {
    private final Logger log;
    private final DataStore data;
    private final DisasterFluids fluids = new DisasterFluids();

    public DisasterFluids fluids() {
        return fluids;
    }
    private Settings settings;
    private ClimateSource climate;
    private final Temperature temperature;
    private final EventManager events;
    private final Map<String, WorldWeather> worlds = new LinkedHashMap<>();
    private double timescale;
    private net.ucucraft.weather.fx.Fx fx;

    public WeatherService(Settings settings, ClimateSource climate, DataStore data, Logger log) {
        this.settings = settings;
        this.climate = climate;
        this.data = data;
        this.log = log;
        this.temperature = new Temperature(settings.temperature, settings.climate);
        this.events = new EventManager(this, log);
        this.timescale = settings.timescale;
        events.configure(settings.events);
    }

    /** Applies reloaded settings; keeps live systems whose type still exists. */
    public void reload(Settings settings) {
        this.settings = settings;
        this.timescale = settings.timescale;
        temperature.configure(settings.temperature, settings.climate);
        climate.fallback(settings.fallbackBelt);
        events.stopAll();
        events.configure(settings.events);
        for (WorldWeather w : worlds.values()) {
            w.landmasses = climate.landmasses(w.world, settings.bounds(w.world.getName()));
            w.atmosphere.configure(settings.climate, settings.systemTypes, settings.wind, settings.bounds(w.world.getName()),
                settings.performance.spawnTries());
            w.atmosphere.systems().removeIf(s -> w.atmosphere.type(s.type.key()) == null);
        }
        worlds.keySet().removeIf(name -> !settings.worlds.contains(name));
        loadWorlds();
    }

    /** Adds configured worlds that are loaded and not yet tracked; warms their sky. */
    public void loadWorlds() {
        for (String name : settings.worlds) {
            if (worlds.containsKey(name)) continue;
            World world = Bukkit.getWorld(name);
            if (world == null) continue;
            if (world.getEnvironment() != World.Environment.NORMAL) {
                log.warning(name + " is not an overworld; weather is only simulated in overworlds");
                continue;
            }
            var atmosphere = new Atmosphere(climate.probe(world), settings.climate, settings.systemTypes, settings.wind,
                settings.bounds(name), settings.performance.spawnTries());
            var w = new WorldWeather(world, atmosphere, data.dayOffset(name));
            Calendar.Date date = w.date(settings.calendar);
            w.landmasses = climate.landmasses(world, settings.bounds(name));
            w.seasonIndex = date.seasonIndex();
            int n = atmosphere.spawn(date.season(), settings.calendar.seasonalSwing(date.yearFraction()), ThreadLocalRandom.current(), true);
            worlds.put(name, w);
            log.info("Weather running in " + name + ": " + date.season().displayName() + ", day " + date.day() + ", " + n + " systems");
        }
    }

    /** The client visual layer, or null in tests. */
    public net.ucucraft.weather.fx.Fx fx() {
        return fx;
    }

    public void fx(net.ucucraft.weather.fx.Fx fx) {
        this.fx = fx;
    }

    public Settings settings() {
        return settings;
    }

    public ClimateSource climate() {
        return climate;
    }

    public DataStore data() {
        return data;
    }

    public EventManager events() {
        return events;
    }

    public Collection<WorldWeather> worlds() {
        return worlds.values();
    }

    public void unload(World world) {
        events.stop(world, null);
        worlds.remove(world.getName());
    }

    public WorldWeather of(World world) {
        return world == null ? null : worlds.get(world.getName());
    }

    public double timescale() {
        return timescale;
    }

    public void timescale(double value) {
        timescale = Math.max(0, value);
    }

    /** Atmosphere tick: moves and spawns systems, tracks the season, keeps global weather clear. */
    public void tickAtmosphere() {
        double dt = settings.performance.atmosphereInterval() / 20.0 * timescale;
        for (WorldWeather w : worlds.values()) {
            w.seconds += dt;
            Calendar.Date date = w.date(settings.calendar);
            w.atmosphere.step(dt, w.seconds);
            if (dt > 0) w.atmosphere.spawn(date.season(), settings.calendar.seasonalSwing(date.yearFraction()),
                ThreadLocalRandom.current(), false);
            checkSeason(w, date);
            if (settings.controlWorldWeather && (w.world.hasStorm() || w.world.isThundering())) {
                w.world.setStorm(false);
                w.world.setThundering(false);
                w.world.setClearWeatherDuration(Integer.MAX_VALUE / 2);
            }
        }
        data.saveIfDirty();
    }

    void checkSeason(WorldWeather w, Calendar.Date date) {
        if (w.seasonIndex == date.seasonIndex()) return;
        String from = w.seasonIndex < 0 ? date.season().key() : settings.calendar.seasons().get(w.seasonIndex).key();
        w.seasonIndex = date.seasonIndex();
        Bukkit.getPluginManager().callEvent(new SeasonChangeEvent(w.world, from, date.season().key()));
        if (settings.announceSeasons)
            for (var p : w.world.getPlayers())
                p.sendMessage(Component.text(date.season().displayName() + " has come.", NamedTextColor.GOLD));
    }

    /** Moves the calendar so today is the given day of the given season. */
    public void setSeason(WorldWeather w, int seasonIndex, int dayOfSeason) {
        Calendar cal = settings.calendar;
        int target = cal.seasonStart(seasonIndex) + Math.clamp(dayOfSeason, 0, cal.seasons().get(seasonIndex).days() - 1);
        Calendar.Date now = w.date(cal);
        long shift = target - now.dayOfYear();
        w.dayOffset += shift;
        data.dayOffset(w.world.getName(), w.dayOffset);
        checkSeason(w, w.date(cal));
    }

    public void skipDays(WorldWeather w, long days) {
        w.dayOffset += days;
        data.dayOffset(w.world.getName(), w.dayOffset);
        checkSeason(w, w.date(settings.calendar));
    }

    /** The weather at a point. {@code felt} adds nearby fire when cold (players only). */
    public Snapshot snapshot(WorldWeather w, Location loc, boolean felt) {
        return snapshot(w, loc, felt, false);
    }

    /** Map cells represent open air, even where no terrain chunk is loaded. */
    public Snapshot surfaceSnapshot(WorldWeather w, Location loc) {
        return snapshot(w, loc, false, true);
    }

    private Snapshot snapshot(WorldWeather w, Location loc, boolean felt, boolean surface) {
        World world = w.world;
        int x = loc.getBlockX(), y = loc.getBlockY(), z = loc.getBlockZ();
        ClimateSource.Local local = climate.at(world, x, y, z);
        Atmosphere.Sample sample = w.atmosphere.sample(x, z, w.seconds);
        Calendar.Date date = w.date(settings.calendar);
        DailyWeather outlook = settings.dailyWeather
            ? DailyWeather.forecast(world.getSeed(), date.day(), DailyWeather.region(local.region(), x, z),
                date.season().key(), settings.climate.region(local.region()).wetness())
            : DailyWeather.FAIR;
        sample = outlook.apply(sample, w.atmosphere.windOverride() != null);
        boolean snowyBiome = world.isChunkLoaded(x >> 4, z >> 4)
            && settings.rain.snowyBiomes().contains(world.getBiome(x, y, z).getKey().toString());
        boolean aurora = events.auroraAt(loc);
        if (aurora) {
            // Clear weather systems as well as the extra snowy-biome showers.
            sample = new Atmosphere.Sample(0, 0, 0, 0, sample.wind());
        } else if (snowyBiome) {
            double snow = Snowfall.intensity(world.getGameTime(), world.getSeed(), x, z, settings.rain.snowCoverage());
            sample = new Atmosphere.Sample(Math.max(sample.precipitation(), snow), sample.storm(), sample.fog(),
                Math.max(sample.cloud(), snow), sample.wind());
        }
        Vec eventWind = events.wind(world, x, z);
        if (eventWind != null) sample = new Atmosphere.Sample(sample.precipitation(), sample.storm(), sample.fog(),
            sample.cloud(), sample.wind().plus(eventWind));
        boolean exposed = surface || world.isChunkLoaded(x >> 4, z >> 4) && y >= world.getHighestBlockYAt(x, z);
        var in = new Temperature.Input(local.belt(), local.region(), y, local.surfaceY(), exposed, date.timeOfDay(),
            settings.calendar.seasonalSwing(date.yearFraction()), sample, events.temperature(world, x, z));
        Temperature.Breakdown t = temperature.compute(in, outlook.degrees());
        double heat = felt && t.total() < settings.thresholds.cold() + 10 ? heatSource(loc) : 0;
        Set<Conditions> conditions = Conditions.of(sample, t.total() + heat, date.timeOfDay(), settings.thresholds, snowyBiome);
        if (outlook == DailyWeather.SLIPPERY || (conditions.contains(Conditions.RAIN)
                && (date.season().key().equals("spring") || t.total() < 3))
                || (conditions.contains(Conditions.SNOW) && date.season().key().equals("winter")))
            conditions.add(Conditions.SLIPPERY);
        return new Snapshot(local, sample, t, conditions, date, exposed, heat, aurora, outlook);
    }

    /** Temperature for growth at a block, without player-only terms. */
    public double temperature(WorldWeather w, Block block) {
        return snapshot(w, block.getLocation(), false).temperature().total();
    }

    private double heatSource(Location loc) {
        Settings.HeatSources h = settings.heatSources;
        if (!h.enabled() || h.blocks().isEmpty()) return 0;
        Block centre = loc.getBlock();
        int r = h.radius();
        for (int dx = -r; dx <= r; dx++)
            for (int dy = -1; dy <= 2; dy++)
                for (int dz = -r; dz <= r; dz++) {
                    if (!loc.getWorld().isChunkLoaded((centre.getX() + dx) >> 4, (centre.getZ() + dz) >> 4)) continue;
                    Material m = centre.getRelative(dx, dy, dz).getType();
                    if (h.blocks().contains(m)) return h.warmth();
                }
        return 0;
    }

    /** Fog at a point from biome, coast, weather and events (strongest wins). */
    public FogChoice fog(WorldWeather w, Location loc, Snapshot s, ShoreCache shore) {
        Settings.Fog f = settings.fog;
        if (!f.enabled()) return FogChoice.NONE;
        // Deep under the surface (caves, mines) the sky's fog does not reach.
        World world = w.world;
        if (!s.exposed() && world.isChunkLoaded(loc.getBlockX() >> 4, loc.getBlockZ() >> 4)) {
            int ground = s.local().mapped() ? s.local().surfaceY() : world.getHighestBlockYAt(
                loc.getBlockX(), loc.getBlockZ(), org.bukkit.HeightMap.MOTION_BLOCKING_NO_LEAVES);
            if (loc.getBlockY() < ground - settings.temperature.undergroundDepth()) return FogChoice.NONE;
        }
        FogChoice event = events.fog(loc);
        if (s.aurora()) return event == null ? FogChoice.NONE : event;
        double seasonFog = s.date().season().fog();
        FogChoice best = FogChoice.NONE;
        Biome biome = loc.getBlock().getBiome();
        Settings.BiomeFog bf = f.biomes().get(biome.getKey().toString());
        double ambient = ambientFog(s.date().timeOfDay(), "heartland".equals(s.local().region()));
        if (bf != null) best = best.max(new FogChoice(bf.profile(), Shapes.clamp01(bf.density() * seasonFog * ambient), "biome"));
        if (f.shore()) {
            double coast = shore.coastDistance(this, w, loc, s.local().openSea());
            if (coast >= 0) {
                // Distance from the coast thickens mist offshore and thins it inland.
                double density = s.local().openSea()
                    ? coastDensity(coast) * seasonFog * (0.78 + 0.22 * ambient)
                    : f.shoreFloor() * (1 - Shapes.smoothstep(16, 80, coast)) * ambient;
                if (density > 0.01) best = best.max(new FogChoice(f.shoreProfile(), Shapes.clamp01(density), "coast"));
            } else if (shore.isShore(this, w, loc)) {
                best = best.max(new FogChoice(f.shoreProfile(), f.shoreFloor() * ambient, "shore"));
            }
        }
        if (s.weather().fog() > 0) best = best.max(new FogChoice("mist", s.weather().fog() * ambient, "fog bank"));
        double rainMist = s.weather().precipitation() * f.rainMist();
        if (rainMist > 0)
            best = best.max(new FogChoice(s.weather().storm() >= settings.thresholds.storm() ? f.stormProfile() : "mist", rainMist, "rain"));
        if (event != null) best = best.max(event);
        return best;
    }

    private static double ambientFog(double time, boolean heartland) {
        double day = Shapes.smoothstep(0.015, 0.15, time) * (1 - Shapes.smoothstep(0.40, 0.55, time));
        double dawn = Math.exp(-Math.pow(Math.sin(Math.PI * time), 2) / 0.035);
        return 0.78 + 0.22 * dawn - (heartland ? 0.55 : 0.29) * day;
    }

    private double coastDensity(double distance) {
        double near = settings.fog.shoreFloor();
        double far = settings.fog.shoreDensity();
        double progress = Shapes.smoothstep(16, settings.fog.shoreDistance(), distance);
        return near + (far - near) * progress;
    }

    /** Per-player cache of the coastline test, refreshed after moving 8 blocks. */
    public static final class ShoreCache {
        private int x = Integer.MIN_VALUE, z;
        private boolean value;
        private double coastDistance = -1;
        private int coastX = Integer.MIN_VALUE, coastZ;

        boolean isShore(WeatherService service, WorldWeather w, Location loc) {
            int bx = loc.getBlockX(), bz = loc.getBlockZ();
            if (Math.abs(bx - x) < 8 && Math.abs(bz - z) < 8) return value;
            x = bx;
            z = bz;
            Boolean mapped = service.climate.shore(w.world, bx, bz, service.settings.fog.shoreDistance());
            if (mapped != null) value = mapped;
            else {
                String key = loc.getBlock().getBiome().getKey().getKey();
                value = key.contains("beach") || key.contains("shore") || key.equals("mushroom_fields");
            }
            return value;
        }

        private boolean sea;
        private World cachedWorld;

        double coastDistance(WeatherService service, WorldWeather w, Location loc, boolean openSea) {
            int bx = loc.getBlockX(), bz = loc.getBlockZ();
            if (cachedWorld != w.world || openSea != sea || Math.abs(bx - coastX) >= 8 || Math.abs(bz - coastZ) >= 8) {
                cachedWorld = w.world;
                sea = openSea;
                coastX = bx;
                coastZ = bz;
                Double mapped = service.climate.coastDistance(w.world, bx, bz, openSea ? service.settings.fog.shoreDistance() : 80);
                coastDistance = mapped == null ? -1 : mapped;
            }
            return coastDistance;
        }
    }

    /** Random helper for events. */
    public static double random(double[] range) {
        return Shapes.pick(ThreadLocalRandom.current(), range);
    }
}
