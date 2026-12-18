package net.ucucraft.weather.command;

import static org.junit.jupiter.api.Assertions.*;

import com.ucucraft.ui.core.DrawOp;
import com.ucucraft.ui.core.FontMetrics;
import com.ucucraft.ui.core.Node;
import com.ucucraft.ui.core.Patch;
import com.ucucraft.ui.lint.VisualLint;
import com.ucucraft.ui.preview.Rasterizer;
import com.ucucraft.ui.session.Host;
import com.ucucraft.ui.session.Interrupt;
import com.ucucraft.ui.session.UiConfig;
import com.ucucraft.ui.session.UiSession;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;
import javax.imageio.ImageIO;
import net.ucucraft.weather.command.WeatherReport.Entry;
import net.ucucraft.weather.command.WeatherReport.Outlook;
import net.ucucraft.weather.model.Calendar;
import net.ucucraft.weather.model.DailyWeather;
import net.ucucraft.weather.model.Season;
import org.junit.jupiter.api.Test;

class WeatherScreenTest {
    private static final UiConfig CONFIG = UiConfig.defaults();
    private static final List<Outlook> DAYS = List.of(new Outlook("Autumn", 13, DailyWeather.WINDY),
        new Outlook("Autumn", 14, DailyWeather.MISTY), new Outlook("Winter", 1, DailyWeather.FROSTY),
        new Outlook("Winter", 2, DailyWeather.FAIR));

    private static WeatherReport reading(List<Outlook> days) {
        return new WeatherReport("Shiverfjord", "Autumn", 13, 14, "storm", "Storm", "Rain, storm, windy, cold, day",
            3.5, true, "From NW", .84, .68, .93, "Sea mist · 28%",
            List.of("Earthquake (1m 12s)", "Aurora (8m)"), List.of("Slowness 1", "Extra exhaustion"), days,
            List.of(new Entry("Weather systems", "Rain front, thunderstorm, cyclone, sea mist"),
                new Entry("Events", "Earthquake, tsunami, volcanic eruption, aurora, eclipse"),
                new Entry("Greenhouse", "Close all walls under a flat glass roof to buffer crop temperatures."),
                new Entry("Slippery ground", "Sprinting carries you farther outdoors. Sneak to keep your footing."),
                new Entry("Earthquakes", "Crouch to brace for the main shock and aftershocks."),
                new Entry("Wind outdoors", "A tailwind speeds you up. A headwind slows you down."),
                new Entry("Blizzard outdoors", "Slowness 1, freezing")));
    }

    @Test void outlookUsesCalendarOffsetAndRollsAcrossYears() {
        var cal = new Calendar(List.of(new Season("spring","Spring",2,Map.of(),Map.of(),1),
            new Season("winter","Winter",2,Map.of(),Map.of(),1)));
        var outlook = WeatherReport.forecast(cal, -1, 75L, "fjord", .75);
        assertEquals(List.of("Winter","Spring","Spring","Winter"), outlook.stream().map(Outlook::season).toList());
        assertEquals(List.of(2,1,2,1), outlook.stream().map(Outlook::day).toList());
        assertEquals(DailyWeather.forecast(75L,0,"fjord","spring",.75), outlook.get(1).weather());
    }

    @Test void dashboardNavigationAndPreviews() throws IOException {
        var ui = open(new WeatherScreen(() -> reading(DAYS)));
        preview(ui,"local-weather");
        for (String id : List.of("forecast", "details", "guide")) {
            var hit = ui.frame().hitById(id);
            assertNotNull(hit, id);
            ui.pointer(hit.bounds().cx(), hit.bounds().cy());
            settle(ui);
            lint(ui);
            ui.click(Node.Click.PRIMARY);
            settle(ui);
            assertEquals(2, ui.depth(), id);
            preview(ui,id);
            if (id.equals("guide")) {
                assertFalse(shows(ui,"Blizzard outdoors"));
                ui.scroll(100);
                settle(ui);
                lint(ui);
                assertTrue(shows(ui,"Blizzard outdoors"));
            }
            if (id.equals("forecast")) assertTrue(shows(ui,"Winter 1"));
            if (id.equals("details")) assertTrue(shows(ui,"Aurora"));
            ui.back();
            settle(ui);
            assertEquals(1, ui.depth());
        }
        ui.interrupt(Interrupt.DAMAGE);
        assertFalse(ui.isOpen());
    }

    @Test void redrawsReuseTheReadingAndDisabledForecastHasNoButton() {
        var count = new AtomicInteger();
        var ui = open(new WeatherScreen(() -> {
            count.incrementAndGet();
            return reading(List.of());
        }));
        assertNull(ui.frame().hitById("forecast"));
        assertNotNull(ui.frame().hitById("guide"));
        for (int i = 0; i < 10; i++) ui.render();
        lint(ui);
        assertEquals(1, count.get());
        for (int i = 0; i < 20; i++) ui.tick();
        assertEquals(2, count.get());
    }

    @Test void longestReadingsStayInsideTheirCards() throws IOException {
        var days = List.of(new Outlook("Midwinter", 28, DailyWeather.SLIPPERY), new Outlook("Midwinter", 29, DailyWeather.SLIPPERY),
            new Outlook("Midwinter", 30, DailyWeather.SLIPPERY), new Outlook("Midwinter", 31, DailyWeather.SLIPPERY));
        var events = List.of("Volcanic eruption (12m 34s)", "Meteor shower (12m 34s)", "Solar eclipse (12m 34s)", "Sandstorm (12m 34s)",
            "Earthquake (12m 34s)", "Tsunami (12m 34s)", "Cold snap (12m 34s)");
        var effects = List.of("Slowness 2 · Mining fatigue 1 · Freezing", "Mining fatigue 1 · Freezing", "Hunger 1 · Extra exhaustion");
        for (var outlook : List.of(days, List.<Outlook>of())) {
            var r = new WeatherReport("Whisperdeep", "Midwinter", 28, 31, "blizzard", "Blizzard", "Slippery, snow, storm, blizzard, fog, windy, cold, night",
                -38.5, false, "From NW", 1.5, 1, 1, "Pale garden · 100%", events, effects, outlook,
                List.of(new Entry("Storm, blizzard, cold, night outdoors", effects.getFirst())));
            assertEquals(!outlook.isEmpty(), r.summary().stream().anyMatch(e -> e.value().equals("Slippery today, then slippery, slippery, slippery")));
            var ui = open(new WeatherScreen(() -> r));
            preview(ui, outlook.isEmpty() ? "long-no-outlook" : "long");
            assertFalse(ui.frame().ops().stream().anyMatch(op -> op instanceof DrawOp.TextOp line
                && FontMetrics.plain(line.text()).matches(".*(…|\\.\\.\\.)")), "cut text");
            for (String id : outlook.isEmpty() ? List.of("details", "guide") : List.of("forecast", "details", "guide")) {
                var hit = ui.frame().hitById(id);
                ui.pointer(hit.bounds().cx(), hit.bounds().cy());
                ui.click(Node.Click.PRIMARY);
                settle(ui);
                preview(ui, "long-" + id);
                ui.back();
                settle(ui);
            }
        }
    }

    private static UiSession open(WeatherScreen root) {
        var ui = new UiSession(CONFIG, new TestHost(), UiSession.Texts.english());
        assertTrue(ui.open(root));
        ui.anchored();
        return ui;
    }

    private static boolean shows(UiSession ui, String label) {
        return ui.frame().ops().stream().anyMatch(op -> op instanceof DrawOp.TextOp line
            && FontMetrics.plain(line.text()).contains(label));
    }

    private static void settle(UiSession ui) {
        for (int i = 0; i <= CONFIG.clickCooldown(); i++) ui.tick();
        ui.render();
    }

    private static void lint(UiSession ui) {
        var errors = VisualLint.errors(VisualLint.check(ui.frame(), VisualLint.Rules.defaults(CONFIG.entityBudget())));
        assertTrue(errors.isEmpty(), errors::toString);
    }

    private static void preview(UiSession ui, String name) throws IOException {
        Path dir = Files.createDirectories(Path.of(System.getProperty("ui.previewDir","build/ui-previews")));
        ImageIO.write(Rasterizer.panel(ui.frame(), 3, Rasterizer.Mode.TEXT, false), "png", dir.resolve(name+".png").toFile());
        lint(ui);
    }

    private static final class TestHost implements Host {
        private int live;
        public boolean lock() { return true; }
        public void unlock() {}
        public void apply(Patch patch) { live += patch.added().size() - patch.removed().size(); }
        public void clear() { live = 0; }
        public int live() { return live; }
        public void remask() {}
        public void prompt(Prompt prompt, Consumer<String> submit, Runnable cancel) { fail("Unexpected prompt"); }
        public void sound(String name) {}
        public void closed(Interrupt reason) { assertEquals(0,live); }
    }
}
