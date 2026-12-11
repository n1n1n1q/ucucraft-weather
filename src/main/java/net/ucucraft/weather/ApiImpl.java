package net.ucucraft.weather;

import java.util.List;
import java.util.stream.Collectors;
import net.ucucraft.weather.api.WeatherApi;
import net.ucucraft.weather.event.ActiveEvent;
import net.ucucraft.weather.model.Conditions;
import net.ucucraft.weather.world.Snapshot;
import net.ucucraft.weather.world.WorldWeather;
import org.bukkit.Location;
import org.bukkit.World;

final class ApiImpl implements WeatherApi {
    private final WeatherService service;

    ApiImpl(WeatherService service) {
        this.service = service;
    }

    @Override
    public String season(World world) {
        WorldWeather w = service.of(world);
        return w == null ? null : w.date(service.settings().calendar).season().key();
    }

    @Override
    public long day(World world) {
        WorldWeather w = service.of(world);
        return w == null ? -1 : w.date(service.settings().calendar).day();
    }

    @Override
    public double temperature(Location location) {
        WorldWeather w = service.of(location.getWorld());
        return w == null ? Double.NaN : service.snapshot(w, location, true).felt();
    }

    @Override
    public Local weather(Location location) {
        WorldWeather w = service.of(location.getWorld());
        if (w == null) return null;
        Snapshot s = service.snapshot(w, location, true);
        var wind = s.weather().wind();
        return new Local(s.weather().precipitation(), s.weather().storm(), s.weather().fog(), wind.length(),
            (wind.heading() + 180) % 360, s.conditions().stream().map(Conditions::key).collect(Collectors.toUnmodifiableSet()));
    }

    @Override
    public List<String> activeEvents(World world) {
        return service.events().active(world).stream().map(ActiveEvent::key).toList();
    }

    @Override
    public List<String> eventsAt(Location location) {
        return service.events().at(location);
    }
}
