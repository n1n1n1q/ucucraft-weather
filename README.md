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

- **Rain and snow** are sent only to that player (`setPlayerWeather`), so neighbours can have different weather. Real world weather stays clear. Where the client would draw rain but the plugin's temperature says snow, shared snowflake particles fall instead. Snowy biomes get additional showers for roughly 72% of each six-minute local cycle with the default settings. Set the biomes and coverage under `rain.snowy-biomes` and `rain.snow-coverage`. Thunderstorms add lightning effects nearby.
- **Fog** is real client fog, like the nether's: it thickens with distance, tints the sky and darkens at night. Each player gets their own (see "Fog and sky" below). Fog sources:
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
| `volcanic_eruption` | At a registered volcano: warning tremors, then a lava and smoke column, ash fog and heat. Lava rises through the vent and spills down the slopes. Large magma bombs excavate craters and leave lava that cools to basalt and blackstone. |
| `tsunami` | On a coast with a player near sea level: receding-water warning, then a a wall of water rushes inland, knocks back entities and floods low ground. The flood drains behind the crest. |
| `heat_wave` / `cold_snap` | Regional temperature anomaly with a ramp, affecting growth and effects. |
| `sandstorm` | Desert regions: dense sand fog, strong wind, slowness. |
| `aurora` | Night, cold belts: violet and green curtains in the northern sky. |
| `meteor_shower` | Night: high, shared streaks and occasional impacts with thunder, craters and loot. |
| `earthquake` | Tremors travel outward from the epicentre, throwing up debris and jolting players standing on the ground. |

Each event has a fog profile and peak density in `events.yml`. Eruption ash peaks at 95%, sand at 90%, tsunami mist at 60%, earthquake dust at 42%, eclipse mist at 36%, heat haze at 35%, cold haze at 30%, meteor mist at 16% and aurora haze at 10%. A regional event fades with distance. Eclipse and aurora include their mist distances in the generated sky timelines, so restart after changing those two sky profiles.

Other plugins can listen to `WeatherEventStartEvent` (cancellable), `WeatherEventEndEvent` and `SeasonChangeEvent`. Eclipse mobs carry the PDC tag `ucucraftweather:eclipse_mob`.

## Fog and sky

The 26.x client takes fog colour and distance, sky colour, sky light and the sun and moon angles from datapack timelines that follow the overworld clock. The plugin's bootstrap (`paper-plugin.yml` → `WeatherBootstrap`) generates two timelines from `fog.profiles` before the server loads data packs. They change nothing in normal clock time and give every look (each fog profile at 32 densities, 10 eclipse levels, 6 aurora levels) its own range far in the future. `SkyFx` shifts each player's clock (`setPlayerTime`, relative) into the range of their look by a multiple of the moon cycle, so time of day and moon phase are unchanged. Fog fades between profiles and ignores brief changes under tree cover. Coast mist thins inland and thickens offshore. The Heartland gets lighter daytime haze. Profile colours and the profile list apply after a restart.

- **Eclipse.** Totality has a dedicated timeline slot and corona model. The pack renders the disc at the sun's position. The ordinary eight moon phases keep their vanilla textures and timing.
- **Aurora.** Each world rolls once per eligible night (85% by default) when a player is in a polar, subarctic or boreal belt and an event slot is available. The aurora uses its own nightly chance and ends by dawn. Snow and rain pause across these belts while the lights are visible. Look north for a continuous arc of green rays, a faint pink fringe and a higher violet veil. The 48 panels form two arcs around fixed anchors, with a nominal distance of 160 blocks. Short client render distances scale the arcs down. On long trips each arc fades out and reappears at a fresh anchor in turn. Without the pack, players see tapered translucent ribbons. Restart after changing `curtains.count` so the generated pack matches the number of panels.
- **Eruption.** Run `/uw volcano add` at the volcano, then `/uw volcano bottom` in or directly above lava. Check the count of connected lava blocks at that Y. Run `/uw volcano top` at the desired final height. Each eruption rescans the connected lake, raises it one level, and spreads into the four side neighbours of each rising block. Each new edge can spread again on the next level. Walls block growth. The lake drains from the top down when the event ends or is stopped. Old radius values are ignored. Without explicit bounds, the plugin looks for surface lava at the registered point and a spillway in loaded terrain.
- **Tsunami.** A wave rises offshore and carries players, mobs, items and boats inland. A shallow surge with taller channels puts real water on low ground as the crest passes. Water recedes behind it, including after an interrupted event.

- **Resource pack:** built at startup, served on port 8102 next to the items pack (`resource-pack` in config.yml), copied to `UcucraftWeather-Pack.zip`. Players without it get real fog and skies, particles instead of models, and the vanilla `fallback` sounds.
- **Sounds:** pack sound events (`ucucraft_weather:*`) built from vanilla files. Event sounds come from the event's direction and fade over `range` blocks, so they carry past vanilla's 16 blocks.

## Commands

`/uweather`, alias `/uw`. `/uw`, `/uw guide` and `/uw info` are for everyone (`ucucraftweather.info`). The rest need `ucucraftweather.admin` (op).

| Command | Purpose |
|---|---|
| `/uw` · `/uw guide` | Local weather panel and a field guide to the enabled weather systems, events and climate effects |
| `/uw info` | Season, region, belt, temperature, conditions, precipitation, wind, fog, events here |
| `/uw temp` | Temperature broken into its terms, plus growth percentages here |
| `/uw debug [on\|off]` | Live HUD in the action bar |
| `/uw season [set <season> [day] \| skip [days]]` | Show or move the calendar (saved) |
| `/uw system [here\|list\|spawn <type> [radius] [intensity] [minutes]\|clear]` | Inspect or place weather systems |
| `/uw wind [set <from°> <strength>\|reset]` | Hold the prevailing wind |
| `/uw fog <profile\|eclipse\|aurora> [density] \| off \| auto` | Preview a fog profile or event sky for yourself |
| `/uw pack` | Your pack status and sky look; resends the pack |
| `/uw event [list\|start <key> [natural]\|stop [key\|all]]` | Run events. A forced start uses your position; `natural` uses the scheduler's own target rules |
| `/uw volcano [add\|bottom\|top\|remove\|list]` | Register a volcano and mark its lava lake and top height |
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

- **Fog uses the player clock.** Another plugin setting player time would fight it. Worlds must stay below about 1.5 billion ticks of full time (years of uptime); the plugin warns near it. The data pack replaces the `minecraft:in_overworld` timeline tag to put its timeline before `day`.
- **Rain is on or off per player.** The client has no rain intensity per player, and it decides rain or snow by biome. Deserts and savannas never show rain, though the plugin still reports it.
- **Terrain changes.** Meteor and magma-bomb explosions leave permanent craters. Crater lava recedes after the event ends. Runoff and magma deposits cool into rock. A chunk stores its own fluid cleanup records so pending cooling and drainage resume when it loads. Natural lava, existing water and blocks placed by players during cleanup keep their state.
- **No server-side rain effects.** Real weather stays clear, so vanilla rain effects (crop hydration, fire extinguishing, tridents' Riptide, fishing speed) do not follow local rain.
- **Performance.** Work is per player and analytical: a dozen systems sampled per update, a cached shore scan and temperatures cached per chunk for growth. Fluid fronts and impact checks visit loaded chunks. Expired fluid cells are processed in batches.

## Build

```
sh gradlew build
```

The build includes the sibling `../ucucraft-natural-resources` when present (else `libs/ucucraft-natural-resources-0.1.0.jar`). Output: `build/libs/UcucraftWeather-0.1.0.jar`. Unit tests cover the calendar, temperature, atmosphere (sampling, drift, cyclones, seasons, a 24-hour stability run) and the bundled YAML files.
