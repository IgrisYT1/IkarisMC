# Changelog

Newest first. Builds are source overlays: a full Paperweight/Leaf build and plugin regression test is still required before production use.

## 1.1.7 — Low-End Turbo Fix

### Added
- Hardware profiles (`performance.profile`: `auto`, `low-end`, `balanced`, `high-end`, `custom`) via `IkarisProfiles`.
- Staged load governor in `IkarisAdaptiveScaler`: simulation distance, then view distance, then temporary natural mob-cap scaling with exact restoration.
- New keys: `performance.adaptive-distance.degrade-mspt`, `.view-degrade-mspt`, `.recover-mspt`, `.scale-mob-caps`, `.mob-cap-floor-percent`.
- Auto-tuning launchers `launch/start.sh` and `launch/start.bat`.
- `ikaris.yml` is rewritten on every load with banner headings, sections in A–Z order (experimental last) and keys sorted A–Z.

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
