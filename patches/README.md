# IkarisMC Patches

Any `.patch` file placed in this directory is applied in alphabetical order to `leaf-upstream/` during both `setup-ikaris.ps1` and `.github/workflows/build-ikaris.yml` using `git apply --check` and `git apply`.

## Creating real Paperweight `.patch` files

Because exact line numbers and context lines depend on the checked-out `Winds-Studio/Leaf` (`ver/26.3`) commit, export patches directly from your local clone:

```powershell
cd leaf-upstream
# Make your edits to Leaf/Minecraft source files, then:
git diff > ../patches/0001-ikaris-hooks.patch
```

To verify your patch applies cleanly before pushing:

```powershell
git checkout -- .
git apply --check ../patches/0001-ikaris-hooks.patch
```

## What the bundled patches do

| Patch | Target | Purpose |
|---|---|---|
| `0001-enable-async-pathfinding.patch` | Leaf `AsyncPathfinding` | Defaults async pathfinding on (IkarisMC turns it off again on 2 vCPUs or fewer). |
| `0002-craftserver-init-and-brand.patch` | `CraftServer` | Server name and `onCraftServerInit` hook. |
| `0003-dedicatedserver-integrity.patch` | `DedicatedServer` | Attribution integrity check at boot. |
| `0004-minecraftserver-hooks-and-brand.patch` | `MinecraftServer` | Started, shutdown and per-tick hooks, plus the mod name. |
| `0005-serverlevel-chunk-timings.patch` | `ServerLevel#tickChunk` | Optional per-chunk random-tick timing for `/ikaris hotspots` and feeds `IkarisNmsHooks.onWorldPhaseNanos` (`RANDOM_TICKS`). |

Patches 0002-0005 target files that only exist in the generated Paperweight tree, so they can only be checked
with `git apply --check` inside a prepared `leaf-upstream` checkout (the build script and workflow do this and stop on failure).

## Build-Time NMS Injections (CI & `setup-ikaris.ps1`)

Both `.github/workflows/build-ikaris.yml` and `setup-ikaris.ps1` also apply small, guarded wrapper injections on the checked-out `ver/26.3` tree:

| Target | Purpose |
|---|---|
| `ServerLevel#tickNonPassenger` (`tickNonPassenger0`) | Feeds `IkarisNmsHooks.onEntityTypeTickNanos(...)` when entity timing sampling is active. |
| `PlayerChunkSender#onChunkBatchReceivedByClient` (`onChunkBatchReceivedByClient0`) | Feeds live `IkarisChunkPacer.paceBatchSize(...)` for anti-bufferbloat chunk batch pacing. |
| `net.minecraft.SystemReport` | Adds `IkarisMC` diagnostic details (`IkarisIdentity::crashReportDetails`) to crash reports. |
| `DedicatedServerProperties` | Sets the default branded MOTD (`IkarisIdentity.DEFAULT_MOTD`) for brand-new servers. |
| `MinecraftServer#getServerModName()` | Centralizes F3 brand attribution via `IkarisIdentity.f3Brand()`. |

## Chunk timing (`0005`)

The patch renames the original body to `tickChunk0` and adds a thin wrapper, so no existing line is re-indented
and merge conflicts stay small. While `IkarisChunkTimings.active()` is false the wrapper costs one volatile read.
Sampling is controlled by `performance.chunk-timing` (`auto`, `on`, `off`). It measures random-tick and weather work only;
entity and block-entity ticking are not included, so `/ikaris hotspots` uses it as a bonus on top of the entity/tile score.
