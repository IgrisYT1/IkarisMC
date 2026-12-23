# IkarisMC 1.2.3

**IkarisMC** is the main non-Folia, performance-focused Minecraft plugin server — built on a pinned **Leaf `ver/26.3`** upstream base (Paper, Gale, Purpur, Lithium, Java 25). It keeps the full Paper/Leaf plugin API and vanilla farm mechanics while adding adaptive load control, anti-bufferbloat chunk pacing, plugin-lag attribution, schema-migrated config, optional Live Web Dashboard & Prometheus/JSON metrics, Lag Shield, Vanilla+ SMP QoL, live dimension toggles, security tools, and a single tidy A–Z config file.

> This repository is a **source overlay and build automation project**; GitHub Actions builds and smoke-tests `ikaris-server.jar` and `ikaris-api-1.2.3.jar` on JDK 25.

## Documentation

| File | Purpose |
|---|---|
| [`docs/README.md`](docs/README.md) | Organized documentation index |
| [`docs/LOW-END-GUIDE.md`](docs/LOW-END-GUIDE.md) | Running on 1–2 vCPU / 1–4 GB hosts |
| [`docs/LOCAL-HOSTING-GUIDE.md`](docs/LOCAL-HOSTING-GUIDE.md) | Same-Wi-Fi LAN discovery, IGDv2/IGDv1 UPnP, CGNAT detection, Playit.gg & normal-host safety |
| [`docs/LOW-PING-GUIDE.md`](docs/LOW-PING-GUIDE.md) | Lowering latency, TCP BBR, compression threshold, and `/ikaris ping` diagnostics |
| [`docs/CONFIG-AND-YAML-GUIDE.md`](docs/CONFIG-AND-YAML-GUIDE.md) | A–Z `ikaris/ikaris.yml` layout and direct two-way access to every server YAML (`server-yamls.*`) |
| [`docs/MULTITHREADING-AND-PERFORMANCE.md`](docs/MULTITHREADING-AND-PERFORMANCE.md) | CPU budget, lock-free executors, and signature smooth-TPS engines |
| [`docs/PLUGIN-COMPATIBILITY.md`](docs/PLUGIN-COMPATIBILITY.md) | Compatibility matrix (EssentialsX, LuckPerms, GrimAC, Vulcan, TAB, SkinsRestorer, Chunky, WorldGuard, ViaVersion) |
| [`ikaris-server/src/main/resources/IkarisMC-Features.md`](ikaris-server/src/main/resources/IkarisMC-Features.md) | Every config key and command, A–Z |
| [`CHANGELOG.md`](CHANGELOG.md) | Release history |
| [`CONTRIBUTING.md`](CONTRIBUTING.md) | Rules for pull requests |
| [`SECURITY.md`](SECURITY.md) | Vulnerability reporting and admin checklist |

## Features (A–Z)

- **Adaptive load governor:** shrinks simulation and view distance, then temporarily lowers natural mob caps during MSPT spikes, and restores everything step by step.
- **Alerts:** up to five separate Discord webhook channels (alt accounts, anti-cheat, emergency save, grief warnings, general) plus opt-in sustained high-ping and memory-leak-suspect alerts with atomic cooldowns.
- **Anti-bufferbloat chunk pacing (`IkarisChunkPacer`):** writes verified Paper `chunk-loading-basic` / `chunk-loading-advanced` limits per hardware profile and reports burst-aware pacing targets in `/ikaris report` & `/ikaris perf` (never reorders Netty packets).
- **Anti-cheat and alt detection:** isolated-classloader GrimAC and Vulcan hooks, IP history for ban-evader detection, new-player grief warnings.
- **Auto-restart:** optional `0`–`168` h timer with a 30-minute boss-bar countdown, lag-proof milestone announcements, and a safe save.
- **Command whitelist:** OP plus `players/cmd-whitelist.json` required for `/plugins`, `/version`, `/tps`, `/seed`, `/ikaris` and namespaced duplicates.
- **Config schema migrator (`IkarisConfigMigrator`):** top-level `config-version: 10` automatically backs up old configs (`.v<old>.bak`), migrates renamed keys, preserves custom values, and adds new defaults safely.
- **Developer API:** `IkarisAPI` (including p95/p99/jitter, smoothness score, GC%, heap%, burst state, memory status), `IkarisTpsDropEvent`, `HotspotSnapshot` (`ikaris-api`).
- **Gameplay & Vanilla+ QoL (`IkarisVanillaPlus`, `IkarisArmorStandPoses`):** right-click crop harvest & replant (`true`), percentage sleep skip (`50`), Bedrock-style 13-pose armor stands (`true`), double-door sync, Silk Touch spawners, fast villager restock, anvil color codes, colored signs, invisible item frames, armor stand arms, head drops, death coordinates, optional sit on stairs/slabs, lock item frames (Stick), leash villagers, owner-protected death graves, and grief toggles.
- **Hardware profiles:** `performance.profile` (`auto`, `low-end`, `balanced`, `high-end`, `custom`) applies a tested set of server YAML values atomically (including `v3` Paper defaults: `prevent-moving-into-unloaded-chunks: true`, `max-entity-collisions: 2/4`, `armor-stands.do-collision-entity-lookups: false`, and vanilla `0.5` item merge radius).
- **Identity & live dimension toggles (`IkarisIdentity`, `IkarisDimensionManager`):** ANSI startup banner & shutdown summary card, `SystemReport` crash diagnostics, branded default MOTD, live 2s telemetry pills in the desktop Swing GUI, `/ikaris about`, and two-way `server.properties` <-> `bukkit.yml` Nether/End toggles (`/ikaris dimension [status|nether|end <on|off|evacuate>]`) enforced live with zero restart.
- **Inbuilt local-host multiplayer (off by default, auto-skips on VPS/panels):** pure-Java LAN world discovery (`network.lan-broadcast`), IGDv2/IGDv1 UPnP with CGNAT detection (`network.auto-upnp`), `/ikaris host [lan on|off]`, and `/ikaris playit`.
- **Lag Guard & Lag Shield (`IkarisLagShield`):** emergency MSPT protection plus a bounded rotating per-chunk runaway scanner (every 5s, max 800 chunks) that trims extreme single-chunk pile-ups (arrows `120`, unnamed items `250`, primed TNT `32`, empty unnamed vehicles `48`) without touching normal farms or named entities. Hopper and redstone throttles are opt-in and off by default.
- **Logging and backups:** organized `logs/`, O(1) bounded queues, retention cleanup and atomic async `/ikaris backup`.
- **Optional Live Web Dashboard & metrics (`IkarisMetricsServer`, OFF by default):** zero-dependency JDK `HttpServer` serving a dark-mode single-page dashboard at `/` and `/dashboard` (live TPS/MSPT/Smoothness SVG chart, heap/GC bar, player ping table, hotspot & Lag Shield alerts, plugin lag attribution, and token- + Origin-protected Nether/End toggles via `POST /api/dimension`), plus `/metrics` (Prometheus), `/metrics.json`, and `/health` on `127.0.0.1:9100`.
- **Optimized multithreading:** nested cgroup v2/v1 CPU budget, lock-free executor fast paths, compact hostile scans, worker-proportional entity slicing, and O(N log K) hotspot ranking.
- **Plugin-lag attribution (`IkarisPluginProfiler`, OFF by default):** zero-invasive background stack sampler + read-only isolated Spark bridge (`/ikaris plugins [start|stop|reset]`).
- **Signature smooth-TPS engines:** `IkarisTickProfiler` (`/ikaris perf` with sparkline), `IkarisTickBudget`, `IkarisMemoryGuard`, `IkarisBurstGuard`, `IkarisEntityBudget`, `IkarisEntityTimings` (`/ikaris phases`), `IkarisPingMonitor` (`/ikaris ping`), and `IkarisNmsHooks` wired into `ServerLevel` random-ticks, entity ticking, and live `PlayerChunkSender` chunk-batch pacing.
- **Single A–Z config & universal YAML mirror:** `ikaris/ikaris.yml` with banner headings, strict A–Z sections and keys, and direct two-way `server-yamls.*` access to every server YAML file (`/ikaris yaml list|sync`).
- **Smart host-tuning helper (`/ikaris tune [all|jvm|network|chunks]`):** generates copy-paste Java 25 JVM flags, `server.properties` latency settings, `Chunky` pre-gen commands, Paper chunk limits, and Linux TCP BBR `sysctl` settings.
- **Watchdog:** stall detection, 80-frame deadlock diagnostics (state + lock owner) and pre-crash emergency player save.

Experimental options (`parallel-world-ticking`, `optimize-non-flush-packet-sending`, `unsafe-worldgen-rng`) default to `false` so anti-cheats, multi-world plugins and vanilla farms behave normally.

## Build (Windows, JDK 25+ and Git)

```powershell
.\setup-ikaris.ps1
```

The script clones the pinned Leaf branch, applies its patches, injects the IkarisMC sources and builds `dist/ikaris-server.jar` and `dist/ikaris-api-1.2.3.jar`. It fails clearly if either jar is missing. A build needs network access to GitHub and the upstream Gradle dependencies.

GitHub Actions builds both jars on every push to `main`/`master` or manual dispatch, runs **all 10 automated verification suites** (including `tests/v7_features.py`), and performs a **headless boot smoke test** (booting `ikaris-server.jar --nogui`, executing `/ikaris` diagnostics, verifying `config-version`, and checking clean shutdown). Pushing a tag such as `v1.2.3` publishes both jars to GitHub Releases.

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
