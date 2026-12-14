package net.ucucraft.weather.command;

import io.papermc.paper.dialog.Dialog;
import io.papermc.paper.registry.data.dialog.ActionButton;
import io.papermc.paper.registry.data.dialog.DialogBase;
import io.papermc.paper.registry.data.dialog.action.DialogAction;
import io.papermc.paper.registry.data.dialog.body.DialogBody;
import io.papermc.paper.registry.data.dialog.type.DialogType;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.stream.Collectors;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.format.NamedTextColor;
import net.ucucraft.weather.Settings;
import net.ucucraft.weather.WeatherPlugin;
import net.ucucraft.weather.model.Conditions;
import net.ucucraft.weather.model.Vec;
import net.ucucraft.weather.util.Durations;
import net.ucucraft.weather.world.WorldWeather;
import org.bukkit.entity.Player;

final class WeatherDialog {
    private WeatherDialog() {}

    static void open(WeatherPlugin plugin, Player p, WorldWeather w, boolean guide) {
        var service = plugin.service();
        var body = new ArrayList<DialogBody>();
        var settings = service.settings();
        if (guide) {
            row(body, "Weather systems", names(settings.systemTypes.stream().map(t -> t.key()).toList()));
            row(body, "Events", names(service.events().types().stream().filter(t -> t.enabled).map(t -> t.key).toList()));
            if (settings.greenhouses) row(body, "Greenhouse", "Close all walls under a flat glass roof to buffer crop temperatures.");
            if (settings.effects.enabled()) {
                row(body, "Slippery ground", "Sprinting carries you farther outdoors. Sneak to keep your footing.");
                row(body, "Earthquakes", "Crouch to brace for the main shock and aftershocks.");
                for (var rule : settings.effects.rules()) {
                    String when = names(rule.when().stream().map(Conditions::key).toList());
                    if (rule.exposed() != null) when += rule.exposed() ? " outdoors" : " under cover";
                    row(body, when, effects(rule));
                }
                if (settings.effects.windSpeed().enabled()) row(body, "Wind outdoors", "A tailwind speeds you up. A headwind slows you down.");
            } else row(body, "Climate effects", "Disabled");
        } else {
            var snap = service.snapshot(w, p.getLocation(), true);
            var day = snap.date();
            var fog = plugin.players().lastFog(p);
            row(body, day.season().displayName() + " · Day " + (day.dayOfSeason() + 1),
                snap.local().region() == null ? snap.local().belt().displayName() : label(snap.local().region()));
            row(body, "Regional outlook", label(snap.outlook().name().toLowerCase(Locale.ROOT)));
            row(body, names(snap.conditions().stream().map(Conditions::key).toList()),
                String.format(Locale.ROOT, "Feels like %.1f °C · %s", snap.felt(), snap.exposed() ? "Open sky" : "Sheltered"));
            var wind = snap.weather().wind();
            row(body, "Wind", String.format(Locale.ROOT, "From %s · %.0f%% strength", Vec.compass(wind.heading() + 180), wind.length() * 100));
            row(body, "Visibility", fog == null || fog.density() < 0.03 ? "Clear air" : label(fog.profile()) + " · " + Math.round(fog.density() * 100) + "% density");
            if (settings.effects.enabled() && p.getGameMode() != org.bukkit.GameMode.CREATIVE
                    && p.getGameMode() != org.bukkit.GameMode.SPECTATOR) {
                var localEffects = settings.effects.rules().stream().filter(r -> r.matches(snap.conditions(), snap.exposed()))
                    .map(WeatherDialog::effects).filter(name -> !name.isBlank()).toList();
                if (!localEffects.isEmpty()) row(body, "Climate effects", String.join(" · ", localEffects));
            }
            var active = service.events().active(w.world).stream().filter(e -> e.covers(p.getLocation()))
                .map(e -> label(e.key()) + " (" + Durations.format(e.remainingTicks() * 50) + ")").toList();
            row(body, "Events here", active.isEmpty() ? "None" : String.join(", ", active));
        }
        var title = Component.text(guide ? "Weather field guide" : "Local weather", NamedTextColor.AQUA);
        var next = ActionButton.create(Component.text(guide ? "Local weather" : "Field guide"), null, 150,
            DialogAction.staticAction(ClickEvent.runCommand(guide ? "/uw" : "/uw guide")));
        var close = ActionButton.create(Component.translatable("gui.done"), null, 100, null);
        p.showDialog(Dialog.create(b -> b.empty().base(DialogBase.builder(title).pause(false).body(body).build())
            .type(DialogType.multiAction(List.of(next), close, 1))));
    }

    private static String effects(Settings.Rule rule) {
        var labels = new ArrayList<String>();
        for (var effect : rule.effects()) labels.add(label(effect.type().getKey().getKey()) + " " + (effect.amplifier() + 1));
        if (rule.freezeTicks() > 0) labels.add("Freezing");
        if (rule.exhaustion() > 0) labels.add("Extra exhaustion");
        return String.join(" · ", labels);
    }

    private static String names(List<String> keys) {
        return keys.stream().map(WeatherDialog::label).collect(Collectors.joining(", "));
    }

    private static String label(String key) {
        String words = key.replace('_', ' ');
        return Character.toUpperCase(words.charAt(0)) + words.substring(1);
    }

    private static void row(List<DialogBody> body, String name, String value) {
        body.add(DialogBody.plainMessage(Component.text(name, NamedTextColor.AQUA)
            .append(Component.newline()).append(Component.text(value, NamedTextColor.WHITE)), 310));
    }
}
