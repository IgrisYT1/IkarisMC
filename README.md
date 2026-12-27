# IkarisMC 1.2.7

**IkarisMC** is the main non-Folia, performance-focused Minecraft plugin server — built on a pinned **Leaf `ver/26.3`** upstream base (Paper, Gale, Purpur, Lithium, Java 25). It keeps the full Paper/Leaf plugin API and vanilla farm mechanics while adding adaptive load control, live anti-bufferbloat chunk pacing, a per-chunk Lag-Machine Shield, an optional built-in Live Web Dashboard, a zero-plugin Vanilla+ SMP QoL suite, direct `server.properties` ↔ `bukkit.yml` dimension toggles, plugin-lag attribution, schema-migrated config, and a single tidy A–Z config file.

> This repository is a **source overlay and build automation project**; GitHub Actions builds and smoke-tests `ikaris-server.jar` and `ikaris-api-1.2.7.jar` on JDK 25.

## Documentation

| File | Purpose |
|---|---|
| [`docs/README.md`](docs/README.md) | Organized documentation index |
| [`docs/LOW-END-GUIDE.md`](docs/LOW-END-GUIDE.md) | Running on 1–2 vCPU / 1–4 GB hosts |
| [`docs/LOCAL-HOSTING-GUIDE.md`](docs/LOCAL-HOSTING-GUIDE.md) | Same-Wi-Fi LAN discovery, IGDv2/IGDv1 UPnP, CGNAT detection, Playit.gg, Live Web Dashboard & normal-host safety |
| [`docs/LOW-PING-GUIDE.md`](docs/LOW-PING-GUIDE.md) | Lowering latency, TCP BBR, live chunk-batch pacing, compression threshold, and `/ikaris ping` diagnostics |
| [`docs/CONFIG-AND-YAML-GUIDE.md`](docs/CONFIG-AND-YAML-GUIDE.md) | A–Z `ikaris/ikaris.yml` (`config-version: 11`), `server.properties` ↔ `bukkit.yml` dimension sync, and `server-yamls.*` mirror |
| [`docs/MULTITHREADING-AND-PERFORMANCE.md`](docs/MULTITHREADING-AND-PERFORMANCE.md) | CPU budget, lock-free executors, Lag Shield, live pacing, and signature smooth-TPS engines |
| [`docs/PLUGIN-COMPATIBILITY.md`](docs/PLUGIN-COMPATIBILITY.md) | Compatibility matrix (EssentialsX, LuckPerms, GrimAC, Vulcan, TAB, SkinsRestorer, Chunky, WorldGuard, ViaVersion) |
| [`ikaris-server/src/main/resources/IkarisMC-Features.md`](ikaris-server/src/main/resources/IkarisMC-Features.md) | Every config key and command, A–Z |
| [`CHANGELOG.md`](CHANGELOG.md) | Release history |
| [`CONTRIBUTING.md`](CONTRIBUTING.md) | Rules for pull requests |
| [`SECURITY.md`](SECURITY.md) | Vulnerability reporting and admin checklist |

## Features (A–Z)

- **Adaptive load governor:** shrinks simulation and view distance, then temporarily lowers natural mob caps during MSPT spikes, and restores everything step by step.
- **Alerts:** up to five separate Discord webhook channels (alt accounts, anti-cheat, emergency save, grief warnings, general) plus opt-in sustained high-ping, memory-leak-suspect, and Lag Shield alerts with atomic cooldowns.
- **Anti-bufferbloat chunk pacing (`IkarisChunkPacer`):** writes verified Paper `chunk-loading-basic` / `chunk-loading-advanced` limits per hardware profile and wraps `PlayerChunkSender#onChunkBatchReceivedByClient` for live burst/jitter-aware batch scaling (never reorders Netty packets).
- **Anti-cheat and alt detection:** isolated-classloader GrimAC and Vulcan hooks, IP history for ban-evader detection, new-player grief warnings.
- **Auto-restart:** optional `0`–`168` h timer with a 30-minute boss-bar countdown, lag-proof milestone announcements, and a safe save.
- **Bedrock-style posable armor stands (`IkarisArmorStandPoses`):** Sneak + Right-Click non-marker stands to cycle all **13 official Bedrock poses** with action-bar feedback and persistent PDC storage.
- **Command whitelist:** OP plus `players/cmd-whitelist.json` required for `/plugins`, `/version`, `/tps`, `/seed`, `/ikaris` and namespaced duplicates.
- **Config schema migrator (`IkarisConfigMigrator`):** top-level `config-version: 11` automatically backs up old configs (`.v<old>.bak`), migrates renamed keys, preserves custom values, and adds new defaults safely.
- **Developer API:** `IkarisAPI` (including p95/p99/jitter, smoothness score, GC%, heap%, burst state, memory status), `IkarisTpsDropEvent`, `HotspotSnapshot` (`ikaris-api`).
- **Diagnostics & setup wizard (`IkarisDiagnostics`):** `/ikaris worlds`, non-blocking `/ikaris bench`, `/ikaris setup [smp|pvp|low-end|lan]`, `/ikaris dashboard`, and `/ikaris backup preview` with scheduled backup retention.
- **Direct Nether & End toggles (`IkarisDimensionManager`):** `allow-nether` and `allow-end` in `server.properties` two-way synced with `bukkit.yml` `settings.allow-end`, plus live `/ikaris dimension [status | nether|end <on|off|evacuate>]` (zero restart needed).
- **Hardware profiles:** `performance.profile` (`auto`, `low-end`, `balanced`, `high-end`, `custom`) applies a tested set of server YAML values atomically (including v3 Paper collision/chunk keys and vanilla `merge-radius.item: 0.5`).
- **Identity & visual NMS suite (`IkarisIdentity`, `IkarisGuiTheme`):** ANSI-aware 64-col startup banner & shutdown summary card, `SystemReport` crash-report diagnostics, branded default MOTD, `/ikaris about`, and desktop GUI live 2s telemetry pill strip.
- **Inbuilt local-host multiplayer (off by default, auto-skips on VPS/panels):** pure-Java LAN world discovery (`network.lan-broadcast`), IGDv2/IGDv1 UPnP with CGNAT detection (`network.auto-upnp`), `/ikaris host [lan on|off]`, and `/ikaris playit`.
- **Lag Guard & Runaway Shield (`IkarisLagShield`):** emergency MSPT protection plus a bounded rotating scan (every 5s) that trims only offending lag-machine chunks (arrows, primed TNT, unnamed items, empty unnamed vehicles), reports **nearest players & block-entity counts**, and watches for orphan chunk-loaders (no player within 128 m). Hopper/redstone throttles remain opt-in (`false`).
- **Logging and backups:** organized `logs/`, O(1) bounded queues, in-memory recent-log tail, retention cleanup, optional scheduled auto-backups (`logging.auto-backup-hours` / `auto-backup-keep`), atomic async `/ikaris backup`, and `/ikaris backup preview`.
- **Optional Live Web Dashboard & metrics (`IkarisMetricsServer`, OFF by default):** zero-dependency JDK `HttpServer` serving a dark-mode single-page dashboard (`/`, `/dashboard`) with **Live (2m) & 24-hour** MSPT/TPS/Smoothness SVG charts, heap/GC bar, player pings + Kick action, read-only live log tail, live feature toggles, redacted diagnostic zip bundle download (`/api/bundle`), and token-protected **Nether/End switches** (`POST /api/dimension`), plus `/metrics` (Prometheus), `/metrics.json`, and `/health` on `127.0.0.1:9100`.
- **Optimized multithreading:** nested cgroup v2/v1 CPU budget, lock-free executor fast paths, compact hostile scans, worker-proportional entity slicing, and O(N log K) hotspot ranking.
- **Plugin-lag attribution (`IkarisPluginProfiler`, OFF by default):** zero-invasive background stack sampler + read-only isolated Spark bridge (`/ikaris plugins [start|stop|reset]`).
- **Signature smooth-TPS engines:** `IkarisTickProfiler` (`/ikaris perf` measuring real CPU MSPT via `Bukkit.getTickTimes()`), `IkarisTickBudget`, `IkarisMemoryGuard`, `IkarisBurstGuard`, `IkarisEntityBudget`, `IkarisEntityTimings` (`/ikaris phases`), `IkarisPingMonitor` (`/ikaris ping`), and `IkarisNmsHooks` wired into `ServerLevel` random-ticks & entity ticking.
- **Single A–Z config & universal YAML mirror:** `ikaris/ikaris.yml` with banner headings, strict A–Z sections and keys, and direct two-way `server-yamls.*` access to every server YAML file (`/ikaris yaml list|sync`).
- **Smart host-tuning helper (`/ikaris tune [all|jvm|network|chunks]`):** generates copy-paste Java 25 JVM flags, `server.properties` latency settings, `Chunky` pre-gen commands, Paper chunk limits, and Linux TCP BBR `sysctl` settings.
- **Vanilla+ SMP QoL suite (`IkarisVanillaPlus`):** individually toggleable under `gameplay.*` with per-world disables (`gameplay.disabled-worlds`) — right-click harvest & replant (no dupe), sit on stairs/slabs (`/ikaris sit`), lock item frames (`STICK`), leash villagers (`LEAD`), percentage sleep skip, owner-protected death graves (expiry, tracking compass, `/ikaris grave back`), claim-safe tree timber, detached-only fast leaf decay, XP bottling, and `/ikaris ec`.
- **Watchdog:** stall detection, 80-frame deadlock diagnostics (state + lock owner) and pre-crash emergency player save.

Experimental options (`parallel-world-ticking`, `optimize-non-flush-packet-sending`, `unsafe-worldgen-rng`) default to `false` so anti-cheats, multi-world plugins and vanilla farms behave normally.

## Build (Windows, JDK 25+ and Git)

```powershell
.\setup-ikaris.ps1
```

The script clones the pinned Leaf branch, applies its patches, injects the IkarisMC sources and builds `dist/ikaris-server.jar` and `dist/ikaris-api-1.2.7.jar`. It fails clearly if either jar is missing. A build needs network access to GitHub and the upstream Gradle dependencies.

GitHub Actions builds both jars on every push to `main`/`master` or manual dispatch, runs **all 10 automated verification suites**, and performs a **headless boot smoke test** (booting `ikaris-server.jar --nogui`, executing `/ikaris` diagnostics, verifying `config-version`, and checking clean shutdown). Pushing a tag such as `v1.2.7` publishes both jars to GitHub Releases.

## Run

Like Paper, Purpur, and Leaf, IkarisMC ships the server jar directly (no bundled start scripts). Start with Java 25+:

```bash
java -Xms2G -Xmx2G -XX:+UseG1GC -XX:+UseCompactObjectHeaders -jar ikaris-server.jar --nogui
```

Run `/ikaris tune jvm` once online for exact flags matched to your host's RAM and CPU. On Windows desktop you can also double-click `ikaris-server.jar` to open the dark GUI. On first launch, QuantumLeaper creates `config/leaf-loader.yml` and asks you to start once more. See [`docs/LOW-END-GUIDE.md`](docs/LOW-END-GUIDE.md).

## Upstream

Leaf `ver/26.3`, Paper, Gale, Purpur, Pufferfish and Lithium. See `NOTICE` for attributions.

## License

GNU General Public License v3.0 (`LICENSE`). **Not an official Minecraft product** and not approved by or associated with Mojang AB or Microsoft.
