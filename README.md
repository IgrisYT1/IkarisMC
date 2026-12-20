# IkarisMC 1.1.7

Performance-focused Minecraft server built on **Leaf `ver/26.3`** (Paper, Gale, Purpur, Lithium) with Java 25. It keeps the full Paper/Leaf plugin API and vanilla farm mechanics while adding adaptive load control, hardware profiles, security tools and a single tidy config file.

> This repository is a **source overlay and build automation project**, not a prebuilt jar and not a standalone Gradle checkout.

## Documentation

| File | Purpose |
|---|---|
| [`CHANGELOG.md`](CHANGELOG.md) | Release history |
| [`CONTRIBUTING.md`](CONTRIBUTING.md) | Rules for pull requests |
| [`ikaris-server/src/main/resources/IkarisMC-Features.md`](ikaris-server/src/main/resources/IkarisMC-Features.md) | Every config key and command, A–Z |
| [`LOW-END-GUIDE.md`](LOW-END-GUIDE.md) | Running on 1–2 vCPU / 1–4 GB hosts |
| [`SECURITY.md`](SECURITY.md) | Vulnerability reporting and admin checklist |

## Features (A–Z)

- **Adaptive load governor:** shrinks simulation and view distance, then temporarily lowers natural mob caps during MSPT spikes, and restores everything step by step.
- **Alerts:** up to five separate Discord webhook channels (alt accounts, anti-cheat, emergency save, grief warnings, general).
- **Anti-cheat and alt detection:** zero-dependency GrimAC and Vulcan hooks, IP history for ban-evader detection, new-player grief warnings.
- **Auto-restart:** optional `0`–`168` h timer with a 30-minute boss-bar countdown and a safe save.
- **Command whitelist:** OP plus `players/cmd-whitelist.json` required for `/plugins`, `/version`, `/tps`, `/seed`, `/ikaris` and namespaced duplicates.
- **Developer API:** `IkarisAPI`, `IkarisTpsDropEvent`, `HotspotSnapshot` (`ikaris-api`).
- **Gameplay options:** double-door sync, Silk Touch spawners, fast villager restock, anvil color codes, colored signs, invisible item frames, armor stand arms, head drops, death coordinates and optional grief toggles.
- **Hardware profiles:** `performance.profile` (`auto`, `low-end`, `balanced`, `high-end`, `custom`) applies a tested set of server YAML values.
- **Lag Guard:** emergency MSPT protection; hopper and redstone throttles are opt-in and off by default.
- **Logging and backups:** organized `logs/`, retention cleanup and async `/ikaris backup`.
- **Single config:** `ikaris/ikaris.yml` with banner headings and A–Z sections, mirroring bukkit/spigot/purpur/paper/leaf/gale settings and syncing edits back.
- **Watchdog:** stall detection, crash diagnostics and a pre-crash emergency player save.

Experimental options (`parallel-world-ticking`, `optimize-non-flush-packet-sending`, `unsafe-worldgen-rng`) default to `false` so anti-cheats, multi-world plugins and vanilla farms behave normally.

## Build (Windows, JDK 25 and Git)

```powershell
.\setup-ikaris.ps1
```

The script clones the pinned Leaf branch, applies its patches, injects the IkarisMC sources and builds `dist/ikaris-server.jar` and `dist/ikaris-api-1.1.7.jar`. It fails clearly if either jar is missing. A build needs network access to GitHub and the upstream Gradle dependencies.

GitHub Actions builds both jars on every push to `main`/`master` or manual dispatch. Pushing a tag such as `v1.1.7` publishes them to GitHub Releases.

## Run

Use `launch/start.sh` (Linux/macOS) or `launch/start.bat` (Windows). They pick heap size and GC flags from the machine. See `LOW-END-GUIDE.md`.

## Upstream

Leaf `ver/26.3`, Paper, Gale, Purpur, Pufferfish and Lithium. See `NOTICE` for attributions.

## License

GNU General Public License v3.0 (`LICENSE`). **Not an official Minecraft product** and not approved by or associated with Mojang AB or Microsoft.
