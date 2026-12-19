# IkarisMC 1.1.0

Made By **IgrisGaming**

IkarisMC is a **Leaf `ver/26.3`** (Java 25, Paperweight) Minecraft server fork built for maximum TPS, **aimed at broad Paper/Leaf plugin compatibility** (including commonly used plugins such as EssentialsX, ClearLag, Vulcan, GrimAC, SkinsRestorer, and Chunky; compatibility must be tested per plugin/version), and **zero farm nerfs**.

## IKARISMC 1.1.0 — Balanced Core Improvements

- CPU-aware conservative defaults for worker, chunk, and pathfinding pools.
- Bounded pathfinding queue with rejection instead of caller-runs fallback.
- Bounded virtual-thread I/O admission; saturation completes exceptionally instead of pretending skipped work succeeded.
- Adaptive view/simulation distance uses separate degrade/recovery thresholds and a 30-second healthy window.
- Entity worker calculations use UUIDs captured on the server thread rather than querying Bukkit entity identity from workers.
- Build automation and GitHub Actions both preserve Leaf's upstream pathfinding rejection policy.

These changes reduce avoidable contention and main-thread fallback risk. They do not guarantee a particular TPS; validate on representative hardware and workloads.

## IkarisMC Features

### Performance, AI & Auto-Restart
- **Zero-Farm-Nerf AI Optimizer:** `entity-activation-range`, `dense-mob-ai-cap-per-chunk`, `villager-box-ai-pause` (pauses pathfinding in 1×1 stalls while keeping trades/restocking active), `stuck-mob-ai-backoff`, and idle `GoalSelector` throttling.
- **Adaptive View & Simulation Distance:** Dynamically scales view (`6`–`12`) and simulation (`4`–`10`) distance during MSPT spikes and restores them smoothly.
- **Auto-Scaling Thread Pools:** Configurable `worker-threads`, `chunk-threads`, and `pathfinding-threads` (`0` = auto-scale from CPU cores, or manual override), plus Java 25 virtual threads (`ikaris-io-*`) for non-blocking I/O.
- **O(1) Map Rendering:** 32,768-entry `MapPalette` RGB555 lookup table (`simd-map-rendering`), while preserving vanilla's 65,536-entry `Mth` trig accuracy.
- **Lag Guard & World-Save Smoothing:** Emergency MSPT protection (`mob-cap-cleanup` for excess unnamed mobs above `max-mobs-per-chunk`, plus opt-in `hopper-throttle` & `redstone-throttle` off by default) and 1.5s scan pauses during world saves.
- **Pre-Crash Emergency Save:** Watchdog monitors main-thread stalls (`watchdog-stall-ms: 5000`); on severe freezes (`emergency-save-stall-ms: 25000`), logs crash diagnostics, sends a Discord alert, and queues `Bukkit.savePlayers()`.
- **Scheduled Auto-Restart (`auto-restart-hours`):** Optional `0`–`168`h timer (`0` = off) with a 30-minute yellow-to-red BossBar + chat countdown, safe world/player save, and Discord restart notice.

### Unified Config (`ikaris/ikaris.yml`) & Auto-Generated Guide
- **Clean A–Z Structure:** Organized alphabetically under `alerts`, `display`, `gameplay`, `lag-guard`, `logging`, `network`, `performance`, `security`, `world-rules`, and `experimental-unsafe` at the bottom under a `WARNING` header.
- **Two-Way Upstream YAML Sync (`IkarisLeafBridge`):** Automatically imports defaults from `bukkit.yml`, `spigot.yml`, `purpur.yml`, `config/paper-*.yml`, `config/leaf-global.yml`, and `config/gale-*.yml` into clean IkarisMC categories without exposing upstream filenames, and syncs edits back on boot and `/ikaris reload`.
- **Safe Spawn Default:** `spawn-protection` defaults to `0` instead of `16`.
- **Auto-Generated Feature Guide:** Running the JAR automatically writes `ikaris/IkarisMC-Features.md` alongside `ikaris/ikaris.yml`.

### Security, AntiCheat & Discord Alerts (5 Channels)
- **OP + JSON Command Whitelist (`security.cmd-whitelist-enabled`):** Requires **both OP and an entry in `players/cmd-whitelist.json`** to see or run `/plugins`, `/pl`, `/ver`, `/version`, `/about`, `/ikaris`, `/tps`, `/tpsbar`, `/threads`, `/entities`, `/ram`, `/uptime`, `/timings`, `/paper`, `/purpur`, `/leaf`, `/spigot`, `/seed`, and namespace duplicates (`bukkit:*`, `spigot:*`, `paper:*`, `purpur:*`, `leaf:*`, `ikaris:*`). Normal commands like `/gamemode`, `/gamerule`, `/rules`, `/tp`, and `/ping` stay usable.
- **GrimAC & Vulcan Cheater Tagger:** Zero-dependency runtime hook that tags flagged players (`anticheat-min-vl: 5`) and sends Discord alerts.
- **Alt-Account & Ban-Evader Detector:** Tracks `players/ip-history.json` (IP → names) and `players/player-ips.json` (name → IPs), alerting Discord when a player joins from the same IP as a banned or anticheat-flagged account.
- **New-Player Grief Early-Warning:** Alerts Discord with world and `X, Y, Z` coordinates when a player under `30` minutes playtime places TNT bursts (`>= 3`), pours lava, or spawns a Wither.
- **5 Separate Discord Webhook Channels:** Dedicated optional webhook URLs in `alerts.*` for `alt-account-discord-webhook-url`, `anticheat-discord-webhook-url`, `emergency-save-discord-webhook-url`, `grief-warning-discord-webhook-url`, and `discord-webhook-url` (Watchdog, Lag Guard, Auto-Restart, and optional `discord-webhook-tps-alerts: false`).
- **Local-Hosting Protections (Opt-In):** `network.auto-upnp` router port-forwarding, `security.connection-throttle-per-ip` (per-IP join/ping rate limit, `1..5/sec`), `/ikaris playit` downloader, and `restrict-seed-command`.

### Display, Quality of Life, Commands & GUI
- **Auto-Disabling Tab Ping Indicator (`display.tab-ping-indicator`):** Color-coded `[<ping>ms]` in the tab list that automatically disables if `TAB`, `TabList`, `AnimatedTab`, `BungeeTabListPlus`, `TitleManager`, or `NametagEdit` is installed.
- **19 Gameplay Tweaks:** Double-door sync, Silk Touch spawners, fast villager restock, anvil `&` color codes & repair cap removal, colored signs, invisible item frames (Shift + Right-Click with Shears), armor stand arms, PvP player head drops, private death coordinates, bed-click phantom reset, ender pearl damage toggle, and optional grief toggles.
- **Built-In Commands:** `/ikaris <backup|cmdwhitelist|help|hotspots|playit|reload|report>` (including clickable `[TP]` in `/ikaris hotspots`), `/tps`, `/tpsbar [on|off]`, `/threads`, `/entities`, `/ping`, `/ram`, `/uptime`, `/creator`.
- **Audit Logging & Async Backups:** Organized `logs/general.log`, `chat.log`, `commands.log`, `deaths.log`, `kicks.log`, `world_save.log`, `tps_drop.log`, `crash.log`, and `logs/players/`, plus retention cleanup and `/ikaris backup`.
- **Obsidian Dark Desktop GUI & Developer API:** High-contrast dark Swing console with clickable `IgrisGaming` link, tamper-resistant `IkarisBrand`, and `ikaris-api` (`IkarisAPI`, `IkarisTpsDropEvent`, `HotspotSnapshot`).

## Upstream Base Features (Leaf `ver/26.3`, Paper, Gale, Purpur & Lithium)
- **Async Multithreading:** Async Pathfinding (bounded queue; no caller-runs fallback), Async Mob Spawning, Async Entity Tracking (`ChunkMap`), and Async PlayerData Saving.
- **Lithium & Gale Optimizations:** Sleeping Block Entities, DAB (Dynamic Activation of Brain), fast math/SIMD/block-entity checks, and reduced memory/allocation overhead across entity ticking and chunk lookups.
- **Paper & Purpur Ecosystem:** Full Paper/Purpur API compatibility, region-file & chunk I/O improvements, and upstream `world-rules` / `gameplay` / `display` / `performance` options mirrored into `ikaris/ikaris.yml`.
- **Plugin-Safe Defaults:** Experimental/unsafe flags (`parallel-world-ticking`, `optimize-non-flush-packet-sending`, `unsafe-worldgen-rng`) stay `false` so anti-cheats, multi-world plugins, and vanilla farms work identically.

## Build Locally (Windows, JDK 25 + Git)

This repository is an **IkarisMC source overlay and build automation project**, not a standalone Gradle checkout. The build script clones the pinned Leaf branch (`ver/26.3`), applies its patches, injects IkarisMC sources/hooks, and builds the server/API artifacts. A local build therefore requires network access to GitHub and the upstream Gradle dependencies.

```powershell
.\setup-ikaris.ps1
```

The script now fails clearly if either expected JAR is not produced; it will not silently copy an arbitrary or missing JAR.
Output JARs:
- `dist/ikaris-server.jar`
- `dist/ikaris-api-1.1.0.jar`

## GitHub Actions & Releases
- Every push to `main`/`master` or manual workflow dispatch builds `ikaris-server.jar` and `ikaris-api-1.1.0.jar` as artifacts.
- Pushing a version tag (e.g. `git tag v1.1.0 && git push origin v1.1.0`) automatically publishes both JARs to **GitHub Releases**.

## License & Legal Notice
- Licensed under the **GNU General Public License v3.0** (`LICENSE`). See `NOTICE` for upstream attributions (**Leaf**, **Paper**, **Gale**, **Purpur**, **Pufferfish**, **Lithium**).
- **Not an official Minecraft product.** Not approved by or associated with **Mojang AB** or **Microsoft**.
