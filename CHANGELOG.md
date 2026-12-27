# Changelog

Newest first. Builds are source overlays: a full Paperweight/Leaf build and plugin regression test is still required before production use.

## 1.2.7

- **Version bump:** promoted the full v4–v8 upgrade suite (signature smooth-TPS engines, `IkarisNmsHooks` Leaf tick-loop wiring, anti-bufferbloat chunk pacing, opt-in plugin-lag attribution, schema migrator `config-version: 8`, `/ikaris host` local-host multiplayer with LAN broadcast & IGDv2/CGNAT UPnP, `/ikaris tune`, optional Prometheus/JSON metrics endpoint, smart hotspot filtering, `/ikaris ping`, universal two-way `server-yamls.*` mirror, and CI headless boot smoke test) to **IkarisMC `1.2.7`**.
- **Removed bundled launch scripts (`launch/start.bat`, `launch/start.sh`, `tests/launcher.py`):** matches Paper, Purpur, and Leaf releases by shipping the server jar directly (run `/ikaris tune jvm` for tailored Java 25 flags).
- **Fixed `/ikaris perf` measuring 50 ms tick intervals instead of real CPU MSPT (`IkarisTickProfiler`, `IkarisServerHooks`, `IkarisTickBudget`, `IkarisNmsHooks`):** switched live tick sampling from tick-start wall-clock gaps (`recordTick()`) to Paper/Leaf's real per-tick CPU durations (`Bukkit.getTickTimes()` via `recordBatchNanos(...)` every 100 ticks + `Bukkit.getAverageTickTime()` via `updateLiveAvgMspt(...)` every 20 ticks), eliminating false `50.0 ms` MSPT, fake spikes, depressed smoothness scores, and prematurely throttled tick/entity budgets on healthy 20 TPS servers.
- **Fixed aggressive dropped-item merging (`IkarisProfiles`):** reverted `spigot.yml` profile defaults from `merge-radius.item: 3.0 / 3.5` (which merged dropped items 6–7 blocks apart and through walls) back to vanilla/Paper default **`0.5`**, dropped the `merge-radius.exp: 3.5 / 4.0` override (keeping vanilla `-1`), and added a one-time safe `v1 -> v2` marker migration that resets only those exact legacy defaults without overwriting custom admin edits.
- **Added IkarisMC Identity & Visual NMS Suite (`IkarisIdentity`, `IkarisGuiTheme`, `SystemReport`, `DedicatedServerProperties`):**
  - Stylized ANSI-aware 64-column ASCII/box **startup banner** (with auto plain-text fallback for file logs/panels) and **shutdown summary card** (uptime, smoothness, spikes, bursts absorbed, peak MSPT).
  - Early-boot-safe **`net.minecraft.SystemReport` crash-report hook** adding an `IkarisMC` diagnostic section (`version`, `Made By IgrisGaming`, CPUs, uptime, heap, smoothness, MSPT p95, jitter, burst, memory status).
  - Branded **default MOTD** for brand-new servers (`DedicatedServerProperties`) and centralized F3 brand resolver (`IkarisIdentity.f3Brand()`).
  - Upgraded **desktop Swing console GUI** (`IkarisGuiTheme`) with a cyan top accent bar and **live 2s telemetry pill strip** (`TPS`, `MSPT`, `Smooth`, `Heap`, `Players`) with clean timer shutdown.
  - Added **`/ikaris about`** (aliases `info`, `brand`) formatted identity & live health card, exercised in the CI headless boot smoke test.
- **Direct Nether & The End toggles in `server.properties` <-> `bukkit.yml` (`IkarisDimensionManager`, `/ikaris dimension`):**
  - Automatically ensures `allow-nether` and `allow-end` exist in `server.properties` and keeps `allow-end` two-way synced with `bukkit.yml` `settings.allow-end` (most recently modified file wins; preserves comments, inline `#` comments, key order, and line endings).
  - Syncs early inside `CraftServer` init (before `world_the_end` loads), on boot, on `/ikaris reload`, and immediately when toggled in-game/console via `/ikaris dimension [status | nether|end <on|off|evacuate>]` (alias `dim`).
  - Enforces both toggles live with zero restart via `PlayerPortalEvent`, `EntityPortalEvent`, and cross-dimension `PlayerTeleportEvent` (players already inside can still exit freely).
- **Live Anti-Bufferbloat Chunk-Batch Pacing & v3 Paper Optimizations (`PlayerChunkSender`, `IkarisChunkPacer`, `IkarisProfiles`):**
  - Wrapped `net.minecraft.server.network.PlayerChunkSender#onChunkBatchReceivedByClient(float)` (via `onChunkBatchReceivedByClient0` in CI and `setup-ikaris.ps1`) to feed live `IkarisChunkPacer.paceBatchSize(...)` — unchanged at 100% when healthy, gently scaled down (floor `1.0`) during bursts, jitter spikes, or high MSPT without touching Netty packet order.
  - Added 3 verified PaperMC `config/paper-world-defaults.yml` TPS/ping optimizations (`chunks.prevent-moving-into-unloaded-chunks: true`, `collisions.max-entity-collisions: 2/4`, `entities.armor-stands.do-collision-entity-lookups: false`) with safe non-destructive `v3` marker migration.
- **Bedrock-Style Posable Armor Stands (`IkarisArmorStandPoses`, `gameplay.armor-stand-poses: true`):**
  - Sneak + Right-Click any non-marker armor stand (main hand) to cycle through all **13 official Bedrock Edition poses** (*Default, None, Solemn, Athena, Brandish, Honor, Entertain, Salute, Hero, Riposte, Zombie, Can-Can A, Can-Can B*) with action-bar feedback.
  - Saves pose index in `PersistentDataContainer` (persists across restarts/chunk unloads), auto-enables arms when `gameplay.armor-stand-arms` is on, skips marker hologram stands, and runs at `EventPriority.HIGH` (`ignoreCancelled = true`) to respect claim/protection plugins.
- **Optional Built-In Live Web Dashboard (`IkarisMetricsServer`, `network.metrics-enabled: false`):**
  - Upgrades the off-by-default `127.0.0.1:9100` endpoint with a zero-CDN obsidian-cyan single-page dashboard at `/` and `/dashboard` featuring a live **TPS / MSPT / Smoothness** SVG chart, heap/GC bar, online player ping table, hotspot & Lag Shield alert banner, top plugin lag attribution, and token- + Origin-protected **Nether/End ON/OFF** controls (`POST /api/dimension`).
  - Adds Prometheus gauges (`ikaris_lag_shield_alerts`, `ikaris_lag_shield_trimmed`, `ikaris_nether_enabled`, `ikaris_end_enabled`) and expanded `/metrics.json` fields (`version`, `hotspot`, `netherEnabled`, `endEnabled`, `lagShield*`, `tokenRequired`, `playerList`).
- **Per-Chunk Runaway / Lag-Machine Shield (`IkarisLagShield`, `lag-guard.runaway-shield-enabled: true`):**
  - Runs a bounded rotating scan every 100 ticks (5s, max 800 chunks) to contain extreme single-chunk pile-ups (arrows `120`, unnamed ground items `250`, primed TNT `32`, empty unnamed vehicles `48`) by trimming only the offending chunk down to threshold while leaving normal farms, ridden vehicles, and named items untouched.
  - Surfaces alerts in `/ikaris report`, `tps_drop.log` (`LAG_SHIELD`), Discord alerts (`lag_shield`), Prometheus/JSON metrics, and the Live Web Dashboard with 30s per-chunk alert cooldown.
- **Zero-Plugin "Vanilla+" SMP QoL Suite (`IkarisVanillaPlus`, `config-version: 10`):**
  - All individually toggleable under `gameplay.*` and respecting claim/protection plugins (`EventPriority.HIGH`, `ignoreCancelled = true`):
    - **Right-click harvest & replant** (`gameplay.right-click-harvest: true`) — wheat, carrots, potatoes, beetroots, nether wart with empty hand or hoe, deducting 1 seed/crop so there is no duplication.
    - **Sit on stairs & slabs** (`gameplay.sit-on-stairs: false`) — right-side-up stairs & bottom slabs with empty hand and clear headroom; seat entities cleaned up on dismount/quit/death/shutdown.
    - **Lock item frames** (`gameplay.lock-item-frames: false`) — Sneak + Right-Click with a Stick (does not conflict with Shears invisibility).
    - **Leash villagers** (`gameplay.leash-villagers: false`) — Right-Click with a Lead.
    - **Percentage sleep skip** (`gameplay.sleep-percentage: 50`) — skips night & clears storm when the configured share of overworld players sleep.
    - **Safe owner-protected death graves** (`gameplay.death-graves: false`) — places a PDC-tagged chest at death (up to 27 stacks, overflow drops normally) protected from non-owner open/break.
- **Executor race fix & docs sync (`IkarisExecutors`, all `.md` files):** decremented `IO_ACTIVE` / released `IO_PERMITS` (and updated `COMPLETED_COMPUTE`) *before* completing returned `CompletableFuture`s so `.join()`/`.get()` callers always observe freed slots; synced all Markdown documentation (`README.md`, `docs/*`, `IkarisMC-Features.md`, `patches/README.md`, `SECURITY.md`) to `1.2.7` / `config-version: 10`.
- **Major Zero-Conflict Expansion (`config-version: 11`):**
  - **Live Web Dashboard v2 (`IkarisMetricsServer`):** added 24-hour 1-minute history ring buffer (`/api/history` + Live/24h toggle), read-only recent audit log tail (`/api/logs`, fed from `IkarisAuditLogger` in-memory ring), token-protected live feature toggles (`/api/toggle`), player kick action (`/api/kick`), and downloadable **redacted diagnostic zip bundle** (`/api/bundle`, redacts webhook URLs & tokens).
  - **Lag Shield & Chunk Pacer upgrades (`IkarisLagShield`, `IkarisChunkPacer`):** added nearest-player (`<64m`) and block-entity attribution (`hoppers`, `disp`, `chests`, `furn`), read-only orphan chunk-loader detection (`>=80` entities with no player within `128m`) in `/ikaris report`, fixed `0` disabling a category in `IkarisConfig`, and added combined high-MSPT + high-heap (`>=42ms` & `>=85%`) chunk-batch safety cap (`50%`).
  - **Expanded Zero-Plugin Vanilla+ QoL (`IkarisVanillaPlus`):** added per-world disable list (`gameplay.disabled-worlds`), death-grave expiry (`gameplay.grave-expire-minutes`), grave tracking compass (`gameplay.grave-compass`), `/ikaris grave back`, claim-safe tree timber (`gameplay.tree-timber`, `BlockBreakEvent` check per log, max 64), detached-only fast leaf decay (`gameplay.fast-leaf-decay`, `distance >= 6`), XP bottling (`gameplay.xp-bottling`, 11 XP at Enchanting Table), `/ikaris sit`, and `/ikaris ec` (under `/ikaris` so zero EssentialsX/GSit conflict).
  - **Diagnostics, Presets & Backup Upgrades (`IkarisDiagnostics`):** added `/ikaris worlds`, non-blocking `/ikaris bench`, `/ikaris setup [smp|pvp|low-end|lan]`, `/ikaris dashboard`, `/ikaris backup preview [file]`, and optional scheduled auto-backups (`logging.auto-backup-hours`, `logging.auto-backup-keep`).
  - **Upstream Stability & CI:** removed fragile `patches/0001-enable-async-pathfinding.patch` in favor of line-number-independent `AsyncPathfinding` & `ServerLevel#tickChunk0` fallbacks, added optional `leaf_ref` commit SHA pinning to `build-ikaris.yml`, and added weekly `.github/workflows/plugin-compat-check.yml`.

### Inbuilt Local-Host Multiplayer & Normal-Host Safety (v8)
- **LAN World Auto-Discovery (`IkarisLanBroadcaster`, `network.lan-broadcast: false`):**
  - Pure-Java UDP multicast announcer (`224.0.2.60:4445`, `TTL=1`) making the server show up automatically in **Multiplayer → LAN Worlds** for same-Wi-Fi/Ethernet/hotspot players (live toggle via `/ikaris host lan on|off`).
  - Automatically skips inside Docker, Kubernetes, and Pterodactyl containers so normal cloud/VPS/panel hosts remain untouched.
- **Upgraded UPnP & CGNAT Detection (`IkarisNetworkManager`):**
  - Added **IGDv2** (`InternetGatewayDevice:2` / `WANIPConnection:2`) support alongside IGDv1.
  - Added **CGNAT / private WAN IP detection** (`100.64.0.0/10`, `10.x`, `172.16–31.x`, `192.168.x`, loopback) with clear guidance to run `/ikaris playit`.
  - Auto-skips UPnP on container/panel hosts so normal hosts stay completely clean.
- **New `/ikaris host` (alias `/ikaris net`) Command (`IkarisQolCommands`):**
  - Shows host mode (`Local / Dedicated` vs `VPS / Panel`), LAN join address, LAN broadcast state, UPnP/CGNAT status, Playit.gg status, and login IP throttle state.
- **Schema Migration & Cleanup:**
  - Bumped `IkarisConfigMigrator.CURRENT_VERSION` to `8` (migrating `network.lan-broadcast: false`).
  - Removed unused imports in `IkarisNetworkManager.java`, `IkarisAuditLogger.java`, and `IkarisHostTuner.java`.
  - Added `docs/LOCAL-HOSTING-GUIDE.md` and expanded `tests/security_and_network.py` / `tests/v7_features.py` for LAN formatting, CGNAT detection, IGDv2 parsing, and normal-host defaults.

### Complete v7 Suite: CI Smoke Test, Tick Hooks, Anti-Bufferbloat, Plugin Profiler, Migrator, Host Tuner, Metrics & Compatibility Matrix (v7)
- **#1 Real JDK 25 / Leaf `ver/26.3` Build & Headless Boot Smoke Test (`.github/workflows/build-ikaris.yml`):**
  - Added fixed `patches/0005-serverlevel-chunk-timings.patch` (`getMinBlockX() >> 4` / `getMinBlockZ() >> 4` — verified passing in GitHub Actions commit `e637b2b`).
  - Added a **Headless Boot Smoke Test** step that boots `ikaris-server.jar --nogui`, runs `ikaris doctor`, `perf`, `hotspots`, `ping`, `phases`, `plugins`, `tune`, `yaml list`, and `stop`, verifies exit code `0`, checks for fatal class/link errors, and asserts `config-version:` exists.
- **#2 Wired `IkarisNmsHooks` into Leaf's real tick loop (`patches/0005`, `build-ikaris.yml`, `setup-ikaris.ps1`, `IkarisServerHooks`):**
  - Fed `RANDOM_TICKS` phase timing directly from `patches/0005` into `IkarisNmsHooks.onWorldPhaseNanos(...)`.
  - Added a clean `tickNonPassenger0` wrapper feeding `IkarisNmsHooks.onEntityTypeTickNanos(...)` (using stable Bukkit `EntityType#name()`).
  - Routed join/teleport burst events through `IkarisNmsHooks.onBurstSignal(...)`.
- **#3 Real Anti-Bufferbloat / Chunk-Burst Pacing (`IkarisChunkPacer`, `IkarisProfiles`):**
  - Added verified Paper `config/paper-global.yml` chunk-loading limits per hardware tier (`chunk-loading-basic.player-max-chunk-send-rate`, `player-max-chunk-load-rate`, `player-max-chunk-generate-rate`, `chunk-loading-advanced.auto-config-send-distance`, `player-max-concurrent-chunk-loads`, `player-max-concurrent-chunk-generates`) without touching Netty packet order.
  - Added burst/jitter/MSPT-aware pacing telemetry surfaced in `/ikaris report` and `/ikaris perf`.
- **#4 Opt-in Plugin-Lag Attribution (`IkarisPluginProfiler`, `IkarisWatchdog`, `IkarisPerformanceMonitor`, `IkarisQolCommands`):**
  - Added zero-invasive background stack sampler (off by default via `performance.plugin-lag-attribution: false`; live toggle via `/ikaris plugins start|stop|reset`), automatic 10 s burst on MSPT > 55 ms when enabled, and read-only isolated Spark reflection bridge.
- **#5 Config Schema Migrator (`IkarisConfigMigrator`, `IkarisConfig`):**
  - Added top-level `config-version: 7`, automatic one-time `.v<old>.bak` backup on upgrade, safe key renames preserving custom values, and automatic new defaults.
- **#6 Smart Host-Tuning Helper (`IkarisHostTuner`, `/ikaris tune [all|jvm|network|chunks]`):**
  - Generates tailored Java 25 JVM flags, `server.properties` latency settings, `Chunky` pre-gen commands, Paper anti-bufferbloat chunk limits, and Linux TCP BBR `sysctl` commands.
- **#7 Optional Metrics Endpoint & Richer Alerts (`IkarisMetricsServer`, `IkarisConfig`, `IkarisServerHooks`):**
  - Added off-by-default JDK `HttpServer` metrics endpoint (`network.metrics-enabled: false`, `127.0.0.1:9100`, optional Bearer token) exposing `/metrics` (Prometheus), `/metrics.json`, and `/health` from cached snapshots only.
  - Added opt-in `alerts.discord-webhook-high-ping-alerts`, `alerts.discord-webhook-high-ping-ms`, and `alerts.discord-webhook-memory-leak-alerts`.
- **#8 Plugin Compatibility Matrix (`docs/PLUGIN-COMPATIBILITY.md`) & Tests (`tests/v7_features.py`):**
  - Documented full compatibility contracts for EssentialsX, LuckPerms, GrimAC, Vulcan, TAB, SkinsRestorer, Chunky, WorldGuard, ViaVersion, Spark, ProtocolLib, and CoreProtect.
  - Added `tests/v7_features.py` and wired all **11** automated test suites into CI.

### Smart Hotspot Filtering & Low-Ping Diagnostics (v5)
- **Eliminated false-alarm hotspots (`IkarisPerformanceMonitor`, `IkarisQolCommands`):**
  - Added `HOTSPOT_MIN_SCORE = 25`, `HOTSPOT_MIN_MS = 0.50D`, and `isHotspotCandidate(score, avgMs)` so healthy servers (`TPS >= 19.0`, `MSPT < 35.0 ms`) report `"No lag hotspots detected — server is healthy"` instead of listing trivial chunks or starting unnecessary 2-minute sampling windows.
  - Added `/ikaris hotspots all` and `/ikaris hotspots <world> all` (with tab completion) when admins want to inspect busy non-lagging chunks.
  - Updated `/ikaris report` to show `"None (healthy)"` instead of stale `lastHotspot()` when the server is healthy, plus a concise `Ping:` summary when players are online.
- **Read-only Ping & Jitter Telemetry (`IkarisPingMonitor`, `IkarisServerHooks`, `IkarisQolCommands`):**
  - Added `IkarisPingMonitor` tracking per-player EMA ping, jitter, min, max, sample count, server-wide p95, estimated `serverInducedMs` (`avgMspt × 0.5`), and root-cause `diagnose(...)` separating server MSPT/GC/jitter stalls from distance/ISP/Wi-Fi/bufferbloat latency (never modifies packet ordering, Netty flushing, or anti-cheat hooks).
  - Wired recording into the 40-tick scheduler (active even when an external tab plugin is installed), quit cleanup (`remove`), and shutdown cleanup (`clear`).
  - Added `/ikaris ping [player]` with tab completion.
- **Low-ping doctor checks & guide (`IkarisDoctor`, `docs/LOW-PING-GUIDE.md`):**
  - Added read-only checks for `network-compression-threshold > 512` and high-ping-with-smooth-MSPT routing hints.
  - Added `docs/LOW-PING-GUIDE.md` covering region choice, Linux TCP BBR + `fq`, compression threshold, `sync-chunk-writes=false`, bufferbloat, and what Java server code can vs cannot change.
- **Tests:** added `tests/ping_and_hotspots.py` and wired all 10 test suites into CI.

### Full Optimization, Multithreading, YAML Mirror & Docs Cleanup (v4)
- **Multithreading optimization (`IkarisCpuBudgetManager`, `IkarisExecutors`, `IkarisEntityManager`, `IkarisPerformanceMonitor`):**
  - Added nested cgroup v2 CPU quota/cpuset detection from `/proc/self/cgroup` (Docker/Pterodactyl/Kubernetes) and balanced explicit `chunk-threads` vs auto `worker-threads` sizing.
  - Added lock-free `ensureInit()` fast path, shutdown-safe local pool capture (fixes NPE race on stop), zero-wrapper `submitVoid` task paths, and `completed` / `rejected` metrics shown in `/threads`.
  - Replaced `hasNearbyHostile` full-mob boolean scan with compact `double[] hostileCoords` (5–10× faster on passive-heavy worlds), pre-sized chunk density `HashMap`, replaced stream `.sum()` with primitive loop, and sized parallel slices proportionally to `workerCount() * 4` (cuts `CompletableFuture` overhead on 1–2 vCPUs).
  - Replaced full world sorts in `IkarisPerformanceMonitor` with O(N log K) bounded min-heaps and cached `IkarisChunkTimings.avgMs(...)` once per chunk.
  - Cached `IkarisServerHooks#hasExternalTabPlugin()` for 30 s instead of scanning/lowercasing plugin names every 2 s.
- **Universal server YAML access & strict A–Z `ikaris.yml` (`IkarisLeafBridge`, `IkarisConfig`, `IkarisQolCommands`):**
  - Added direct two-way A–Z `server-yamls.<alias>.*` mirror covering **every** server YAML file (`bukkit.yml`, `commands.yml`, `help.yml`, `permissions.yml`, `pufferfish.yml`, `purpur.yml`, `spigot.yml`, all `config/*.yml`, and per-world `<world>/paper-world.yml` / `gale-world.yml`), excluding `plugins/`.
  - Added `/ikaris yaml <list|sync>` with tab completion and banner headings for every section in strict A–Z order (`experimental-unsafe` last).
  - Moved misplaced performance getters into strict A–Z order under `// Performance Getters (A-Z)`, removed dead `File bukkit` variable and made `IkarisProfiles` writes atomic.
- **Docs & repository cleanup:** moved `LOW-END-GUIDE.md` into `docs/`, added `docs/README.md`, `docs/CONFIG-AND-YAML-GUIDE.md`, and `docs/MULTITHREADING-AND-PERFORMANCE.md`, updated cross-links in `README.md` and `.gitignore`, and cleared any `__pycache__`/`.pyc`/`.tmp`/junk files.
- **Tests:** added `tests/config_and_yaml.py` verifying strict A–Z section ordering, dynamic server YAML discovery, two-way `server-yamls.*` import/mirroring, and exclusion of `plugins/` and `.tmp` files. Wired all 9 test suites into CI.

### IkarisMC-Special Hot-Path & NMS Engines (100% IkarisMC-Owned, No Leaf Changes Needed)
- **Per-World Tick-Phase & Entity-Type Profiler (`IkarisEntityTimings`):** fixed 128-slot EMA table per world tracking `entities`, `block-entities`, `random-ticks`, `chunk-source`, and `misc` phases plus top laggiest entity types. Single volatile read when idle, lock-free copy-on-rebuild eviction, 60 s expiry, and stale-world cleanup.
- **Adaptive Entity Activation Budget (`IkarisEntityBudget`):** smoothly tapers distant mob/villager AI activation radii down to at most `72%` under sustained p95 MSPT/jitter/burst pressure (never below safe floors of `24 m` mobs / `16 m` villagers) with 3-window hysteresis recovery before the governor touches view or simulation distance.
- **Upgraded `IkarisNmsHooks`:** expanded trig LUT from 4,096 to **65,536 entries** (exact vanilla `Mth.sin` precision), made `goalSelectorRate(...)` load-adaptive (`2` healthy / `4` elevated / `6` overload or burst, never slowing active goals), and added zero-overhead hook receivers `shouldSkipEmptyEvent(int)`, `onWorldPhaseNanos(...)`, `onEntityTypeTickNanos(...)`, and `onBurstSignal(BurstKind)` (backed by `IkarisBurstGuard#triggerChunkBurst()`).
- **New `/ikaris phases [world]`:** displays adaptive AI range %, adaptive `GoalSelector` rate, per-world phase breakdown, and top 8 slowest entity types.
- **Tests:** added `tests/special_nms.py` and expanded `tests/brand_and_hooks.py` (wired into CI); verified compilation of all 33 Java files cleanly.

### IkarisMC Signature Smooth-TPS Engines (New, Zero Plugin/Farm Compromise)
- **Zero-Allocation Tick Telemetry (`IkarisTickProfiler`):** fixed 1,200-tick (60 s) ring buffer computing rolling avg / p50 / p95 / p99 / max MSPT, jitter (stddev), spikes (>50 ms), hitches (>100 ms), smoothness score (`0–100`), and a 20-bucket sparkline histogram with zero allocations on the tick hot path.
- **Phase-Staggered Tick Budget Scheduler (`IkarisTickBudget`):** assigns non-overlapping tick phases to internal housekeeping tasks (`timings=2`, `memory=7`, `burst=12`) and dynamically tapers commit budgets (`IkarisEntityManager` AI commits and `IkarisLagGuard` removals) between `20%` and `100%` based on rolling p95 MSPT, jitter, burst state, and GC pressure.
- **Heap & GC Pressure Early-Warning Guard (`IkarisMemoryGuard`):** reads `MemoryMXBean` and `GarbageCollectorMXBean` without ever calling `System.gc()`. Tracks heap %, allocation rate (MB/s), GC CPU %, recent GC spikes (`>= 80 ms`), and rising post-GC baseline streaks to flag `Leak Suspect` before OOM thrashing.
- **Join / Teleport / Chunk-Load Burst Smoother (`IkarisBurstGuard`):** primitive-counter detector for join bursts (`>= 3/s`), teleport bursts (`>= 5/s`), and chunk-load bursts (`>= 64 chunks/s`). Temporarily yields optional IkarisMC background scans for 3 seconds so 100% of CPU headroom serves players—never cancelling or delaying logins/teleports.
- **New `/ikaris perf` (alias `/ikaris telemetry`):** live smoothness score, tick budget %, burst status, MSPT percentiles + jitter, spikes/hitches, 20-second sparkline bar chart, heap/alloc/GC%/leak trend. Also surfaced in `/ikaris report` and `IkarisPerformanceMonitor#diagnoseBottleneck()` (attributes GC pauses, leaks, and bursts before blaming plugins).
- **Backward-compatible `IkarisAPI` extensions:** added `default` methods on `IkarisAPI.Provider` and static getters `getMsptP95()`, `getMsptP99()`, `getMsptJitter()`, `getSmoothnessScore()`, `getGcTimePercent()`, `getHeapUsedPercent()`, `getSpikeCount60s()`, `isBurstSmoothingActive()`, and `getMemoryStatus()`.
- **Tests:** added `tests/signature_engine.py` (wired into CI) and verified compilation of all 31 Java files against stubs with `-Xlint:deprecation,unchecked`.

### Reliability, Performance & Safety Upgrades (Post-Audit)
- **Anti-cheat plugin classloader fix (`IkarisAntiCheatBridge`):** Vulcan and GrimAC event classes are now resolved through each plugin's own `ClassLoader` (Paper/Leaf isolates plugins, so `Class.forName` on the server loader missed them). Cached reflected `Method` handles and capped `TAGGED_SUSPECTS` at 4,096.
- **Lag Guard emergency fix (`IkarisLagGuard`):** no longer disables itself when `IkarisExecutors` pauses optional background work at the exact same MSPT threshold (falls back to direct enqueue when workers are paused), checks `Chunk#isEntitiesLoaded()` before scanning entities, scopes redstone cooldowns per world UUID (with expired-entry pruning), replaces coarse `System.nanoTime() & 1` hopper toggle with a monotonic counter, and bounds `PENDING_REMOVALS` in O(1).
- **Iron-farm protection & zero-alloc villager checks (`IkarisEntityManager`):** boxed-villager AI pausing now only pauses villagers with a trading profession (`NONE`/`NITWIT` excluded) and no hostile mob within 16 blocks (checked on worker threads from snapshot coordinates). Removed per-villager `Location` allocations and replaced full `stuckTracker.clear()` wipes with generation-based pruning.
- **Lock-free chunk timing rebuild (`IkarisChunkTimings`):** table eviction now publishes a freshly rebuilt `WorldTable` instead of clearing `keys[]` in place under concurrent readers. `tick()` reclaims completely expired world tables (~320 KB each), added a 5-arg `recordNanos(..., nowMs)` overload, and guarded `null` world names.
- **Performance monitor & TPS diagnostics (`IkarisPerformanceMonitor`, `IkarisServerHooks`, `IkarisAuditLogger`):** fixed unreachable `ioQueueSize() > 512` bottleneck check (now `>= 48` out of `64`), wired profile-aware degrade/recover thresholds into `IkarisExecutors.updateTickPressure(...)`, switched `/tps`, `diagnoseBottleneck()`, and `onWorldSave` to zero-allocation `World#getChunkCount()`, added online checks and async rejection notifications to `/ikaris hotspots`, safe highest-block `[TP]` Y in Overworld/End, and non-pinning `snapshotHotspots` return lists.
- **Audit logger O(1) queue (`IkarisAuditLogger`):** replaced O(N) `ConcurrentLinkedQueue#size()` with an O(1) `AtomicInteger` counter, tightened per-player filename sanitization (`..` / leading `.`), added `shutdown()` so post-shutdown logs never restart executors, and added rate-limited failure logging.
- **Network & Discord hardening (`IkarisDiscordAlerts`, `IkarisNetworkManager`, `IkarisSecurityMonitor`):** atomic Discord cooldown with rollback on queue rejection, strict HTTPS URI parsing, embed title/description truncation (256/4096), dynamic `IkarisMC/<version>` User-Agent; fixed concurrent `ConcurrentHashMap` JSON comma corruption and coalesced burst saves in `IkarisSecurityMonitor`; fixed `LOCATION:\s` regex bug (literal space -> whitespace), replaced deprecated `new URL(...)`, pruned expired login-throttle entries instead of clearing active attacker windows, deleted partial `.part` Playit downloads on error, reused a shared `HttpClient`, and escaped XML in UPnP SOAP requests.
- **Atomic config & backup writes (`IkarisConfig`, `IkarisLeafBridge`, `IkarisQolCommands`):** atomic temp-file + move writes for `ikaris/ikaris.yml`, `players/cmd-whitelist.json`, synced upstream YAML files, and `/ikaris backup` zips (now also including `commands.yml` and `permissions.yml`). `IkarisLeafBridge` compares numbers numerically (`10` vs `10.0`) to avoid needless boot rewrites. `/ikaris help` reads in-memory config instead of hitting disk. `/ikaris reload` applies profile updates and notifies if a restart is needed.
- **Watchdog, auto-restart & doctor (`IkarisWatchdog`, `IkarisAutoRestart`, `IkarisDoctor`):** deeper stall traces (80 frames) with thread state, lock name and lock owner; milestone threshold announcements so lag spikes never skip restart warnings; fixed `behindProxy()` false positives using `YamlConfiguration` and added read-only checks for `sync-chunk-writes`, `network-compression-threshold`, `enable-rcon`, balanced-tier distances, and named borderless worlds.
- **Gameplay safety (`IkarisGameplayManager`):** chunk-loaded guard for paired double doors, main-hand guard for fast villager restock, null-world guard on death coordinates.
- **Launchers & build scripts (`launch/start.sh`, `launch/start.bat`, `setup-ikaris.ps1`, CI):** fixed Java 26+ rejection in `start.sh` restart loop and `setup-ikaris.ps1`, added cgroup v1 CPU quota detection to `start.sh`, eliminated duplicate G1 flags on >= 12 GB heaps, aligned `start.bat` Java 25+ check and G1 flags with `start.sh`, and hoisted `Color` allocation out of `MapPalette` LUT inner loop (32K instead of 8M temp objects on first map render).
- **Automated tests & CI:** added `tests/executors.py`, `tests/brand_and_hooks.py`, `tests/security_and_network.py`, and `tests/launcher.py`, expanded `tests/chunk_timings.py`, wired all 6 suites into `.github/workflows/build-ikaris.yml`, and verified full compilation of all 27 Java files against stubs with `-Xlint:deprecation,unchecked` (0 warnings, 0 errors).

### Added
- Hardware profiles (`performance.profile`: `auto`, `low-end`, `balanced`, `high-end`, `custom`) via `IkarisProfiles`.
- Staged load governor in `IkarisAdaptiveScaler`: simulation distance, then view distance, then temporary natural mob-cap scaling with exact restoration.
- New keys: `performance.adaptive-distance.degrade-mspt`, `.view-degrade-mspt`, `.recover-mspt`, `.scale-mob-caps`, `.mob-cap-floor-percent`.
- Auto-tuning launchers `launch/start.sh` and `launch/start.bat`.
- `ikaris.yml` is rewritten on every load with banner headings, sections in A–Z order (experimental last) and keys sorted A–Z.

### Added after the verified-patches build
- **Chunk timing rewrite:** `IkarisChunkTimings` is now a fixed-size, allocation-free table with exponentially weighted values and 60-second expiry (it used to keep every chunk since boot and silently stop tracking new chunks after 4,096). It is gated by `performance.chunk-timing` (`auto`, `on`, `off`): in `auto` it samples for 2 minutes after lag or a `/ikaris hotspots` request, otherwise the patch costs one boolean read per chunk tick.
- **Patch 0005 rebuilt** as a minimal wrapper (`tickChunk` calls `tickChunk0`), not a re-indented copy of the method, so it conflicts less with Leaf updates and is free while idle.
- **Hotspot ranking fix:** chunks were ranked primarily by measured random-tick time, which put entity- and hopper-heavy chunks below idle ones. Entities and tile entities now decide the rank; measured time is a bonus.
- `/ikaris report` also shows the active profile, governor level, chunk-timing state and max heap.
- Launchers: Java 25 check with a clear message (Linux), AppCDS archive (`ikaris.jsa`) for faster later startups.
- New `/ikaris doctor`: a read-only checklist of settings that commonly cost TPS or weaken security (Java version, heap size, view/simulation distance for the profile, `online-mode=false` without a proxy, auto-restart without a restarting launcher, missing world border, plugin count).
- CI runs `tests/chunk_timings.py` next to `tests/governor.py`.

### Fixed
- `IkarisLeafBridge` used Leaf paths, class names and field names that do not exist in Leaf 26.3, so synced values never applied. It now uses `performance.dab.enabled`, `performance.cache-biome.enabled`, `performance.faster-random-generator.enable-for-worldgen`, `async.async-pathfinding.max-threads` (`asyncPathfindingMaxThreads`) and `network.OptimizeNonFlushPacketSending`.
- Four alert settings were declared but never read from `ikaris.yml`: `alerts.emergency-save-discord-webhook-url`, `alerts.grief-warning-discord-alerts`, `alerts.grief-warning-discord-webhook-url`, `alerts.grief-warning-max-playtime-minutes`.
- `performance.emergency-save-stall-ms` is now written to the generated file with its default.
- The automatic hotspot scan no longer creates block-state snapshots and visits at most 1,200 chunks per world per scan.
- **Mob safety (`IkarisEntityManager`):** the AI optimizer used to wake *every* unaware mob, which overrode mobs that other plugins had deliberately made unaware (NPC/custom-mob plugins). It now marks the mobs it pauses (stored on the entity, so it survives restarts and chunk unloads) and only ever wakes those. Leashed, ridden, tamed and boss mobs are never paused. Scans filter by `Mob` before copying and read coordinates without allocating `Location` objects.
- **Lag Guard no longer trims farms:** the mob-cap cleanup treated any non-persistent mob as trimmable, which could delete villagers, animals and iron golems from breeders, trading halls and farms. It now only trims plain hostile mobs (never bosses, named, leashed or ridden mobs) and samples at most 1,500 chunks per world per scan.
- **Watchdog false alarms:** it reported stalls (and could send an "emergency save" alert) while the server was still booting, shutting down, or paused because it was empty. It now waits for the first tick, ignores empty/paused servers, stops on shutdown, and can no longer be cancelled by an exception. It also chains to the previous uncaught-exception handler instead of replacing it.
- **Emergency-save webhook fallback:** a blank `alerts.emergency-save-discord-webhook-url` now falls back to the main webhook as documented.
- **TPS boss bar:** updates ran on a background thread; they now run on the server thread and clean up on quit. An exception can no longer stop the bar permanently.
- **Tab ping:** entries are re-sent only when the ping changes by 15 ms or crosses a colour band, instead of every 2 seconds for every player.
- **Gameplay:** Silk Touch spawners no longer duplicate in creative mode; double-door sync runs after claim/protection plugins and respects their cancellations; `disable-crop-trampling` now also stops mobs and falling blocks; armor-stand arms apply only to stands placed by players, not to plugin-spawned holograms or statues.
- **IP history:** IPv6 addresses were corrupted when the file was reloaded; it is now parsed with quoted matching and saved atomically under a lock. The grief-warning TNT counter is cleared on quit.
- **UPnP:** uses the LAN address that routes to the gateway (not `127.0.1.1`) and logs when no router answers.
- **Connection throttle:** the server-list ping throttle never worked (the Bukkit ping event cannot be cancelled), so it was removed. Only login attempts are throttled, and the config text says so.
- **Audit logs:** lines are buffered per file and flushed every 2 seconds (and on shutdown), which keeps them in order and cuts file opens on slow disks.
- **Launchers:** optional restart loop (`IKARIS_RESTART=1 ./start.sh`; `start.bat` loops by default) so `performance.auto-restart-hours` actually restarts the server. Create a file named `stop` to end the loop.
- The Gale DAB write was removed; Leaf's own DAB is authoritative.
- Nine legacy switches (`fast-block-entity-isremoved`, `fast-distance-fma`, `fast-random`, `optimize-path-follow`, `sensor-throttling`, `skip-empty-event-checks`, `skip-unloaded-chunk-edge-checks`, `stationary-entity-skip`, `villager-poi-cooldown`) are informational: Leaf 26.3 already ships those optimizations permanently.

### Documentation
- Merged the three per-version changelogs and the multithreading report into this file; one features reference instead of two copies.

### Unchanged on purpose
Bukkit/Paper API, vanilla mob caps, spawners, hoppers, redstone, cramming, parallel world ticking (off), `optimize-non-flush-packet-sending` (off), unsafe worldgen RNG (off).

## 1.1.3 — Adaptive Multithreading Core

### Added
- `IkarisCpuBudgetManager`: container-aware CPU budget (JVM processors plus Linux cgroup v1/v2 quota and cpuset), reserving capacity for the main thread and Leaf's pathfinding pool.
- Hysteretic tick-pressure control: optional entity and hotspot scans pause during sustained overload and resume after six healthy 5-second samples. Running tasks are not interrupted; gameplay and upstream tasks are untouched.
- `/threads` and `/ikaris report` show effective CPUs, queue depth and background pause state.

### Changed
- Worker and chunk executors use bounded queues with explicit rejection; on very small budgets they share one executor.
- I/O stays on virtual threads with semaphore admission control; saturation is reported as a failed future.
- `IkarisEntityManager` submits independent immutable snapshot slices directly (no nested submit-and-join, so no single-pool deadlock) and bounds its action queues. Bukkit reads and mutations stay on the server thread.
- `IkarisLagGuard` skips optional scans during overload and releases its in-flight gate on rejection.
- `/ikaris backup` and `/ikaris playit` marshal messages back to the main thread and report admission failures.
- Leaf sync runs after `ikaris.yml` is parsed, so configured values apply instead of stale defaults.
- Async pathfinding is disabled automatically on containers with 2 vCPUs or fewer.

### Notes
- Restart after changing `worker-threads`, `chunk-threads` or `pathfinding-threads`.
- Not implemented: parallel world ticking, async chunk generation, a new NMS entity-tracking engine.
- `performance.async-entity-tracking` is a compatibility placeholder.

## 1.1.0 — Balanced Performance Core

### Changed
- CPU-aware default sizing for worker, chunk and pathfinding pools.
- Pathfinding uses a bounded queue with `AbortPolicy`; saturation fails the future instead of running on the submitting thread.
- Adaptive distance: simulation distance shrinks before view distance; recovery needs six healthy 5-second samples and restores one step at a time; separate degrade and recover thresholds.
- Entity UUIDs are captured on the server thread; workers never call `Mob#getUniqueId()`.
- Build script and workflow no longer rewrite Leaf's pathfinding rejection policy to `CALLER_RUNS`.

### Validation (applies to every release)
Compile checks and smoke tests were run with JDK 21 and stubs. A full Paperweight/Leaf 26.3 build on JDK 25, plugin and anti-cheat regression tests, and long-duration benchmarks have not been performed. Build with `setup-ikaris.ps1` or the GitHub workflow and test before deploying.
