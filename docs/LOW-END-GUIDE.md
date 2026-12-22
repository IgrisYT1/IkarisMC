# Running IkarisMC on a Low-End Host

## 1. Start with the launcher
`launch/start.sh` (or `start.bat`) detects the CPU quota and memory limit and chooses:

- **1 core:** SerialGC. **2+ cores:** tuned G1 with GC threads capped so they do not starve the tick thread.
- **Heap:** memory minus max(768 MB, 25%). Override with `IKARIS_RAM=3G ./start.sh`.
- **Java 25 compact object headers** (roughly 10–20% less heap for entities and chunks).
- **`--nogui`**: the Swing console costs CPU and RAM.
- **Auto-restart:** Off by default on both systems. On Windows, set `IKARIS_RESTART=1` in the environment before opening `start.bat`. On Unix, `IKARIS_RESTART=1 ./start.sh` relaunches the server after `performance.auto-restart-hours` or a crash (create a file named `stop` to end the loop).

## 2. Let the profile configure the server
Keep `performance.profile: auto` in `ikaris/ikaris.yml`. The first boot writes the tested values and logs a warning: **restart once**. Afterwards the files are yours; set `custom` to stop all management.

The `low-end` profile changes only:

| File | Keys |
|---|---|
| `config/leaf-global.yml` | `performance.dab.*`, `sleeping-block-entity`, `optimize-block-entities`, `optimize-player-movement`, `throttle-mob-spawning`, cached entity-type convert, optimized powered rails |
| `config/paper-global.yml` | `misc.max-joins-per-tick: 2` |
| `config/paper-world-defaults.yml` | `environment.optimize-explosions`, `chunks.max-auto-save-chunks-per-tick: 6` |
| `ikaris/ikaris.yml` | view 8 / simulation 6 maximum, floors 4 / 3, degrade thresholds 35 / 43 / 27 ms |
| `spigot.yml` | item/exp merge radius, activation ranges (animals, monsters, raiders, flying, villagers), tracking ranges |

## 3. Settings to apply yourself
- `server.properties`: `network-compression-threshold=256` (or `-1` behind a proxy on the same machine).
- Pre-generate the world with Chunky before players join; chunk generation is the biggest TPS killer on weak CPUs.
- Limit heavy plugin features (full map renders, large hologram counts). Use `/spark profiler` or `/ikaris hotspots` to find the real cause.

## 4. Guarantees and limits
- **Plugins:** the Paper/Leaf API is unchanged. Plugins that use NMS or Leaf internals still need per-version testing.
- **Vanilla mechanics:** mob caps, spawners, hoppers, redstone and cramming are untouched. The only temporary change is the governor lowering *natural spawn caps* during overload; existing mobs are never removed.
- **TPS:** no fixed value is promised. If the world needs more CPU than the host has, TPS drops; the governor limits how far and restores quality afterwards.
