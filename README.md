# UCUCraft Weather

Paper plugin (Paper 26.4 build 61, Java 25) for regional seasons and weather on the Sundered Sea. Each place has its own temperature, rain, fog and wind. Weather systems drift across the map with the wind, and seasons change what forms. The plugin adds world events such as eclipses, eruptions and tsunamis, buffs and debuffs, and growth limits from temperature.

The test protocol is [docs/TEST_PROTOCOL.md](docs/TEST_PROTOCOL.md).

## How it works

**Regions and belts.** When [UCUCraft Natural Resources](../ucucraft-natural-resources/README.md) is installed, the plugin reads each column's region, climate belt and surface height from that plugin's map raster through its `ClimateMap` service. Without it, belts come from vanilla biome temperature, and the region and shore features fall back to biomes.

**Calendar.** Four seasons of 8 Minecraft days each by default (`climate.yml` → `seasons`). The season follows the world's full time plus a saved day offset, so `/time` and sleeping move it. The hottest point is the middle of the season keyed `summer`.

**Atmosphere.** There is no grid. Each world holds a few dozen weather systems: circles with a position, radius, intensity, lifetime and velocity. Types are showers, fronts, thunderstorms, cyclones and fog banks. The weather at a point is computed from the systems that cover it:

- precipitation `1 − Π(1 − pᵢ)`, scaled by the region's wetness;
- storm, fog and cloud as maxima;
- wind as the prevailing wind, plus the systems' motion, plus cyclone rotation.

Systems ride the prevailing wind (belt direction with a slow swing and gusts). Cyclones form only over warm open sea, drift poleward, have a calm eye and an eyewall, and weaken over land. How many of each type form depends on the season and the belt or region climate.

**Temperature (°C)**

```
belt mean + region offset + seasonal swing × cos(year) + daily swing × cos(day)
− altitude lapse − rain and storm cooling + sun (day, open sky, no cloud) + events
```

A roof pulls the result toward a shelter temperature, so greenhouses work. Deep underground it settles near the annual mean. Players also feel nearby fire, lava and campfires when it is cold.

**What players get.** Updates run per player every 10 ticks (0.5 s); particles every 5 ticks.

- **Rain and snow** are sent only to that player (`setPlayerWeather`), so neighbours can have different weather. Real world weather stays clear. Where the client would draw rain but the plugin's temperature says snow, snowflake particles fall instead. Thunderstorms add lightning effects nearby.
- **Fog** is particle mist drawn around and ahead of the player, sent only to them. Fog sources:
  - persistent biome fog (pale garden, snowy slopes, swamps and more, scaled by season);
  - sea mist near any coast, strongest at dawn;
  - fog banks;
  - rain mist;
  - events (ash, sand).
- **Wind** shows as streak particles, falling leaves in forests and a wind sound. Walking with it under open sky is faster, and against it slower.
- **Buffs and debuffs** are configured rules on conditions (`clear cloudy rain snow storm blizzard fog windy heat cold day night`). For example, storms slow you, a blizzard freezes, cold slows mining and heat drains hunger.
- **Plant growth** follows per-plant temperature curves: below `min` or above `max` nothing grows, and between them growth rises to full at the optimum. Bone meal follows the same chance. This multiplies with Natural Resources' regional rules.

**Events** (`events.yml`). A scheduler rolls every minute and picks by weight × season multiplier. It respects cooldowns, a minimum gap between events and a concurrency limit, and only targets places with players. Every event has announcements, start, loop and end sounds, and duration and cooldown settings.

| Event | What happens |
|---|---|
| `solar_eclipse` | Sky darkens for the world. Buffed hostile mobs spawn near players and natural spawns are buffed. Cooler. |
| `volcanic_eruption` | At a registered volcano: warning tremors, then a lava and smoke column, ash fog and heat. Magma bombs burst where they land without breaking blocks. |
| `tsunami` | On a coast with a player near sea level: receding-water warning, then a spray wall rushing inland that knocks back and hurts. |
| `heat_wave` / `cold_snap` | Regional temperature anomaly with a ramp, affecting growth and effects. |
| `sandstorm` | Desert regions: dense sand fog, strong wind, slowness. |
| `aurora` | Night, cold belts: coloured ribbons in the northern sky. |
| `meteor_shower` | Night: streaks, and rare impacts that drop nuggets and shards. |

Other plugins can listen to `WeatherEventStartEvent` (cancellable), `WeatherEventEndEvent` and `SeasonChangeEvent`. Eclipse mobs carry the PDC tag `ucucraftweather:eclipse_mob`.

## Commands

`/uweather`, alias `/uw`. `/uw info` is for everyone (`ucucraftweather.info`). The rest need `ucucraftweather.admin` (op).

| Command | Purpose |
|---|---|
| `/uw info` | Season, region, belt, temperature, conditions, precipitation, wind, fog, events here |
| `/uw temp` | Temperature broken into its terms, plus growth percentages here |
| `/uw debug [on\|off]` | Live HUD in the action bar |
| `/uw season [set <season> [day] \| skip [days]]` | Show or move the calendar (saved) |
| `/uw system [here\|list\|spawn <type> [radius] [intensity] [minutes]\|clear]` | Inspect or place weather systems |
| `/uw wind [set <from°> <strength>\|reset]` | Hold the prevailing wind |
| `/uw fog <profile> [density] \| off \| auto` | Preview a fog profile for yourself |
| `/uw event [list\|start <key> [natural]\|stop [key\|all]]` | Run events. A forced start uses your position; `natural` uses the scheduler's own target rules |
| `/uw volcano [add [radius]\|remove\|list]` | Register volcano craters for eruptions |
| `/uw timescale <x>` | Speed up system motion and lifetime for testing (0 freezes) |
| `/uw selftest` | In-game consistency checks |
| `/uw reload` | Reload all three files; running events end cleanly |

## Configuration

| File | Contents |
|---|---|
| `config.yml` | Worlds and map bounds, performance intervals, temperature model, condition thresholds, lightning, wind visuals, fog profiles and biome fog, effect rules, growth curves |
| `climate.yml` | Seasons (length, fog, system and event multipliers), belt and region climate, prevailing wind, weather system types |
| `events.yml` | Scheduler and every event's settings, messages and sounds |
| `data.yml` | Written by the plugin: calendar offset, volcanoes, event cooldowns |

Durations are written like `90s`, `30m` or `1h30m`. Particles, sounds and effects use their Minecraft names.

## Integrations

- **UCUCraft Natural Resources** (soft dependency): regions, belts, surface height and coastline. It also keeps growth rules: both plugins' factors multiply.
- **PlaceholderAPI** (soft dependency) placeholders:
  - `%ucweather_season%`, `_season_name`, `_season_day`, `_day`;
  - `_temperature`, `_temperature_int`;
  - `_weather`, `_conditions`, `_wind`, `_wind_from`;
  - `_region`, `_belt`, `_events`.
- **API**: `Bukkit.getServicesManager().load(net.ucucraft.weather.api.WeatherApi.class)` gives the season, day, temperature, local weather and active events. Mobs or WorldEvents could scale difficulty during an eclipse with it, or by temperature.

## Limits and choices

- **Fog is particles.** Paper has no per-player fog distance. For heavy static fog in specific biomes, set biome environment attributes (fog colour and distance) in the map's datapack. The plugin's mist then adds the moving, weather-driven part.
- **Rain is on or off per player.** The client has no rain intensity per player, and it decides rain or snow by biome. Deserts and savannas never show rain, though the plugin still reports it.
- **Events are visual and gameplay-only.** Eruptions and tsunamis do not edit terrain, so there is nothing to restore and no chunk loading.
- **No server-side rain effects.** Real weather stays clear, so vanilla rain effects (crop hydration, fire extinguishing, tridents' Riptide, fishing speed) do not follow local rain.
- **Performance.** Work is per player and analytical: a dozen systems sampled per update, a cached shore scan and temperatures cached per chunk for growth. Nothing loads chunks.

## Build

```
sh gradlew build
```

The build includes the sibling `../ucucraft-natural-resources` when present (else `libs/ucucraft-natural-resources-0.1.0.jar`). Output: `build/libs/UcucraftWeather-0.1.0.jar`. Unit tests cover the calendar, temperature, atmosphere (sampling, drift, cyclones, seasons, a 24-hour stability run) and the bundled YAML files.
