# IkarisMC 1.1.9

Performance-focused Minecraft server built on **Leaf `ver/26.3`** (Paper, Gale, Purpur, Lithium) with Java 25. It keeps the full Paper/Leaf plugin API and vanilla farm mechanics while adding adaptive load control, hardware profiles, security tools and a single tidy config file.

> This repository is a **source overlay and build automation project**, not a prebuilt jar and not a standalone Gradle checkout.

## Documentation

| File | Purpose |
|---|---|
| [`docs/README.md`](docs/README.md) | Organized documentation index |
| [`docs/LOW-END-GUIDE.md`](docs/LOW-END-GUIDE.md) | Running on 1–2 vCPU / 1–4 GB hosts |
| [`docs/LOW-PING-GUIDE.md`](docs/LOW-PING-GUIDE.md) | Lowering latency, TCP BBR, compression threshold, and `/ikaris ping` diagnostics |
| [`docs/CONFIG-AND-YAML-GUIDE.md`](docs/CONFIG-AND-YAML-GUIDE.md) | A–Z `ikaris/ikaris.yml` layout and direct two-way access to every server YAML (`server-yamls.*`) |
| [`docs/MULTITHREADING-AND-PERFORMANCE.md`](docs/MULTITHREADING-AND-PERFORMANCE.md) | CPU budget, lock-free executors, and signature smooth-TPS engines |
| [`ikaris-server/src/main/resources/IkarisMC-Features.md`](ikaris-server/src/main/resources/IkarisMC-Features.md) | Every config key and command, A–Z |
| [`CHANGELOG.md`](CHANGELOG.md) | Release history |
| [`CONTRIBUTING.md`](CONTRIBUTING.md) | Rules for pull requests |
| [`SECURITY.md`](SECURITY.md) | Vulnerability reporting and admin checklist |

## Features (A–Z)

- **Adaptive load governor:** shrinks simulation and view distance, then temporarily lowers natural mob caps during MSPT spikes, and restores everything step by step.
- **Alerts:** up to five separate Discord webhook channels (alt accounts, anti-cheat, emergency save, grief warnings, general) with atomic cooldowns and embed truncation.
- **Anti-cheat and alt detection:** isolated-classloader GrimAC and Vulcan hooks, IP history for ban-evader detection, new-player grief warnings.
- **Auto-restart:** optional `0`–`168` h timer with a 30-minute boss-bar countdown, lag-proof milestone announcements, and a safe save.
- **Command whitelist:** OP plus `players/cmd-whitelist.json` required for `/plugins`, `/version`, `/tps`, `/seed`, `/ikaris` and namespaced duplicates.
- **Developer API:** `IkarisAPI` (including p95/p99/jitter, smoothness score, GC%, heap%, burst state, memory status), `IkarisTpsDropEvent`, `HotspotSnapshot` (`ikaris-api`).
- **Gameplay options:** double-door sync, Silk Touch spawners, fast villager restock, anvil color codes, colored signs, invisible item frames, armor stand arms, head drops, death coordinates and optional grief toggles.
- **Hardware profiles:** `performance.profile` (`auto`, `low-end`, `balanced`, `high-end`, `custom`) applies a tested set of server YAML values atomically.
- **Lag Guard:** emergency MSPT protection that stays active even when optional compute pauses; hopper and redstone throttles are opt-in and off by default.
- **Logging and backups:** organized `logs/`, O(1) bounded queues, retention cleanup and atomic async `/ikaris backup`.
- **Optimized multithreading:** nested cgroup v2/v1 CPU budget, lock-free executor fast paths, compact hostile scans, worker-proportional entity slicing, and O(N log K) hotspot ranking.
- **Signature smooth-TPS engines:** `IkarisTickProfiler` (`/ikaris perf` with sparkline), `IkarisTickBudget` (phase-staggered pacing), `IkarisMemoryGuard` (GC/leak early warning), `IkarisBurstGuard`, `IkarisEntityBudget`, `IkarisEntityTimings` (`/ikaris phases`), and upgraded 65,536-entry `IkarisNmsHooks`.
- **Single A–Z config & universal YAML mirror:** `ikaris/ikaris.yml` with banner headings, strict A–Z sections and keys, and direct two-way `server-yamls.*` access to every server YAML file (`/ikaris yaml list|sync`).
- **Watchdog:** stall detection, 80-frame deadlock diagnostics (state + lock owner) and pre-crash emergency player save.

Experimental options (`parallel-world-ticking`, `optimize-non-flush-packet-sending`, `unsafe-worldgen-rng`) default to `false` so anti-cheats, multi-world plugins and vanilla farms behave normally.

## Build (Windows, JDK 25+ and Git)

```powershell
.\setup-ikaris.ps1
```

The script clones the pinned Leaf branch, applies its patches, injects the IkarisMC sources and builds `dist/ikaris-server.jar` and `dist/ikaris-api-1.1.9.jar`. It fails clearly if either jar is missing. A build needs network access to GitHub and the upstream Gradle dependencies.

GitHub Actions builds both jars on every push to `main`/`master` or manual dispatch (and runs all 10 automated verification suites). Pushing a tag such as `v1.1.9` publishes them to GitHub Releases.

## Run

Use `launch/start.sh` (Linux/macOS) or `launch/start.bat` (Windows). They pick heap size and GC flags from the machine. See [`docs/LOW-END-GUIDE.md`](docs/LOW-END-GUIDE.md).

## Upstream

Leaf `ver/26.3`, Paper, Gale, Purpur, Pufferfish and Lithium. See `NOTICE` for attributions.

## License

GNU General Public License v3.0 (`LICENSE`). **Not an official Minecraft product** and not approved by or associated with Mojang AB or Microsoft.
