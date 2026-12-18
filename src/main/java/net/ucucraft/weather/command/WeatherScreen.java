package net.ucucraft.weather.command;

import com.ucucraft.ui.core.Box;
import com.ucucraft.ui.core.FontMetrics;
import com.ucucraft.ui.core.Icon;
import com.ucucraft.ui.core.IconRef;
import com.ucucraft.ui.core.Node;
import com.ucucraft.ui.session.Kit;
import com.ucucraft.ui.session.Screen;
import com.ucucraft.ui.session.UiSession;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;
import net.kyori.adventure.text.Component;
import net.ucucraft.weather.command.WeatherReport.Entry;
import net.ucucraft.weather.model.DailyWeather;

import static net.kyori.adventure.text.Component.text;
import static net.ucucraft.weather.command.WeatherReport.percent;

/** Player-facing screens use the same panel, cursor and back stack as the Charter Hall. */
final class WeatherScreen extends Screen {
    private enum Page {
        NOW("ui.title-now"), FORECAST("ui.regional-outlook"), HERE("ui.title-here"), GUIDE("ui.title-guide");
        final String title;
        Page(String title) { this.title = title; }
    }

    private final Supplier<WeatherReport> source;
    private final Page page;
    private final Kit.Scroll scroll = new Kit.Scroll();
    private int total, visible;
    private long sampleTick = -1;
    private WeatherReport report;

    WeatherScreen(Supplier<WeatherReport> source) { this(source, Page.NOW); }
    private WeatherScreen(Supplier<WeatherReport> source, Page page) {
        this.source = source;
        this.page = page;
    }

    WeatherScreen guide() { return new WeatherScreen(source, Page.GUIDE); }
    @Override public Component title() { return text(L().text(page.title)); }

    private static net.ucucraft.weather.Lang L() { return net.ucucraft.weather.Lang.get(); }
    @Override public int refreshTicks() { return page == Page.GUIDE ? 0 : 20; }
    @Override public void onShow(UiSession ui) { report = null; }
    @Override public void onScroll(UiSession ui, int delta) { scroll.by(delta, total, visible); }

    @Override public Node<?> render(UiSession ui, float width, float height) {
        // Hover and wheel input must not repeat the nearby heat-source search.
        long tick = ui.ticks() / 20;
        if (report == null || (page != Page.GUIDE && tick != sampleTick)) {
            report = source.get();
            sampleTick = tick;
        }
        return switch (page) {
            case NOW -> now(ui, width);
            case FORECAST -> forecast(ui.kit(), width);
            case HERE -> list(ui.kit(), width, height, report.details());
            case GUIDE -> list(ui.kit(), width, height, report.guide());
        };
    }

    private Box now(UiSession ui, float width) {
        Kit kit = ui.kit();
        var r = report;
        var place = Box.row(kit.heading(text(r.region())).scale(1.2f).minScale(.85f).grow(1),
            kit.muted(r.date())).gap(6).cross(Box.Align.CENTER).height(14);
        var current = kit.card().id("current").width((width-6)*.48f).padding(8).main(Box.Align.BETWEEN).add(
            Box.row(Icon.of(IconRef.of("minecraft:" + icon(r.headlineKey())), 26),
                Box.column(kit.muted(L().text("ui.feels-like")), kit.text(r.degrees()).scale(1.8f).color(kit.c("title")))
                    .gap(3).grow(1)).gap(9).cross(Box.Align.CENTER),
            kit.divider(),
            Box.row(kit.text(r.headline()).scale(1.2f).color(kit.c("info")).grow(1),
                kit.muted(r.cover())).gap(4).cross(Box.Align.CENTER));
        if (!r.forecast().isEmpty()) current.add(stat(kit, L().text("ui.today"), r.today()));
        var sky = kit.sunken().id("sky").grow(1).padding(8).main(Box.Align.BETWEEN).add(
            meter(kit, L().text("ui.wind") + "  ·  " + r.wind(), r.strength(), "accent"),
            meter(kit, L().text("ui.precipitation"), r.precipitation(), "info"),
            meter(kit, L().text("ui.cloud-cover"), r.clouds(), "text-muted"),
            stat(kit, L().text("ui.visibility"), r.visibility()));
        var details = kit.card().id("details").gap(3).padding(6).hover(kit.c("surface-hover"))
            .hoverAccent(kit.c("accent")).tooltip(text(L().text("ui.details-tip")))
            .onClick(() -> ui.push(new WeatherScreen(source, Page.HERE)))
            .add(stat(kit, L().text("ui.events-here"), summary(r.events())), stat(kit, L().text("ui.climate-effects"), summary(r.effects())));
        var actions = Box.row().gap(6).height(18);
        if (!r.forecast().isEmpty())
            actions.add(kit.primary("forecast", text(L().text("ui.forecast-button")), text(L().text("ui.forecast-tip")),
                () -> ui.push(new WeatherScreen(source, Page.FORECAST))).grow(1));
        actions.add(kit.iconButton("guide", IconRef.of("minecraft:book"), text(L().text("ui.title-guide")),
            text(L().text("ui.guide-tip")), () -> ui.push(guide())).grow(1));
        return Box.column(place, Box.row(current, sky).gap(6).grow(1), details, actions).id("weather").gap(5);
    }

    private static String summary(List<String> entries) {
        return entries.isEmpty() ? L().text("ui.none") : entries.getFirst() + (entries.size() > 1 ? "  +" + (entries.size()-1) : "");
    }

    private static Box stat(Kit kit, String label, String value) {
        return Box.row(kit.muted(label), kit.text(value).right().grow(1)).gap(5).cross(Box.Align.CENTER);
    }

    private static Box meter(Kit kit, String name, double value, String token) {
        return Box.column(stat(kit, name, percent(value)), kit.bar(value, 3, token)).gap(2);
    }

    private Box forecast(Kit kit, float width) {
        var days = Box.row().gap(4).grow(1);
        for (int i = 0; i < report.forecast().size(); i++) {
            var day = report.forecast().get(i);
            var card = kit.card().id("day-" + i).width((width-12)/4).padding(6).main(Box.Align.BETWEEN);
            if (i == 0) card.border(kit.c("accent"), 1);
            card.add(kit.text(i == 0 ? L().text("ui.today") : i == 1 ? L().text("ui.tomorrow") : L().text("ui.in-days", "days", String.valueOf(i)))
                    .center().color(kit.c(i == 0 ? "accent" : "text-muted")),
                Box.row(Icon.of(IconRef.of("minecraft:" + icon(day.key())), 22)).main(Box.Align.CENTER),
                kit.heading(text(day.name())).scale(1.15f).center(),
                kit.muted(day.season() + " " + day.day()).center().minScale(.8f));
            days.add(card);
        }
        return Box.column(kit.heading(text(report.region())), days,
            kit.sunken().padding(6).add(kit.text(tip(report.forecast().getFirst().weather())),
                kit.muted(L().text("ui.forecast-note")).minScale(.85f)))
            .id("forecast-page").gap(7);
    }

    private static String tip(DailyWeather weather) {
        return L().text("ui.tip." + weather.name().toLowerCase(java.util.Locale.ROOT));
    }

    private static String icon(String condition) {
        return switch (condition) {
            case "rain", "rainy" -> "water_bucket";
            case "blizzard", "snow", "frosty" -> "snowball";
            case "slippery" -> "ice";
            case "windy" -> "feather";
            case "fog", "misty", "cloudy" -> "white_wool";
            case "storm" -> "lightning_rod";
            case "hot" -> "blaze_powder";
            default -> "sunflower";
        };
    }

    // Scroll by wrapped lines so even large sets of configured effects remain readable.
    private Box list(Kit kit, float width, float height, List<Entry> entries) {
        record Line(String value, boolean heading) {}
        var lines = new ArrayList<Line>();
        for (Entry entry : entries) {
            for (String line : FontMetrics.wrap(entry.name(), (int)width-24, false)) lines.add(new Line(line,true));
            for (String line : FontMetrics.wrap(entry.value().isBlank() ? L().text("ui.none") : entry.value(), (int)width-24, false))
                lines.add(new Line(line,false));
        }
        total = lines.size();
        visible = Math.max(1, (int)((height-16)/13));
        int first = scroll.clampTo(total, visible);
        var rows = kit.sunken().id("rows").padding(8).gap(3).grow(1);
        for (int i=first; i<Math.min(first+visible,total); i++) {
            Line line = lines.get(i);
            rows.add(kit.text(line.value()).color(kit.c(line.heading() ? "accent" : "text")).height(10));
        }
        Box list = Box.row(rows).id("entries").gap(4);
        if (visible < total) list.add(kit.scrollbar(first, visible, total).id("scrollbar"));
        return list;
    }
}
