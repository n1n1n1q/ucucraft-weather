package net.ucucraft.weather.command;

import io.papermc.paper.dialog.Dialog;
import io.papermc.paper.registry.data.dialog.ActionButton;
import io.papermc.paper.registry.data.dialog.DialogBase;
import io.papermc.paper.registry.data.dialog.action.DialogAction;
import io.papermc.paper.registry.data.dialog.body.DialogBody;
import io.papermc.paper.registry.data.dialog.type.DialogType;
import java.util.ArrayList;
import java.util.List;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.format.NamedTextColor;
import net.ucucraft.weather.WeatherPlugin;
import net.ucucraft.weather.world.WorldWeather;
import org.bukkit.entity.Player;

final class WeatherDialog {
    private WeatherDialog() {}

    static void open(WeatherPlugin plugin, Player p, WorldWeather w, boolean guide) {
        var body = new ArrayList<DialogBody>();
        var report = WeatherReport.read(plugin, p, w);
        for (var entry : guide ? report.guide() : report.summary()) row(body, entry.name(), entry.value());
        var title = Component.text(guide ? "Weather field guide" : "Local weather", NamedTextColor.AQUA);
        var next = ActionButton.create(Component.text(guide ? "Local weather" : "Field guide"), null, 150,
            DialogAction.staticAction(ClickEvent.runCommand(guide ? "/uw" : "/uw guide")));
        var close = ActionButton.create(Component.translatable("gui.done"), null, 100, null);
        p.showDialog(Dialog.create(b -> b.empty().base(DialogBase.builder(title).pause(false).body(body).build())
            .type(DialogType.multiAction(List.of(next), close, 1))));
    }

    private static void row(List<DialogBody> body, String name, String value) {
        body.add(DialogBody.plainMessage(Component.text(name, NamedTextColor.AQUA)
            .append(Component.newline()).append(Component.text(value, NamedTextColor.WHITE)), 310));
    }
}
