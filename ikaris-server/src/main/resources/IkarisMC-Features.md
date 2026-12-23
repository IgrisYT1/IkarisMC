# IkarisMC 1.2.3 — Feature & Config Reference

**Base:** Leaf `ver/26.3` (Minecraft 26.3, Java 25, Paperweight). **Goals:** maximum stable TPS, full Paper/Leaf plugin compatibility (EssentialsX, ClearLag, Vulcan, GrimAC, SkinsRestorer, Chunky), and no changes to vanilla farm mechanics.

Everything below lives in `ikaris/ikaris.yml`. Sections and the keys inside them are sorted A–Z automatically, with the experimental block always last. Reload with `/ikaris reload`.

## Contents

1. Alerts & Discord Webhooks
2. Server Display
3. Gameplay & Quality of Life
4. Lag Guard Spike Protection
5. Audit & Diagnostic Logging
6. Networking & Local Hosting
7. Performance, AI, Threading & Auto-Restart
8. Security & Anti-Abuse
9. World Rules (upstream YAML mirror)
10. Experimental / Plugin-Risk
11. Built-In Commands
12. Core Systems & Developer API

## 1. Alerts & Discord Webhooks (`alerts.*`)

- **`alerts.alt-account-discord-alerts`** *(default: `true`)* — Alerts Discord when a player joins from the same IP as a banned or anticheat-flagged account.
- **`alerts.alt-account-discord-webhook-url`** *(default: `""`)* — Optional separate Discord webhook URL for alt/ban-evader alerts (falls back to `discord-webhook-url` if blank).
- **`alerts.anticheat-discord-alerts`** *(default: `true`)* — Automatically tags and sends a Discord alert when GrimAC or Vulcan flags a player (requires `discord-webhook-enabled`).
- **`alerts.anticheat-discord-webhook-url`** *(default: `""`)* — Optional separate Discord webhook URL for GrimAC/Vulcan alerts (falls back to `discord-webhook-url` if blank).
- **`alerts.anticheat-min-vl`** *(default: `5`)* — Minimum GrimAC/Vulcan violation level before sending a Discord cheater alert.
- **`alerts.discord-webhook-enabled`** *(default: `false`)* — Opt-in: sends async Discord alerts on TPS drops, Watchdog stalls, Lag Guard triggers, and auto-restarts.
- **`alerts.discord-webhook-tps-alerts`** *(default: `false`)* — Enables Discord alerts when TPS drops below `discord-webhook-tps-threshold`.
- **`alerts.discord-webhook-tps-threshold`** *(default: `18.0`)* — TPS threshold below which a Discord TPS-drop alert is sent.
- **`alerts.discord-webhook-url`** *(default: `""`)* — Main Discord webhook URL (`https://discord.com/api/webhooks/...`).
- **`alerts.emergency-save-discord-webhook-url`** *(default: `""`)* — Optional separate Discord webhook URL for pre-crash emergency save alerts (falls back to `discord-webhook-url` if blank).
- **`alerts.grief-warning-discord-alerts`** *(default: `true`)* — Alerts Discord with world and `X, Y, Z` coordinates when a new player places TNT bursts (`>= 3`), pours lava, or spawns a Wither.
- **`alerts.grief-warning-discord-webhook-url`** *(default: `""`)* — Optional separate Discord webhook URL for new-player grief warnings (falls back to `discord-webhook-url` if blank).
- **`alerts.discord-webhook-high-ping-alerts`** *(default: `false`)* — Opt-in Discord alert for sustained high player ping.
- **`alerts.discord-webhook-high-ping-ms`** *(default: `150`)* — Ping threshold (ms) for high-ping Discord alerts.
- **`alerts.discord-webhook-memory-leak-alerts`** *(default: `true`)* — Sends a Discord alert when `IkarisMemoryGuard` detects a sustained heap leak streak.
- **`alerts.grief-warning-max-playtime-minutes`** *(default: `30`)* — Playtime threshold (minutes) below which a player is treated as new for grief warnings.

## 2. Server Display (`display.*`)

- **`display.tab-ping-indicator`** *(default: `true`)* — Shows color-coded `[<ping>ms]` in the tab list (automatically disables if `TAB`, `TabList`, `AnimatedTab`, `BungeeTabListPlus`, `TitleManager`, or `NametagEdit` is installed).

## 3. Gameplay & Quality of Life (`gameplay.*`)

- **`gameplay.anvil-color-codes`** *(default: `true`)* — Translates `&` color codes when renaming items in an anvil.
- **`gameplay.armor-stand-arms`** *(default: `true`)* — Newly placed armor stands spawn with arms enabled.
- **`gameplay.armor-stand-poses`** *(default: `true`)* — Bedrock-style posable armor stands: `Sneak + Right-Click` cycles all 13 official Bedrock poses (saved in PDC, skips marker holograms, respects claim plugins).
- **`gameplay.bed-click-resets-phantoms`** *(default: `false`)* — Right-clicking a bed in the Overworld resets the phantom insomnia timer without sleeping.
- **`gameplay.colored-signs`** *(default: `true`)* — Translates `&` color codes on signs.
- **`gameplay.death-coords-message`** *(default: `true`)* — Privately whispers exact `X, Y, Z` and dimension to players when they die.
- **`gameplay.death-graves`** *(default: `false`)* — Opt-in safe owner-protected death chest (up to 27 stacks; overflow drops normally; PDC-tagged and protected from non-owner open/break).
- **`gameplay.disable-bed-explosion`** *(default: `false`)* — Prevents beds from exploding in the Nether and End.
- **`gameplay.disable-creeper-grief`** *(default: `false`)* — Prevents creeper explosions from breaking blocks.
- **`gameplay.disable-crop-trampling`** *(default: `false`)* — Prevents players and mobs from trampling farmland.
- **`gameplay.disable-enderman-grief`** *(default: `false`)* — Prevents endermen from picking up blocks.
- **`gameplay.disable-explosion-block-damage`** *(default: `false`)* — Prevents all explosions from breaking blocks.
- **`gameplay.disable-ghast-grief`** *(default: `false`)* — Prevents ghast fireballs from breaking blocks.
- **`gameplay.disable-phantoms`** *(default: `false`)* — Disables natural phantom spawning.
- **`gameplay.double-door-sync`** *(default: `true`)* — Opening or closing one wooden door automatically toggles its paired door.
- **`gameplay.ender-pearl-damage`** *(default: `true`)* — Set to `false` to disable damage from ender pearls.
- **`gameplay.fast-villager-restock`** *(default: `false`)* — Resets villager trade uses immediately when interacted with.
- **`gameplay.invisible-item-frames`** *(default: `false`)* — `Shift + Right-Click` an item frame with Shears to toggle invisibility.
- **`gameplay.leash-villagers`** *(default: `false`)* — Opt-in: `Right-Click` a villager with a Lead to leash it.
- **`gameplay.lock-item-frames`** *(default: `false`)* — Opt-in: `Sneak + Right-Click` an item frame with a Stick to lock/unlock it.
- **`gameplay.player-head-drops`** *(default: `true`)* — Drops the victim's player head on PvP kills.
- **`gameplay.remove-anvil-repair-cap`** *(default: `true`)* — Removes the vanilla 39-level `Too Expensive!` anvil limit.
- **`gameplay.right-click-harvest`** *(default: `true`)* — Right-click mature wheat, carrots, potatoes, beetroots, or nether wart to harvest and replant cleanly (deducts 1 seed/crop, no duping, respects claim plugins).
- **`gameplay.silk-touch-spawners`** *(default: `false`)* — Allows mining mob spawners with Silk Touch.
- **`gameplay.sit-on-stairs`** *(default: `false`)* — Opt-in: right-click right-side-up stairs or bottom slabs with an empty hand to sit (auto-cleans seat entities).
- **`gameplay.sleep-percentage`** *(default: `50`)* — Percentage of overworld players needed sleeping to skip night and clear storms.

## 4. Lag Guard Spike Protection (`lag-guard.*`)

- **`lag-guard.enabled`** *(default: `true`)* — Master toggle for emergency spike protection.
- **`lag-guard.hopper-throttle`** *(default: `false`)* — Opt-in: throttles hopper transfers when MSPT exceeds `mspt-threshold + 10ms` (`false` by default for zero farm nerfs).
- **`lag-guard.max-mobs-per-chunk`** *(default: `32`)* — Max unnamed, non-persistent mobs per chunk before cleanup triggers above threshold.
- **`lag-guard.mob-cap-cleanup`** *(default: `true`)* — Trims excess unnamed mobs above `max-mobs-per-chunk` during MSPT spikes.
- **`lag-guard.mspt-threshold`** *(default: `45.0`)* — MSPT threshold before Lag Guard protections activate.
- **`lag-guard.redstone-throttle`** *(default: `false`)* — Opt-in: adds cooldowns to rapid redstone clocks during MSPT spikes (`false` by default for zero farm nerfs).
- **`lag-guard.runaway-shield-enabled`** *(default: `true`)* — Per-chunk runaway/lag-machine shield (`IkarisLagShield`): bounded rotating scan every 100 ticks (5s, max 800 chunks) trimming extreme single-chunk pile-ups while leaving normal farms, named items, and ridden vehicles untouched.
- **`lag-guard.runaway-shield-max-arrows`** *(default: `120`)* — Max arrows per chunk before Lag Shield trims excess.
- **`lag-guard.runaway-shield-max-items`** *(default: `250`)* — Max unnamed ground items per chunk before Lag Shield trims excess.
- **`lag-guard.runaway-shield-max-tnt`** *(default: `32`)* — Max primed TNT per chunk before Lag Shield trims excess.
- **`lag-guard.runaway-shield-max-vehicles`** *(default: `48`)* — Max empty unnamed vehicles per chunk before Lag Shield trims excess.

## 5. Audit & Diagnostic Logging (`logging.*`)

- **`logging.audit-enabled`** *(default: `true`)* — Master toggle for Ikaris logs (`general.log`, `deaths.log`, `kicks.log`, `world_save.log`, `crash.log`, `tps_drop.log`).
- **`logging.chat-log`** *(default: `true`)* — Logs player chat to `logs/chat.log`.
- **`logging.command-log`** *(default: `true`)* — Logs player and console commands to `logs/commands.log`.
- **`logging.player-logs`** *(default: `true`)* — Writes per-player logs in `logs/players/<Player>.log` plus `players/players-names.txt`.
- **`logging.retention-days`** *(default: `14`)* — Auto-deletes archived `.log.gz` and old player logs older than N days on boot (`0` = keep forever).

## 6. Networking & Local Hosting (`network.*`)

- **`network.auto-upnp`** *(default: `false`)* — Automatically forwards `server-port` via UPnP **IGDv2/IGDv1** on home routers, warns on **CGNAT** (`100.64.0.0/10`, private WAN IPs), and auto-skips on VPS/Docker/Pterodactyl hosts.
- **`network.lan-broadcast`** *(default: `false`)* — Pure-Java UDP multicast announcer (`224.0.2.60:4445`, `TTL=1`) so friends on the same Wi-Fi/hotspot see the server under **Multiplayer → LAN Worlds** (auto-skips on VPS/Docker/Pterodactyl hosts; live toggle via `/ikaris host lan on|off`).
- **`network.metrics-bind`** *(default: `"127.0.0.1"`)* — Bind address for the optional Prometheus/JSON metrics server.
- **`network.metrics-enabled`** *(default: `false`)* — Opt-in JDK `HttpServer` serving the dark-mode **Live Web Dashboard** (`/` and `/dashboard`), `/metrics` (Prometheus), `/metrics.json`, `/health`, and token- + Origin-protected `POST /api/dimension?dim=nether|end&enabled=true|false` from cached snapshots.
- **`network.metrics-port`** *(default: `9100`)* — Port for the optional metrics server.
- **`network.metrics-token`** *(default: `""`)* — Optional Bearer token for metrics auth.

## 7. Performance, AI, Threading & Auto-Restart (`performance.*`)

- **`performance.adaptive-distance.degrade-mspt`** *(default: `40.0`)* — Average MSPT at which simulation distance starts shrinking (the low-end profile uses `35`).
- **`performance.adaptive-distance.enabled`** *(default: `true`)* — Staged load governor: shrinks simulation/view distance and temporarily scales natural mob caps during MSPT spikes, then restores them step by step.
- **`performance.adaptive-distance.max-simulation-distance`** *(default: `10`)* — Maximum simulation distance when TPS is healthy.
- **`performance.adaptive-distance.max-view-distance`** *(default: `12`)* — Maximum view distance when TPS is healthy.
- **`performance.adaptive-distance.min-simulation-distance`** *(default: `4`)* — Minimum simulation distance floor during MSPT spikes.
- **`performance.adaptive-distance.min-view-distance`** *(default: `6`)* — Minimum view distance floor during MSPT spikes.
- **`performance.adaptive-distance.mob-cap-floor-percent`** *(default: `60`)* — Lowest percentage of the normal mob caps used at the highest overload level (`25`-`100`).
- **`performance.adaptive-distance.recover-mspt`** *(default: `30.0`)* — Average MSPT below which distances and mob caps are restored one step per 30 seconds of health.
- **`performance.adaptive-distance.scale-mob-caps`** *(default: `true`)* — While overloaded (governor level 2+), temporarily lowers natural mob spawn caps and restores them exactly afterwards. Never removes existing mobs or touches spawners.
- **`performance.adaptive-distance.view-degrade-mspt`** *(default: `47.0`)* — Average MSPT at which view distance also starts shrinking.
- **`performance.async-entity-tracking`** *(default: `true`)* — Compatibility placeholder only. Entity tracking is owned by Leaf (`async.async-entity-tracker`, experimental and off by default); this overlay does not parallelize Bukkit entity access.
- **`performance.async-mob-spawning`** *(default: `true`)* — Computes mob-cap & spawn-density snapshots off-thread while keeping vanilla farm rates intact.
- **`performance.async-pathfinding`** *(default: `true`)* — Offloads eligible mob pathfinding calculations to bounded `ikaris-path-*` workers (bounded queue; rejected work is not run on the tick thread).
- **`performance.async-player-save`** *(default: `true`)* — Offloads player `.dat` NBT compression & writes to `ikaris-io-*` virtual threads while the server is running.
- **`performance.auto-restart-hours`** *(default: `0`)* — Optional scheduled auto-restart interval (`0` = off, max `168` hours / 7 days) with a 30-minute yellow-to-red BossBar + chat countdown, safe world/player save, Discord notice, and clean `Bukkit.shutdown()`.
- **`performance.biome-light-cache`** *(default: `true`)* — Synced to Leaf `performance.cache-biome.enabled` (caches repeated biome lookups).
- **`performance.chunk-threads`** *(default: `0`)* — Chunk worker thread count (`0` = conservative CPU-aware automatic sizing).
- **`performance.chunk-timing`** *(default: `auto`)* — Per-chunk random-tick timing for `/ikaris hotspots` (needs `patches/0005`). `auto` samples for 2 minutes after lag or a hotspots request, `on` always samples (small CPU cost), `off` never does. Outside sampling the patch costs one boolean read per chunk tick.
- **`performance.dab-enabled`** *(default: `true`)* — Dynamic Activation of Brain, synced to Leaf `performance.dab.enabled`. Mobs near players keep full-rate AI; distant mobs tick their AI less often.
- **`performance.dense-mob-ai-cap-per-chunk`** *(default: `16`)* — Excess mobs above this per-chunk count have AI paused only when TPS < 18.5 (zero farm nerfs at 18.5–20.0 TPS).
- **`performance.emergency-save-stall-ms`** *(default: `25000`)* — Severe main-thread freeze threshold (ms) before logging crash diagnostics, sending a Discord alert, and queuing `Bukkit.savePlayers()`.
- **`performance.entity-activation-range`** *(default: `48.0`)* — Distance (blocks) from nearest player before mob AI pauses (scans every 2s, or 1s when MSPT > 38ms).
- **`performance.entity-ai-optimizer`** *(default: `true`)* — Enables parallel mob AI pausing for distant, dense, boxed, or stuck mobs.
- **`performance.fast-block-entity-isremoved`** *(default: `true`)* — Uses direct `BlockEntity` reference for `isRemoved()` checks in `LevelChunk` ticking. *Informational:* Leaf 26.3 already ships this optimization permanently enabled, so this switch cannot turn it on or off. Kept so old configs still load.
- **`performance.fast-distance-fma`** *(default: `true`)* — Uses `Math.fma` & `Math.sqrt` in `Entity` `distanceTo`/`distanceToSqr` for faster CPU pipelining. *Informational:* Leaf 26.3 already ships this optimization permanently enabled, so this switch cannot turn it on or off. Kept so old configs still load.
- **`performance.fast-math-trig`** *(default: `true`)* — Retained for config compatibility; preserves vanilla's 65,536-entry `Mth` trig table for full accuracy.
- **`performance.fast-random`** *(default: `true`)* — Uses lock-free `ThreadLocalRandom` for non-seeded visual & AI rolls. *Informational:* Leaf 26.3 already ships this optimization permanently enabled, so this switch cannot turn it on or off. Kept so old configs still load.
- **`performance.goal-selector-throttling`** *(default: `true`)* — Reduces idle mob `GoalSelector` re-evaluation frequency without slowing active goals.
- **`performance.optimize-path-follow`** *(default: `true`)* — Avoids `BlockPos` allocations in `PathNavigation#followThePath`. *Informational:* Leaf 26.3 already ships this optimization permanently enabled, so this switch cannot turn it on or off. Kept so old configs still load.
- **`performance.pathfinding-threads`** *(default: `0`)* — Async pathfinding thread count (`0` = auto-detect from CPU cores; synced to Leaf).
- **`performance.plugin-lag-attribution`** *(default: `false`)* — Opt-in zero-invasive background stack sampler (`/ikaris plugins start|stop|reset`) + isolated Spark bridge.
- **`performance.profile`** *(default: `auto`)* — Hardware profile: `auto`, `low-end`, `balanced`, `high-end` or `custom`. A profile writes a tested set of server YAML values once per profile change (restart once to load them); `custom` never touches them. See `LOW-END-GUIDE.md`.
- **`performance.sensor-throttling`** *(default: `true`)* — Spreads Villager & Piglin Brain sensor scans across 4 ticks. *Informational:* Leaf 26.3 already ships this optimization permanently enabled, so this switch cannot turn it on or off. Kept so old configs still load.
- **`performance.simd-map-rendering`** *(default: `true`)* — Uses an L1-cache O(1) RGB555 lookup table for fast map color matching.
- **`performance.skip-empty-event-checks`** *(default: `true`)* — Skips allocating `PreCreatureSpawnEvent` & `VehicleEntityCollisionEvent` when no plugin listens. *Informational:* Leaf 26.3 already ships this optimization permanently enabled, so this switch cannot turn it on or off. Kept so old configs still load.
- **`performance.skip-unloaded-chunk-edge-checks`** *(default: `true`)* — Skips unloaded-chunk container lookups at chunk borders. *Informational:* Leaf 26.3 already ships this optimization permanently enabled, so this switch cannot turn it on or off. Kept so old configs still load.
- **`performance.stationary-entity-skip`** *(default: `true`)* — Checks inside-block/collision scans every 4th tick for motionless entities on ground. *Informational:* Leaf 26.3 already ships this optimization permanently enabled, so this switch cannot turn it on or off. Kept so old configs still load.
- **`performance.stuck-mob-ai-backoff`** *(default: `true`)* — Clears stuck pathfinding when an active mob fails to move across 2 scans (zero farm nerfs).
- **`performance.tps-drop-monitor`** *(default: `true`)* — Automatically logs top-3 laggiest chunks to `logs/tps_drop.log` when TPS < 18 or MSPT > 45ms.
- **`performance.villager-activation-range`** *(default: `24.0`)* — Distance (blocks) before villager AI pauses.
- **`performance.villager-box-ai-pause`** *(default: `true`)* — Pauses AI for 1x1 boxed villagers when no player is within 8 blocks, waking them automatically when a player approaches for natural head-turning, sounds, and restocking.
- **`performance.villager-poi-cooldown`** *(default: `true`)* — Adds a 3s cooldown after failed villager POI searches in trading halls. *Informational:* Leaf 26.3 already ships this optimization permanently enabled, so this switch cannot turn it on or off. Kept so old configs still load.
- **`performance.watchdog-enabled`** *(default: `true`)* — Logs main-thread stack dumps to `logs/tps_drop.log` & `logs/crash.log` on server stalls.
- **`performance.watchdog-stall-ms`** *(default: `5000`)* — Main-thread stall duration (ms) before watchdog triggers.
- **`performance.worker-threads`** *(default: `0`)* — Worker thread count for Ikaris async pools (`0` = auto-detect from CPU cores).
- **`performance.world-save-smoothing`** *(default: `true`)* — Pauses background entity/hotspot scans for 1.5s during world saves.

## 8. Security & Anti-Abuse (`security.*`)

- **`security.cmd-whitelist-enabled`** *(default: `true`)* — Requires **both OP and an entry in `players/cmd-whitelist.json`** to see or run `/ikaris`, `/tps`, `/tpsbar`, `/threads`, `/entities`, `/ram`, `/uptime`, `/plugins`, `/pl`, `/ver`, `/version`, `/about`, `/timings`, `/paper`, `/purpur`, `/leaf`, `/spigot`, `/seed`, and namespace prefixes (`bukkit:*`, `spigot:*`, `paper:*`, `purpur:*`, `leaf:*`, `ikaris:*`, `minecraft:help|me|tell|msg|...`). Normal commands like `/gamemode`, `/gamerule`, `/rules`, `/tp`, and `/ping` remain usable.
- **`security.connection-throttle-per-ip`** *(default: `false`)* — Opt-in for locally hosted servers: rate-limits rapid login attempts per IP (server-list pings cannot be cancelled through the Bukkit API, so they are not throttled).
- **`security.max-connections-per-ip-per-sec`** *(default: `1`)* — Max login attempts allowed per IP per second (default `1`, clamped `1..5`).
- **`security.restrict-seed-command`** *(default: `true`)* — Blocks `/seed` and `/minecraft:seed` for non-admin players.

## 9. Server YAML Mirror (`server-yamls.*`) & Legacy World Rules (`world-rules.*`)

- **`server-yamls.<alias>.*`** — Direct A–Z two-way mirror of **every server YAML file**: `bukkit.yml`, `commands.yml`, `help.yml`, `permissions.yml`, `pufferfish.yml`, `purpur.yml`, `spigot.yml`, all `config/*.yml` files (`leaf-global`, `paper-global`, `paper-world-defaults`, `gale-global`, `gale-world-defaults`, custom configs), and per-world `<world>/paper-world.yml` / `<world>/gale-world.yml` overrides. Edits in `ikaris/ikaris.yml` sync back atomically on boot, `/ikaris reload`, and `/ikaris yaml sync`. (`plugins/` is excluded for security and size.)
- **`world-rules.*`** — Legacy compatibility mirror retained for older `ikaris.yml` files.

## 10. Experimental / Plugin-Risk (`experimental-unsafe.*`, keep `false`)

- **`experimental-unsafe.optimize-non-flush-packet-sending`** *(default: `false`)* — Keep `false`: required for ProtocolLib, GrimAC, and Vulcan packet hooks to work normally.
- **`experimental-unsafe.parallel-world-ticking`** *(default: `false`)* — Keep `false`: all worlds tick on the main thread (`true` may break multi-world/economy/anti-cheat plugins).
- **`experimental-unsafe.unsafe-worldgen-rng`** *(default: `false`)* — Keep `false`: leaves worldgen & slime-chunk RNG vanilla so existing seeds/farms never shift.

## 11. Built-In Commands

- `/creator` — attribution.
- `/entities` — entity counts.
- `/ikaris about` (aliases `info`, `brand`) — formatted IkarisMC identity and live health card.
- `/ikaris backup` — atomic async zip backup of `ikaris/`, `players/`, `config/`, `server.properties`, `bukkit.yml`, `spigot.yml`, `purpur.yml`, `commands.yml`, and `permissions.yml` into `backups/`.
- `/ikaris cmdwhitelist <add|remove|list> <player|uuid>` — manage `players/cmd-whitelist.json`.
- `/ikaris dimension [status | nether|end <on|off|evacuate>]` (alias `dim`) — live Nether & End toggle synced two-way with `server.properties` and `bukkit.yml` (`allow-end`), zero restart required.
- `/ikaris doctor` — read-only checklist: Java version, heap, view/simulation distance, online-mode without a proxy, `sync-chunk-writes`, `network-compression-threshold`, `enable-rcon`, auto-restart wrapper, named borderless worlds, chunk-timing mode and plugin count.
- `/ikaris help [section]` — short feature summary, or the keys of one section (in-memory, zero disk I/O).
- `/ikaris host [lan on|off]` (alias `/ikaris net`) — multiplayer & local-hosting status (host mode, LAN join IP, LAN broadcast toggle, UPnP/CGNAT status, Playit.gg status, and login throttle).
- `/ikaris hotspots [world] [all]` — top 5 laggiest chunks (O(N log K)) with a clickable `[TP]` button. On healthy servers (`TPS >= 19.0`, `MSPT < 35 ms`), trivial chunks are suppressed unless `all` is specified.
- `/ikaris perf` (alias `/ikaris telemetry`) — live Smoothness Score (`0–100`), tick-budget scale %, burst smoother state, MSPT avg/p50/p95/p99/max/jitter, spikes/hitches, 20 s sparkline histogram, heap %, alloc rate (MB/s), GC %, and leak streak.
- `/ikaris phases [world]` — adaptive AI range %, adaptive `GoalSelector` rate, per-world tick-phase breakdown (`entities`, `block-entities`, `random-ticks`, `chunk-source`, `misc`), and top 8 slowest entity types.
- `/ikaris ping [player]` — read-only ping & jitter diagnostics (min/avg/p95/max/jitter, server-induced ms floor, and server-vs-network diagnosis).
- `/ikaris playit` — download the playit.gg plugin into `plugins/`.
- `/ikaris plugins [start|stop|reset]` — opt-in zero-invasive plugin-lag attribution (200 ms background stack samples + isolated Spark bridge).
- `/ikaris reload` — reload `ikaris/ikaris.yml`, run schema migrations if needed, sync all server YAMLs two-way, and reconfigure metrics/profiler/profiles.
- `/ikaris report` — TPS, MSPT, peak MSPT, smoothness score, p95/p99/jitter, tick budget, AI range %, anti-bufferbloat chunk pacing %, burst state, memory status, distances, top hotspot (`None (healthy)` when smooth), bottleneck diagnosis, thread stats, active profile, governor level, chunk-timing state, online ping summary, and top plugin if sampled.
- `/ikaris tune [all|jvm|network|chunks]` — read-only host-tuning helper generating copy-paste Java 25 JVM flags, `server.properties` latency settings, `Chunky` pre-gen commands, Paper chunk limits, and Linux TCP BBR `sysctl` settings.
- `/ikaris yaml <list|sync>` — list all discovered server YAML files mirrored under `server-yamls.*` with key counts, or force an immediate two-way sync.
- `/ping`, `/ram`, `/threads`, `/tps`, `/tpsbar [on|off]`, `/uptime` — performance and utility commands (`/threads` includes completed/rejected counts and tick-budget %).

## 12. Core Systems & Developer API

- **1.2.2 / 1.2.3 Additions:** `IkarisLagShield` (per-chunk runaway pile-up shield), `IkarisMetricsServer` Live Web Dashboard (`/` & `/dashboard` + `POST /api/dimension`), `IkarisVanillaPlus` (right-click harvest, sleep %, sit on stairs, lock frames, leash villagers, death graves), `IkarisArmorStandPoses` (13 Bedrock poses), `IkarisDimensionManager` (`server.properties` <-> `bukkit.yml` sync + live portal guards), `IkarisIdentity` (ANSI startup/shutdown banners, `SystemReport` crash diagnostics, default MOTD, `/ikaris about`), live `PlayerChunkSender` chunk-batch pacing, and Paper `v3` world defaults.
- **New v7 Systems:** `IkarisConfigMigrator` (top-level `config-version: 10` with automatic `.v<old>.bak` backup and key renames), `IkarisChunkPacer` (verified Paper anti-bufferbloat chunk limits + burst-aware pacing telemetry), `IkarisPluginProfiler` (opt-in zero-invasive plugin-lag attribution + isolated Spark bridge), `IkarisHostTuner` (`/ikaris tune`), and `IkarisMetricsServer` (off-by-default JDK `HttpServer` Prometheus `/metrics`, `/metrics.json`, `/health` on `127.0.0.1:9100`).
- **New v7 Config Keys (all A–Z):** `alerts.discord-webhook-high-ping-alerts` (`false`), `alerts.discord-webhook-high-ping-ms` (`150`), `alerts.discord-webhook-memory-leak-alerts` (`true`), `network.metrics-bind` (`"127.0.0.1"`), `network.metrics-enabled` (`false`), `network.metrics-port` (`9100`), `network.metrics-token` (`""`), `performance.plugin-lag-attribution` (`false`).
- **Signature Smooth-TPS Engines:** `IkarisTickProfiler` (zero-alloc 60 s ring buffer + percentiles + sparkline), `IkarisTickBudget` (phase-staggered scheduling + dynamic commit pacing), `IkarisMemoryGuard` (heap, alloc rate, GC %, leak-streak detection), `IkarisBurstGuard` (join/teleport/chunk-load burst smoothing), `IkarisEntityTimings` (per-world phases + top entity types), `IkarisEntityBudget` (adaptive distant AI activation range with safe floors), `IkarisPingMonitor` (read-only EMA ping/jitter & server-vs-network diagnostics), and `IkarisNmsHooks` (65,536-entry vanilla-precision trig LUT, adaptive `goalSelectorRate`, wired into `ServerLevel` random-ticks and `tickNonPassenger0` entity timing).
- **Developer API (`ikaris-api`):** `IkarisAPI` (including `getMsptP95`, `getMsptP99`, `getMsptJitter`, `getSmoothnessScore`, `getGcTimePercent`, `getHeapUsedPercent`, `getSpikeCount60s`, `isBurstSmoothingActive`, `getMemoryStatus`), `IkarisTpsDropEvent`, `HotspotSnapshot`.
- **Leaf `ver/26.3` base:** inherits the Paper, Gale, Purpur and Lithium work in the pinned upstream. The overlay does not implement parallel world ticking or NMS entity tracking.
- **IkarisLeafBridge:** imports upstream YAML defaults into clean IkarisMC sections and syncs edits back, using the real Leaf 26.3 key paths.
- **Plugin Compatibility Matrix:** see `docs/PLUGIN-COMPATIBILITY.md`.
- **Security monitors:** GrimAC and Vulcan flag hooks, IP tracking in `players/player-ips.json` and `players/ip-history.json`, new-player TNT/lava/Wither grief warnings.
- **Spawn protection default:** `spawn-protection` defaults to `0` instead of `16`.
- **Dark desktop GUI:** branded Swing console with a clickable `IgrisGaming` link (use `--nogui` on servers).
- **Brand integrity:** `IkarisBrand` verifies the `Made By IgrisGaming` attribution at boot.
- **Feature guide:** the jar writes this file to `ikaris/IkarisMC-Features.md` on boot.
