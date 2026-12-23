package com.ikaris.core.config;

import org.bukkit.configuration.file.YamlConfiguration;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * Schema migrator for ikaris/ikaris.yml.
 *
 * Preserves every administrator override while safely upgrading renamed or reorganized
 * keys across IkarisMC releases and stamping the current {@link #CURRENT_VERSION}.
 */
public final class IkarisConfigMigrator {

    private static final Logger LOGGER = LoggerFactory.getLogger(IkarisConfigMigrator.class);
    public static final int CURRENT_VERSION = 10;

    public record MigrationResult(int fromVersion, int toVersion, List<String> actions) {
        public boolean migrated() {
            return fromVersion < toVersion || !actions.isEmpty();
        }
    }

    private IkarisConfigMigrator() {}

    /**
     * Migrates {@code cfg} in place up to {@code CURRENT_VERSION}.
     * Creates a one-time {@code .v<old>.bak} copy of {@code sourceFile} when upgrading an existing file.
     */
    public static MigrationResult migrate(YamlConfiguration cfg, Path sourceFile) {
        int startVersion = detectVersion(cfg);
        MigrationResult result = migrate(cfg, CURRENT_VERSION);
        if (result.migrated() && sourceFile != null && Files.exists(sourceFile) && startVersion < CURRENT_VERSION) {
            Path backup = sourceFile.resolveSibling(sourceFile.getFileName() + ".v" + startVersion + ".bak");
            try {
                if (!Files.exists(backup)) {
                    Files.copy(sourceFile, backup);
                }
            } catch (IOException ex) {
                LOGGER.warn("Could not write config migration backup {}: {}", backup, ex.getMessage());
            }
            LOGGER.info("Migrated ikaris.yml schema v{} -> v{} ({} change(s)).",
                    result.fromVersion(), result.toVersion(), result.actions().size());
        }
        return result;
    }

    /** Pure migration helper usable in deterministic unit tests without filesystem side effects. */
    public static MigrationResult migrate(YamlConfiguration cfg, int targetVersion) {
        int from = detectVersion(cfg);
        List<String> actions = new ArrayList<>();

        if (from < 4) {
            renameKey(cfg, "gameplay.tab-ping-indicator", "display.tab-ping-indicator", actions);
            renameKey(cfg, "security.plugin-show-whitelist", "security.cmd-whitelist-enabled", actions);
            renameKey(cfg, "security.plugin-show-whitelist-enabled", "security.cmd-whitelist-enabled", actions);
            renameKey(cfg, "performance.adaptive-distance.degrade-threshold",
                    "performance.adaptive-distance.degrade-mspt", actions);
            renameKey(cfg, "performance.adaptive-distance.recover-threshold",
                    "performance.adaptive-distance.recover-mspt", actions);
            renameKey(cfg, "lag-guard.mob-cleanup", "lag-guard.mob-cap-cleanup", actions);
            renameKey(cfg, "alerts.tps-drop-alerts", "alerts.discord-webhook-tps-alerts", actions);
            renameKey(cfg, "alerts.tps-drop-threshold", "alerts.discord-webhook-tps-threshold", actions);
        }

        if (from < 5) {
            // Ensure safe defaults are never left null when upgrading from older configs.
            if (!cfg.contains("performance.chunk-timing")) {
                cfg.set("performance.chunk-timing", "auto");
                actions.add("set performance.chunk-timing = auto");
            }
        }

        if (from < 7) {
            if (!cfg.contains("performance.plugin-lag-attribution")) {
                cfg.set("performance.plugin-lag-attribution", false);
                actions.add("added performance.plugin-lag-attribution = false");
            }
            if (!cfg.contains("network.metrics-enabled")) {
                cfg.set("network.metrics-enabled", false);
                actions.add("added network.metrics-enabled = false");
            }
            if (!cfg.contains("network.metrics-bind")) {
                cfg.set("network.metrics-bind", "127.0.0.1");
                actions.add("added network.metrics-bind = 127.0.0.1");
            }
            if (!cfg.contains("network.metrics-port")) {
                cfg.set("network.metrics-port", 9100);
                actions.add("added network.metrics-port = 9100");
            }
            if (!cfg.contains("alerts.discord-webhook-high-ping-alerts")) {
                cfg.set("alerts.discord-webhook-high-ping-alerts", false);
                actions.add("added alerts.discord-webhook-high-ping-alerts = false");
            }
            if (!cfg.contains("alerts.discord-webhook-high-ping-ms")) {
                cfg.set("alerts.discord-webhook-high-ping-ms", 150);
                actions.add("added alerts.discord-webhook-high-ping-ms = 150");
            }
            if (!cfg.contains("alerts.discord-webhook-memory-leak-alerts")) {
                cfg.set("alerts.discord-webhook-memory-leak-alerts", true);
                actions.add("added alerts.discord-webhook-memory-leak-alerts = true");
            }
        }

        if (from < 8) {
            if (!cfg.contains("network.lan-broadcast")) {
                cfg.set("network.lan-broadcast", false);
                actions.add("added network.lan-broadcast = false");
            }
        }

        if (from < targetVersion) {
            cfg.set("config-version", targetVersion);
            actions.add("bumped config-version " + from + " -> " + targetVersion);
        } else if (!cfg.contains("config-version")) {
            cfg.set("config-version", targetVersion);
        }

        return new MigrationResult(from, Math.max(from, targetVersion), actions);
    }

    static int detectVersion(YamlConfiguration cfg) {
        if (cfg.contains("config-version")) {
            Object raw = cfg.get("config-version");
            if (raw instanceof Number n) return Math.max(1, n.intValue());
            try {
                return Math.max(1, Integer.parseInt(String.valueOf(raw).trim()));
            } catch (NumberFormatException ignored) {
                return 1;
            }
        }
        // Infer approximate version for pre-migrator configs (v1–v6).
        if (cfg.contains("server-yamls")) return 6;
        if (cfg.contains("display.tab-ping-indicator")) return 4;
        return 1;
    }

    private static void renameKey(YamlConfiguration cfg, String oldKey, String newKey, List<String> actions) {
        if (!cfg.contains(oldKey)) return;
        Object oldVal = cfg.get(oldKey);
        if (!cfg.contains(newKey)) {
            cfg.set(newKey, oldVal);
            actions.add("migrated " + oldKey + " -> " + newKey);
        } else {
            actions.add("dropped deprecated " + oldKey + " (kept " + newKey + ")");
        }
        cfg.set(oldKey, null);
    }
}
