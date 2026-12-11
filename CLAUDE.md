# UCUCraft Weather agent guide

Paper plugin (Paper 26.4, Java 25) for regional seasons, moving weather systems, temperature, fog, wind, buffs and world events. Behavior and commands are in the README. The in-game test protocol is `docs/TEST_PROTOCOL.md`: update it when behavior or commands change.

- `model/` is pure Java and unit-tested: calendar, climate, atmosphere and systems, temperature, growth curves, conditions. Keep Bukkit out of it.
- `WeatherService` owns worlds, the atmosphere tick, snapshots (weather + temperature + conditions at a point) and fog choice. `player/PlayerWeather` delivers it to players: per-player weather, particles, effects and the wind speed modifier. `player/GrowthListener` applies growth curves.
- `event/` holds the scheduler and the `ActiveEvent` hooks. `events/` holds one class per event, keyed in `EventManager.configure`. A new event needs a class, a key there and a section in `events.yml`.
- Regions come from Natural Resources' `ClimateMap` service through `world/ClimateSource`, with a biome fallback. Never load chunks in a hot path: check `isChunkLoaded` first.
- `Settings` parses all three YAML files. `ConfigFilesTest` checks that the bundled files agree with each other and with the map's region keys.
- Build and test with `sh gradlew build`. Gradle 9.6.1 runs on JDK 25. The Minecraft launcher's `java-runtime-epsilon` is a full JDK 25 if no other is installed.

[Workspace map](https://github.com/n1n1n1q/ucucraft-map/blob/main/WORKSPACE_MAP.md)
