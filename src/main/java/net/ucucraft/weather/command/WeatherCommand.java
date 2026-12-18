package net.ucucraft.weather.command;

import java.util.*;
import java.util.concurrent.ThreadLocalRandom;
import java.util.stream.Stream;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.ucucraft.weather.Settings;
import net.ucucraft.weather.WeatherPlugin;
import net.ucucraft.weather.WeatherService;
import net.ucucraft.weather.event.ActiveEvent;
import net.ucucraft.weather.event.EventType;
import net.ucucraft.weather.model.*;
import net.ucucraft.weather.model.Calendar;
import net.ucucraft.weather.player.GrowthListener;
import net.ucucraft.weather.player.PlayerWeather;
import net.ucucraft.weather.util.Durations;
import net.ucucraft.weather.world.CraterLake;
import net.ucucraft.weather.world.DataStore;
import net.ucucraft.weather.world.FogChoice;
import net.ucucraft.weather.world.Snapshot;
import net.ucucraft.weather.world.WorldWeather;
import org.bukkit.Location;
import org.bukkit.Material;
import io.papermc.paper.command.brigadier.BasicCommand;
import io.papermc.paper.command.brigadier.CommandSourceStack;
import net.ucucraft.weather.event.CelestialType;
import net.ucucraft.weather.events.Aurora;
import net.ucucraft.weather.events.BloodMoon;
import net.ucucraft.weather.events.MeteorShower;
import net.ucucraft.weather.events.SolarEclipse;
import net.ucucraft.weather.events.VolcanicEruption;
import net.ucucraft.weather.fx.SkyFx;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;

/** /climate: the weather menu, field guide, info and season line for everyone; admin test commands. */
public final class WeatherCommand implements BasicCommand {
    public static final String USE = "ucucraft.weather.use";
    public static final String ADMIN = "ucucraft.weather.admin";
    private static final List<String> PLAYER_SUBS = List.of("help", "guide", "info", "hud");
    private static final List<String> SUBS = List.of("help", "guide", "info", "hud", "temp", "debug", "season", "system", "wind",
        "fog", "event", "volcano", "pack", "timescale", "selftest", "reload");

    private final WeatherPlugin plugin;
    private final WeatherMenu menu;

    public WeatherCommand(WeatherPlugin plugin) {
        this.plugin = plugin;
        this.menu = WeatherMenu.connect(plugin);
    }

    public void closeMenus() {
        menu.closeAll();
    }

    /** Opens the local weather screen, when the player stands in a simulated world. */
    public void openWeather(Player player) {
        var w = plugin.service() == null ? null : plugin.service().of(player.getWorld());
        if (w == null) lang().send(player, "not-simulated");
        else menu.open(player, w, false);
    }

    private WeatherService service() {
        return plugin.service();
    }

    @Override
    public void execute(CommandSourceStack stack, String[] args) {
        CommandSender sender = stack.getSender();
        if (!run(sender, args)) {
            lang().send(sender, "unknown-subcommand");
            help(sender);
        }
    }

    @Override
    public Collection<String> suggest(CommandSourceStack stack, String[] args) {
        return complete(stack.getSender(), args.length == 0 ? new String[]{""} : args);
    }

    private net.ucucraft.weather.Lang lang() {
        return plugin.lang();
    }

    private void help(CommandSender sender) {
        lang().line(sender, "help.header");
        for (String key : List.of("weather", "guide", "info", "hud")) lang().line(sender, "help." + key);
        if (sender.hasPermission(ADMIN)) lang().line(sender, "help.admin");
    }

    private boolean run(CommandSender sender, String[] args) {
        String sub = args.length == 0 ? "weather" : args[0].toLowerCase(Locale.ROOT);
        if (sub.equals("help")) {
            help(sender);
            return true;
        }
        boolean forPlayers = sub.equals("weather") || PLAYER_SUBS.contains(sub);
        if (!forPlayers && !SUBS.contains(sub)) return false;
        if (!sender.hasPermission(forPlayers ? USE : ADMIN)) {
            lang().send(sender, "no-permission");
            return true;
        }
        if (sub.equals("reload")) {
            plugin.reload();
            ok(sender, "Reloaded config.yml, climate.yml and events.yml.");
            return true;
        }
        if (sub.equals("timescale")) {
            if (args.length < 2) info(sender, "Timescale " + service().timescale() + " (systems move and age this much faster).");
            else try {
                service().timescale(Double.parseDouble(args[1]));
                ok(sender, "Timescale set to " + service().timescale() + ". Set it back to 1 after testing.");
            } catch (NumberFormatException e) {
                error(sender, "Usage: /climate timescale <multiplier>");
            }
            return true;
        }
        if (!(sender instanceof Player player)) {
            lang().send(sender, "player-only");
            return true;
        }
        if (sub.equals("hud")) {
            hud(player, args);
            return true;
        }
        WorldWeather w = service().of(player.getWorld());
        if (w == null && !sub.equals("selftest")) {
            lang().send(player, "not-simulated");
            return true;
        }
        switch (sub) {
            case "weather", "guide" -> menu.open(player, w, sub.equals("guide"));
            case "info" -> info(player, w);
            case "temp" -> temp(player, w);
            case "debug" -> {
                Boolean on = args.length > 1 ? args[1].equalsIgnoreCase("on") : null;
                ok(player, "Debug HUD " + (plugin.players().toggleDebug(player, on) ? "on" : "off") + ".");
            }
            case "season" -> season(player, w, args);
            case "system" -> system(player, w, args);
            case "wind" -> wind(player, w, args);
            case "fog" -> fog(player, args);
            case "event" -> event(player, w, args);
            case "volcano" -> volcano(player, w, args);
            case "pack" -> pack(player);
            case "selftest" -> selftest(player, w);
            default -> {
                return false;
            }
        }
        return true;
    }

    private void hud(Player p, String[] args) {
        var line = plugin.seasonLine();
        if (!line.available()) {
            lang().send(p, "hud.unavailable");
            return;
        }
        Boolean on = args.length > 1 ? (Boolean) args[1].equalsIgnoreCase("on") : null;
        lang().send(p, line.toggle(p, on) ? "hud.shown" : "hud.hidden");
    }

    private void info(Player p, WorldWeather w) {
        var lang = lang();
        Snapshot s = service().snapshot(w, p.getLocation(), true);
        Calendar.Date d = s.date();
        var local = s.local();
        lang.send(p, "info.date", "season", lang.season(d.season()), "day", String.valueOf(d.dayOfSeason() + 1),
            "days", String.valueOf(d.season().days()), "year_day", String.valueOf(d.dayOfYear() + 1),
            "year_length", String.valueOf(service().settings().calendar.yearLength()), "absolute", String.valueOf(d.day()));
        lang.line(p, "info.today", "outlook", lang.name("outlook", s.outlook().name().toLowerCase(Locale.ROOT)),
            "landmass", String.valueOf(w.landmass(p.getLocation().getBlockX(), p.getLocation().getBlockZ())),
            "biome", p.getLocation().getBlock().getBiome().getKey().toString());
        String place = local.region() != null ? net.ucucraft.weather.Lang.label(local.region())
            : lang.text(local.openSea() ? "info.open-sea" : "info.unmapped");
        lang.line(p, local.mapped() ? "info.here" : "info.here-from-biome", "place", place, "belt", lang.belt(local.belt()));
        lang.line(p, s.heatSource() > 0 ? "info.temperature-fire" : "info.temperature",
            "temperature", String.format(Locale.ROOT, "%.1f", s.felt()),
            "conditions", String.join(", ", s.conditions().stream().map(c -> lang.name("condition", c.key())).toList()));
        Vec wind = s.weather().wind();
        lang.line(p, "info.sky", "precipitation", String.format(Locale.ROOT, "%.2f", s.weather().precipitation()),
            "storm", String.format(Locale.ROOT, "%.2f", s.weather().storm()), "fog", String.format(Locale.ROOT, "%.2f", s.weather().fog()),
            "cloud", String.format(Locale.ROOT, "%.2f", s.weather().cloud()), "wind", String.format(Locale.ROOT, "%.2f", wind.length()),
            "direction", lang.name("compass", Vec.compass(wind.heading() + 180)));
        FogChoice fog = plugin.players().lastFog(p);
        if (fog != null && fog.density() > 0)
            lang.line(p, "info.fog", "profile", lang.name("fog", fog.profile()), "density", String.format(Locale.ROOT, "%.2f", fog.density()),
                "source", fog.source());
        var events = service().events().at(p.getLocation());
        if (!events.isEmpty()) lang.line(p, "info.events", "events", String.join(", ", events.stream().map(e -> lang.name("event", e)).toList()));
    }

    private void temp(Player p, WorldWeather w) {
        Snapshot s = service().snapshot(w, p.getLocation(), true);
        Temperature.Breakdown t = s.temperature();
        info(p, String.format(Locale.ROOT, "Mean %.1f, season %+.1f, day %+.1f, altitude %+.1f, weather %+.1f, events %+.1f, "
            + "shelter/cave %+.1f = %.1f°C; fire %+.1f → felt %.1f°C", t.mean(), t.season(), t.daily(), t.altitude(),
            t.weather(), t.events(), t.shelter(), t.total(), s.heatSource(), s.felt()));
        info(p, "Exposed to sky: " + s.exposed() + ", surface Y " + (s.local().surfaceY() == Integer.MIN_VALUE ? "unknown" : s.local().surfaceY()));
        GrowthListener g = plugin.growth();
        info(p, g.greenhouse(p.getLocation().getBlock()) ? "Greenhouse · crops buffered toward 22°C" : "No enclosed greenhouse here");
        StringBuilder sb = new StringBuilder("Growth here: ");
        for (Material m : List.of(Material.WHEAT, Material.CARROTS, Material.MELON_STEM, Material.SPRUCE_SAPLING, Material.CACTUS))
            sb.append(m.getKey().getKey()).append(String.format(Locale.ROOT, " %.0f%%  ", 100 * g.factor(m, p.getLocation().getBlock())));
        info(p, sb.toString());
    }

    private void season(Player p, WorldWeather w, String[] args) {
        Calendar cal = service().settings().calendar;
        String op = args.length > 1 ? args[1].toLowerCase(Locale.ROOT) : "info";
        switch (op) {
            case "set" -> {
                if (args.length < 3 || cal.indexOf(args[2]) < 0) {
                    error(p, "Usage: /climate season set <" + String.join("|", cal.seasons().stream().map(Season::key).toList()) + "> [day]");
                    return;
                }
                int day = args.length > 3 ? parseInt(args[3], 1) - 1 : 0;
                service().setSeason(w, cal.indexOf(args[2]), day);
                ok(p, "Now " + w.date(cal).season().displayName() + ", day " + (w.date(cal).dayOfSeason() + 1) + ".");
            }
            case "skip" -> {
                long days = args.length > 2 ? parseInt(args[2], 1) : 1;
                service().skipDays(w, days);
                ok(p, "Skipped " + days + " day(s): " + w.date(cal).season().displayName() + ", day " + (w.date(cal).dayOfSeason() + 1) + ".");
            }
            default -> {
                Calendar.Date d = w.date(cal);
                info(p, d.season().displayName() + " day " + (d.dayOfSeason() + 1) + "/" + d.season().days() + ", seasonal swing "
                    + String.format(Locale.ROOT, "%+.2f", cal.seasonalSwing(d.yearFraction())) + ", offset " + w.dayOffset + " days");
            }
        }
    }

    private void system(Player p, WorldWeather w, String[] args) {
        String op = args.length > 1 ? args[1].toLowerCase(Locale.ROOT) : "here";
        Location l = p.getLocation();
        switch (op) {
            case "list" -> {
                info(p, w.atmosphere.systems().size() + " systems:");
                for (WeatherSystem s : w.atmosphere.systems())
                    info(p, describe(s, l));
            }
            case "here" -> {
                int n = 0;
                for (WeatherSystem s : w.atmosphere.systems())
                    if (Math.hypot(s.x - l.getX(), s.z - l.getZ()) < s.radius * 1.5) {
                        info(p, describe(s, l));
                        n++;
                    }
                if (n == 0) info(p, "No system within 1.5 radii of you. /climate system list shows all.");
            }
            case "spawn" -> {
                if (args.length < 3 || w.atmosphere.type(args[2]) == null) {
                    error(p, "Usage: /climate system spawn <" + String.join("|", w.atmosphere.types().stream().map(SystemType::key).toList())
                        + "> [radius] [intensity] [minutes]");
                    return;
                }
                SystemType type = w.atmosphere.type(args[2]);
                var random = ThreadLocalRandom.current();
                double radius = args.length > 3 ? parseDouble(args[3], 0) : Shapes.pick(random, type.radius());
                double peak = args.length > 4 ? parseDouble(args[4], 0) : Shapes.pick(random, type.intensity());
                double minutes = args.length > 5 ? parseDouble(args[5], 0) : Shapes.pick(random, type.lifeMinutes());
                if (radius < 16 || peak <= 0 || minutes <= 0) {
                    error(p, "Radius must be at least 16, intensity and minutes positive.");
                    return;
                }
                var made = new WeatherSystem(type, l.getX(), l.getZ(), radius, peak, minutes * 60);
                made.age = made.lifeSeconds * 0.2;     // past the build-up, at full strength
                w.atmosphere.systems().add(made);
                ok(p, "Spawned " + describe(made, l) + ". It drifts with the wind; /climate wind set 0 0 to hold it still.");
            }
            case "clear" -> {
                int n = w.atmosphere.systems().size();
                w.atmosphere.clear();
                ok(p, "Removed " + n + " systems. New ones form at the next atmosphere tick unless timescale is 0.");
            }
            default -> error(p, "Usage: /climate system <here|list|spawn|clear>");
        }
    }

    private static String describe(WeatherSystem s, Location from) {
        double d = Math.hypot(s.x - from.getX(), s.z - from.getZ());
        return String.format(Locale.ROOT, "#%d %s at %d %d (%.0f blocks %s), r %.0f, strength %.2f, %s left, moving %.1f b/s %s",
            s.id, s.type.key(), Math.round(s.x), Math.round(s.z), d, Vec.compass(new Vec(s.x - from.getX(), s.z - from.getZ()).heading()),
            s.radius, s.strength(), Durations.format((long) ((s.lifeSeconds - s.age) * 1000)), s.velocity.length(),
            Vec.compass(s.velocity.heading()));
    }

    private void wind(Player p, WorldWeather w, String[] args) {
        String op = args.length > 1 ? args[1].toLowerCase(Locale.ROOT) : "show";
        switch (op) {
            case "set" -> {
                if (args.length < 4) {
                    error(p, "Usage: /climate wind set <from-degrees> <strength>  (0 north, 90 east; strength 0..1.5)");
                    return;
                }
                double from = parseDouble(args[2], 270), strength = parseDouble(args[3], 0.5);
                w.atmosphere.windOverride(Vec.fromCompass(from).times(strength));
                ok(p, "Prevailing wind held at " + strength + " from " + from + "°. /climate wind reset to release.");
            }
            case "reset" -> {
                w.atmosphere.windOverride(null);
                ok(p, "Prevailing wind follows the climate again.");
            }
            default -> {
                Vec prevailing = w.atmosphere.prevailing(p.getLocation().getX(), p.getLocation().getZ(), w.seconds);
                info(p, String.format(Locale.ROOT, "Prevailing %.2f from %s%s", prevailing.length(), Vec.compass(prevailing.heading() + 180),
                    w.atmosphere.windOverride() != null ? " (override)" : ""));
            }
        }
    }

    private void fog(Player p, String[] args) {
        if (args.length < 2 || args[1].equalsIgnoreCase("auto")) {
            plugin.players().fogOverride(p, null);
            plugin.players().skyOverride(p, null);
            ok(p, "Fog and sky follow the weather again.");
            return;
        }
        if (args[1].equalsIgnoreCase("eclipse") || args[1].equalsIgnoreCase("aurora") || args[1].equalsIgnoreCase("blood")) {
            double k = args.length > 2 ? Shapes.clamp01(parseDouble(args[2], 1)) : 1;
            var kind = args[1].equalsIgnoreCase("eclipse") ? SkyFx.Look.Kind.ECLIPSE
                : args[1].equalsIgnoreCase("blood") ? SkyFx.Look.Kind.BLOOD_MOON : SkyFx.Look.Kind.AURORA;
            plugin.players().skyOverride(p, new SkyFx.Look(kind, k));
            ok(p, "Showing the " + args[1].toLowerCase(Locale.ROOT) + " sky at " + k + ". /climate fog auto to restore.");
            if (service().fx() == null || !service().fx().sky().active())
                error(p, "The fog and sky data pack is not loaded: restart the server once.");
            return;
        }
        if (args[1].equalsIgnoreCase("off")) {
            plugin.players().fogOverride(p, FogChoice.NONE);
            ok(p, "Fog off for you. /climate fog auto to restore.");
            return;
        }
        Settings.FogProfile profile = service().settings().fog.profiles().get(args[1]);
        if (profile == null) {
            error(p, "Profiles: " + String.join(", ", service().settings().fog.profiles().keySet()) + ", eclipse, aurora, blood, off, auto");
            return;
        }
        double density = args.length > 2 ? Shapes.clamp01(parseDouble(args[2], 0.8)) : 0.8;
        plugin.players().fogOverride(p, new FogChoice(profile.key(), density, "override"));
        ok(p, "Showing " + profile.key() + " fog at " + density + ". /climate fog auto to restore.");
    }

    private void event(Player p, WorldWeather w, String[] args) {
        String op = args.length > 1 ? args[1].toLowerCase(Locale.ROOT) : "status";
        var events = service().events();
        switch (op) {
            case "list" -> {
                long now = System.currentTimeMillis();
                for (EventType t : events.types()) {
                    if (!t.schedules.isEmpty()) {
                        for (var rule : t.schedules) {
                            long wait = service().data().cooldownUntil(w.world.getName(), rule.key(t)) - now;
                            info(p, t.key + " / " + rule.id() + (!t.enabled ? " disabled" : wait > 0
                                ? " next roll in " + Durations.format(wait) : " ready"));
                        }
                        continue;
                    }
                    if (t instanceof CelestialType sky) {
                        long cd = service().data().cooldownUntil(w.world.getName(), t.key) - now;
                        boolean rolled = service().data().rolled(w.world.getName(), t.key) == sky.period(w);
                        info(p, t.key + (sky.enabled ? "" : " (disabled)") + ", " + Math.round(sky.chance * 100) + "% " + sky.per()
                            + (rolled ? ", rolled today" : "") + (cd > 0 ? ", cooldown " + Durations.format(cd) : ""));
                        continue;
                    }
                    long cd = service().data().cooldownUntil(w.world.getName(), t.key) - now;
                    info(p, t.key + (t.enabled ? "" : " (disabled)") + ", weight " + t.weight + " × season "
                        + w.date(service().settings().calendar).season().event(t.key) + (cd > 0 ? ", cooldown " + Durations.format(cd) : ""));
                }
            }
            case "start" -> {
                EventType t = args.length > 2 ? events.type(args[2]) : null;
                if (t == null) {
                    error(p, "Usage: /climate event start <" + String.join("|", events.types().stream().map(e -> e.key).toList()) + "> [natural]");
                    return;
                }
                if (t instanceof Aurora.Type && events.running(w.world, t.key)) {
                    error(p, "An aurora is already active. Look north from a cold belt at night.");
                    return;
                }
                if (t instanceof CelestialType && events.running(w.world, t.key)) {
                    error(p, t.key + " is already running in this world.");
                    return;
                }
                if (t instanceof VolcanicEruption.Type && events.running(w.world, t.key)) {
                    error(p, "An eruption is already running in this world.");
                    return;
                }
                boolean natural = args.length > 3 && args[3].equalsIgnoreCase("natural");
                EventType.Target target = natural ? t.pickTarget(service(), w, ThreadLocalRandom.current())
                    : t.forcedTarget(service(), w, p.getLocation());
                if (target == null) {
                    if (t instanceof Aurora.Type) {
                        error(p, !Aurora.Type.night(w) ? "Auroras need night (13000–22500 ticks)."
                            : "Start the aurora from a polar, subarctic or boreal belt. Check /climate info.");
                        return;
                    }
                    if (t instanceof SolarEclipse.Type) {
                        error(p, natural ? "A natural eclipse starts at dawn (0–1800 ticks)." : "Eclipses need daylight (0–11000 ticks).");
                        return;
                    }
                    if (t instanceof BloodMoon.Type) {
                        error(p, natural ? "A natural blood moon starts at nightfall (12500–14500 ticks) on an eligible moon phase."
                            : "Blood moons need night (12000–22000 ticks).");
                        return;
                    }
                    if (t instanceof MeteorShower.Type) {
                        error(p, "Meteor showers need night with time left before dawn (13000–20000 ticks).");
                        return;
                    }
                    if (t instanceof VolcanicEruption.Type && !natural) {
                        error(p, "No usable lava lake. Set /climate volcano bottom in the lava and /climate volcano top above it.");
                        return;
                    }
                    error(p, t.key + " cannot start naturally right now (time of day, belt, region, coast or volcano).");
                    return;
                }
                ActiveEvent e = events.start(t, w, target, !natural);
                if (e == null) error(p, "Another plugin cancelled " + t.key + ".");
                else ok(p, "Started " + t.key + " for " + Durations.format(e.durationTicks * 50)
                    + (e instanceof Aurora ? " over the cold belts" : e.center != null ? " at " + e.center.getBlockX() + " " + e.center.getBlockZ() + ", radius " + Math.round(e.radius) : " world-wide") + ".");
            }
            case "stop" -> {
                String key = args.length > 2 && !args[2].equalsIgnoreCase("all") ? args[2] : null;
                ok(p, "Stopped " + events.stop(w.world, key) + " event(s).");
            }
            default -> {
                var active = events.active(w.world);
                if (active.isEmpty()) info(p, "No events running in " + w.world.getName() + ".");
                for (ActiveEvent e : active)
                    info(p, e.key() + ": " + Durations.format(e.remainingTicks() * 50) + " left"
                        + (e instanceof Aurora ? ", cold belts" : e.center != null ? ", at " + e.center.getBlockX() + " " + e.center.getBlockZ() + " r " + Math.round(e.radius) : ", world-wide"));
            }
        }
    }

    private void volcano(Player p, WorldWeather w, String[] args) {
        String op = args.length > 1 ? args[1].toLowerCase(Locale.ROOT) : "list";
        String world = p.getWorld().getName();
        var list = new ArrayList<>(service().data().volcanoes(world));
        Location l = p.getLocation();
        switch (op) {
            case "bottom", "top" -> {
                DataStore.Volcano near = list.stream().min(Comparator.comparingDouble(v -> Math.hypot(v.x() - l.getX(), v.z() - l.getZ()))).orElse(null);
                if (near == null || Math.hypot(near.x() - l.getX(), near.z() - l.getZ()) > 128) {
                    error(p, "No volcano within 128 blocks. Add one first with /climate volcano add.");
                    return;
                }
                Integer bottom = near.lowerY(), top = near.upperY();
                Integer x = near.lowerX(), z = near.lowerZ();
                boolean settingBottom = op.equals("bottom");
                if (settingBottom) {
                    var seed = service().fluids().lakeSeed(l.getBlock());
                    if (seed == null) {
                        error(p, "Stand in the lava or directly above it to set the bottom.");
                        return;
                    }
                    bottom = seed.getY();
                    x = seed.getX();
                    z = seed.getZ();
                } else top = l.getBlockY();
                if (bottom != null && top != null && bottom >= top) {
                    error(p, "The bottom point must be below the top point.");
                    return;
                }
                list.set(list.indexOf(near), new DataStore.Volcano(near.x(), near.z(), x, bottom, z, top));
                service().data().volcanoes(world, list);
                service().data().saveIfDirty();
                if (settingBottom) {
                    var seed = w.world.getBlockAt(x, bottom, z);
                    ok(p, "Bottom set at " + x + " " + bottom + " " + z + ". Scanning the lake...");
                    CraterLake.preview(plugin, seed, service().fluids(), count -> {
                        if (p.isOnline()) info(p, "Found " + count + " connected lava blocks at Y " + seed.getY() + ".");
                    });
                } else ok(p, "Volcano top set to Y " + top + ".");
            }
            case "add" -> {
                if (args.length != 2) {
                    error(p, "Use /climate volcano add, then /climate volcano bottom and /climate volcano top.");
                    return;
                }
                list.removeIf(v -> v.x() == l.getBlockX() && v.z() == l.getBlockZ());
                list.add(new DataStore.Volcano(l.getBlockX(), l.getBlockZ(), null, null, null, null));
                service().data().volcanoes(world, list);
                service().data().saveIfDirty();
                ok(p, "Volcano registered at " + l.getBlockX() + " " + l.getBlockZ() + ". Set its bounds with /climate volcano bottom and /climate volcano top.");
            }
            case "remove" -> {
                DataStore.Volcano near = list.stream().min(Comparator.comparingDouble(v -> Math.hypot(v.x() - l.getX(), v.z() - l.getZ()))).orElse(null);
                if (near == null || Math.hypot(near.x() - l.getX(), near.z() - l.getZ()) > 64) {
                    error(p, "No volcano within 64 blocks.");
                    return;
                }
                list.remove(near);
                service().data().volcanoes(world, list);
                service().data().saveIfDirty();
                ok(p, "Removed the volcano at " + near.x() + " " + near.z() + ".");
            }
            default -> {
                var all = service().events().type("volcanic_eruption") instanceof VolcanicEruption.Type t
                    ? t.volcanoes(service(), world) : list;
                if (all.isEmpty()) info(p, "No volcanoes in " + world + ". /climate volcano add while standing on a crater.");
                for (DataStore.Volcano v : all) info(p, "Volcano at " + v.x() + " " + v.z()
                    + (v.lowerY() == null ? ", bottom auto" : ", bottom " + Objects.requireNonNullElse(v.lowerX(), v.x()) + "," + v.lowerY() + "," + Objects.requireNonNullElse(v.lowerZ(), v.z()))
                    + (v.upperY() == null ? ", top auto" : ", top Y " + v.upperY())
                    + (list.contains(v) ? "" : " (built in, events.yml)"));
            }
        }
    }

    /** In-game checks for the test protocol (docs/TEST_PROTOCOL.md, section 0). */
    private void selftest(Player p, WorldWeather w) {
        int fails = 0;
        Settings st = service().settings();
        fails += check(p, w != null, "World is simulated", "add " + p.getWorld().getName() + " to worlds in config.yml");
        if (w == null) return;
        fails += check(p, !st.systemTypes.isEmpty(), st.systemTypes.size() + " system types", "climate.yml systems is empty");
        fails += check(p, st.calendar.yearLength() > 0, st.calendar.seasons().size() + " seasons, year " + st.calendar.yearLength() + " days", "no seasons");
        fails += check(p, st.fog.profiles().containsKey("mist"), st.fog.profiles().size() + " fog profiles incl. mist", "fog.profiles needs mist");
        info(p, service().climate().hasMap() ? "Natural Resources map: connected" : "Natural Resources map: not installed (biome fallback)");
        Snapshot s = service().snapshot(w, p.getLocation(), true);
        fails += check(p, Double.isFinite(s.temperature().total()) && s.temperature().total() > -80 && s.temperature().total() < 80,
            String.format(Locale.ROOT, "Temperature %.1f°C", s.temperature().total()), "temperature out of range");
        // A test shower on the player must produce rain here.
        SystemType shower = w.atmosphere.types().stream().filter(t -> t.precipitation() > 0).findFirst().orElse(null);
        if (shower != null) {
            var test = new WeatherSystem(shower, p.getLocation().getX(), p.getLocation().getZ(), 200, 1, 600);
            test.age = 300;
            w.atmosphere.systems().add(test);
            double precip = w.atmosphere.sample(p.getLocation().getX(), p.getLocation().getZ(), w.seconds).precipitation();
            w.atmosphere.systems().remove(test);
            fails += check(p, precip > 0, String.format(Locale.ROOT, "Test %s gives precipitation %.2f%s", shower.key(), precip,
                precip < st.thresholds.rain() ? " (below the rain threshold: a dry region)" : ""), "a system on you gave no precipitation");
        }
        int calOk = 0;
        Calendar cal = st.calendar;
        for (int i = 0; i < cal.seasons().size(); i++) if (cal.date(cal.seasonStart(i) * Calendar.TICKS_PER_DAY, 0).seasonIndex() == i) calOk++;
        fails += check(p, calOk == cal.seasons().size(), "Calendar maps every season start", "calendar season starts are off");
        for (EventType t : service().events().types()) {
            if (!t.enabled) continue;
            boolean volcano = t.key.equals("volcanic_eruption");
            if (volcano && t instanceof VolcanicEruption.Type vt && vt.volcanoes(service(), w.world.getName()).isEmpty())
                info(p, "  ! volcanic_eruption: no volcanoes in this world (/climate volcano add); register a lava lake first");
        }
        var fx = service().fx();
        fails += check(p, fx != null && fx.sky().active(), "Fog and sky data pack loaded (" + (fx != null && fx.sky().active()
            ? fx.sky().layout().slots() + " looks" : "none") + ")", "restart the server once so the bootstrap can register it");
        info(p, fx != null && fx.hasPack(p) ? "Weather resource pack: loaded for you"
            : "Weather resource pack: not loaded for you (models and custom sounds fall back; /climate pack resends)");
        double wheat = plugin.growth().factor(Material.WHEAT, p.getLocation().getBlock());
        fails += check(p, wheat >= 0 && wheat <= 1, String.format(Locale.ROOT, "Wheat growth factor %.2f", wheat), "growth factor out of range");
        if (fails == 0) ok(p, "Self-test passed.");
        else error(p, "Self-test: " + fails + " failure(s).");
    }

    private static int check(Player p, boolean pass, String what, String fix) {
        p.sendMessage(Component.text((pass ? "  ✔ " : "  ✘ ") + what + (pass ? "" : ": " + fix), pass ? NamedTextColor.GREEN : NamedTextColor.RED));
        return pass ? 0 : 1;
    }

    private static int parseInt(String s, int fallback) {
        try {
            return Integer.parseInt(s);
        } catch (NumberFormatException e) {
            return fallback;
        }
    }

    private static double parseDouble(String s, double fallback) {
        try {
            return Double.parseDouble(s);
        } catch (NumberFormatException e) {
            return fallback;
        }
    }

    private void pack(Player p) {
        var fx = service().fx();
        if (fx == null) return;
        info(p, fx.hasPack(p) ? "You have the weather resource pack." : "You do not have the weather resource pack loaded.");
        Integer slot = fx.sky().slot(p);
        info(p, "Sky look: " + (slot == null ? "plain" : "slot " + slot) + (fx.sky().active() ? "" : " (data pack not loaded)"));
        if (fx.pack().send(p)) ok(p, "Sent the pack again.");
        else error(p, "Could not send the pack (resource-pack.enabled, host or public-address in config.yml).");
    }

    private List<String> complete(CommandSender sender, String[] args) {
        Stream<String> opts = Stream.empty();
        boolean admin = sender.hasPermission(ADMIN);
        if (args.length == 1) opts = admin ? SUBS.stream() : sender.hasPermission(USE) ? PLAYER_SUBS.stream() : Stream.empty();
        else if (args.length == 2 && args[0].equalsIgnoreCase("hud")) opts = Stream.of("on", "off");
        else if (admin) {
            String sub = args[0].toLowerCase(Locale.ROOT);
            Settings st = service().settings();
            if (args.length == 2) opts = switch (sub) {
                case "debug" -> Stream.of("on", "off");
                case "season" -> Stream.of("info", "set", "skip");
                case "system" -> Stream.of("here", "list", "spawn", "clear");
                case "wind" -> Stream.of("show", "set", "reset");
                case "fog" -> Stream.concat(st.fog.profiles().keySet().stream(), Stream.of("eclipse", "aurora", "blood", "off", "auto"));
                case "event" -> Stream.of("status", "list", "start", "stop");
                case "volcano" -> Stream.of("list", "add", "bottom", "top", "remove");
                case "timescale" -> Stream.of("1", "10", "60", "0");
                default -> Stream.empty();
            };
            else if (args.length == 3) opts = switch (sub + " " + args[1].toLowerCase(Locale.ROOT)) {
                case "season set" -> st.calendar.seasons().stream().map(Season::key);
                case "system spawn" -> st.systemTypes.stream().map(SystemType::key);
                case "event start", "event stop" -> service().events().types().stream().map(t -> t.key);
                default -> Stream.empty();
            };
            else if (args.length == 4 && args[0].equalsIgnoreCase("event") && args[1].equalsIgnoreCase("start"))
                opts = Stream.of("natural");
        }
        String prefix = args[args.length - 1].toLowerCase(Locale.ROOT);
        return new ArrayList<>(opts.filter(s -> s.toLowerCase(Locale.ROOT).startsWith(prefix)).toList());
    }

    // Admin test output stays English (see CONVENTIONS.md), under the plugin's chat prefix.
    private static void ok(CommandSender to, String text) {
        say(to, text, NamedTextColor.GREEN);
    }

    private static void info(CommandSender to, String text) {
        say(to, text, NamedTextColor.GRAY);
    }

    private static void error(CommandSender to, String text) {
        say(to, text, NamedTextColor.RED);
    }

    private static void say(CommandSender to, String text, NamedTextColor color) {
        var prefix = net.kyori.adventure.text.minimessage.MiniMessage.miniMessage().deserialize(net.ucucraft.weather.Lang.get().prefix());
        to.sendMessage(prefix.append(Component.text(text, color)));
    }
}
