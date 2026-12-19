package com.ikaris.core.config;

import com.ikaris.core.concurrent.IkarisCpuBudgetManager;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.File;
import java.lang.reflect.Field;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;

/**
 * Categorizes and syncs server YAML settings into clean IkarisMC sections
 * (display, gameplay, performance, world-rules) in ikaris/ikaris.yml without
 * exposing upstream bukkit/spigot/purpur/paper/leaf/gale section names.
 *
 * Source ownership is tracked internally in ikaris/.yaml-source-map.tsv.
 */
public final class IkarisLeafBridge {

    private static final Logger LOGGER = LoggerFactory.getLogger(IkarisLeafBridge.class);
    private static final Path SOURCE_MAP_PATH = Path.of("ikaris", ".yaml-source-map.tsv");
    private static final List<String> UPSTREAM_FILES = List.of(
            "bukkit.yml",
            "spigot.yml",
            "purpur.yml",
            "config/paper-global.yml",
            "config/paper-world-defaults.yml",
            "config/leaf-global.yml",
            "config/gale-global.yml",
            "config/gale-world-defaults.yml"
    );

    private IkarisLeafBridge() {}

    public static void syncToLeafConfigs() {
        // 0. Push any mapped settings from ikaris/ikaris.yml back to their owning server YAML files
        YamlConfiguration ikarisCfg = IkarisConfig.rawConfig();
        Map<String, String[]> sourceMap = loadSourceMap();
        if (!sourceMap.isEmpty() && ikarisCfg != null) {
            Map<String, Map<String, Object>> batchedByFile = new LinkedHashMap<>();
            for (Map.Entry<String, String[]> entry : sourceMap.entrySet()) {
                String ikarisPath = entry.getKey();
                String targetFile = entry.getValue()[0];
                String targetKey = entry.getValue()[1];
                if (ikarisCfg.contains(ikarisPath)) {
                    Object val = ikarisCfg.get(ikarisPath);
                    if (val != null && !(val instanceof ConfigurationSection)) {
                        batchedByFile.computeIfAbsent(targetFile, k -> new LinkedHashMap<>()).put(targetKey, val);
                    }
                }
            }
            for (Map.Entry<String, Map<String, Object>> fileBatch : batchedByFile.entrySet()) {
                syncYamlIfExists(new File(fileBatch.getKey()), fileBatch.getValue());
            }
        }

        // 1. Live system property for API-side MapPalette O(1) RGB555 LUT
        System.setProperty("ikaris.simdMapRendering", String.valueOf(IkarisConfig.simdMapRendering()));

        // 2. Sync runtime static fields in Leaf's loaded config modules (safe reflection)
        int resolvedPathThreads = IkarisCpuBudgetManager.leafPathfindingThreads();
        boolean enableAsyncPathfinding = IkarisConfig.asyncPathfinding() && resolvedPathThreads > 0;
        // Only disable AsyncMobSpawning at runtime; enabling it before reboot could hit uninitialized boot pools
        if (!IkarisConfig.asyncMobSpawning()) {
            setStaticBoolean("org.dreeam.leaf.config.modules.async.AsyncMobSpawning", "enabled", false);
        }
        setStaticBoolean("org.dreeam.leaf.config.modules.async.AsyncPathfinding", "enabled", enableAsyncPathfinding);
        if (enableAsyncPathfinding) setStaticInt("org.dreeam.leaf.config.modules.async.AsyncPathfinding", "maxThreads", resolvedPathThreads);
        // Only enable AsyncPlayerDataSave in-memory if Leaf initialized IO_POOL at boot (prevents NPE on first boot)
        if (!IkarisConfig.asyncPlayerSave() || isStaticNonNull("org.dreeam.leaf.async.AsyncPlayerDataSaving", "IO_POOL")) {
            setStaticBoolean("org.dreeam.leaf.config.modules.async.AsyncPlayerDataSave", "enabled", IkarisConfig.asyncPlayerSave());
        }
        setStaticBoolean("org.dreeam.leaf.config.modules.async.SparklyPaperParallelWorldTicking", "enabled", IkarisConfig.experimentalParallelWorldTicking());
        setStaticBoolean("org.dreeam.leaf.config.modules.network.OptimizeNonFlushPacketSending", "enabled", IkarisConfig.experimentalOptimizeNonFlushPackets());
        setStaticBoolean("org.dreeam.leaf.config.modules.opt.FasterRandomGenerator", "enabled", IkarisConfig.experimentalUnsafeWorldgenRng());

        // 3. Sync Leaf/Gale performance toggles from ikaris.yml
        Map<String, Object> leafUpdates = new LinkedHashMap<>();
        leafUpdates.put("async.async-mob-spawning.enabled", IkarisConfig.asyncMobSpawning());
        leafUpdates.put("async.async-pathfinding.enabled", enableAsyncPathfinding);
        if (enableAsyncPathfinding) leafUpdates.put("async.async-pathfinding.max-threads", resolvedPathThreads);
        leafUpdates.put("async.async-playerdata-save.enabled", IkarisConfig.asyncPlayerSave());
        leafUpdates.put("async.parallel-world-ticking.enabled", IkarisConfig.experimentalParallelWorldTicking());
        leafUpdates.put("network.optimize-non-flush-packet-sending", IkarisConfig.experimentalOptimizeNonFlushPackets());
        leafUpdates.put("opt.biome-light-cache", IkarisConfig.biomeLightCache());
        leafUpdates.put("opt.dab.enabled", IkarisConfig.dabEnabled());
        leafUpdates.put("opt.fast-block-entity-isremoved", IkarisConfig.fastBlockEntityIsRemoved());
        leafUpdates.put("opt.fast-distance-fma", IkarisConfig.fastDistanceFma());
        leafUpdates.put("opt.fast-random", IkarisConfig.fastRandom());
        leafUpdates.put("opt.fast-rng.enabled", IkarisConfig.experimentalUnsafeWorldgenRng());
        leafUpdates.put("opt.optimize-path-follow", IkarisConfig.optimizePathFollow());
        leafUpdates.put("opt.sensor-throttling", IkarisConfig.sensorThrottling());
        leafUpdates.put("opt.skip-empty-event-checks", IkarisConfig.skipEmptyEventChecks());
        leafUpdates.put("opt.skip-unloaded-chunk-edge-checks", IkarisConfig.skipUnloadedChunkEdgeChecks());
        leafUpdates.put("opt.stationary-entity-skip", IkarisConfig.stationaryEntitySkip());
        leafUpdates.put("opt.villager-poi-cooldown", IkarisConfig.villagerPoiCooldown());
        syncYamlIfExists(new File("config", "leaf-global.yml"), leafUpdates);

        Map<String, Object> galeUpdates = new LinkedHashMap<>();
        galeUpdates.put("gameplay-mechanics.entity-ai.dynamic-activation-of-brains.enabled", IkarisConfig.dabEnabled());
        syncYamlIfExists(new File("config", "gale-global.yml"), galeUpdates);
    }

    /**
     * Imports missing keys from server YAML files into clean IkarisMC category sections
     * (display, gameplay, performance, world-rules) while recording their source file
     * internally in ikaris/.yaml-source-map.tsv.
     */
    public static synchronized void importMissingDefaultsFromServerYamls() {
        File ikarisFile = new File("ikaris", "ikaris.yml");
        if (!ikarisFile.exists()) return;

        try {
            YamlConfiguration ikarisCfg = YamlConfiguration.loadConfiguration(ikarisFile);
            Map<String, String[]> sourceMap = loadSourceMap();
            boolean ikarisChanged = false;
            boolean mapChanged = false;

            TreeMap<String, Object> pendingImports = new TreeMap<>();
            for (String relPath : UPSTREAM_FILES) {
                File targetFile = new File(relPath);
                if (!targetFile.exists()) continue;

                YamlConfiguration targetCfg = YamlConfiguration.loadConfiguration(targetFile);
                for (Map.Entry<String, Object> entry : targetCfg.getValues(true).entrySet()) {
                    if (entry.getValue() instanceof ConfigurationSection || entry.getValue() == null) continue;
                    String origKey = entry.getKey();
                    if (findMappedIkarisPath(sourceMap, relPath, origKey) != null) continue;

                    String category = classifySection(origKey);
                    String candidatePath = category + "." + origKey;
                    int suffix = 2;
                    while (sourceMap.containsKey(candidatePath) || ikarisCfg.contains(candidatePath) || pendingImports.containsKey(candidatePath)) {
                        candidatePath = category + ".variant-" + suffix + "." + origKey;
                        suffix++;
                    }
                    pendingImports.put(candidatePath, entry.getValue());
                    sourceMap.put(candidatePath, new String[]{relPath, origKey});
                    mapChanged = true;
                }
            }
            for (Map.Entry<String, Object> imp : pendingImports.entrySet()) {
                ikarisCfg.set(imp.getKey(), imp.getValue());
                ikarisChanged = true;
            }

            if (mapChanged) saveSourceMap(sourceMap);
            if (ikarisChanged) {
                ikarisCfg.save(ikarisFile);
                LOGGER.info("Imported server YAML defaults into clean IkarisMC sections in ikaris/ikaris.yml.");
                IkarisConfig.load();
            }
        } catch (Throwable t) {
            LOGGER.warn("Failed to import server YAML defaults into ikaris.yml: {}", t.getMessage());
        }
    }

    private static String classifySection(String key) {
        String k = key.toLowerCase(Locale.ROOT);
        if (k.contains("message") || k.contains("whitelist") || k.contains("ban") || k.contains("kick")
                || k.contains("restart") || k.contains("shutdown") || k.contains("motd")
                || k.contains("tab") || k.contains("display") || k.contains("broadcast")) {
            return "display";
        }
        if (k.contains("spawn-limit") || k.contains("mob-cap") || k.contains("spawning")
                || k.contains("activation-range") || k.contains("despawn") || k.contains("merge-radius")
                || k.contains("ticks-per") || k.contains("hopper") || k.contains("redstone")
                || k.contains("async") || k.contains("dab") || k.contains("ai") || k.contains("pathfind")
                || k.contains("optim") || k.contains("throttle") || k.contains("chunk")
                || k.contains("collision") || k.contains("view-distance") || k.contains("simulation")) {
            return "performance";
        }
        if (k.contains("ridable") || k.contains("ride") || k.contains("door") || k.contains("anvil")
                || k.contains("spawner") || k.contains("villager") || k.contains("phantom")
                || k.contains("elytra") || k.contains("ender-pearl") || k.contains("bed")
                || k.contains("crop") || k.contains("sign") || k.contains("silk") || k.contains("gameplay")) {
            return "gameplay";
        }
        return "world-rules";
    }

    private static String findMappedIkarisPath(Map<String, String[]> map, String file, String origKey) {
        for (Map.Entry<String, String[]> e : map.entrySet()) {
            if (e.getValue()[0].equals(file) && e.getValue()[1].equals(origKey)) {
                return e.getKey();
            }
        }
        return null;
    }

    private static Map<String, String[]> loadSourceMap() {
        Map<String, String[]> map = new LinkedHashMap<>();
        try {
            if (!Files.exists(SOURCE_MAP_PATH)) return map;
            for (String line : Files.readAllLines(SOURCE_MAP_PATH, StandardCharsets.UTF_8)) {
                String[] parts = line.split("\t", 3);
                if (parts.length == 3) {
                    map.put(parts[0], new String[]{parts[1], parts[2]});
                }
            }
        } catch (Throwable ignored) {}
        return map;
    }

    private static void saveSourceMap(Map<String, String[]> map) {
        try {
            Files.createDirectories(SOURCE_MAP_PATH.getParent());
            StringBuilder sb = new StringBuilder();
            for (Map.Entry<String, String[]> e : map.entrySet()) {
                sb.append(e.getKey()).append('\t').append(e.getValue()[0]).append('\t').append(e.getValue()[1]).append('\n');
            }
            Files.writeString(SOURCE_MAP_PATH, sb.toString(), StandardCharsets.UTF_8);
        } catch (Throwable ignored) {}
    }

    private static void syncYamlIfExists(File file, Map<String, Object> updates) {
        if (!file.exists() || updates == null || updates.isEmpty()) return;
        try {
            YamlConfiguration cfg = YamlConfiguration.loadConfiguration(file);
            boolean changed = false;
            for (Map.Entry<String, Object> entry : updates.entrySet()) {
                String path = entry.getKey();
                Object val = entry.getValue();
                if (!cfg.contains(path) || !val.equals(cfg.get(path))) {
                    cfg.set(path, val);
                    changed = true;
                }
            }
            if (changed) {
                cfg.save(file);
                LOGGER.info("Synced ikaris.yml settings -> {}", file.getPath());
            }
        } catch (Throwable t) {
            LOGGER.warn("Could not sync ikaris.yml settings to {}: {}", file.getPath(), t.getMessage());
        }
    }

    private static void setStaticInt(String className, String fieldName, int value) {
        try {
            Class<?> cls = Class.forName(className);
            Field f = cls.getDeclaredField(fieldName);
            f.setAccessible(true);
            f.setInt(null, value);
        } catch (Throwable ignored) {
        }
    }

    private static boolean isStaticNonNull(String className, String fieldName) {
        try {
            Class<?> cls = Class.forName(className);
            var f = cls.getDeclaredField(fieldName);
            f.setAccessible(true);
            return f.get(null) != null;
        } catch (Throwable ignored) {
            return false;
        }
    }

    private static void setStaticBoolean(String className, String fieldName, boolean value) {
        try {
            Class<?> cls = Class.forName(className);
            Field f = cls.getDeclaredField(fieldName);
            f.setAccessible(true);
            f.setBoolean(null, value);
        } catch (Throwable ignored) {
        }
    }
}
