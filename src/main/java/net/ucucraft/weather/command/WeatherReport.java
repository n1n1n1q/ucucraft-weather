package net.ucucraft.weather.command;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.stream.Collectors;
import net.ucucraft.weather.Settings;
import net.ucucraft.weather.WeatherPlugin;
import net.ucucraft.weather.model.Calendar;
import net.ucucraft.weather.model.Conditions;
import net.ucucraft.weather.model.DailyWeather;
import net.ucucraft.weather.model.Vec;
import net.ucucraft.weather.util.Durations;
import net.ucucraft.weather.world.WorldWeather;
import org.bukkit.GameMode;
import org.bukkit.entity.Player;

/** One reading supplies the screen and the standalone Paper dialog. */
record WeatherReport(String region, String season, int day, int days, String headline, String conditions,
                     double felt, boolean exposed, String wind, double strength, double precipitation,
                     double clouds, String visibility, List<String> events, List<String> effects,
                     List<Outlook> forecast, List<Entry> guide) {
    record Entry(String name, String value) {}
    record Outlook(String season, int day, DailyWeather weather) {
        String name() { return label(weather.name().toLowerCase(Locale.ROOT)); }
    }

    static WeatherReport read(WeatherPlugin plugin, Player p, WorldWeather w) {
        var service = plugin.service();
        var settings = service.settings();
        var loc = p.getLocation();
        var snap = service.snapshot(w, loc, true);
        var date = snap.date();
        var fog = plugin.players().lastFog(p);
        String visibility = fog == null || fog.density() < .03 ? "Clear air"
            : label(fog.profile()) + " · " + percent(fog.density());
        List<String> effects = List.of();
        if (settings.effects.enabled() && p.getGameMode() != GameMode.CREATIVE && p.getGameMode() != GameMode.SPECTATOR)
            effects = settings.effects.rules().stream().filter(r -> r.matches(snap.conditions(), snap.exposed()))
                .map(WeatherReport::effects).filter(name -> !name.isBlank()).toList();
        var active = service.events().active(w.world).stream().filter(e -> e.covers(loc))
            .map(e -> label(e.key()) + " (" + Durations.format(e.remainingTicks() * 50) + ")").toList();
        var wind = snap.weather().wind();
        String region = snap.local().region();
        var forecast = settings.dailyWeather ? forecast(settings.calendar, date.day(), w.world.getSeed(),
            DailyWeather.region(region, loc.getBlockX(), loc.getBlockZ()), settings.climate.region(region).wetness()) : List.<Outlook>of();
        return new WeatherReport(region == null ? snap.local().belt().displayName() : label(region),
            date.season().displayName(), date.dayOfSeason()+1, date.season().days(),
            label(Conditions.headline(snap.conditions()).key()),
            names(snap.conditions().stream().map(Conditions::key).toList()), snap.felt(), snap.exposed(),
            wind.length() < .005 ? "Calm" : "From " + Vec.compass(wind.heading()+180), wind.length(),
            snap.weather().precipitation(), snap.weather().cloud(), visibility, active, effects, forecast, guide(plugin));
    }

    // The absolute calendar day already includes admin offsets. Resolve each season independently.
    static List<Outlook> forecast(Calendar calendar, long today, long seed, String region, double wetness) {
        var days = new ArrayList<Outlook>();
        for (int i = 0; i < 4; i++) {
            var date = calendar.date(0, today+i);
            days.add(new Outlook(date.season().displayName(), date.dayOfSeason()+1,
                DailyWeather.forecast(seed, date.day(), region, date.season().key(), wetness)));
        }
        return List.copyOf(days);
    }

    String degrees() { return String.format(Locale.ROOT, "%.1f °C", felt); }
    String cover() { return exposed ? "Open sky" : "Sheltered"; }
    String date() { return season + " · Day " + day + " of " + days; }
    String today() { return forecast.getFirst().name(); }
    /** The whole forecast on one line, for the dialog. */
    String outlook() {
        return today() + " today, then " + forecast.stream().skip(1).map(d -> d.name().toLowerCase(Locale.ROOT))
            .collect(Collectors.joining(", "));
    }
    static String percent(double value) { return Math.round(100 * value) + "%"; }

    List<Entry> summary() {
        var rows = new ArrayList<Entry>();
        rows.add(new Entry(date(), region));
        if (!forecast.isEmpty()) rows.add(new Entry("Regional outlook", outlook()));
        rows.addAll(details());
        return rows;
    }

    List<Entry> details() {
        return List.of(new Entry("Events here", events.isEmpty() ? "None" : String.join(", ", events)),
            new Entry("Climate effects", effects.isEmpty() ? "None" : String.join(" · ", effects)),
            new Entry("Current conditions", conditions),
            new Entry("Exposure", cover() + " · Feels like " + degrees()),
            new Entry("Wind", wind + " · " + percent(strength) + " strength"),
            new Entry("Visibility", visibility));
    }

    private static List<Entry> guide(WeatherPlugin plugin) {
        var rows = new ArrayList<Entry>();
        var service = plugin.service();
        var settings = service.settings();
        rows.add(new Entry("Weather systems", names(settings.systemTypes.stream().map(t -> t.key()).toList())));
        rows.add(new Entry("Events", names(service.events().types().stream().filter(t -> t.enabled).map(t -> t.key).toList())));
        if (settings.greenhouses) rows.add(new Entry("Greenhouse", "Close all walls under a flat glass roof to buffer crop temperatures."));
        if (service.events().types().stream().anyMatch(t -> t.enabled && t.key.equals("earthquake")))
            rows.add(new Entry("Earthquakes", "Crouch to brace for the main shock and aftershocks."));
        if (settings.effects.enabled()) {
            rows.add(new Entry("Slippery ground", "Sprinting carries you farther outdoors. Sneak to keep your footing."));
            for (var rule : settings.effects.rules()) {
                String when = names(rule.when().stream().map(Conditions::key).toList());
                if (rule.exposed() != null) when += rule.exposed() ? " outdoors" : " under cover";
                rows.add(new Entry(when, effects(rule)));
            }
            if (settings.effects.windSpeed().enabled()) rows.add(new Entry("Wind outdoors", "A tailwind speeds you up. A headwind slows you down."));
        } else rows.add(new Entry("Climate effects", "Disabled"));
        return List.copyOf(rows);
    }

    private static String effects(Settings.Rule rule) {
        var labels = new ArrayList<String>();
        for (var effect : rule.effects()) labels.add(label(effect.type().getKey().getKey()) + " " + (effect.amplifier() + 1));
        if (rule.freezeTicks() > 0) labels.add("Freezing");
        if (rule.exhaustion() > 0) labels.add("Extra exhaustion");
        return String.join(" · ", labels);
    }

    private static String names(List<String> keys) {
        return keys.stream().map(WeatherReport::label).collect(Collectors.joining(", "));
    }

    private static String label(String key) {
        if (key == null || key.isBlank()) return "Unknown";
        String words = key.replace('_', ' ');
        return Character.toUpperCase(words.charAt(0)) + words.substring(1);
    }

}
