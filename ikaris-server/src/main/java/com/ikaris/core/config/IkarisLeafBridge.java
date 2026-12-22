package com.ikaris.core.config;

import com.ikaris.core.concurrent.IkarisCpuBudgetManager;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.File;
import java.io.IOException;
import java.lang.reflect.Field;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;

/**
 * Provides direct two-way access to EVERY server YAML file through {@code ikaris/ikaris.yml}
 * under the A–Z sorted {@code server-yamls.<alias>.*} section:
 *   - Root YAMLs: bukkit.yml, commands.yml, help.yml, permissions.yml, pufferfish.yml, purpur.yml, spigot.yml
 *   - All config/*.yml files (auto-discovered, sorted A–Z: gale-*, leaf-global, paper-*, custom configs)
 *   - Per-world overrides: <world>/paper-world.yml and <world>/gale-world.yml (auto-discovered)
 *
 * Intentionally excludes {@code plugins/} (which can hold tens of thousands of playerdata files and secrets).
 * Legacy {@code ikaris/.yaml-source-map.tsv} mappings continue to sync for backward compatibility.
 */
public final class IkarisLeafBridge {

    private static final Logger LOGGER = LoggerFactory.getLogger(IkarisLeafBridge.class);
    private static final Path SOURCE_MAP_PATH = Path.of("ikaris", ".yaml-source-map.tsv");
    private static final List<String> ROOT_YAMLS = List.of(
            "bukkit.yml",
            "commands.yml",
            "help.yml",
            "permissions.yml",
            "pufferfish.yml",
            "purpur.yml",
            "spigot.yml"
    );
    private static final Set<String> SKIP_WORLD_DIRS = Set.of(
            "backups", "cache", "config", "ikaris", "libraries", "logs", "players", "plugins", "versions"
    );

    public record MirroredYaml(String alias, String relativePath, int keyCount) {}

    private IkarisLeafBridge() {}

    /** Discovers all existing server YAML files sorted A–Z by relative path (mapped to clean aliases). */
    public static Map<String, String> discoverServerYamls(Path rootDir) {
        Map<String, String> aliasToPath = new TreeMap<>();
        TreeSet<String> found = new TreeSet<>();

        for (String name : ROOT_YAMLS) {
            Path p = rootDir.resolve(name);
            if (Files.isRegularFile(p)) found.add(name);
        }
        Path configDir = rootDir.resolve("config");
        if (Files.isDirectory(configDir)) {
            try (var stream = Files.list(configDir)) {
                stream.filter(Files::isRegularFile).forEach(p -> {
                    String fn = p.getFileName().toString();
                    String lower = fn.toLowerCase(Locale.ROOT);
                    if ((lower.endsWith(".yml") || lower.endsWith(".yaml")) && !lower.endsWith(".tmp")) {
                        found.add("config/" + fn);
                    }
                });
            } catch (IOException ignored) {}
        }
        // Per-world paper-world.yml / gale-world.yml overrides
        try (var stream = Files.list(rootDir)) {
            stream.filter(Files::isDirectory).forEach(dir -> {
                String dirName = dir.getFileName().toString();
                if (dirName.startsWith(".") || SKIP_WORLD_DIRS.contains(dirName.toLowerCase(Locale.ROOT))) return;
                for (String override : new String[]{"paper-world.yml", "gale-world.yml"}) {
                    if (Files.isRegularFile(dir.resolve(override))) {
                        found.add(dirName + "/" + override);
                    }
                }
            });
        } catch (IOException ignored) {}

        for (String rel : found) {
            String alias = toAlias(rel);
            int suffix = 2;
            String candidate = alias;
            while (aliasToPath.containsKey(candidate)) {
                candidate = alias + "-" + suffix++;
            }
            aliasToPath.put(candidate, rel);
        }
        return aliasToPath;
    }

    static String toAlias(String relativePath) {
        String clean = relativePath.replace('\\', '/');
        if (clean.endsWith(".yml")) clean = clean.substring(0, clean.length() - 4);
        else if (clean.endsWith(".yaml")) clean = clean.substring(0, clean.length() - 5);
        if (clean.startsWith("config/")) clean = clean.substring("config/".length());
        return clean.replace('/', '-').replace('.', '-').toLowerCase(Locale.ROOT);
    }

    /** Returns a summary of all discovered server YAML files and their mirrored key counts in ikaris.yml. */
    public static List<MirroredYaml> listMirroredYamls() {
        Map<String, String> discovered = discoverServerYamls(Path.of("."));
        YamlConfiguration ikarisCfg = IkarisConfig.rawConfig();
        List<MirroredYaml> out = new ArrayList<>(discovered.size());
        for (Map.Entry<String, String> entry : discovered.entrySet()) {
            String alias = entry.getKey();
            int count = 0;
            if (ikarisCfg != null) {
                ConfigurationSection sec = ikarisCfg.getConfigurationSection("server-yamls." + alias);
                if (sec != null) {
                    for (Map.Entry<String, Object> kv : sec.getValues(true).entrySet()) {
                        if (!(kv.getValue() instanceof ConfigurationSection)) count++;
                    }
                }
            }
            out.add(new MirroredYaml(alias, entry.getValue(), count));
        }
        return out;
    }

    public static void syncToLeafConfigs() {
        YamlConfiguration ikarisCfg = IkarisConfig.rawConfig();
        if (ikarisCfg != null) {
            // 0a. Push direct server-yamls.<alias>.* edits back to every owning server YAML file.
            Map<String, String> discovered = discoverServerYamls(Path.of("."));
            for (Map.Entry<String, String> fileEntry : discovered.entrySet()) {
                String alias = fileEntry.getKey();
                String relPath = fileEntry.getValue();
                ConfigurationSection sec = ikarisCfg.getConfigurationSection("server-yamls." + alias);
                if (sec == null) continue;
                Map<String, Object> updates = new LinkedHashMap<>();
                for (Map.Entry<String, Object> kv : sec.getValues(true).entrySet()) {
                    if (kv.getValue() != null && !(kv.getValue() instanceof ConfigurationSection)) {
                        updates.put(kv.getKey(), kv.getValue());
                    }
                }
                if (!updates.isEmpty()) {
                    syncYamlIfExists(new File(relPath), updates);
                }
            }

            // 0b. Backward compatibility: push any legacy .yaml-source-map.tsv mappings too.
            Map<String, String[]> sourceMap = loadSourceMap();
            if (!sourceMap.isEmpty()) {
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
        }

        // 1. Live system property for API-side MapPalette O(1) RGB555 LUT
        System.setProperty("ikaris.simdMapRendering", String.valueOf(IkarisConfig.simdMapRendering()));

        // 2. Sync runtime static fields in Leaf's loaded config modules (safe reflection).
        //    Class and field names below were verified against Leaf ver/26.3.
        int resolvedPathThreads = IkarisCpuBudgetManager.leafPathfindingThreads();
        boolean enableAsyncPathfinding = IkarisConfig.asyncPathfinding() && resolvedPathThreads > 0;
        // Only disable AsyncMobSpawning at runtime; enabling it before reboot could hit uninitialized boot pools
        if (!IkarisConfig.asyncMobSpawning()) {
            setStaticBoolean("org.dreeam.leaf.config.modules.async.AsyncMobSpawning", "enabled", false);
        }
        setStaticBoolean("org.dreeam.leaf.config.modules.async.AsyncPathfinding", "enabled", enableAsyncPathfinding);
        if (enableAsyncPathfinding) setStaticInt("org.dreeam.leaf.config.modules.async.AsyncPathfinding", "asyncPathfindingMaxThreads", resolvedPathThreads);
        // Only enable AsyncPlayerDataSave in-memory if Leaf initialized IO_POOL at boot (prevents NPE on first boot)
        if (!IkarisConfig.asyncPlayerSave() || isStaticNonNull("org.dreeam.leaf.async.AsyncPlayerDataSaving", "IO_POOL")) {
            setStaticBoolean("org.dreeam.leaf.config.modules.async.AsyncPlayerDataSave", "enabled", IkarisConfig.asyncPlayerSave());
        }
        setStaticBoolean("org.dreeam.leaf.config.modules.async.SparklyPaperParallelWorldTicking", "enabled", IkarisConfig.experimentalParallelWorldTicking());
        setStaticBoolean("org.dreeam.leaf.config.modules.network.OptimizeNonFlushPacketSending", "enabled", IkarisConfig.experimentalOptimizeNonFlushPackets());
        setStaticBoolean("org.dreeam.leaf.config.modules.opt.FastRNG", "enableForWorldgen", IkarisConfig.experimentalUnsafeWorldgenRng());

        // 3. Persist the same values to config/leaf-global.yml using Leaf's REAL key paths.
        Map<String, Object> leafUpdates = new LinkedHashMap<>();
        leafUpdates.put("async.async-mob-spawning.enabled", IkarisConfig.asyncMobSpawning());
        leafUpdates.put("async.async-pathfinding.enabled", enableAsyncPathfinding);
        if (enableAsyncPathfinding) leafUpdates.put("async.async-pathfinding.max-threads", resolvedPathThreads);
        leafUpdates.put("async.async-playerdata-save.enabled", IkarisConfig.asyncPlayerSave());
        leafUpdates.put("async.parallel-world-ticking.enabled", IkarisConfig.experimentalParallelWorldTicking());
        leafUpdates.put("network.OptimizeNonFlushPacketSending", IkarisConfig.experimentalOptimizeNonFlushPackets());
        leafUpdates.put("performance.cache-biome.enabled", IkarisConfig.biomeLightCache());
        leafUpdates.put("performance.dab.enabled", IkarisConfig.dabEnabled());
        leafUpdates.put("performance.faster-random-generator.enable-for-worldgen", IkarisConfig.experimentalUnsafeWorldgenRng());
        syncYamlIfExists(new File("config", "leaf-global.yml"), leafUpdates);
    }

    /**
     * Imports every missing key from every discovered server YAML file directly into
     * {@code server-yamls.<alias>.*} in {@code ikaris/ikaris.yml} (sorted A–Z).
     */
    public static synchronized void importMissingDefaultsFromServerYamls() {
        File ikarisFile = new File("ikaris", "ikaris.yml");
        if (!ikarisFile.exists()) return;

        try {
            int imported = importAllServerYamls(Path.of("."), ikarisFile.toPath());
            if (imported > 0) {
                LOGGER.info("Mirrored {} server YAML key(s) into ikaris/ikaris.yml under server-yamls.* (A-Z).", imported);
                IkarisConfig.load();
            }
        } catch (Throwable t) {
            LOGGER.warn("Failed to mirror server YAML defaults into ikaris.yml: {}", t.getMessage());
        }
    }

    /** Deterministic import helper (returns number of newly mirrored keys). */
    static int importAllServerYamls(Path rootDir, Path ikarisPath) throws IOException {
        YamlConfiguration ikarisCfg = YamlConfiguration.loadConfiguration(ikarisPath.toFile());
        Map<String, String> discovered = discoverServerYamls(rootDir);
        Map<String, String[]> sourceMap = loadSourceMap();
        TreeMap<String, Object> pendingImports = new TreeMap<>();
        boolean mapChanged = false;

        for (Map.Entry<String, String> fileEntry : discovered.entrySet()) {
            String alias = fileEntry.getKey();
            String relPath = fileEntry.getValue();
            File targetFile = rootDir.resolve(relPath).toFile();
            if (!targetFile.isFile()) continue;

            YamlConfiguration targetCfg = YamlConfiguration.loadConfiguration(targetFile);
            for (Map.Entry<String, Object> kv : targetCfg.getValues(true).entrySet()) {
                if (kv.getValue() == null || kv.getValue() instanceof ConfigurationSection) continue;
                String origKey = kv.getKey();
                String targetPath = "server-yamls." + alias + "." + origKey;
                if (!ikarisCfg.contains(targetPath)) {
                    pendingImports.put(targetPath, kv.getValue());
                }
                if (!sourceMap.containsKey(targetPath)) {
                    sourceMap.put(targetPath, new String[]{relPath, origKey});
                    mapChanged = true;
                }
            }
        }

        if (mapChanged) saveSourceMap(sourceMap);
        if (pendingImports.isEmpty()) return 0;

        for (Map.Entry<String, Object> imp : pendingImports.entrySet()) {
            ikarisCfg.set(imp.getKey(), imp.getValue());
        }
        saveAtomically(ikarisCfg, ikarisPath);
        return pendingImports.size();
    }

    private static Map<String, String[]> loadSourceMap() {
        Map<String, String[]> map = new TreeMap<>();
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
            Path tmp = SOURCE_MAP_PATH.resolveSibling(SOURCE_MAP_PATH.getFileName() + ".tmp");
            Files.writeString(tmp, sb.toString(), StandardCharsets.UTF_8);
            moveAtomically(tmp, SOURCE_MAP_PATH);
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
                if (!cfg.contains(path) || !sameValue(cfg.get(path), val)) {
                    cfg.set(path, val);
                    changed = true;
                }
            }
            if (changed) {
                saveAtomically(cfg, file.toPath());
                LOGGER.info("Synced ikaris.yml settings -> {}", file.getPath());
            }
        } catch (Throwable t) {
            LOGGER.warn("Could not sync ikaris.yml settings to {}: {}", file.getPath(), t.getMessage());
        }
    }

    private static void saveAtomically(YamlConfiguration cfg, Path target) throws IOException {
        if (target.getParent() != null) Files.createDirectories(target.getParent());
        Path tmp = target.resolveSibling(target.getFileName() + ".tmp");
        cfg.save(tmp.toFile());
        moveAtomically(tmp, target);
    }

    private static void moveAtomically(Path tmp, Path target) throws IOException {
        try {
            Files.move(tmp, target, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (java.nio.file.AtomicMoveNotSupportedException ex) {
            Files.move(tmp, target, StandardCopyOption.REPLACE_EXISTING);
        }
    }

    private static boolean sameValue(Object current, Object wanted) {
        if (current == null || wanted == null) return current == wanted;
        if (current instanceof Number a && wanted instanceof Number b) {
            return a.doubleValue() == b.doubleValue();
        }
        return current.equals(wanted);
    }

    private static void setStaticInt(String className, String fieldName, int value) {
        try {
            Class<?> cls = Class.forName(className);
            Field f = cls.getDeclaredField(fieldName);
            f.setAccessible(true);
            f.setInt(null, value);
        } catch (Throwable ignored) {}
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
        } catch (Throwable ignored) {}
    }
}
