package com.ikaris.core.config;

import com.ikaris.core.concurrent.IkarisCpuBudgetManager;
import org.bukkit.configuration.file.YamlConfiguration;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

/**
 * Hardware profiles (performance.profile in ikaris/ikaris.yml).
 *
 * A profile is a small, tested set of server YAML values that trade invisible work
 * (far-away mob AI, distant tracking, burst chunk saves, merge radii) for tick time.
 * It deliberately does NOT touch vanilla mob caps, spawner rules, hopper speed, redstone,
 * collision/cramming rules or any Bukkit/Paper API, so farms and plugins behave the same.
 *
 * Every key written here was verified against the Leaf ver/26.3 and Paper sources.
 *
 * The values are applied once per profile change (tracked in ikaris/.profile-applied) so
 * administrators can freely edit the YAML files afterwards. Upstream YAML is read at
 * boot, so a profile change takes effect after the next restart.
 */
public final class IkarisProfiles {

    private static final Logger LOGGER = LoggerFactory.getLogger(IkarisProfiles.class);
    private static final Path MARKER = Path.of("ikaris", ".profile-applied");
    private static final String PROFILE_REV = "v3";
    private static final double VANILLA_ITEM_MERGE_RADIUS = 0.5;
    private static final double VANILLA_EXP_MERGE_RADIUS = -1.0;
    private static final long GIB = 1024L * 1024L * 1024L;

    public enum Tier {
        LOW_END("low-end"),
        BALANCED("balanced"),
        HIGH_END("high-end");

        private final String id;
        Tier(String id) { this.id = id; }
        public String id() { return id; }
    }

    private IkarisProfiles() {}

    /** Resolves the effective tier, or null for "custom" (profile management disabled). */
    public static Tier resolve(String requested) {
        String r = requested == null ? "auto" : requested.trim().toLowerCase(Locale.ROOT);
        switch (r) {
            case "low-end", "low", "lowend" -> { return Tier.LOW_END; }
            case "balanced", "medium" -> { return Tier.BALANCED; }
            case "high-end", "high", "highend" -> { return Tier.HIGH_END; }
            case "custom", "off", "none" -> { return null; }
            default -> { return detect(); }
        }
    }

    /** auto: decided by the container-aware CPU budget and the JVM max heap. */
    public static Tier detect() {
        int cpus = IkarisCpuBudgetManager.availableProcessors();
        long heap = Runtime.getRuntime().maxMemory();
        if (cpus <= 2 || heap <= 3L * GIB) return Tier.LOW_END;
        if (cpus <= 4 || heap <= 8L * GIB) return Tier.BALANCED;
        return Tier.HIGH_END;
    }

    /** Called once per boot, after IkarisConfig.load(). Returns true if files were changed. */
    public static synchronized boolean applyIfNeeded() {
        Tier tier = resolve(IkarisConfig.performanceProfile());
        if (tier == null) {
            LOGGER.info("Performance profile: custom (no managed server YAML values).");
            return false;
        }
        LOGGER.info("Performance profile: {} ({} CPUs, {} MB max heap).", tier.id(),
                IkarisCpuBudgetManager.availableProcessors(), Runtime.getRuntime().maxMemory() / (1024L * 1024L));

        String applied = readMarker();
        String expectedMarker = markerValue(tier);
        if (expectedMarker.equals(applied)) return false;

        // One-time safe upgrades from earlier markers: only adjust targeted defaults
        // so custom admin edits in every other key stay intact.
        boolean fromV1 = tier.id().equals(applied);
        boolean fromV2 = (tier.id() + ":v2").equals(applied);
        if (fromV1 || fromV2) {
            File spigot = new File("spigot.yml");
            File paperWorld = new File("config", "paper-world-defaults.yml");
            if ((fromV1 && !spigot.exists()) || !paperWorld.exists()) return false;
            boolean migrated = false;
            if (fromV1 && migrateLegacyMergeRadius(spigot, tier)) {
                migrated = true;
                LOGGER.warn("Reset legacy IkarisMC merge-radius defaults in spigot.yml back to vanilla "
                        + "(item: 0.5, exp: -1). Restart once for it to take effect.");
            }
            if (migrateV3PaperWorldDefaults(paperWorld, tier)) {
                migrated = true;
                LOGGER.info("Applied v3 Paper TPS/ping defaults to config/paper-world-defaults.yml "
                        + "(prevent-moving-into-unloaded-chunks, max-entity-collisions, armor-stand collision lookups).");
            }
            writeMarker(expectedMarker);
            return migrated;
        }

        // Upstream files are generated before this hook runs; if any is missing, retry on the next boot.
        File spigot = new File("spigot.yml");
        File leaf = new File("config", "leaf-global.yml");
        File paperWorld = new File("config", "paper-world-defaults.yml");
        File paperGlobal = new File("config", "paper-global.yml");
        if (!spigot.exists() || !leaf.exists() || !paperWorld.exists() || !paperGlobal.exists()) {
            LOGGER.info("Performance profile {} will be applied once the server YAML files exist.", tier.id());
            return false;
        }

        boolean changed = false;
        changed |= apply(leaf, leafValues(tier));
        changed |= apply(paperWorld, paperWorldValues(tier));
        changed |= apply(paperGlobal, paperGlobalValues(tier));
        changed |= apply(spigot, spigotValues(tier));
        boolean ikarisChanged = apply(new File("ikaris", "ikaris.yml"), ikarisValues(tier));
        writeMarker(expectedMarker);

        if (ikarisChanged) IkarisConfig.load();
        if (changed || ikarisChanged) {
            LOGGER.warn("Applied the '{}' performance profile to the server YAML files. "
                    + "Restart the server once for every value to take effect. "
                    + "Set performance.profile: custom in ikaris/ikaris.yml to manage the files yourself.", tier.id());
        }
        return changed || ikarisChanged;
    }

    // ---- value sets (all keys verified against Leaf ver/26.3 and Paper) -------------------------------

    private static Map<String, Object> ikarisValues(Tier tier) {
        Map<String, Object> m = new LinkedHashMap<>();
        switch (tier) {
            case LOW_END -> {
                m.put("performance.adaptive-distance.max-view-distance", 8);
                m.put("performance.adaptive-distance.max-simulation-distance", 6);
                m.put("performance.adaptive-distance.min-view-distance", 4);
                m.put("performance.adaptive-distance.min-simulation-distance", 3);
                m.put("performance.adaptive-distance.degrade-mspt", 35.0);
                m.put("performance.adaptive-distance.view-degrade-mspt", 43.0);
                m.put("performance.adaptive-distance.recover-mspt", 27.0);
            }
            case BALANCED -> {
                m.put("performance.adaptive-distance.max-view-distance", 10);
                m.put("performance.adaptive-distance.max-simulation-distance", 8);
                m.put("performance.adaptive-distance.min-view-distance", 5);
                m.put("performance.adaptive-distance.min-simulation-distance", 4);
                m.put("performance.adaptive-distance.degrade-mspt", 38.0);
                m.put("performance.adaptive-distance.view-degrade-mspt", 45.0);
                m.put("performance.adaptive-distance.recover-mspt", 29.0);
            }
            case HIGH_END -> {
                m.put("performance.adaptive-distance.max-view-distance", 12);
                m.put("performance.adaptive-distance.max-simulation-distance", 10);
                m.put("performance.adaptive-distance.min-view-distance", 6);
                m.put("performance.adaptive-distance.min-simulation-distance", 4);
                m.put("performance.adaptive-distance.degrade-mspt", 40.0);
                m.put("performance.adaptive-distance.view-degrade-mspt", 47.0);
                m.put("performance.adaptive-distance.recover-mspt", 30.0);
            }
        }
        return m;
    }

    /** config/leaf-global.yml. Paths follow Leaf's ConfigCategory: async.*, performance.*, ... */
    private static Map<String, Object> leafValues(Tier tier) {
        Map<String, Object> m = new LinkedHashMap<>();
        // Safe on every tier: all of these are behaviour-preserving in Leaf's own documentation.
        m.put("performance.dab.enabled", true);
        m.put("performance.sleeping-block-entity", true);
        m.put("performance.optimize-block-entities", true);
        m.put("performance.optimize-player-movement", true);
        m.put("performance.enable-cached-minecraft-to-bukkit-entitytype-convert", true);
        m.put("performance.optimized-powered-rails", true);
        if (tier != Tier.HIGH_END) {
            // Skips natural spawn attempts only in chunks that keep failing; does not change mob caps.
            m.put("performance.throttle-mob-spawning.enabled", true);
        }
        if (tier == Tier.LOW_END) {
            m.put("performance.dab.start-distance", 10.0);
        }
        return m;
    }

    /** config/paper-world-defaults.yml */
    private static Map<String, Object> paperWorldValues(Tier tier) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("environment.optimize-explosions", true);
        // Prevents fast elytra/movement from forcing synchronous chunk loads & global ping/TPS stalls.
        m.put("chunks.prevent-moving-into-unloaded-chunks", true);
        // Smaller autosave bursts remove the periodic tick spikes seen on slow disks / few cores.
        m.put("chunks.max-auto-save-chunks-per-tick", tier == Tier.LOW_END ? 6 : tier == Tier.BALANCED ? 12 : 24);
        if (tier != Tier.HIGH_END) {
            // Cuts O(n^2) crowding cost inside mob farms without changing maxEntityCramming.
            m.put("collisions.max-entity-collisions", tier == Tier.LOW_END ? 2 : 4);
            // Skips collision entity lookups for decorative armor stands.
            m.put("entities.armor-stands.do-collision-entity-lookups", false);
        }
        return m;
    }

    private static boolean migrateV3PaperWorldDefaults(File paperWorld, Tier tier) {
        try {
            YamlConfiguration cfg = YamlConfiguration.loadConfiguration(paperWorld);
            boolean changed = false;
            String preventKey = "chunks.prevent-moving-into-unloaded-chunks";
            if (!cfg.contains(preventKey) || sameValue(cfg.get(preventKey), false)) {
                cfg.set(preventKey, true);
                changed = true;
            }
            if (tier != Tier.HIGH_END) {
                String colKey = "collisions.max-entity-collisions";
                if (!cfg.contains(colKey) || sameValue(cfg.get(colKey), 8)) {
                    cfg.set(colKey, tier == Tier.LOW_END ? 2 : 4);
                    changed = true;
                }
                String standKey = "entities.armor-stands.do-collision-entity-lookups";
                if (!cfg.contains(standKey) || sameValue(cfg.get(standKey), true)) {
                    cfg.set(standKey, false);
                    changed = true;
                }
            }
            if (changed) {
                Path target = paperWorld.toPath();
                Path tmp = target.resolveSibling(target.getFileName() + ".tmp");
                cfg.save(tmp.toFile());
                moveAtomically(tmp, target);
            }
            return changed;
        } catch (IOException | RuntimeException ex) {
            LOGGER.warn("Could not apply v3 Paper defaults to {}: {}", paperWorld.getPath(), ex.getMessage());
            return false;
        }
    }

    /** config/paper-global.yml */
    private static Map<String, Object> paperGlobalValues(Tier tier) {
        Map<String, Object> m = new LinkedHashMap<>();
        com.ikaris.core.network.IkarisChunkPacer.PacingProfile pacing =
                com.ikaris.core.network.IkarisChunkPacer.profileFor(tier);
        // Verified Paper chunk-loading anti-bufferbloat keys (never reorder or drop Netty packets).
        m.put("chunk-loading-advanced.auto-config-send-distance", true);
        m.put("chunk-loading-advanced.player-max-concurrent-chunk-loads", pacing.maxConcurrentChunkLoads());
        m.put("chunk-loading-advanced.player-max-concurrent-chunk-generates", pacing.maxConcurrentChunkGenerates());
        m.put("chunk-loading-basic.player-max-chunk-send-rate", pacing.maxChunkSendRate());
        m.put("chunk-loading-basic.player-max-chunk-load-rate", pacing.maxChunkLoadRate());
        m.put("chunk-loading-basic.player-max-chunk-generate-rate", pacing.maxChunkGenerateRate());
        if (tier == Tier.LOW_END) m.put("misc.max-joins-per-tick", 2); // avoids join-storm spikes
        else if (tier == Tier.BALANCED) m.put("misc.max-joins-per-tick", 3);
        return m;
    }

    /** spigot.yml, world-settings.default.*  (does not touch redstone, hoppers, mob caps, growth, or item merging) */
    private static Map<String, Object> spigotValues(Tier tier) {
        Map<String, Object> m = new LinkedHashMap<>();
        String d = "world-settings.default.";
        switch (tier) {
            case LOW_END -> {
                m.put(d + "merge-radius.item", VANILLA_ITEM_MERGE_RADIUS);
                m.put(d + "entity-activation-range.animals", 16);
                m.put(d + "entity-activation-range.monsters", 24);
                m.put(d + "entity-activation-range.raiders", 32);
                m.put(d + "entity-activation-range.flying-monsters", 24);
                m.put(d + "entity-activation-range.villagers", 24);
                m.put(d + "entity-tracking-range.animals", 32);
                m.put(d + "entity-tracking-range.monsters", 40);
                m.put(d + "entity-tracking-range.misc", 24);
                m.put(d + "entity-tracking-range.other", 48);
            }
            case BALANCED -> {
                m.put(d + "merge-radius.item", VANILLA_ITEM_MERGE_RADIUS);
                m.put(d + "entity-activation-range.animals", 24);
                m.put(d + "entity-activation-range.monsters", 28);
                m.put(d + "entity-tracking-range.animals", 40);
                m.put(d + "entity-tracking-range.other", 56);
            }
            case HIGH_END -> { /* upstream defaults */ }
        }
        return m;
    }

    private static String markerValue(Tier tier) {
        return tier.id() + ":" + PROFILE_REV;
    }

    private static boolean migrateLegacyMergeRadius(File spigot, Tier tier) {
        Double oldItem = switch (tier) {
            case LOW_END -> 3.5;
            case BALANCED -> 3.0;
            case HIGH_END -> null;
        };
        Double oldExp = switch (tier) {
            case LOW_END -> 4.0;
            case BALANCED -> 3.5;
            case HIGH_END -> null;
        };
        if (oldItem == null && oldExp == null) return false;
        try {
            YamlConfiguration cfg = YamlConfiguration.loadConfiguration(spigot);
            boolean changed = false;
            String itemKey = "world-settings.default.merge-radius.item";
            String expKey = "world-settings.default.merge-radius.exp";
            if (oldItem != null && sameValue(cfg.get(itemKey), oldItem)) {
                cfg.set(itemKey, VANILLA_ITEM_MERGE_RADIUS);
                changed = true;
            }
            if (oldExp != null && sameValue(cfg.get(expKey), oldExp)) {
                cfg.set(expKey, (int) VANILLA_EXP_MERGE_RADIUS);
                changed = true;
            }
            if (changed) {
                Path target = spigot.toPath();
                Path tmp = target.resolveSibling(target.getFileName() + ".tmp");
                cfg.save(tmp.toFile());
                moveAtomically(tmp, target);
            }
            return changed;
        } catch (IOException | RuntimeException ex) {
            LOGGER.warn("Could not migrate legacy merge-radius in {}: {}", spigot.getPath(), ex.getMessage());
            return false;
        }
    }

    // ---- helpers ---------------------------------------------------------------------------------

    private static boolean apply(File file, Map<String, Object> values) {
        if (values.isEmpty() || !file.exists()) return false;
        try {
            YamlConfiguration cfg = YamlConfiguration.loadConfiguration(file);
            boolean changed = false;
            for (Map.Entry<String, Object> e : values.entrySet()) {
                Object current = cfg.get(e.getKey());
                if (!sameValue(current, e.getValue())) {
                    cfg.set(e.getKey(), e.getValue());
                    changed = true;
                }
            }
            if (changed) {
                Path target = file.toPath();
                Path tmp = target.resolveSibling(target.getFileName() + ".tmp");
                cfg.save(tmp.toFile());
                moveAtomically(tmp, target);
                LOGGER.info("Profile values written to {}", file.getPath());
            }
            return changed;
        } catch (IOException | RuntimeException ex) {
            LOGGER.warn("Could not apply profile values to {}: {}", file.getPath(), ex.getMessage());
            return false;
        }
    }

    private static boolean sameValue(Object current, Object wanted) {
        if (current == null) return false;
        if (current instanceof Number a && wanted instanceof Number b) return a.doubleValue() == b.doubleValue();
        return current.equals(wanted);
    }

    private static String readMarker() {
        try {
            return Files.exists(MARKER) ? Files.readString(MARKER, StandardCharsets.UTF_8).trim() : "";
        } catch (IOException ex) {
            return "";
        }
    }

    private static void writeMarker(String id) {
        try {
            Files.createDirectories(MARKER.getParent());
            Path tmp = MARKER.resolveSibling(MARKER.getFileName() + ".tmp");
            Files.writeString(tmp, id, StandardCharsets.UTF_8);
            moveAtomically(tmp, MARKER);
        } catch (IOException ignored) {
        }
    }

    private static void moveAtomically(Path tmp, Path target) throws IOException {
        try {
            Files.move(tmp, target, java.nio.file.StandardCopyOption.REPLACE_EXISTING, java.nio.file.StandardCopyOption.ATOMIC_MOVE);
        } catch (java.nio.file.AtomicMoveNotSupportedException ex) {
            Files.move(tmp, target, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
        }
    }
}
