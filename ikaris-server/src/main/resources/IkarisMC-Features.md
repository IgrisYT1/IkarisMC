# IkarisMC 1.1.3 — Complete Feature & Config Reference

**Base:** Leaf `ver/26.3` (Minecraft `26.3`, Java 25, Paperweight)

**Goals:** Maximum safe TPS, **100% plugin compatibility** (**EssentialsX, ClearLag, Vulcan, GrimAC, SkinsRestorer, Chunky**), **zero farm nerfs**, and unified A–Z configuration in `ikaris/ikaris.yml`.

## 1. Alerts & Discord Webhooks (`alerts.*`)

* **`alerts.alt-account-discord-alerts`** *(default: `true`)* — Alerts Discord when a player joins from the same IP as a banned or anticheat-flagged account.

* **`alerts.alt-account-discord-webhook-url`** *(default: `""`)* — Optional separate Discord webhook URL for alt/ban-evader alerts (falls back to `discord-webhook-url` if blank).

* **`alerts.anticheat-discord-alerts`** *(default: `true`)* — Automatically tags and sends a Discord alert when GrimAC or Vulcan flags a player (requires `discord-webhook-enabled`).

* **`alerts.anticheat-discord-webhook-url`** *(default: `""`)* — Optional separate Discord webhook URL for GrimAC/Vulcan alerts (falls back to `discord-webhook-url` if blank).

* **`alerts.anticheat-min-vl`** *(default: `5`)* — Minimum GrimAC/Vulcan violation level before sending a Discord cheater alert.

* **`alerts.discord-webhook-enabled`** *(default: `false`)* — Opt-in: sends async Discord alerts on TPS drops, Watchdog stalls, Lag Guard triggers, and auto-restarts.

* **`alerts.discord-webhook-tps-alerts`** *(default: `false`)* — Enables Discord alerts when TPS drops below `discord-webhook-tps-threshold`.

* **`alerts.discord-webhook-tps-threshold`** *(default: `18.0`)* — TPS threshold below which a Discord TPS-drop alert is sent.

* **`alerts.discord-webhook-url`** *(default: `""`)* — Main Discord webhook URL (`https://discord.com/api/webhooks/...`).

* **`alerts.emergency-save-discord-webhook-url`** *(default: `""`)* — Optional separate Discord webhook URL for pre-crash emergency save alerts (falls back to `discord-webhook-url` if blank).

* **`alerts.grief-warning-discord-alerts`** *(default: `true`)* — Alerts Discord with world and `X, Y, Z` coordinates when a new player places TNT bursts (`>= 3`), pours lava, or spawns a Wither.

* **`alerts.grief-warning-discord-webhook-url`** *(default: `""`)* — Optional separate Discord webhook URL for new-player grief warnings (falls back to `discord-webhook-url` if blank).

* **`alerts.grief-warning-max-playtime-minutes`** *(default: `30`)* — Playtime threshold (minutes) below which a player is treated as new for grief warnings.

## 2. Server Display (`display.*`)

* **`display.tab-ping-indicator`** *(default: `true`)* — Shows color-coded `[<ping>ms]` in the tab list (automatically disables if `TAB`, `TabList`, `AnimatedTab`, `BungeeTabListPlus`, `TitleManager`, or `NametagEdit` is installed).

## 3. Quality of Life & Gameplay (`gameplay.*`)

* **`gameplay.anvil-color-codes`** *(default: `true`)* — Translates `&` color codes when renaming items in an anvil.

* **`gameplay.armor-stand-arms`** *(default: `true`)* — Newly placed armor stands spawn with arms enabled.

* **`gameplay.bed-click-resets-phantoms`** *(default: `false`)* — Right-clicking a bed in the Overworld resets the phantom insomnia timer without sleeping.

* **`gameplay.colored-signs`** *(default: `true`)* — Translates `&` color codes on signs.

* **`gameplay.death-coords-message`** *(default: `true`)* — Privately whispers exact `X, Y, Z` and dimension to players when they die.

* **`gameplay.disable-bed-explosion`** *(default: `false`)* — Prevents beds from exploding in the Nether and End.

* **`gameplay.disable-creeper-grief`** *(default: `false`)* — Prevents creeper explosions from breaking blocks.

* **`gameplay.disable-crop-trampling`** *(default: `false`)* — Prevents players and mobs from trampling farmland.

* **`gameplay.disable-enderman-grief`** *(default: `false`)* — Prevents endermen from picking up blocks.

* **`gameplay.disable-explosion-block-damage`** *(default: `false`)* — Prevents all explosions from breaking blocks.

* **`gameplay.disable-ghast-grief`** *(default: `false`)* — Prevents ghast fireballs from breaking blocks.

* **`gameplay.disable-phantoms`** *(default: `false`)* — Disables natural phantom spawning.

* **`gameplay.double-door-sync`** *(default: `true`)* — Opening or closing one wooden door automatically toggles its paired door.

* **`gameplay.ender-pearl-damage`** *(default: `true`)* — Set to `false` to disable damage from ender pearls.

* **`gameplay.fast-villager-restock`** *(default: `false`)* — Resets villager trade uses immediately when interacted with.

* **`gameplay.invisible-item-frames`** *(default: `false`)* — `Shift + Right-Click` an item frame with Shears to toggle invisibility.

* **`gameplay.player-head-drops`** *(default: `true`)* — Drops the victim's player head on PvP kills.

* **`gameplay.remove-anvil-repair-cap`** *(default: `true`)* — Removes the vanilla 39-level `Too Expensive!` anvil limit.

* **`gameplay.silk-touch-spawners`** *(default: `false`)* — Allows mining mob spawners with Silk Touch.

## 4. Lag Guard Spike Protection (`lag-guard.*`)

* **`lag-guard.enabled`** *(default: `true`)* — Master toggle for emergency spike protection.

* **`lag-guard.hopper-throttle`** *(default: `false`)* — Opt-in: throttles hopper transfers when MSPT exceeds `mspt-threshold + 10ms` (`false` by default for zero farm nerfs).

* **`lag-guard.max-mobs-per-chunk`** *(default: `32`)* — Max unnamed, non-persistent mobs per chunk before cleanup triggers above threshold.

* **`lag-guard.mob-cap-cleanup`** *(default: `true`)* — Trims excess unnamed mobs above `max-mobs-per-chunk` during MSPT spikes.

* **`lag-guard.mspt-threshold`** *(default: `45.0`)* — MSPT threshold before Lag Guard protections activate.

* **`lag-guard.redstone-throttle`** *(default: `false`)* — Opt-in: adds cooldowns to rapid redstone clocks during MSPT spikes (`false` by default for zero farm nerfs).

## 5. Audit & Diagnostic Logging (`logging.*`)

* **`logging.audit-enabled`** *(default: `true`)* — Master toggle for Ikaris logs (`general.log`, `deaths.log`, `kicks.log`, `world_save.log`, `crash.log`, `tps_drop.log`).

* **`logging.chat-log`** *(default: `true`)* — Logs player chat to `logs/chat.log`.

* **`logging.command-log`** *(default: `true`)* — Logs player and console commands to `logs/commands.log`.

* **`logging.player-logs`** *(default: `true`)* — Writes per-player logs in `logs/players/<Player>.log` plus `players/players-names.txt`.

* **`logging.retention-days`** *(default: `14`)* — Auto-deletes archived `.log.gz` and old player logs older than N days on boot (`0` = keep forever).

## 6. Networking & Local Hosting (`network.*`)

* **`network.auto-upnp`** *(default: `false`)* — Automatically forwards `server-port` via UPnP on home routers (skips silently on hosts).

## 7. Optimization, AI, Threading & Auto-Restart (`performance.*`)

* **`performance.adaptive-distance.enabled`** *(default: `true`)* — Dynamically scales view & simulation distance during MSPT spikes and restores them smoothly.

* **`performance.adaptive-distance.max-simulation-distance`** *(default: `10`)* — Maximum simulation distance when TPS is healthy.

* **`performance.adaptive-distance.max-view-distance`** *(default: `12`)* — Maximum view distance when TPS is healthy.

* **`performance.adaptive-distance.min-simulation-distance`** *(default: `4`)* — Minimum simulation distance floor during MSPT spikes.

* **`performance.adaptive-distance.min-view-distance`** *(default: `6`)* — Minimum view distance floor during MSPT spikes.

* **`performance.async-entity-tracking`** *(default: `true`)* — Retained for config compatibility only. This overlay does not parallelize Bukkit entity access; actual `ChunkMap` tracking behavior is owned by the pinned Leaf upstream implementation.

* **`performance.async-mob-spawning`** *(default: `true`)* — Computes mob-cap & spawn-density snapshots off-thread while keeping vanilla farm rates intact.

* **`performance.async-pathfinding`** *(default: `true`)* — Offloads eligible mob pathfinding calculations to bounded `ikaris-path-*` workers (bounded queue; rejected work is not run on the tick thread).

* **`performance.async-player-save`** *(default: `true`)* — Offloads player `.dat` NBT compression & writes to `ikaris-io-*` virtual threads while the server is running.

* **`performance.auto-restart-hours`** *(default: `0`)* — Optional scheduled auto-restart interval (`0` = off, max `168` hours / 7 days) with a 30-minute yellow-to-red BossBar + chat countdown, safe world/player save, Discord notice, and clean `Bukkit.shutdown()`.

* **`performance.biome-light-cache`** *(default: `true`)* — Caches repeated per-tick biome and light lookups.

* **`performance.chunk-threads`** *(default: `0`)* — Chunk worker thread count (`0` = conservative CPU-aware automatic sizing).

* **`performance.dab-enabled`** *(default: `true`)* — Dynamic Activation of Brain: keeps mobs `<24m` at 20 TPS AI and scales distant mob AI ticks.

* **`performance.dense-mob-ai-cap-per-chunk`** *(default: `16`)* — Excess mobs above this per-chunk count have AI paused only when TPS < 18.5 (zero farm nerfs at 18.5–20.0 TPS).

* **`performance.emergency-save-stall-ms`** *(default: `25000L`)* — Severe main-thread freeze threshold (ms) before logging crash diagnostics, sending a Discord alert, and queuing `Bukkit.savePlayers()`.

* **`performance.entity-activation-range`** *(default: `48.0`)* — Distance (blocks) from nearest player before mob AI pauses (scans every 2s, or 1s when MSPT > 38ms).

* **`performance.entity-ai-optimizer`** *(default: `true`)* — Enables parallel mob AI pausing for distant, dense, boxed, or stuck mobs.

* **`performance.fast-block-entity-isremoved`** *(default: `true`)* — Uses direct `BlockEntity` reference for `isRemoved()` checks in `LevelChunk` ticking.

* **`performance.fast-distance-fma`** *(default: `true`)* — Uses `Math.fma` & `Math.sqrt` in `Entity` `distanceTo`/`distanceToSqr` for faster CPU pipelining.

* **`performance.fast-math-trig`** *(default: `true`)* — Retained for config compatibility; preserves vanilla's 65,536-entry `Mth` trig table for full accuracy.

* **`performance.fast-random`** *(default: `true`)* — Uses lock-free `ThreadLocalRandom` for non-seeded visual & AI rolls.

* **`performance.goal-selector-throttling`** *(default: `true`)* — Reduces idle mob `GoalSelector` re-evaluation frequency without slowing active goals.

* **`performance.optimize-path-follow`** *(default: `true`)* — Avoids `BlockPos` allocations in `PathNavigation#followThePath`.

* **`performance.pathfinding-threads`** *(default: `0`)* — Async pathfinding thread count (`0` = auto-detect from CPU cores; synced to Leaf).

* **`performance.sensor-throttling`** *(default: `true`)* — Spreads Villager & Piglin Brain sensor scans across 4 ticks.

* **`performance.simd-map-rendering`** *(default: `true`)* — Uses an L1-cache O(1) RGB555 lookup table for fast map color matching.

* **`performance.skip-empty-event-checks`** *(default: `true`)* — Skips allocating `PreCreatureSpawnEvent` & `VehicleEntityCollisionEvent` when no plugin listens.

* **`performance.skip-unloaded-chunk-edge-checks`** *(default: `true`)* — Skips unloaded-chunk container lookups at chunk borders.

* **`performance.stationary-entity-skip`** *(default: `true`)* — Checks inside-block/collision scans every 4th tick for motionless entities on ground.

* **`performance.stuck-mob-ai-backoff`** *(default: `true`)* — Clears stuck pathfinding when an active mob fails to move across 2 scans (zero farm nerfs).

* **`performance.tps-drop-monitor`** *(default: `true`)* — Automatically logs top-3 laggiest chunks to `logs/tps_drop.log` when TPS < 18 or MSPT > 45ms.

* **`performance.villager-activation-range`** *(default: `24.0`)* — Distance (blocks) before villager AI pauses.

* **`performance.villager-box-ai-pause`** *(default: `true`)* — Pauses AI for 1x1 boxed villagers when no player is within 8 blocks, waking them automatically when a player approaches for natural head-turning, sounds, and restocking.

* **`performance.villager-poi-cooldown`** *(default: `true`)* — Adds a 3s cooldown after failed villager POI searches in trading halls.

* **`performance.watchdog-enabled`** *(default: `true`)* — Logs main-thread stack dumps to `logs/tps_drop.log` & `logs/crash.log` on server stalls.

* **`performance.watchdog-stall-ms`** *(default: `5000L`)* — Main-thread stall duration (ms) before watchdog triggers.

* **`performance.worker-threads`** *(default: `0`)* — Worker thread count for Ikaris async pools (`0` = auto-detect from CPU cores).

* **`performance.world-save-smoothing`** *(default: `true`)* — Pauses background entity/hotspot scans for 1.5s during world saves.

## 8. Security & Anti-Abuse (`security.*`)

* **`security.cmd-whitelist-enabled`** *(default: `true`)* — Requires **both OP and an entry in `players/cmd-whitelist.json`** to see or run `/ikaris`, `/tps`, `/tpsbar`, `/threads`, `/entities`, `/ram`, `/uptime`, `/plugins`, `/pl`, `/ver`, `/version`, `/about`, `/timings`, `/paper`, `/purpur`, `/leaf`, `/spigot`, `/seed`, and namespace prefixes (`bukkit:*`, `spigot:*`, `paper:*`, `purpur:*`, `leaf:*`, `ikaris:*`, `minecraft:help|me|tell|msg|...`). Normal commands like `/gamemode`, `/gamerule`, `/rules`, `/tp`, and `/ping` remain usable.

* **`security.connection-throttle-per-ip`** *(default: `false`)* — Opt-in for locally hosted servers: rate-limits rapid reconnects & server-list ping floods per IP.

* **`security.max-connections-per-ip-per-sec`** *(default: `1`)* — Max connections/pings allowed per IP per second (default `1`, clamped `1..5`).

* **`security.restrict-seed-command`** *(default: `true`)* — Blocks `/seed` and `/minecraft:seed` for non-admin players.

## 9. World Rules & Upstream YAML Mirror (`world-rules.*`)

* Automatically populated on first boot by `IkarisLeafBridge` from `bukkit.yml`, `spigot.yml`, `purpur.yml`, `config/paper-*.yml`, `config/leaf-global.yml`, and `config/gale-*.yml` (alongside `display`, `gameplay`, and `performance` keys), with two-way sync back on boot and `/ikaris reload`.

## 10. Experimental / Plugin-Risk (`experimental-unsafe.*` — Keep `false`)

* **`experimental-unsafe.optimize-non-flush-packet-sending`** *(default: `false`)* — Keep `false`: required for ProtocolLib, GrimAC, and Vulcan packet hooks to work normally.

* **`experimental-unsafe.parallel-world-ticking`** *(default: `false`)* — Keep `false`: all worlds tick on the main thread (`true` may break multi-world/economy/anti-cheat plugins).

* **`experimental-unsafe.unsafe-worldgen-rng`** *(default: `false`)* — Keep `false`: leaves worldgen & slime-chunk RNG vanilla so existing seeds/farms never shift.

## 11. Built-In Commands

* **`/ikaris help [section]`** — Compact 6-line summary of key IkarisMC features, or full A–Z keys for a specific section.

* **`/ikaris report`** — Live TPS, MSPT, peak MSPT, current view/simulation distance, top hotspot, bottleneck diagnosis, and thread pool stats.

* **`/ikaris hotspots [world]`** — Top 5 laggiest loaded chunks with a clickable **`[TP]`** button for in-game admins.

* **`/ikaris cmdwhitelist <add|remove|list> <player|uuid>`** — Manage `players/cmd-whitelist.json`.

* **`/ikaris playit`** — Downloads `playit-minecraft-plugin.jar` directly into `plugins/`.

* **`/ikaris backup`** — Async zip backup of `ikaris/`, `players/`, `config/`, `server.properties`, `bukkit.yml`, `spigot.yml`, and `purpur.yml` into `backups/`.

* **`/ikaris reload`** — Reloads `ikaris/ikaris.yml` and syncs settings live.

* **`/tps`**, **`/tpsbar [on|off]`**, **`/threads`**, **`/entities`**, **`/ping`**, **`/uptime`**, **`/ram`**, **`/creator`** — Standalone performance, utility, and attribution commands.

## 12. Core Systems, GUI & Developer API

* **Leaf `ver/26.3` Base:** Inherits Paper, Gale, Purpur, and Lithium changes from the pinned upstream source. Exact async module availability and implementation are defined by that upstream checkout; the IKARISMC overlay does not claim to implement parallel world ticking or NMS entity tracking.

* **IkarisLeafBridge:** Automatically imports defaults from all upstream server `.yml` files into clean IkarisMC sections (`display`, `gameplay`, `performance`, `world-rules`) without exposing `bukkit`/`spigot`/`purpur`/`paper` headings, and syncs edits back.

* **AntiCheat & Security Monitors:** Zero-dependency GrimAC & Vulcan flag hooks, IP tracking in `players/player-ips.json` (name → IPs) and `players/ip-history.json` (IP → names) for alt-account/ban-evader detection, and new-player TNT/lava/Wither grief warnings.

* **Spawn Protection Default:** Patched `DedicatedServerProperties` so `spawn-protection` defaults to `0` instead of `16`.

* **Obsidian Dark Desktop GUI:** Branded `Ikaris Minecraft Server` Swing console with high-contrast readable logs and clickable top-right `IgrisGaming` link.

* **Tamper-Resistant Core Attribution:** `IkarisBrand` verifies `Made By IgrisGaming` at boot via split XOR-encoded byte arrays and FNV-1a-64 hashes.

* **Developer API (`ikaris-api`):** Exposes `IkarisAPI`, `IkarisTpsDropEvent`, and `HotspotSnapshot` for plugin integrations.

* **Auto-Generated Feature Guide:** Running `ikaris-server.jar` automatically writes and updates `ikaris/IkarisMC-Features.md` alongside `ikaris/ikaris.yml`.