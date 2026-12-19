# IKARISMC 1.1.0 — Balanced Performance Core

## Included source changes

### Executor safety and low-resource sizing
- Worker, chunk, and pathfinding defaults now use conservative CPU-aware sizing and reserve logical CPU capacity for the main server thread where possible.
- Pathfinding uses a bounded queue with `AbortPolicy`; saturation is surfaced through an exceptionally completed future rather than executing the task on the submitting thread.
- I/O remains on Java virtual threads but is admission-limited to 64 in-flight tasks.
- I/O saturation is surfaced as a failed future and logged with a 30-second warning throttle; it is no longer reported as successful completion when a task was skipped.
- Executor task submission consistently converts queue rejection and task exceptions into failed futures.

### Adaptive distance controller
- Simulation distance is reduced before view distance.
- View distance is reduced only under more severe MSPT pressure.
- Recovery requires six consecutive healthy five-second samples and restores one step at a time.
- Separate degrade and recovery thresholds reduce configuration oscillation.

### Entity worker safety
- Entity UUIDs are captured while the entity snapshot is created on the server thread.
- Worker-side calculations use the captured UUID rather than invoking `Mob#getUniqueId()` from an asynchronous worker.

### Build automation
- Both the PowerShell build script and GitHub Actions workflow stop rewriting Leaf's pathfinding rejection policy to `CALLER_RUNS`.
- Async pathfinding enablement remains, while Leaf's upstream bounded queue rejection behavior is preserved.

## Compatibility and safety notes

- Existing configuration keys are retained.
- Paper-compatible API surface and the extended IKARISMC API are retained.
- No intentional changes are made to vanilla mechanics, mob spawning rates, redstone, farms, or world/player data formats.
- A rejected optional background task must be handled by its caller. The returned future now reports failure; callers that ignore futures should be reviewed before production deployment.

## Validation status

This is a source-overlay update, not a prebuilt server JAR. The uploaded project does not include the full Leaf upstream checkout or Gradle wrapper/build files. The current execution environment has JDK 21, while this project targets Java 25. Therefore a complete Paperweight/Leaf build and runtime regression test could not be performed here. Build with JDK 25 using `setup-ikaris.ps1` or the repository GitHub Actions workflow, then run plugin, gameplay, and load tests before deploying.
