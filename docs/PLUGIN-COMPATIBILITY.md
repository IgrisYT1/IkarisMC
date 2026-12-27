# Plugin Compatibility Matrix — IkarisMC 1.2.7

IkarisMC is the main non-Folia plugin server built on **Leaf `ver/26.3` (Java 25, Paperweight)**. It preserves the full Paper/Leaf plugin API, main-thread world ticking, packet ordering, and vanilla farm mechanics.

> **Honesty note:** Items marked **Contract-verified** are checked by automated source/unit tests (`tests/v7_features.py`, `tests/brand_and_hooks.py`, `tests/security_and_network.py`). Items requiring live plugin jars still need runtime smoke testing against your specific plugin versions on JDK 25.

| Plugin | Compatibility | How IkarisMC Handles It | Status |
|---|---|---|---|
| **EssentialsX** | Full | Standard Bukkit/Paper commands & events untouched; `IkarisQolCommands` registers under `/ikaris` namespace without conflicting with `/home`, `/tp`, `/spawn`, `/econ`. | Contract-verified (needs live plugin test) |
| **LuckPerms** | Full | All built-in permissions use `ikaris.*` (`ikaris.admin`, `ikaris.tps`, `ikaris.tpsbar`, `ikaris.seed`). `permissions.yml` backed up & mirrored safely (`plugins/` excluded). | Contract-verified (needs live plugin test) |
| **GrimAC** | Full | `experimental-unsafe.optimize-non-flush-packet-sending` defaults to `false`. `IkarisAntiCheatBridge` loads GrimAC event classes via **GrimAC's own plugin `ClassLoader`**. Zero packet reordering. | Contract-verified (needs live plugin test) |
| **Vulcan** | Full | `IkarisAntiCheatBridge` isolates Vulcan's `ClassLoader` and caches reflected `Method` handles safely; never modifies movement/combat packets. | Contract-verified (needs live plugin test) |
| **TAB** (and TabList, AnimatedTab, BungeeTabListPlus, TitleManager, NametagEdit) | Full | `IkarisServerHooks#hasExternalTabPlugin()` auto-disables the built-in tab ping indicator (cached 30 s) while keeping `IkarisPingMonitor` telemetry active for `/ikaris ping`. | Contract-verified (needs live plugin test) |
| **SkinsRestorer** | Full | Standard player profile & login events untouched; `IkarisBurstGuard` never delays/cancels logins. | Contract-verified (needs live plugin test) |
| **Chunky** (and Chunker) | Full | `/ikaris tune chunks` generates tier-matched `/worldborder` + `/chunky` commands. `IkarisBurstGuard` pauses optional background scans during chunk surges. | Contract-verified (needs live plugin test) |
| **WorldGuard** | Full | `experimental-unsafe.parallel-world-ticking` defaults to `false`; all region/flag checks run on the main thread with normal event ordering. | Contract-verified (needs live plugin test) |
| **ViaVersion** | Full | Standard Netty pipeline and packet order untouched; `IkarisChunkPacer` only tunes safe Paper `paper-global.yml` chunk-loading limits. | Contract-verified (needs live plugin test) |
| **Spark** | Full | Built-in read-only reflection bridge in `IkarisPluginProfiler` detects Spark (`me.lucko.spark.api.SparkProvider`) without hard dependencies or conflict. | Contract-verified (needs live plugin test) |
| **ProtocolLib** | Full | `optimize-non-flush-packet-sending: false` guarantees normal Netty flush ordering and packet listeners. | Contract-verified (needs live plugin test) |
| **CoreProtect** | Full | Block/inventory/entity logging events remain untouched; `IkarisLagGuard` hopper/redstone throttles default to `false`. | Contract-verified (needs live plugin test) |

## Built-In Feature Compatibility Guarantees
- **`IkarisVanillaPlus` (`gameplay.*`):** right-click harvest, sit on stairs/slabs, item-frame lock (`STICK`), villager leash (`LEAD`), and grave protection all run at `EventPriority.HIGH` (`ignoreCancelled = true`) so WorldGuard, GriefPrevention, Towny, and CoreProtect stay fully respected. Right-click harvest deducts 1 seed/crop so there is no duplication.
- **`IkarisArmorStandPoses`:** skips marker hologram stands (`isMarker()`) so DecentHolograms, HolographicDisplays, and FancyHolograms are untouched.
- **`IkarisDimensionManager`:** live Nether/End toggles run cleanly on `PlayerPortalEvent`, `EntityPortalEvent`, and cross-dimension `PlayerTeleportEvent` while allowing players already inside to exit freely.
- **`IkarisLagShield`:** only trims excess entities *above* high single-chunk thresholds; never deletes named items, ridden vehicles, or normal farm setups.
- **Vanilla item merge radius:** profiles keep `merge-radius.item: 0.5` and leave `merge-radius.exp` at vanilla `-1` so farms and item drops behave identically to Paper/Vanilla.

## Safety Checklist When Testing Plugins Live
1. Keep all `experimental-unsafe.*` keys `false` in `ikaris/ikaris.yml`.
2. After adding plugins, run `/ikaris doctor`, `/ikaris ping`, and `/ikaris report`.
3. If an unexpected TPS spike occurs, run `/ikaris plugins start` for 10–15 seconds, then `/ikaris plugins` (or `/spark profiler`) to pinpoint the plugin/class.
4. Keep `lag-guard.hopper-throttle: false` and `lag-guard.redstone-throttle: false` for exact vanilla farm timing.
