# Multithreading & Smooth-TPS Architecture

IkarisMC keeps all Bukkit/world/entity mutations strictly on the primary server thread for **100% Paper/Leaf plugin compatibility and vanilla farm parity**, while aggressively optimizing scheduling, background parallelism, memory awareness, and low-jitter pacing.

## Container-Aware CPU Budget (`IkarisCpuBudgetManager`)

- Detects effective CPUs across JVM `availableProcessors()`, Linux `cpuset`, cgroup v1 quotas, root cgroup v2 `cpu.max`, **and nested cgroup v2 paths** via `/proc/self/cgroup` (Docker, Pterodactyl, Kubernetes).
- Always reserves **1 full lane for the main tick thread** before sizing Leaf's async pathfinding pool and IkarisMC's bounded compute pools.
- Respects explicit `worker-threads` or `chunk-threads` overrides cleanly without starving the opposite lane.

## Lock-Free Bounded Executors (`IkarisExecutors`)

- **Lock-free fast path** (`ensureInit()`) removes monitor contention on task submission.
- **Shutdown-safe pool capture** prevents `NullPointerException` races during server stop.
- **Virtual-thread I/O pool** bounded by a 64-permit semaphore with explicit rejection futures, rate-limited warnings, and release-before-complete ordering (waiters always observe freed slots immediately).
- **Worker + chunk pools** share a single compute budget (and a single executor on 1-compute-thread hosts) with direct lambda submission and `completed` / `rejected` counters visible in `/threads`.
- **Hysteretic pressure control** uses the active hardware profile's MSPT thresholds (e.g., pausing optional compute at `35 ms` on `low-end` instead of waiting for `45 ms`).

## Signature Smooth-TPS Engines

| Engine | Purpose | Hot-Path Cost |
|---|---|---|
| `IkarisTickProfiler` | 1,200-tick (60 s) ring buffer fed by real CPU MSPT (`Bukkit.getTickTimes()` + `Bukkit.getAverageTickTime()`) for avg/p50/p95/p99/max, jitter, spikes, hitches, smoothness score, and sparkline | Zero allocations |
| `IkarisTickBudget` | Non-overlapping phase slots (`timings=2`, `memory=7`, `burst=12`, `housekeeping=17`) + dynamic `20–100%` commit pacing | O(1) counter |
| `IkarisMemoryGuard` | Heap %, alloc rate (MB/s), GC CPU %, GC pause spikes, post-GC leak-streak detection (never calls `System.gc()`) | Sampled every 40 ticks |
| `IkarisBurstGuard` | Detects join/teleport/chunk bursts and yields optional scans for 3 s without delaying logins or teleports | Primitive counters |
| `IkarisChunkPacer` | Hardware-tier Paper chunk limits + live `PlayerChunkSender#onChunkBatchReceivedByClient` anti-bufferbloat batch scaling (never reorders packets) | O(1) multiply |
| `IkarisEntityBudget` | Smoothly tapers distant mob/villager AI activation radii (`72–100%`, safe floors `24 m` / `16 m`) with hysteresis | O(1) lookup |
| `IkarisEntityTimings` | Fixed 128-slot per-world phase & entity-type EMA profiler with lock-free copy-on-rebuild eviction | 1 volatile read idle |
| `IkarisLagShield` | Bounded rotating scan (every 5 s, max 800 chunks) trimming only runaway single-chunk pile-ups (arrows, primed TNT, unnamed items, empty unnamed vehicles) | Fast-skip below min limit |
| `IkarisNmsHooks` | 65,536-entry vanilla-precision trig LUT, load-adaptive `goalSelectorRate`, empty-event & burst receivers | O(1) |

## Entity & Hotspot Optimizations

- **Compact hostile coordinates** in `IkarisEntityManager` speed up iron-farm villager protection checks (`hasNearbyHostile`) by 5–10× on passive-heavy worlds.
- **Worker-proportional slice sizing** (`workerCount * 4`, min 256 mobs/slice) eliminates excess `CompletableFuture` overhead on 1–2 vCPU servers.
- **O(N log K) bounded min-heaps** in `IkarisPerformanceMonitor` find top-3/top-5 hotspots without sorting entire worlds.
- **Zero-allocation `World#getChunkCount()`** everywhere counts are read (`/tps`, `diagnoseBottleneck`, `onWorldSave`, burst guard).
- **Verified v3 Paper world defaults** in `IkarisProfiles`: `chunks.prevent-moving-into-unloaded-chunks: true`, `collisions.max-entity-collisions: 2/4`, `entities.armor-stands.do-collision-entity-lookups: false`, and vanilla `merge-radius.item: 0.5`.
