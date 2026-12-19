# IKARISMC 1.1.3 — Adaptive Multithreading Core

## Included in this source overlay

- Added `IkarisCpuBudgetManager` to detect effective CPU capacity using JVM processor visibility plus Linux cgroup v1/v2 quota and cpuset files.
- Reserve CPU capacity for the main server thread and Leaf's independent asynchronous pathfinding pool before sizing IKARISMC compute pools.
- Worker and chunk executors now use bounded queues and explicit rejection instead of unbounded submission growth.
- On very small compute budgets, worker and chunk logical lanes share one executor rather than creating competing thread pools.
- IKARISMC pathfinding submissions share the worker executor; Leaf remains responsible for its own pathfinding implementation.
- I/O continues on Java virtual threads but uses semaphore-based admission control.
- Entity snapshot processing no longer submits child tasks from a worker and blocks waiting for them. Independent immutable snapshot slices are submitted directly, avoiding one-thread-pool deadlock.
- Entity optimizer action queues are bounded. Saturation skips optional optimization actions rather than allowing unbounded memory growth.
- LagGuard now clears its in-flight gate if bounded executor submission is rejected.
- Added hysteretic tick-pressure admission control: optional entity and hotspot background scans pause during sustained overload and resume after six healthy 5-second samples. Already-running tasks are not interrupted; gameplay/upstream tasks are untouched.
- `/threads` and `/ikaris report` now expose effective CPU count, queue depth, and optional-background pause state.
- `/ikaris backup` and `/ikaris playit` now marshal asynchronous sender messages back to the primary thread and report executor-admission failures instead of leaving progress flags stuck.
- Leaf configuration sync now occurs after `ikaris.yml` values are loaded, so configured thread limits and toggles are applied instead of stale static defaults.
- Async pathfinding is disabled automatically on containers limited to 2 vCPUs or fewer, preserving CPU capacity for the main tick and one IKARISMC compute lane.

## Compatibility and safety

- No Bukkit/Paper API signatures were removed or changed.
- Bukkit world/entity reads and mutations in the IKARISMC entity optimizer remain on the server thread; worker tasks process captured snapshots only.
- Worker saturation is reported through failed futures. Callers performing critical persistence must handle failure/retry; this overlay does not claim to make all existing I/O callers durable.
- The existing `performance.async-entity-tracking` key is retained for configuration compatibility, but documented as a placeholder: this overlay does not parallelize Bukkit entity access. The actual tracking implementation must be verified in the pinned Leaf upstream source.
- Full Paper/Leaf plugin compatibility, gameplay regression tests, and stress benchmarks must be run against the complete Leaf 26.3 checkout before production deployment.

## Operational notes

- Worker/chunk executor sizes are selected during startup; restart after changing `worker-threads`, `chunk-threads`, or `pathfinding-threads`.
- The runtime pressure controller pauses only IKARISMC optional compute jobs. It does not pause Leaf/Paper server ticks, plugin scheduler tasks, plugin async tasks, chunk generation, or player/world persistence.

## Not included

This is an overlay-level concurrency improvement. It does not implement parallel world ticking, async chunk generation, or a new NMS entity-tracking engine. Those require direct patches to the complete Leaf/Paper upstream source and dedicated correctness tests.
