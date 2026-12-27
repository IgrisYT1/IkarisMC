package com.ikaris.core.config;

import org.bukkit.configuration.file.YamlConfiguration;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Locale;
import java.util.Set;

/**
 * Central configuration for IkarisMC (ikaris/ikaris.yml) using Bukkit YamlConfiguration.
 * Sections and keys are ordered A-Z, with experimental-unsafe placed last below a warning header.
 */
public final class IkarisConfig {

    // Schema version
    private static volatile int configVersion = IkarisConfigMigrator.CURRENT_VERSION;

    // Alerts (A-Z)
    private static volatile boolean altAccountDiscordAlerts = true;
    private static volatile String altAccountDiscordWebhookUrl = "";
    private static volatile boolean anticheatDiscordAlerts = true;
    private static volatile String anticheatDiscordWebhookUrl = "";
    private static volatile int anticheatMinVl = 5;
    private static volatile boolean discordWebhookEnabled = false;
    private static volatile boolean discordWebhookHighPingAlerts = false;
    private static volatile int discordWebhookHighPingMs = 150;
    private static volatile boolean discordWebhookMemoryLeakAlerts = true;
    private static volatile boolean discordWebhookTpsAlerts = false;
    private static volatile double discordWebhookTpsThreshold = 18.0;
    private static volatile String discordWebhookUrl = "";
    private static volatile String emergencySaveDiscordWebhookUrl = "";
    private static volatile boolean griefWarningDiscordAlerts = true;
    private static volatile String griefWarningDiscordWebhookUrl = "";
    private static volatile int griefWarningMaxPlaytimeMinutes = 30;

    // Gameplay & QoL (A-Z)
    private static volatile boolean anvilColorCodes = true;
    private static volatile boolean armorStandArms = true;
    private static volatile boolean armorStandPoses = true;
    private static volatile boolean bedClickResetsPhantoms = false;
    private static volatile boolean coloredSigns = true;
    private static volatile boolean deathCoordsMessage = true;
    private static volatile boolean deathGraves = false;
    private static volatile boolean disableBedExplosion = false;
    private static volatile boolean disableCreeperGrief = false;
    private static volatile boolean disableCropTrampling = false;
    private static volatile boolean disableEndermanGrief = false;
    private static volatile boolean disableExplosionBlockDamage = false;
    private static volatile boolean disableGhastGrief = false;
    private static volatile boolean disablePhantoms = false;
    private static volatile List<String> vanillaPlusDisabledWorlds = List.of();
    private static volatile boolean doubleDoorSync = true;
    private static volatile boolean enderChestCommand = false;
    private static volatile boolean enderPearlDamage = true;
    private static volatile boolean fastLeafDecay = false;
    private static volatile boolean fastVillagerRestock = false;
    private static volatile boolean graveCompass = false;
    private static volatile int graveExpireMinutes = 0;
    private static volatile boolean invisibleItemFrames = false;
    private static volatile boolean leashVillagers = false;
    private static volatile boolean lockItemFrames = false;
    private static volatile boolean playerHeadDrops = true;
    private static volatile boolean removeAnvilRepairCap = true;
    private static volatile boolean rightClickHarvest = true;
    private static volatile boolean silkTouchSpawners = false;
    private static volatile boolean sitOnStairs = false;
    private static volatile int sleepPercentage = 50;
    private static volatile boolean tabPingIndicator = true;
    private static volatile boolean treeTimber = false;
    private static volatile boolean xpBottling = false;

    // Lag Guard (A-Z)
    private static volatile boolean lagGuardEnabled = true;
    private static volatile boolean lagGuardHopperThrottle = false;
    private static volatile int maxMobsPerChunk = 32;
    private static volatile boolean lagGuardMobCapCleanup = true;
    private static volatile double lagGuardMsptThreshold = 45.0;
    private static volatile boolean lagGuardRedstoneThrottle = false;
    private static volatile boolean runawayShieldEnabled = true;
    private static volatile int runawayShieldMaxArrows = 120;
    private static volatile int runawayShieldMaxItems = 250;
    private static volatile int runawayShieldMaxTnt = 32;
    private static volatile int runawayShieldMaxVehicles = 48;

    // Logging (A-Z)
    private static volatile boolean auditEnabled = true;
    private static volatile boolean auditChatLog = true;
    private static volatile boolean auditCommandLog = true;
    private static volatile boolean auditPlayerLogs = true;
    private static volatile int autoBackupHours = 0;
    private static volatile int autoBackupKeep = 5;
    private static volatile int logRetentionDays = 14;

    // Network (A-Z)
    private static volatile boolean autoUpnp = false;
    private static volatile boolean lanBroadcast = false;
    private static volatile String metricsBind = "127.0.0.1";
    private static volatile boolean metricsEnabled = false;
    private static volatile int metricsPort = 9100;
    private static volatile String metricsToken = "";

    private static volatile YamlConfiguration lastLoadedConfig = new YamlConfiguration();

    // Performance (A-Z)
    private static volatile boolean adaptiveDistanceEnabled = true;
    private static volatile double adaptiveDegradeMspt = 40.0;
    private static volatile double adaptiveViewDegradeMspt = 47.0;
    private static volatile double adaptiveRecoverMspt = 30.0;
    private static volatile boolean adaptiveScaleMobCaps = true;
    private static volatile int adaptiveMobCapFloorPercent = 60;
    private static volatile String performanceProfile = "auto";
    private static volatile String chunkTimingMode = "auto";
    private static volatile int maxSimulationDistance = 10;
    private static volatile int maxViewDistance = 12;
    private static volatile int minSimulationDistance = 4;
    private static volatile int minViewDistance = 6;
    private static volatile boolean asyncEntityTracking = true;
    private static volatile boolean asyncMobSpawning = true;
    private static volatile boolean asyncPathfinding = true;
    private static volatile boolean asyncPlayerSave = true;
    private static volatile int autoRestartHours = 0;
    private static volatile boolean biomeLightCache = true;
    private static volatile boolean dabEnabled = true;
    private static volatile long emergencySaveStallMs = 25000L;
    private static volatile int denseMobAiCapPerChunk = 16;
    private static volatile double entityActivationRange = 48.0;
    private static volatile boolean entityAiOptimizer = true;
    private static volatile boolean fastBlockEntityIsRemoved = true;
    private static volatile boolean fastDistanceFma = true;
    private static volatile boolean fastMathTrig = true;
    private static volatile boolean fastRandom = true;
    private static volatile boolean goalSelectorThrottling = true;
    private static volatile boolean optimizePathFollow = true;
    private static volatile boolean pluginLagAttribution = false;
    private static volatile boolean sensorThrottling = true;
    private static volatile boolean simdMapRendering = true;
    private static volatile boolean skipEmptyEventChecks = true;
    private static volatile boolean skipUnloadedChunkEdgeChecks = true;
    private static volatile boolean stationaryEntitySkip = true;
    private static volatile boolean stuckMobAiBackoff = true;
    private static volatile boolean tpsDropMonitor = true;
    private static volatile double villagerActivationRange = 24.0;
    private static volatile boolean villagerBoxAiPause = true;
    private static volatile boolean villagerPoiCooldown = true;
    private static volatile boolean watchdogEnabled = true;
    private static volatile long watchdogStallMs = 5000L;
    private static volatile int chunkThreads = 0; // 0 = auto
    private static volatile int pathfindingThreads = 0; // 0 = auto
    private static volatile int workerThreads = 0; // 0 = auto
    private static volatile boolean worldSaveSmoothing = true;

    // Security (A-Z)
    private static volatile boolean connectionThrottlePerIp = false;
    private static volatile int maxConnectionsPerIpPerSec = 1;
    private static volatile Set<String> pluginShowWhitelist = Set.of();
    private static final Path PLUGIN_WHITELIST_FILE = Path.of("players", "cmd-whitelist.json");
    private static volatile boolean pluginShowWhitelistEnabled = true;
    private static volatile boolean restrictSeedCommand = true;

    // Experimental / Plugin-Risk (bottom of file, false by default, A-Z)
    private static volatile boolean experimentalOptimizeNonFlushPackets = false;
    private static volatile boolean experimentalParallelWorldTicking = false;
    private static volatile boolean experimentalUnsafeWorldgenRng = false;

    private IkarisConfig() {}

    public static synchronized void load() {
        File dir = new File("ikaris");
        if (!dir.exists()) dir.mkdirs();
        File file = new File(dir, "ikaris.yml");
        YamlConfiguration cfg = file.exists() ? YamlConfiguration.loadConfiguration(file) : new YamlConfiguration();
        if (file.exists()) {
            IkarisConfigMigrator.migrate(cfg, file.toPath());
        } else {
            cfg.set("config-version", IkarisConfigMigrator.CURRENT_VERSION);
        }

        applyFormat(cfg);

        // 1. Alerts (A-Z)
        cfg.addDefault("alerts.alt-account-discord-alerts", true);
        cfg.addDefault("alerts.alt-account-discord-webhook-url", "");
        cfg.addDefault("alerts.anticheat-discord-alerts", true);
        cfg.addDefault("alerts.anticheat-discord-webhook-url", "");
        cfg.addDefault("alerts.anticheat-min-vl", 5);
        cfg.addDefault("alerts.discord-webhook-enabled", false);
        cfg.addDefault("alerts.discord-webhook-high-ping-alerts", false);
        cfg.addDefault("alerts.discord-webhook-high-ping-ms", 150);
        cfg.addDefault("alerts.discord-webhook-memory-leak-alerts", true);
        cfg.addDefault("alerts.discord-webhook-tps-alerts", false);
        cfg.addDefault("alerts.discord-webhook-tps-threshold", 18.0);
        cfg.addDefault("alerts.discord-webhook-url", "");
        cfg.addDefault("alerts.emergency-save-discord-webhook-url", "");
        cfg.addDefault("alerts.grief-warning-discord-alerts", true);
        cfg.addDefault("alerts.grief-warning-discord-webhook-url", "");
        cfg.addDefault("alerts.grief-warning-max-playtime-minutes", 30);

        // 2. Server Display (A-Z)
        cfg.addDefault("display.tab-ping-indicator", true);

        // 2. Gameplay & QoL (A-Z)
        cfg.addDefault("gameplay.anvil-color-codes", true);
        cfg.addDefault("gameplay.armor-stand-arms", true);
        cfg.addDefault("gameplay.armor-stand-poses", true);
        cfg.addDefault("gameplay.bed-click-resets-phantoms", false);
        cfg.addDefault("gameplay.colored-signs", true);
        cfg.addDefault("gameplay.death-coords-message", true);
        cfg.addDefault("gameplay.death-graves", false);
        cfg.addDefault("gameplay.disable-bed-explosion", false);
        cfg.addDefault("gameplay.disable-creeper-grief", false);
        cfg.addDefault("gameplay.disable-crop-trampling", false);
        cfg.addDefault("gameplay.disable-enderman-grief", false);
        cfg.addDefault("gameplay.disable-explosion-block-damage", false);
        cfg.addDefault("gameplay.disable-ghast-grief", false);
        cfg.addDefault("gameplay.disable-phantoms", false);
        cfg.addDefault("gameplay.disabled-worlds", List.of());
        cfg.addDefault("gameplay.double-door-sync", true);
        cfg.addDefault("gameplay.ender-chest-command", false);
        cfg.addDefault("gameplay.ender-pearl-damage", true);
        cfg.addDefault("gameplay.fast-leaf-decay", false);
        cfg.addDefault("gameplay.fast-villager-restock", false);
        cfg.addDefault("gameplay.grave-compass", false);
        cfg.addDefault("gameplay.grave-expire-minutes", 0);
        cfg.addDefault("gameplay.invisible-item-frames", false);
        cfg.addDefault("gameplay.leash-villagers", false);
        cfg.addDefault("gameplay.lock-item-frames", false);
        cfg.addDefault("gameplay.player-head-drops", true);
        cfg.addDefault("gameplay.remove-anvil-repair-cap", true);
        cfg.addDefault("gameplay.right-click-harvest", true);
        cfg.addDefault("gameplay.silk-touch-spawners", false);
        cfg.addDefault("gameplay.sit-on-stairs", false);
        cfg.addDefault("gameplay.sleep-percentage", 50);
        cfg.addDefault("gameplay.tree-timber", false);
        cfg.addDefault("gameplay.xp-bottling", false);

        // 2. Lag Guard (A-Z)
        cfg.addDefault("lag-guard.enabled", true);
        cfg.addDefault("lag-guard.hopper-throttle", false);
        cfg.addDefault("lag-guard.max-mobs-per-chunk", 32);
        cfg.addDefault("lag-guard.mob-cap-cleanup", true);
        cfg.addDefault("lag-guard.mspt-threshold", 45.0);
        cfg.addDefault("lag-guard.redstone-throttle", false);
        cfg.addDefault("lag-guard.runaway-shield-enabled", true);
        cfg.addDefault("lag-guard.runaway-shield-max-arrows", 120);
        cfg.addDefault("lag-guard.runaway-shield-max-items", 250);
        cfg.addDefault("lag-guard.runaway-shield-max-tnt", 32);
        cfg.addDefault("lag-guard.runaway-shield-max-vehicles", 48);

        // 3. Logging (A-Z)
        cfg.addDefault("logging.audit-enabled", true);
        cfg.addDefault("logging.auto-backup-hours", 0);
        cfg.addDefault("logging.auto-backup-keep", 5);
        cfg.addDefault("logging.chat-log", true);
        cfg.addDefault("logging.command-log", true);
        cfg.addDefault("logging.player-logs", true);
        cfg.addDefault("logging.retention-days", 14);

        // 4. Network (A-Z)
        cfg.addDefault("network.auto-upnp", false);
        cfg.addDefault("network.lan-broadcast", false);
        cfg.addDefault("network.metrics-bind", "127.0.0.1");
        cfg.addDefault("network.metrics-enabled", false);
        cfg.addDefault("network.metrics-port", 9100);
        cfg.addDefault("network.metrics-token", "");



        // 5. Performance (A-Z)
        cfg.addDefault("performance.profile", "auto");
        cfg.addDefault("performance.chunk-timing", "auto");
        cfg.addDefault("performance.adaptive-distance.enabled", true);
        cfg.addDefault("performance.adaptive-distance.degrade-mspt", 40.0);
        cfg.addDefault("performance.adaptive-distance.recover-mspt", 30.0);
        cfg.addDefault("performance.adaptive-distance.scale-mob-caps", true);
        cfg.addDefault("performance.adaptive-distance.mob-cap-floor-percent", 60);
        cfg.addDefault("performance.adaptive-distance.view-degrade-mspt", 47.0);
        cfg.addDefault("performance.adaptive-distance.max-simulation-distance", 10);
        cfg.addDefault("performance.adaptive-distance.max-view-distance", 12);
        cfg.addDefault("performance.adaptive-distance.min-simulation-distance", 4);
        cfg.addDefault("performance.adaptive-distance.min-view-distance", 6);
        cfg.addDefault("performance.async-entity-tracking", true);
        cfg.addDefault("performance.async-mob-spawning", true);
        cfg.addDefault("performance.async-pathfinding", true);
        cfg.addDefault("performance.async-player-save", true);
        cfg.addDefault("performance.auto-restart-hours", 0);
        cfg.addDefault("performance.biome-light-cache", true);
        cfg.addDefault("performance.chunk-threads", 0);
        cfg.addDefault("performance.dab-enabled", true);
        cfg.addDefault("performance.dense-mob-ai-cap-per-chunk", 16);
        cfg.addDefault("performance.emergency-save-stall-ms", 25000L);
        cfg.addDefault("performance.entity-activation-range", 48.0);
        cfg.addDefault("performance.entity-ai-optimizer", true);
        cfg.addDefault("performance.fast-block-entity-isremoved", true);
        cfg.addDefault("performance.fast-distance-fma", true);
        cfg.addDefault("performance.fast-math-trig", true);
        cfg.addDefault("performance.fast-random", true);
        cfg.addDefault("performance.goal-selector-throttling", true);
        cfg.addDefault("performance.optimize-path-follow", true);
        cfg.addDefault("performance.pathfinding-threads", 0);
        cfg.addDefault("performance.plugin-lag-attribution", false);
        cfg.addDefault("performance.sensor-throttling", true);
        cfg.addDefault("performance.simd-map-rendering", true);
        cfg.addDefault("performance.skip-empty-event-checks", true);
        cfg.addDefault("performance.skip-unloaded-chunk-edge-checks", true);
        cfg.addDefault("performance.stationary-entity-skip", true);
        cfg.addDefault("performance.stuck-mob-ai-backoff", true);
        cfg.addDefault("performance.tps-drop-monitor", true);
        cfg.addDefault("performance.villager-activation-range", 24.0);
        cfg.addDefault("performance.villager-box-ai-pause", true);
        cfg.addDefault("performance.villager-poi-cooldown", true);
        cfg.addDefault("performance.watchdog-enabled", true);
        cfg.addDefault("performance.watchdog-stall-ms", 5000L);
        cfg.addDefault("performance.worker-threads", 0);
        cfg.addDefault("performance.world-save-smoothing", true);

        // 8. Security (A-Z)
        cfg.addDefault("security.cmd-whitelist-enabled", true);
        cfg.addDefault("security.connection-throttle-per-ip", false);
        cfg.addDefault("security.max-connections-per-ip-per-sec", 1);
        cfg.addDefault("security.restrict-seed-command", true);

        // 9. Server YAML Mirror (A-Z, direct two-way access to every server YAML file)
        cfg.addDefault("server-yamls", Map.of());

        // 10. World Rules (legacy compatibility mirror, A-Z)
        cfg.addDefault("world-rules", Map.of());

        // 11. Experimental / Plugin-Risk (must stay at bottom, false by default, A-Z)
        cfg.addDefault("experimental-unsafe.optimize-non-flush-packet-sending", false);
        cfg.addDefault("experimental-unsafe.parallel-world-ticking", false);
        cfg.addDefault("experimental-unsafe.unsafe-worldgen-rng", false);

        cfg.options().copyDefaults(true);
        cfg = organize(cfg);
        applyComments(cfg);

        saveYamlAtomically(cfg, file.toPath());
        writeFeaturesGuide(dir);

        // Load Alerts
        configVersion = Math.max(1, cfg.getInt("config-version", IkarisConfigMigrator.CURRENT_VERSION));
        altAccountDiscordAlerts = cfg.getBoolean("alerts.alt-account-discord-alerts", true);
        altAccountDiscordWebhookUrl = cfg.getString("alerts.alt-account-discord-webhook-url", "").trim();
        anticheatDiscordAlerts = cfg.getBoolean("alerts.anticheat-discord-alerts", true);
        anticheatDiscordWebhookUrl = cfg.getString("alerts.anticheat-discord-webhook-url", "").trim();
        anticheatMinVl = Math.max(1, cfg.getInt("alerts.anticheat-min-vl", 5));
        discordWebhookEnabled = cfg.getBoolean("alerts.discord-webhook-enabled", false);
        discordWebhookHighPingAlerts = cfg.getBoolean("alerts.discord-webhook-high-ping-alerts", false);
        discordWebhookHighPingMs = Math.max(50, Math.min(2000, cfg.getInt("alerts.discord-webhook-high-ping-ms", 150)));
        discordWebhookMemoryLeakAlerts = cfg.getBoolean("alerts.discord-webhook-memory-leak-alerts", true);
        discordWebhookTpsAlerts = cfg.getBoolean("alerts.discord-webhook-tps-alerts", false);
        discordWebhookTpsThreshold = Math.max(5.0, Math.min(19.9, cfg.getDouble("alerts.discord-webhook-tps-threshold", 18.0)));
        discordWebhookUrl = cfg.getString("alerts.discord-webhook-url", "");
        emergencySaveDiscordWebhookUrl = cfg.getString("alerts.emergency-save-discord-webhook-url", "").trim();
        griefWarningDiscordAlerts = cfg.getBoolean("alerts.grief-warning-discord-alerts", true);
        griefWarningDiscordWebhookUrl = cfg.getString("alerts.grief-warning-discord-webhook-url", "").trim();
        griefWarningMaxPlaytimeMinutes = Math.max(1, cfg.getInt("alerts.grief-warning-max-playtime-minutes", 30));

        // Load Gameplay
        anvilColorCodes = cfg.getBoolean("gameplay.anvil-color-codes", true);
        armorStandArms = cfg.getBoolean("gameplay.armor-stand-arms", true);
        armorStandPoses = cfg.getBoolean("gameplay.armor-stand-poses", true);
        bedClickResetsPhantoms = cfg.getBoolean("gameplay.bed-click-resets-phantoms", false);
        coloredSigns = cfg.getBoolean("gameplay.colored-signs", true);
        deathCoordsMessage = cfg.getBoolean("gameplay.death-coords-message", true);
        deathGraves = cfg.getBoolean("gameplay.death-graves", false);
        disableBedExplosion = cfg.getBoolean("gameplay.disable-bed-explosion", false);
        disableCreeperGrief = cfg.getBoolean("gameplay.disable-creeper-grief", false);
        disableCropTrampling = cfg.getBoolean("gameplay.disable-crop-trampling", false);
        disableEndermanGrief = cfg.getBoolean("gameplay.disable-enderman-grief", false);
        disableExplosionBlockDamage = cfg.getBoolean("gameplay.disable-explosion-block-damage", false);
        disableGhastGrief = cfg.getBoolean("gameplay.disable-ghast-grief", false);
        disablePhantoms = cfg.getBoolean("gameplay.disable-phantoms", false);
        Object rawDisWorlds = cfg.get("gameplay.disabled-worlds");
        if (rawDisWorlds instanceof List<?> wl) {
            List<String> cleanWorlds = new ArrayList<>();
            for (Object item : wl) {
                if (item != null && !String.valueOf(item).isBlank()) cleanWorlds.add(String.valueOf(item).trim());
            }
            vanillaPlusDisabledWorlds = List.copyOf(cleanWorlds);
        } else {
            vanillaPlusDisabledWorlds = List.of();
        }
        doubleDoorSync = cfg.getBoolean("gameplay.double-door-sync", true);
        enderChestCommand = cfg.getBoolean("gameplay.ender-chest-command", false);
        enderPearlDamage = cfg.getBoolean("gameplay.ender-pearl-damage", true);
        fastLeafDecay = cfg.getBoolean("gameplay.fast-leaf-decay", false);
        fastVillagerRestock = cfg.getBoolean("gameplay.fast-villager-restock", false);
        graveCompass = cfg.getBoolean("gameplay.grave-compass", false);
        graveExpireMinutes = Math.max(0, cfg.getInt("gameplay.grave-expire-minutes", 0));
        invisibleItemFrames = cfg.getBoolean("gameplay.invisible-item-frames", false);
        leashVillagers = cfg.getBoolean("gameplay.leash-villagers", false);
        lockItemFrames = cfg.getBoolean("gameplay.lock-item-frames", false);
        playerHeadDrops = cfg.getBoolean("gameplay.player-head-drops", true);
        removeAnvilRepairCap = cfg.getBoolean("gameplay.remove-anvil-repair-cap", true);
        rightClickHarvest = cfg.getBoolean("gameplay.right-click-harvest", true);
        silkTouchSpawners = cfg.getBoolean("gameplay.silk-touch-spawners", false);
        sitOnStairs = cfg.getBoolean("gameplay.sit-on-stairs", false);
        sleepPercentage = Math.max(0, Math.min(100, cfg.getInt("gameplay.sleep-percentage", 50)));
        treeTimber = cfg.getBoolean("gameplay.tree-timber", false);
        xpBottling = cfg.getBoolean("gameplay.xp-bottling", false);
        tabPingIndicator = cfg.getBoolean("display.tab-ping-indicator", true);

        // Load Lag Guard
        lagGuardEnabled = cfg.getBoolean("lag-guard.enabled", true);
        lagGuardHopperThrottle = cfg.getBoolean("lag-guard.hopper-throttle", false);
        maxMobsPerChunk = Math.max(8, cfg.getInt("lag-guard.max-mobs-per-chunk", 32));
        lagGuardMobCapCleanup = cfg.getBoolean("lag-guard.mob-cap-cleanup", true);
        lagGuardMsptThreshold = Math.max(25.0, cfg.getDouble("lag-guard.mspt-threshold", 45.0));
        lagGuardRedstoneThrottle = cfg.getBoolean("lag-guard.redstone-throttle", false);
        runawayShieldEnabled = cfg.getBoolean("lag-guard.runaway-shield-enabled", true);
        runawayShieldMaxArrows = Math.max(0, cfg.getInt("lag-guard.runaway-shield-max-arrows", 120));
        runawayShieldMaxItems = Math.max(0, cfg.getInt("lag-guard.runaway-shield-max-items", 250));
        runawayShieldMaxTnt = Math.max(0, cfg.getInt("lag-guard.runaway-shield-max-tnt", 32));
        runawayShieldMaxVehicles = Math.max(0, cfg.getInt("lag-guard.runaway-shield-max-vehicles", 48));

        // Load Logging
        auditEnabled = cfg.getBoolean("logging.audit-enabled", true);
        autoBackupHours = Math.max(0, Math.min(168, cfg.getInt("logging.auto-backup-hours", 0)));
        autoBackupKeep = Math.max(0, Math.min(50, cfg.getInt("logging.auto-backup-keep", 5)));
        auditChatLog = cfg.getBoolean("logging.chat-log", true);
        auditCommandLog = cfg.getBoolean("logging.command-log", true);
        auditPlayerLogs = cfg.getBoolean("logging.player-logs", true);
        logRetentionDays = Math.max(0, cfg.getInt("logging.retention-days", 14));

        // Load Network
        autoUpnp = cfg.getBoolean("network.auto-upnp", false);
        lanBroadcast = cfg.getBoolean("network.lan-broadcast", false);
        metricsBind = cfg.getString("network.metrics-bind", "127.0.0.1").trim();
        metricsEnabled = cfg.getBoolean("network.metrics-enabled", false);
        metricsPort = Math.max(1024, Math.min(65535, cfg.getInt("network.metrics-port", 9100)));
        metricsToken = cfg.getString("network.metrics-token", "").trim();
        lastLoadedConfig = cfg;

        // Load Performance
        adaptiveDistanceEnabled = cfg.getBoolean("performance.adaptive-distance.enabled", true);
        performanceProfile = cfg.getString("performance.profile", "auto").trim().toLowerCase(Locale.ROOT);
        String timing = cfg.getString("performance.chunk-timing", "auto").trim().toLowerCase(Locale.ROOT);
        chunkTimingMode = (timing.equals("on") || timing.equals("off")) ? timing : "auto";
        adaptiveDegradeMspt = Math.max(25.0, Math.min(48.0, cfg.getDouble("performance.adaptive-distance.degrade-mspt", 40.0)));
        adaptiveViewDegradeMspt = Math.max(adaptiveDegradeMspt + 2.0, Math.min(60.0, cfg.getDouble("performance.adaptive-distance.view-degrade-mspt", 47.0)));
        adaptiveRecoverMspt = Math.max(15.0, Math.min(adaptiveDegradeMspt - 5.0, cfg.getDouble("performance.adaptive-distance.recover-mspt", 30.0)));
        adaptiveScaleMobCaps = cfg.getBoolean("performance.adaptive-distance.scale-mob-caps", true);
        adaptiveMobCapFloorPercent = Math.max(25, Math.min(100, cfg.getInt("performance.adaptive-distance.mob-cap-floor-percent", 60)));
        minSimulationDistance = Math.min(32, Math.max(2, cfg.getInt("performance.adaptive-distance.min-simulation-distance", 4)));
        maxSimulationDistance = Math.min(32, Math.max(minSimulationDistance, cfg.getInt("performance.adaptive-distance.max-simulation-distance", 10)));
        minViewDistance = Math.min(32, Math.max(4, cfg.getInt("performance.adaptive-distance.min-view-distance", 6)));
        maxViewDistance = Math.min(32, Math.max(minViewDistance, cfg.getInt("performance.adaptive-distance.max-view-distance", 12)));
        asyncEntityTracking = cfg.getBoolean("performance.async-entity-tracking", true);
        asyncMobSpawning = cfg.getBoolean("performance.async-mob-spawning", true);
        asyncPathfinding = cfg.getBoolean("performance.async-pathfinding", true);
        asyncPlayerSave = cfg.getBoolean("performance.async-player-save", true);
        autoRestartHours = Math.max(0, Math.min(168, cfg.getInt("performance.auto-restart-hours", 0)));
        biomeLightCache = cfg.getBoolean("performance.biome-light-cache", true);
        chunkThreads = Math.max(0, cfg.getInt("performance.chunk-threads", 0));
        dabEnabled = cfg.getBoolean("performance.dab-enabled", true);
        emergencySaveStallMs = Math.max(0L, cfg.getLong("performance.emergency-save-stall-ms", 25000L));
        denseMobAiCapPerChunk = Math.max(4, cfg.getInt("performance.dense-mob-ai-cap-per-chunk", 16));
        entityActivationRange = Math.max(16.0, cfg.getDouble("performance.entity-activation-range", 48.0));
        entityAiOptimizer = cfg.getBoolean("performance.entity-ai-optimizer", true);
        fastBlockEntityIsRemoved = cfg.getBoolean("performance.fast-block-entity-isremoved", true);
        fastDistanceFma = cfg.getBoolean("performance.fast-distance-fma", true);
        fastMathTrig = cfg.getBoolean("performance.fast-math-trig", true);
        fastRandom = cfg.getBoolean("performance.fast-random", true);
        goalSelectorThrottling = cfg.getBoolean("performance.goal-selector-throttling", true);
        optimizePathFollow = cfg.getBoolean("performance.optimize-path-follow", true);
        pathfindingThreads = Math.max(0, cfg.getInt("performance.pathfinding-threads", 0));
        pluginLagAttribution = cfg.getBoolean("performance.plugin-lag-attribution", false);
        sensorThrottling = cfg.getBoolean("performance.sensor-throttling", true);
        simdMapRendering = cfg.getBoolean("performance.simd-map-rendering", true);
        System.setProperty("ikaris.simdMapRendering", Boolean.toString(simdMapRendering));
        skipEmptyEventChecks = cfg.getBoolean("performance.skip-empty-event-checks", true);
        skipUnloadedChunkEdgeChecks = cfg.getBoolean("performance.skip-unloaded-chunk-edge-checks", true);
        stationaryEntitySkip = cfg.getBoolean("performance.stationary-entity-skip", true);
        stuckMobAiBackoff = cfg.getBoolean("performance.stuck-mob-ai-backoff", true);
        tpsDropMonitor = cfg.getBoolean("performance.tps-drop-monitor", true);
        villagerActivationRange = Math.max(8.0, cfg.getDouble("performance.villager-activation-range", 24.0));
        villagerBoxAiPause = cfg.getBoolean("performance.villager-box-ai-pause", true);
        villagerPoiCooldown = cfg.getBoolean("performance.villager-poi-cooldown", true);
        watchdogEnabled = cfg.getBoolean("performance.watchdog-enabled", true);
        watchdogStallMs = Math.max(2000L, cfg.getLong("performance.watchdog-stall-ms", 5000L));
        workerThreads = Math.max(0, cfg.getInt("performance.worker-threads", 0));
        worldSaveSmoothing = cfg.getBoolean("performance.world-save-smoothing", true);

        // Load Security
        connectionThrottlePerIp = cfg.getBoolean("security.connection-throttle-per-ip", false);
        maxConnectionsPerIpPerSec = Math.max(1, Math.min(5, cfg.getInt("security.max-connections-per-ip-per-sec", 1)));
        loadPluginShowWhitelist();
        pluginShowWhitelistEnabled = cfg.getBoolean("security.cmd-whitelist-enabled", true);
        restrictSeedCommand = cfg.getBoolean("security.restrict-seed-command", true);

        // Load Experimental / Plugin-Risk
        experimentalOptimizeNonFlushPackets = cfg.getBoolean("experimental-unsafe.optimize-non-flush-packet-sending", false);
        experimentalParallelWorldTicking = cfg.getBoolean("experimental-unsafe.parallel-world-ticking", false);
        experimentalUnsafeWorldgenRng = cfg.getBoolean("experimental-unsafe.unsafe-worldgen-rng", false);

        // Apply the values just loaded from ikaris.yml. Syncing before this point
        // used stale static defaults and ignored administrator overrides on boot.
        IkarisLeafBridge.syncToLeafConfigs();
        com.ikaris.core.concurrent.IkarisChunkTimings.configure(chunkTimingMode);
        com.ikaris.core.concurrent.IkarisEntityTimings.configure(chunkTimingMode);
        com.ikaris.core.concurrent.IkarisPluginProfiler.setEnabled(pluginLagAttribution);
        com.ikaris.core.network.IkarisMetricsServer.configure(metricsEnabled, metricsBind, metricsPort, metricsToken);
        if (lanBroadcast) {
            int port = 25565;
            try { if (org.bukkit.Bukkit.getPort() > 0) port = org.bukkit.Bukkit.getPort(); } catch (Throwable ignored) {}
            com.ikaris.core.network.IkarisLanBroadcaster.configure(true, com.ikaris.core.network.IkarisNetworkManager.safeMotd(), port);
        } else {
            com.ikaris.core.network.IkarisLanBroadcaster.stop();
        }
    }

    /** Section order in ikaris.yml: A-Z, with the experimental warning block always last. */
    private static final List<String> SECTION_ORDER = List.of(
            "alerts", "display", "gameplay", "lag-guard", "logging", "network", "performance",
            "security", "server-yamls", "world-rules", "experimental-unsafe");

    private static void applyFormat(YamlConfiguration cfg) {
        cfg.options().indent(2);
        cfg.options().width(120);
        cfg.options().setHeader(List.of(
                "==========================================================",
                "  IkarisMC Configuration  (ikaris/ikaris.yml)",
                "  Reload live with: /ikaris reload",
                "  Sync all server YAMLs: /ikaris yaml sync",
                "  Schema migrated automatically via config-version.",
                "",
                "  Sections (A-Z): alerts, display, gameplay, lag-guard,",
                "  logging, network, performance, security, server-yamls,",
                "  world-rules, experimental-unsafe (keep false).",
                "  Keys inside every section are sorted A-Z automatically.",
                "=========================================================="));
    }

    /**
     * Rebuilds the configuration with sections in SECTION_ORDER and keys sorted A-Z inside each,
     * so the saved file is always tidy, even for older files and keys imported from upstream YAML.
     */
    static YamlConfiguration organize(YamlConfiguration source) {
        java.util.TreeMap<String, Object> leaves = new java.util.TreeMap<>();
        for (Map.Entry<String, Object> e : source.getValues(true).entrySet()) {
            if (e.getValue() instanceof org.bukkit.configuration.ConfigurationSection) continue;
            leaves.put(e.getKey(), e.getValue());
        }
        YamlConfiguration out = new YamlConfiguration();
        applyFormat(out);
        out.options().copyDefaults(true);

        if (leaves.containsKey("config-version")) {
            out.set("config-version", leaves.get("config-version"));
        }

        List<String> order = new ArrayList<>(SECTION_ORDER);
        java.util.TreeSet<String> unknown = new java.util.TreeSet<>();
        for (String key : leaves.keySet()) {
            if ("config-version".equals(key)) continue;
            String top = key.contains(".") ? key.substring(0, key.indexOf('.')) : key;
            if (!order.contains(top)) unknown.add(top);
        }
        order.addAll(order.indexOf("experimental-unsafe"), unknown); // unknown sections: A-Z, before experimental

        for (String section : order) {
            boolean any = false;
            for (Map.Entry<String, Object> e : leaves.entrySet()) {
                String key = e.getKey();
                if (key.equals(section) || key.startsWith(section + ".")) {
                    out.set(key, e.getValue());
                    any = true;
                }
            }
            if (!any && (source.isConfigurationSection(section)
                    || section.equals("server-yamls")
                    || section.equals("world-rules"))) {
                out.createSection(section);
            }
        }
        return out;
    }

    private static void applyComments(YamlConfiguration cfg) {
        cfg.setComments("config-version", List.of("Schema version managed automatically by IkarisConfigMigrator. Do not edit."));
        cfg.setComments("alerts", List.of("",
                "==========================================================",
                "  ALERTS & NOTIFICATIONS",
                "  Discord webhooks for TPS drops, memory leaks, high ping, anti-cheat, alts and grief.",
                "=========================================================="));
        cfg.setComments("alerts.alt-account-discord-webhook-url", List.of("Optional separate Discord webhook URL for alt/ban-evader alerts (falls back to discord-webhook-url if blank)."));
        cfg.setComments("alerts.alt-account-discord-alerts", List.of("Alerts Discord when a player joins from the same IP as a banned or anticheat-flagged account."));
        cfg.setComments("alerts.anticheat-discord-webhook-url", List.of("Optional separate Discord webhook URL for GrimAC/Vulcan alerts (falls back to discord-webhook-url if blank)."));
        cfg.setComments("alerts.anticheat-discord-alerts", List.of("Automatically tags and sends a Discord alert when GrimAC or Vulcan flags a player (requires discord-webhook-enabled)."));
        cfg.setComments("alerts.anticheat-min-vl", List.of("Minimum GrimAC/Vulcan violation level before sending a Discord cheater alert."));
        cfg.setComments("alerts.discord-webhook-enabled", List.of("Opt-in: sends async Discord alerts on TPS drops, Watchdog stalls, and LagGuard triggers."));
        cfg.setComments("alerts.discord-webhook-high-ping-alerts", List.of("Opt-in: alerts Discord when average online player ping exceeds discord-webhook-high-ping-ms."));
        cfg.setComments("alerts.discord-webhook-high-ping-ms", List.of("Average ping threshold (ms) for high-ping Discord alerts."));
        cfg.setComments("alerts.discord-webhook-memory-leak-alerts", List.of("Alerts Discord when IkarisMemoryGuard flags a sustained rising post-GC heap baseline (requires discord-webhook-enabled)."));
        cfg.setComments("alerts.discord-webhook-tps-alerts", List.of("Enables Discord alerts when TPS drops below discord-webhook-tps-threshold."));
        cfg.setComments("alerts.discord-webhook-tps-threshold", List.of("TPS threshold below which a Discord TPS-drop alert is sent."));
        cfg.setComments("alerts.discord-webhook-url", List.of("Discord webhook URL (https://discord.com/api/webhooks/...)."));
        cfg.setComments("alerts.emergency-save-discord-webhook-url", List.of("Optional separate Discord webhook URL for pre-crash emergency save alerts (falls back to discord-webhook-url if blank)."));
        cfg.setComments("alerts.grief-warning-discord-webhook-url", List.of("Optional separate Discord webhook URL for new-player grief warnings (falls back to discord-webhook-url if blank)."));
        cfg.setComments("alerts.grief-warning-discord-alerts", List.of("Alerts Discord with coordinates when a new player places TNT bursts, lava, or spawns a Wither."));
        cfg.setComments("alerts.grief-warning-max-playtime-minutes", List.of("Playtime threshold (minutes) below which a player is treated as new for grief warnings."));

        cfg.setComments("display", List.of("",
                "==========================================================",
                "  SERVER DISPLAY",
                "  Tab list and on-screen messages.",
                "=========================================================="));
        cfg.setComments("display.tab-ping-indicator", List.of("Shows color-coded ping in the tab list (auto-disables if TAB or another tab-list plugin is installed)."));

        cfg.setComments("gameplay", List.of("",
                "==========================================================",
                "  GAMEPLAY & QUALITY OF LIFE",
                "  Doors, anvils, spawners, item frames and optional grief protection.",
                "=========================================================="));
        cfg.setComments("gameplay.anvil-color-codes", List.of("Translates & color codes when renaming items in an anvil."));
        cfg.setComments("gameplay.armor-stand-arms", List.of("Newly placed armor stands spawn with arms enabled."));
        cfg.setComments("gameplay.armor-stand-poses", List.of("Bedrock-style posable armor stands: Sneak + Right-Click to cycle all 13 Bedrock poses."));
        cfg.setComments("gameplay.bed-click-resets-phantoms", List.of("Right-clicking a bed in the Overworld resets phantom insomnia timer without sleeping."));
        cfg.setComments("gameplay.colored-signs", List.of("Translates & color codes on signs."));
        cfg.setComments("gameplay.death-coords-message", List.of("Privately whispers exact X, Y, Z & dimension to players when they die."));
        cfg.setComments("gameplay.death-graves", List.of("Stores player death drops safely inside an owner-protected chest grave (overflow drops normally)."));
        cfg.setComments("gameplay.disable-bed-explosion", List.of("Prevents beds from exploding in the Nether and End."));
        cfg.setComments("gameplay.disable-creeper-grief", List.of("Prevents creeper explosions from breaking blocks."));
        cfg.setComments("gameplay.disable-crop-trampling", List.of("Prevents players and mobs from trampling farmland."));
        cfg.setComments("gameplay.disable-enderman-grief", List.of("Prevents endermen from picking up blocks."));
        cfg.setComments("gameplay.disable-explosion-block-damage", List.of("Prevents all explosions from breaking blocks."));
        cfg.setComments("gameplay.disable-ghast-grief", List.of("Prevents ghast fireballs from breaking blocks."));
        cfg.setComments("gameplay.disable-phantoms", List.of("Disables natural phantom spawning."));
        cfg.setComments("gameplay.disabled-worlds", List.of("List of world names where Vanilla+ QoL features are disabled (e.g. [\"world_pvp\"])."));
        cfg.setComments("gameplay.double-door-sync", List.of("Opening/closing one wooden door automatically toggles its paired door."));
        cfg.setComments("gameplay.ender-chest-command", List.of("Opt-in: enables /ikaris ec shortcut (lives under /ikaris so zero EssentialsX conflict)."));
        cfg.setComments("gameplay.ender-pearl-damage", List.of("Set to false to disable damage from ender pearls."));
        cfg.setComments("gameplay.fast-leaf-decay", List.of("Decays detached non-persistent leaves (distance >= 6) shortly after breaking a log."));
        cfg.setComments("gameplay.fast-villager-restock", List.of("Resets villager trade uses immediately when interacted with."));
        cfg.setComments("gameplay.grave-compass", List.of("Gives a compass pointing to your latest death grave on respawn (requires death-graves: true)."));
        cfg.setComments("gameplay.grave-expire-minutes", List.of("Minutes after death before another player may access a grave (0 = never expires)."));
        cfg.setComments("gameplay.invisible-item-frames", List.of("Shift + Right-Click an item frame with Shears to toggle invisibility."));
        cfg.setComments("gameplay.leash-villagers", List.of("Right-Click a villager with a Lead to leash and move them easily."));
        cfg.setComments("gameplay.lock-item-frames", List.of("Shift + Right-Click an item frame with a Stick to lock/unlock rotation and popping."));
        cfg.setComments("gameplay.player-head-drops", List.of("Drops the victim's player head on PvP kills."));
        cfg.setComments("gameplay.remove-anvil-repair-cap", List.of("Removes the vanilla 39-level 'Too Expensive!' anvil limit."));
        cfg.setComments("gameplay.right-click-harvest", List.of("Right-Click mature crops with an empty hand or hoe to harvest and auto-replant."));
        cfg.setComments("gameplay.silk-touch-spawners", List.of("Allows mining mob spawners with Silk Touch."));
        cfg.setComments("gameplay.sit-on-stairs", List.of("Right-Click right-side-up stairs or bottom slabs with an empty hand to sit (also enables /ikaris sit)."));
        cfg.setComments("gameplay.sleep-percentage", List.of("Percent of Overworld players sleeping required to skip night (0 = vanilla, 50 = half)."));
        cfg.setComments("gameplay.tree-timber", List.of("Sneak + break a natural log with an axe to fell up to 64 connected logs (claim-safe BlockBreakEvent check per log)."));
        cfg.setComments("gameplay.xp-bottling", List.of("Sneak + Right-Click an Enchanting Table with a Glass Bottle to store 11 XP."));

        cfg.setComments("lag-guard", List.of("",
                "==========================================================",
                "  LAG GUARD",
                "  Emergency protection that only activates during MSPT spikes.",
                "=========================================================="));
        cfg.setComments("lag-guard.enabled", List.of("Master toggle for emergency spike protection."));
        cfg.setComments("lag-guard.hopper-throttle", List.of("Opt-in: throttles hopper transfers when MSPT exceeds threshold + 10ms (false by default for zero farm nerfs)."));
        cfg.setComments("lag-guard.max-mobs-per-chunk", List.of("Max unnamed, non-persistent mobs per chunk before cleanup triggers above threshold."));
        cfg.setComments("lag-guard.mob-cap-cleanup", List.of("Trims excess unnamed mobs above max-mobs-per-chunk during MSPT spikes."));
        cfg.setComments("lag-guard.mspt-threshold", List.of("MSPT threshold before Lag Guard protections activate."));
        cfg.setComments("lag-guard.redstone-throttle", List.of("Opt-in: cooldowns rapid redstone clocks during MSPT spikes (false by default for zero farm nerfs)."));
        cfg.setComments("lag-guard.runaway-shield-enabled", List.of("Detects extreme single-chunk pile-ups (arrows/TNT/minecarts/items) and trims only that chunk."));
        cfg.setComments("lag-guard.runaway-shield-max-arrows", List.of("Max arrows/projectiles allowed in a single chunk before excess is trimmed (0 disables)."));
        cfg.setComments("lag-guard.runaway-shield-max-items", List.of("Max unnamed dropped item stacks allowed in a single chunk before excess is trimmed (0 disables)."));
        cfg.setComments("lag-guard.runaway-shield-max-tnt", List.of("Max primed TNT entities allowed in a single chunk before excess is trimmed (0 disables)."));
        cfg.setComments("lag-guard.runaway-shield-max-vehicles", List.of("Max empty, unnamed minecarts/boats allowed in a single chunk before excess is trimmed (0 disables)."));

        cfg.setComments("logging", List.of("",
                "==========================================================",
                "  LOGGING & AUDIT",
                "  Chat, command, death, kick and per-player logs with automatic cleanup.",
                "=========================================================="));
        cfg.setComments("logging.audit-enabled", List.of("Master toggle for Ikaris logs (general, players, deaths, kicks, world_save, crash, tps_drop)."));
        cfg.setComments("logging.auto-backup-hours", List.of("Optional scheduled config/player backup interval in hours (0 = off, max 168)."));
        cfg.setComments("logging.auto-backup-keep", List.of("Number of newest backup archives to keep in backups/ (0 = keep all)."));
        cfg.setComments("logging.chat-log", List.of("Logs player chat to logs/chat.log."));
        cfg.setComments("logging.command-log", List.of("Logs player & console commands to logs/commands.log."));
        cfg.setComments("logging.player-logs", List.of("Writes per-player logs in logs/players/<Player>.log and players/players-names.txt."));
        cfg.setComments("logging.retention-days", List.of("Auto-deletes archived .log.gz and old player logs older than N days on boot (0 = keep forever)."));

        cfg.setComments("network", List.of("",
                "==========================================================",
                "  NETWORK, LOCAL HOSTING & METRICS",
                "  UPnP port forwarding and optional Prometheus/JSON monitoring endpoint.",
                "=========================================================="));
        cfg.setComments("network.auto-upnp", List.of("Automatically forwards server-port via UPnP IGDv2/IGDv1 on home routers (auto-skips on VPS/container hosts)."));
        cfg.setComments("network.lan-broadcast", List.of("Opt-in (default false): announces this server to Multiplayer -> LAN Worlds on the same Wi-Fi/hotspot (auto-skips on VPS/container hosts)."));
        cfg.setComments("network.metrics-bind", List.of("Bind address for optional metrics endpoint (keep 127.0.0.1 unless scraping remotely with a token)."));
        cfg.setComments("network.metrics-enabled", List.of("Opt-in (default false): exposes /metrics (Prometheus), /metrics.json, and /health using cached snapshots."));
        cfg.setComments("network.metrics-port", List.of("Port for optional metrics HTTP server (1024-65535, default 9100)."));
        cfg.setComments("network.metrics-token", List.of("Optional Bearer token required for Authorization header on metrics endpoints."));

        cfg.setComments("performance", List.of("",
                "==========================================================",
                "  PERFORMANCE",
                "  Profile, adaptive load governor, threading, mob AI, profiler and watchdog.",
                "=========================================================="));
        cfg.setComments("performance.plugin-lag-attribution", List.of("Opt-in (default false): enables zero-invasive background stack sampling during severe MSPT > 55ms spikes for /ikaris plugins."));
        cfg.setComments("performance.adaptive-distance", List.of("Dynamically scales view & simulation distance during MSPT spikes."));
        cfg.setComments("performance.chunk-timing", List.of("Per-chunk random-tick timing used by /ikaris hotspots (needs patches/0005). auto = sample for 2 minutes after lag or a hotspots request, on = always sample (small CPU cost), off = never. Outside sampling the patch costs one boolean read per chunk tick."));
        cfg.setComments("performance.profile", List.of("Hardware profile: auto | low-end | balanced | high-end | custom. auto picks from CPU quota and max heap. Non-custom profiles apply a tested set of server YAML values ONCE per profile change (a restart is needed for them to load); custom never touches them."));
        cfg.setComments("performance.adaptive-distance.degrade-mspt", List.of("Average MSPT at which simulation distance starts shrinking (lower = reacts earlier; low-end profile uses 35)."));
        cfg.setComments("performance.adaptive-distance.recover-mspt", List.of("Average MSPT below which distances/mob caps are restored step by step after 30s of health."));
        cfg.setComments("performance.adaptive-distance.scale-mob-caps", List.of("While the server is overloaded, temporarily lowers natural mob spawn caps (restored automatically). Never removes existing mobs and never touches spawners or farms' already-spawned mobs."));
        cfg.setComments("performance.adaptive-distance.mob-cap-floor-percent", List.of("Lowest percentage of the normal mob cap used at the highest overload level (25-100)."));
        cfg.setComments("performance.adaptive-distance.view-degrade-mspt", List.of("Average MSPT at which view distance also starts shrinking."));
        cfg.setComments("performance.adaptive-distance.enabled", List.of("Enables adaptive view & simulation distance scaling."));
        cfg.setComments("performance.adaptive-distance.max-simulation-distance", List.of("Maximum simulation distance when TPS is healthy."));
        cfg.setComments("performance.adaptive-distance.max-view-distance", List.of("Maximum view distance when TPS is healthy."));
        cfg.setComments("performance.adaptive-distance.min-simulation-distance", List.of("Minimum simulation distance floor during MSPT spikes."));
        cfg.setComments("performance.adaptive-distance.min-view-distance", List.of("Minimum view distance floor during MSPT spikes."));
        cfg.setComments("performance.async-entity-tracking", List.of("Compatibility placeholder retained for existing configs. Actual entity tracking is controlled by the pinned Leaf build; this overlay does not parallelize Bukkit entity access."));
        cfg.setComments("performance.async-mob-spawning", List.of("Computes mob-cap & spawn-density snapshots off-thread while keeping vanilla farm rates intact."));
        cfg.setComments("performance.async-pathfinding", List.of("Controls Leaf async pathfinding. Its thread count is CPU-budgeted separately from IKARISMC compute pools; disabled automatically on single-vCPU containers."));
        cfg.setComments("performance.async-player-save", List.of("Offloads player .dat NBT compression & writes to ikaris-io-* while server is running."));
        cfg.setComments("performance.auto-restart-hours", List.of("Scheduled auto-restart interval in hours (0 = disabled, max 168 = 7 days) with a 30m BossBar countdown."));
        cfg.setComments("performance.biome-light-cache", List.of("Caches repeated per-tick biome/light lookups."));
        cfg.setComments("performance.dab-enabled", List.of("Dynamic Activation of Brain: keeps mobs <24m at 20 TPS AI and scales distant mob AI ticks."));
        cfg.setComments("performance.emergency-save-stall-ms", List.of("Main-thread stall (ms) before Watchdog triggers an emergency save + Discord alert (0 = disabled)."));
        cfg.setComments("performance.dense-mob-ai-cap-per-chunk", List.of("Excess mobs above this per-chunk count have AI paused when TPS < 18.5 (zero farm nerfs at 18.5-20.0 TPS)."));
        cfg.setComments("performance.entity-activation-range", List.of("Distance (blocks) from nearest player before mob AI pauses (scans every 2s, or 1s when MSPT > 38ms)."));
        cfg.setComments("performance.entity-ai-optimizer", List.of("Enables parallel mob AI pausing for distant, dense, boxed, or stuck mobs."));
        cfg.setComments("performance.fast-block-entity-isremoved", List.of("[Informational: Leaf 26.3 already ships this optimization permanently enabled, so this switch cannot turn it on or off; kept so old configs still load] Uses direct BlockEntity reference for isRemoved() checks in LevelChunk ticking."));
        cfg.setComments("performance.fast-distance-fma", List.of("[Informational: Leaf 26.3 already ships this optimization permanently enabled, so this switch cannot turn it on or off; kept so old configs still load] Uses Math.fma & Math.sqrt in Entity distanceTo/distanceToSqr for faster CPU pipelining."));
        cfg.setComments("performance.fast-math-trig", List.of("Retained for config compatibility; vanilla 65,536-entry Mth trig table is preserved for full accuracy."));
        cfg.setComments("performance.fast-random", List.of("[Informational: Leaf 26.3 already ships this optimization permanently enabled, so this switch cannot turn it on or off; kept so old configs still load] Uses lock-free ThreadLocalRandom for non-seeded visual & AI rolls."));
        cfg.setComments("performance.goal-selector-throttling", List.of("Reduces idle mob GoalSelector re-evaluation frequency without slowing active goals."));
        cfg.setComments("performance.optimize-path-follow", List.of("[Informational: Leaf 26.3 already ships this optimization permanently enabled, so this switch cannot turn it on or off; kept so old configs still load] Avoids BlockPos allocations in PathNavigation#followThePath."));
        cfg.setComments("performance.sensor-throttling", List.of("[Informational: Leaf 26.3 already ships this optimization permanently enabled, so this switch cannot turn it on or off; kept so old configs still load] Spreads Villager & Piglin Brain sensor scans across 4 ticks."));
        cfg.setComments("performance.simd-map-rendering", List.of("Uses an L1-cache O(1) RGB555 lookup table for fast map color matching."));
        cfg.setComments("performance.skip-empty-event-checks", List.of("[Informational: Leaf 26.3 already ships this optimization permanently enabled, so this switch cannot turn it on or off; kept so old configs still load] Skips allocating PreCreatureSpawnEvent & VehicleEntityCollisionEvent when no plugin listens."));
        cfg.setComments("performance.skip-unloaded-chunk-edge-checks", List.of("[Informational: Leaf 26.3 already ships this optimization permanently enabled, so this switch cannot turn it on or off; kept so old configs still load] Skips unloaded-chunk container lookups at chunk borders."));
        cfg.setComments("performance.stationary-entity-skip", List.of("[Informational: Leaf 26.3 already ships this optimization permanently enabled, so this switch cannot turn it on or off; kept so old configs still load] Checks inside-block/collision scans every 4th tick for motionless entities on ground."));
        cfg.setComments("performance.stuck-mob-ai-backoff", List.of("Clears stuck pathfinding when an active mob fails to move across 2 scans (zero farm nerfs)."));
        cfg.setComments("performance.tps-drop-monitor", List.of("Automatically logs top-3 laggiest chunks to logs/tps_drop.log when TPS < 18 or MSPT > 45ms."));
        cfg.setComments("performance.villager-activation-range", List.of("Distance (blocks) before villager AI pauses."));
        cfg.setComments("performance.villager-box-ai-pause", List.of("Pauses pathfinding AI for villagers enclosed in 1x1 trading stalls while keeping trading/restocking active."));
        cfg.setComments("performance.villager-poi-cooldown", List.of("[Informational: Leaf 26.3 already ships this optimization permanently enabled, so this switch cannot turn it on or off; kept so old configs still load] Adds a 3s cooldown after failed villager POI searches in trading halls."));
        cfg.setComments("performance.watchdog-enabled", List.of("Logs main-thread stack dumps to logs/tps_drop.log & logs/crash.log on server stalls."));
        cfg.setComments("performance.watchdog-stall-ms", List.of("Main-thread stall duration (ms) before watchdog triggers."));
        cfg.setComments("performance.chunk-threads", List.of("Chunk-side compute worker count (0 = automatic). Shares the total IKARISMC compute budget with worker threads; on one-compute-thread hosts both lanes share one executor."));
        cfg.setComments("performance.pathfinding-threads", List.of("Leaf async pathfinding thread count (0 = automatic and cgroup-aware). Reserved before IKARISMC worker pools are sized."));
        cfg.setComments("performance.worker-threads", List.of("IKARISMC worker thread count (0 = automatic). Respects cgroup CPU quotas and shares a bounded total compute budget with chunk workers."));
        cfg.setComments("performance.world-save-smoothing", List.of("Pauses background entity/hotspot scans for 1.5s during world saves."));

        cfg.setComments("security", List.of("",
                "==========================================================",
                "  SECURITY",
                "  Command whitelist, connection throttling and seed protection.",
                "=========================================================="));
        cfg.setComments("security.connection-throttle-per-ip", List.of("Opt-in for locally hosted servers: rate-limits rapid login attempts per IP (server-list pings cannot be cancelled through the Bukkit API, so they are not throttled)."));
        cfg.setComments("security.max-connections-per-ip-per-sec", List.of("Max login attempts allowed per IP per second (default 1, clamped 1..5)."));
        cfg.setComments("security.cmd-whitelist-enabled", List.of("Requires BOTH OP and an entry in players/cmd-whitelist.json to see or run /ikaris, /tps, /tpsbar, /threads, /entities, /ram, /uptime, /plugins, /pl, /ver, /version, /about, /timings, /paper, /purpur, /leaf, /spigot, /seed, and namespace prefixes."));
        cfg.setComments("security.restrict-seed-command", List.of("Blocks /seed and /minecraft:seed for non-admin players."));

        cfg.setComments("server-yamls", List.of("",
                "==========================================================",
                "  SERVER YAML MIRROR (DIRECT TWO-WAY ACCESS)",
                "  Every server YAML file (bukkit, commands, config/*, help,",
                "  permissions, pufferfish, purpur, spigot, <world>/paper-world)",
                "  is mirrored here in A-Z order and synced back atomically on",
                "  boot, /ikaris reload, and /ikaris yaml sync.",
                "  (plugins/ is excluded for security and size.)",
                "=========================================================="));

        cfg.setComments("world-rules", List.of("",
                "==========================================================",
                "  WORLD RULES (LEGACY COMPATIBILITY MIRROR)",
                "  Retained for older ikaris.yml files; new server YAMLs are",
                "  mirrored directly under server-yamls.<alias>.* above.",
                "=========================================================="));

        cfg.setComments("experimental-unsafe", List.of(
                "",
                "==========================================================",
                "  WARNING: EXPERIMENTAL / PLUGIN-BREAKING OPTIONS",
                "  Keep ALL options below FALSE for 100% plugin & farm safety.",
                "  Enabling these may break ProtocolLib, GrimAC, Vulcan,",
                "  multi-world plugins, or vanilla worldgen/slime-chunk parity.",
                "=========================================================="
        ));
        cfg.setComments("experimental-unsafe.optimize-non-flush-packet-sending", List.of("Keep false: required for ProtocolLib, GrimAC, and Vulcan packet hooks to work normally."));
        cfg.setComments("experimental-unsafe.parallel-world-ticking", List.of("Keep false: all worlds tick on the main thread (true may break multi-world/economy/anti-cheat plugins)."));
        cfg.setComments("experimental-unsafe.unsafe-worldgen-rng", List.of("Keep false: leaves worldgen & slime-chunk RNG vanilla so existing seeds/farms never shift."));
    }

    // Alerts Getters (A-Z)
    public static int configVersion() { return configVersion; }
    public static boolean altAccountDiscordAlerts() { return altAccountDiscordAlerts; }
    public static String altAccountDiscordWebhookUrl() { return altAccountDiscordWebhookUrl; }
    public static boolean anticheatDiscordAlerts() { return anticheatDiscordAlerts; }
    public static String anticheatDiscordWebhookUrl() { return anticheatDiscordWebhookUrl; }
    public static int anticheatMinVl() { return anticheatMinVl; }
    public static boolean discordWebhookEnabled() { return discordWebhookEnabled; }
    public static boolean discordWebhookHighPingAlerts() { return discordWebhookHighPingAlerts; }
    public static int discordWebhookHighPingMs() { return discordWebhookHighPingMs; }
    public static boolean discordWebhookMemoryLeakAlerts() { return discordWebhookMemoryLeakAlerts; }
    public static boolean discordWebhookTpsAlerts() { return discordWebhookTpsAlerts; }
    public static double discordWebhookTpsThreshold() { return discordWebhookTpsThreshold; }
    public static String discordWebhookUrl() { return discordWebhookUrl; }
    public static String emergencySaveDiscordWebhookUrl() { return emergencySaveDiscordWebhookUrl; }
    public static boolean griefWarningDiscordAlerts() { return griefWarningDiscordAlerts; }
    public static String griefWarningDiscordWebhookUrl() { return griefWarningDiscordWebhookUrl; }
    public static int griefWarningMaxPlaytimeMinutes() { return griefWarningMaxPlaytimeMinutes; }

    // Gameplay Getters (A-Z)
    public static boolean anvilColorCodes() { return anvilColorCodes; }
    public static boolean armorStandArms() { return armorStandArms; }
    public static boolean armorStandPoses() { return armorStandPoses; }
    public static boolean bedClickResetsPhantoms() { return bedClickResetsPhantoms; }
    public static boolean coloredSigns() { return coloredSigns; }
    public static boolean deathCoordsMessage() { return deathCoordsMessage; }
    public static boolean deathGraves() { return deathGraves; }
    public static boolean disableBedExplosion() { return disableBedExplosion; }
    public static boolean disableCreeperGrief() { return disableCreeperGrief; }
    public static boolean disableCropTrampling() { return disableCropTrampling; }
    public static boolean disableEndermanGrief() { return disableEndermanGrief; }
    public static boolean disableExplosionBlockDamage() { return disableExplosionBlockDamage; }
    public static boolean disableGhastGrief() { return disableGhastGrief; }
    public static boolean disablePhantoms() { return disablePhantoms; }
    public static boolean doubleDoorSync() { return doubleDoorSync; }
    public static boolean enderChestCommand() { return enderChestCommand; }
    public static boolean enderPearlDamage() { return enderPearlDamage; }
    public static boolean fastLeafDecay() { return fastLeafDecay; }
    public static boolean fastVillagerRestock() { return fastVillagerRestock; }
    public static boolean graveCompass() { return graveCompass; }
    public static int graveExpireMinutes() { return graveExpireMinutes; }
    public static boolean invisibleItemFrames() { return invisibleItemFrames; }
    public static boolean leashVillagers() { return leashVillagers; }
    public static boolean lockItemFrames() { return lockItemFrames; }
    public static boolean playerHeadDrops() { return playerHeadDrops; }
    public static boolean removeAnvilRepairCap() { return removeAnvilRepairCap; }
    public static boolean rightClickHarvest() { return rightClickHarvest; }
    public static boolean silkTouchSpawners() { return silkTouchSpawners; }
    public static boolean sitOnStairs() { return sitOnStairs; }
    public static int sleepPercentage() { return sleepPercentage; }
    public static boolean tabPingIndicator() { return tabPingIndicator; }
    public static boolean treeTimber() { return treeTimber; }
    public static List<String> vanillaPlusDisabledWorlds() { return vanillaPlusDisabledWorlds; }
    public static boolean xpBottling() { return xpBottling; }

    // Lag Guard Getters (A-Z)
    public static boolean lagGuardEnabled() { return lagGuardEnabled; }
    public static boolean lagGuardHopperThrottle() { return lagGuardHopperThrottle; }
    public static boolean lagGuardMobCapCleanup() { return lagGuardMobCapCleanup; }
    public static double lagGuardMsptThreshold() { return lagGuardMsptThreshold; }
    public static boolean lagGuardRedstoneThrottle() { return lagGuardRedstoneThrottle; }
    public static int maxMobsPerChunk() { return maxMobsPerChunk; }
    public static boolean runawayShieldEnabled() { return runawayShieldEnabled; }
    public static int runawayShieldMaxArrows() { return runawayShieldMaxArrows; }
    public static int runawayShieldMaxItems() { return runawayShieldMaxItems; }
    public static int runawayShieldMaxTnt() { return runawayShieldMaxTnt; }
    public static int runawayShieldMaxVehicles() { return runawayShieldMaxVehicles; }

    // Logging Getters (A-Z)
    public static boolean auditChatLog() { return auditChatLog; }
    public static boolean auditCommandLog() { return auditCommandLog; }
    public static boolean auditEnabled() { return auditEnabled; }
    public static boolean auditPlayerLogs() { return auditPlayerLogs; }
    public static int autoBackupHours() { return autoBackupHours; }
    public static int autoBackupKeep() { return autoBackupKeep; }
    public static int logRetentionDays() { return logRetentionDays; }

    /** Atomically updates multiple keys in ikaris/ikaris.yml and reloads cached values. */
    public static synchronized void applyValues(Map<String, Object> updates) {
        if (updates == null || updates.isEmpty()) return;
        Path target = Path.of("ikaris", "ikaris.yml");
        YamlConfiguration cfg = Files.exists(target) ? YamlConfiguration.loadConfiguration(target.toFile()) : lastLoadedConfig;
        for (Map.Entry<String, Object> e : updates.entrySet()) {
            if (e.getKey() != null && !e.getKey().isBlank()) cfg.set(e.getKey(), e.getValue());
        }
        saveYamlAtomically(cfg, target);
        load();
    }

    /** Reads raw ikaris/ikaris.yml text for redacted diagnostic export (empty if missing). */
    public static String readRawYamlText() {
        Path target = Path.of("ikaris", "ikaris.yml");
        if (!Files.exists(target)) return "";
        try { return Files.readString(target, StandardCharsets.UTF_8); } catch (IOException ignored) { return ""; }
    }

    // Network Getters (A-Z)
    public static boolean autoUpnp() { return autoUpnp; }
    public static boolean lanBroadcast() { return lanBroadcast; }
    public static String metricsBind() { return metricsBind; }
    public static boolean metricsEnabled() { return metricsEnabled; }
    public static int metricsPort() { return metricsPort; }
    public static String metricsToken() { return metricsToken; }
    public static YamlConfiguration rawConfig() { return lastLoadedConfig; }

    // Performance Getters (A-Z)
    public static double adaptiveDegradeMspt() { return adaptiveDegradeMspt; }
    public static boolean adaptiveDistanceEnabled() { return adaptiveDistanceEnabled; }
    public static int adaptiveMobCapFloorPercent() { return adaptiveMobCapFloorPercent; }
    public static double adaptiveRecoverMspt() { return adaptiveRecoverMspt; }
    public static boolean adaptiveScaleMobCaps() { return adaptiveScaleMobCaps; }
    public static double adaptiveViewDegradeMspt() { return adaptiveViewDegradeMspt; }
    public static boolean asyncEntityTracking() { return asyncEntityTracking; }
    public static boolean asyncMobSpawning() { return asyncMobSpawning; }
    public static boolean asyncPathfinding() { return asyncPathfinding; }
    public static boolean asyncPlayerSave() { return asyncPlayerSave; }
    public static int autoRestartHours() { return autoRestartHours; }
    public static boolean biomeLightCache() { return biomeLightCache; }
    public static int chunkThreads() { return chunkThreads; }
    public static String chunkTimingMode() { return chunkTimingMode; }
    public static boolean dabEnabled() { return dabEnabled; }
    public static int denseMobAiCapPerChunk() { return denseMobAiCapPerChunk; }
    public static long emergencySaveStallMs() { return emergencySaveStallMs; }
    public static double entityActivationRange() { return entityActivationRange; }
    public static boolean entityAiOptimizer() { return entityAiOptimizer; }
    public static boolean fastBlockEntityIsRemoved() { return fastBlockEntityIsRemoved; }
    public static boolean fastDistanceFma() { return fastDistanceFma; }
    public static boolean fastMathTrig() { return fastMathTrig; }
    public static boolean fastRandom() { return fastRandom; }
    public static boolean goalSelectorThrottling() { return goalSelectorThrottling; }
    public static int maxSimulationDistance() { return maxSimulationDistance; }
    public static int maxViewDistance() { return maxViewDistance; }
    public static int minSimulationDistance() { return minSimulationDistance; }
    public static int minViewDistance() { return minViewDistance; }
    public static boolean optimizePathFollow() { return optimizePathFollow; }
    public static int pathfindingThreads() { return pathfindingThreads; }
    public static String performanceProfile() { return performanceProfile; }
    public static boolean pluginLagAttribution() { return pluginLagAttribution; }
    public static boolean sensorThrottling() { return sensorThrottling; }
    public static boolean simdMapRendering() { return simdMapRendering; }
    public static boolean skipEmptyEventChecks() { return skipEmptyEventChecks; }
    public static boolean skipUnloadedChunkEdgeChecks() { return skipUnloadedChunkEdgeChecks; }
    public static boolean stationaryEntitySkip() { return stationaryEntitySkip; }
    public static boolean stuckMobAiBackoff() { return stuckMobAiBackoff; }
    public static boolean tpsDropMonitor() { return tpsDropMonitor; }
    public static double villagerActivationRange() { return villagerActivationRange; }
    public static boolean villagerBoxAiPause() { return villagerBoxAiPause; }
    public static boolean villagerPoiCooldown() { return villagerPoiCooldown; }
    public static boolean watchdogEnabled() { return watchdogEnabled; }
    public static long watchdogStallMs() { return watchdogStallMs; }
    public static int workerThreads() { return workerThreads; }
    public static boolean worldSaveSmoothing() { return worldSaveSmoothing; }

    // Security Getters (A-Z)
    public static boolean connectionThrottlePerIp() { return connectionThrottlePerIp; }
    public static boolean isPluginShowWhitelisted(String name, String uuid) {
        if (name != null && pluginShowWhitelist.contains(name.toLowerCase(Locale.ROOT))) return true;
        return uuid != null && pluginShowWhitelist.contains(uuid.toLowerCase(Locale.ROOT));
    }
    public static int maxConnectionsPerIpPerSec() { return maxConnectionsPerIpPerSec; }
    public static boolean pluginShowWhitelistEnabled() { return pluginShowWhitelistEnabled; }
    public static boolean restrictSeedCommand() { return restrictSeedCommand; }

    // Experimental Getters (A-Z)
    public static boolean experimentalOptimizeNonFlushPackets() { return experimentalOptimizeNonFlushPackets; }
    public static boolean experimentalParallelWorldTicking() { return experimentalParallelWorldTicking; }
    public static boolean experimentalUnsafeWorldgenRng() { return experimentalUnsafeWorldgenRng; }


    public static synchronized void loadPluginShowWhitelist() {
        try {
            Files.createDirectories(PLUGIN_WHITELIST_FILE.getParent());
            if (!Files.exists(PLUGIN_WHITELIST_FILE)) {
                writeAtomic(PLUGIN_WHITELIST_FILE, "[]\n");
                pluginShowWhitelist = Set.of();
                return;
            }
            String raw = Files.readString(PLUGIN_WHITELIST_FILE, StandardCharsets.UTF_8).trim();
            Set<String> wl = new LinkedHashSet<>();
            if (raw.startsWith("[") && raw.endsWith("]")) {
                String inner = raw.substring(1, raw.length() - 1).trim();
                if (!inner.isEmpty()) {
                    for (String part : inner.split(",")) {
                        String clean = part.trim();
                        if (clean.startsWith("\"") && clean.endsWith("\"") && clean.length() >= 2) {
                            clean = clean.substring(1, clean.length() - 1)
                                    .replace("\\\"", "\"")
                                    .replace("\\\\", "\\")
                                    .trim();
                        }
                        if (!clean.isEmpty()) wl.add(clean.toLowerCase(Locale.ROOT));
                    }
                }
            }
            pluginShowWhitelist = Set.copyOf(wl);
        } catch (IOException ignored) {}
    }

    public static synchronized boolean addPluginShowWhitelist(String entry) {
        if (entry == null || entry.isBlank()) return false;
        String clean = entry.trim().toLowerCase(Locale.ROOT);
        if (pluginShowWhitelist.contains(clean)) return false;
        Set<String> next = new LinkedHashSet<>(pluginShowWhitelist);
        next.add(clean);
        writePluginShowWhitelist(next);
        return true;
    }

    public static synchronized boolean removePluginShowWhitelist(String entry) {
        if (entry == null || entry.isBlank()) return false;
        String clean = entry.trim().toLowerCase(Locale.ROOT);
        if (!pluginShowWhitelist.contains(clean)) return false;
        Set<String> next = new LinkedHashSet<>(pluginShowWhitelist);
        next.remove(clean);
        writePluginShowWhitelist(next);
        return true;
    }

    public static List<String> listPluginShowWhitelist() {
        List<String> out = new ArrayList<>(pluginShowWhitelist);
        Collections.sort(out);
        return out;
    }

    private static void writePluginShowWhitelist(Set<String> entries) {
        try {
            Files.createDirectories(PLUGIN_WHITELIST_FILE.getParent());
            List<String> sorted = new ArrayList<>(entries);
            Collections.sort(sorted);
            StringBuilder sb = new StringBuilder("[\n");
            for (int i = 0; i < sorted.size(); i++) {
                String escaped = sorted.get(i).replace("\\", "\\\\").replace("\"", "\\\"");
                sb.append("  \"").append(escaped).append("\"");
                if (i + 1 < sorted.size()) sb.append(",");
                sb.append("\n");
            }
            sb.append("]\n");
            writeAtomic(PLUGIN_WHITELIST_FILE, sb.toString());
            pluginShowWhitelist = Set.copyOf(entries);
        } catch (IOException ignored) {}
    }

    private static void saveYamlAtomically(YamlConfiguration cfg, Path target) {
        try {
            if (target.getParent() != null) Files.createDirectories(target.getParent());
            Path tmp = target.resolveSibling(target.getFileName() + ".tmp");
            cfg.save(tmp.toFile());
            moveAtomically(tmp, target);
        } catch (IOException ignored) {}
    }

    private static void writeAtomic(Path target, String content) throws IOException {
        if (target.getParent() != null) Files.createDirectories(target.getParent());
        Path tmp = target.resolveSibling(target.getFileName() + ".tmp");
        Files.writeString(tmp, content, StandardCharsets.UTF_8);
        moveAtomically(tmp, target);
    }

    private static void moveAtomically(Path tmp, Path target) throws IOException {
        try {
            Files.move(tmp, target, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (java.nio.file.AtomicMoveNotSupportedException ex) {
            Files.move(tmp, target, StandardCopyOption.REPLACE_EXISTING);
        }
    }

    private static void writeFeaturesGuide(File dir) {
        try (InputStream in = IkarisConfig.class.getResourceAsStream("/IkarisMC-Features.md")) {
            if (in != null) {
                Files.copy(in, dir.toPath().resolve("IkarisMC-Features.md"), StandardCopyOption.REPLACE_EXISTING);
            }
        } catch (IOException ignored) {}
    }
}
