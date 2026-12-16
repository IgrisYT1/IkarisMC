# Contributing to IkarisMC

Contributions, bug fixes, and performance improvements are welcome! Before opening a pull request, please follow these core rules:

1. **Zero Farm Nerfs:** Never alter vanilla redstone, mob-spawner, iron/gold/guardian/enderman farm rates, or slime-chunk RNG.
2. **100% Plugin Compatibility:** Keep `experimental-unsafe.*` options `false` by default and avoid changes that break **EssentialsX, ClearLag, Vulcan, GrimAC, SkinsRestorer, or Chunky**.
3. **A–Z Configuration:** Any new key in `ikaris/ikaris.yml` must be placed alphabetically within its section in `IkarisConfig.java` and documented in `IkarisMC-Features.md`.
4. **Java 25 & Clean Builds:** Ensure changes compile cleanly with `./gradlew applyAllPatches` and `./gradlew createLeafclipJar` (or `.\setup-ikaris.ps1`).
5. **No Decompiled Mojang/Compiled JARs:** Never commit `.jar` files, `leaf-upstream/`, `build/`, or runtime server folders (`logs/`, `players/`, `ikaris/`, `world*/`).
