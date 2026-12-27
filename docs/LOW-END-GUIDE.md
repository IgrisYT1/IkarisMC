# Running IkarisMC on a Low-End Host

## 1. Start with Java 25+
Like Paper, Purpur, and Leaf, run `ikaris-server.jar` directly with Java 25+ (or upload it to your hosting panel):

- **Recommended baseline:** `java -Xms2G -Xmx2G -XX:+UseG1GC -XX:+ParallelRefProcEnabled -XX:MaxGCPauseMillis=130 -XX:+UseCompactObjectHeaders -jar ikaris-server.jar --nogui`
- **1 core:** use `-XX:+UseSerialGC` instead of G1GC.
- **Heap:** leave `max(768 MB, 25%)` free for the OS/container. Run `/ikaris tune jvm` in-game for flags matched to your machine.
- **Java 25 compact object headers** (`-XX:+UseCompactObjectHeaders`, roughly 10–20% less heap for entities and chunks).
- **`--nogui`:** skips the Swing console to save CPU and RAM.
- **Auto-restart:** `performance.auto-restart-hours` cleanly stops the server — use a hosting panel or your own restart wrapper to bring it back up.

## 2. Let the profile configure the server
Keep `performance.profile: auto` in `ikaris/ikaris.yml`. The first boot writes the tested values and logs a warning: **restart once**. Afterwards the files are yours; set `custom` to stop all management.

The `low-end` profile changes only:

| File | Keys |
|---|---|
| `config/leaf-global.yml` | `performance.dab.*`, `sleeping-block-entity`, `optimize-block-entities`, `optimize-player-movement`, `throttle-mob-spawning`, cached entity-type convert, optimized powered rails |
| `config/paper-global.yml` | `misc.max-joins-per-tick: 2`, `chunk-loading-basic.*` & `chunk-loading-advanced.*` anti-bufferbloat limits |
| `config/paper-world-defaults.yml` | `environment.optimize-explosions`, `chunks.max-auto-save-chunks-per-tick: 6`, `chunks.prevent-moving-into-unloaded-chunks: true`, `collisions.max-entity-collisions: 2`, `entities.armor-stands.do-collision-entity-lookups: false` |
| `ikaris/ikaris.yml` | view 8 / simulation 6 maximum, floors 4 / 3, degrade thresholds 35 / 43 / 27 ms |
| `spigot.yml` | activation ranges (animals, monsters, raiders, flying, villagers), tracking ranges (keeps vanilla `merge-radius`: `item: 0.5`, `exp: -1`) |

> **Built-in protection & fewer plugins:** `IkarisLagShield` (`lag-guard.runaway-shield-enabled: true`) stops single-chunk arrow/TNT/item/vehicle lag machines from crashing weak CPUs, and `IkarisVanillaPlus` (`gameplay.*`) lets you drop 6–8 tiny SMP QoL plugins (right-click harvest, sit, frame lock, villager leash, sleep %, graves) to save RAM.

## 3. Settings to apply yourself
- `server.properties`: `network-compression-threshold=256` (or `-1` behind a proxy on the same machine).
- Pre-generate the world with Chunky before players join; chunk generation is the biggest TPS killer on weak CPUs.
- Limit heavy plugin features (full map renders, large hologram counts). Use `/ikaris perf`, `/ikaris plugins start` (or `/spark profiler`), and `/ikaris hotspots` to find the real cause.

## 4. Guarantees and limits
- **Plugins:** the Paper/Leaf API is unchanged. Plugins that use NMS or Leaf internals still need per-version testing.
- **Vanilla mechanics:** mob caps, spawners, hoppers, redstone and cramming are untouched. The only temporary change is the governor lowering *natural spawn caps* during overload; existing mobs are never removed.
- **TPS:** no fixed value is promised. If the world needs more CPU than the host has, TPS drops; the governor limits how far and restores quality afterwards.
