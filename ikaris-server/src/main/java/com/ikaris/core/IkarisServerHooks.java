package com.ikaris.core;

import com.ikaris.api.HotspotSnapshot;
import com.ikaris.api.IkarisAPI;
import com.ikaris.command.IkarisQolCommands;
import com.ikaris.core.concurrent.IkarisAdaptiveScaler;
import com.ikaris.core.concurrent.IkarisAutoRestart;
import com.ikaris.core.concurrent.IkarisExecutors;
import com.ikaris.core.concurrent.IkarisCpuBudgetManager;
import com.ikaris.core.concurrent.IkarisPerformanceMonitor;
import com.ikaris.core.concurrent.IkarisWatchdog;
import com.ikaris.core.config.IkarisConfig;
import com.ikaris.core.config.IkarisLeafBridge;
import com.ikaris.core.config.IkarisProfiles;
import com.ikaris.core.network.IkarisAntiCheatBridge;
import com.ikaris.core.network.IkarisSecurityMonitor;
import com.ikaris.core.network.IkarisNetworkManager;
import com.ikaris.entity.IkarisEntityManager;
import com.ikaris.entity.IkarisLagGuard;
import com.ikaris.gameplay.IkarisGameplayManager;
import org.bukkit.Bukkit;
import org.bukkit.ChatColor;
import org.bukkit.World;
import org.bukkit.boss.BarColor;
import org.bukkit.boss.BarStyle;
import org.bukkit.boss.BossBar;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerCommandPreprocessEvent;
import org.bukkit.event.player.PlayerCommandSendEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.plugin.Plugin;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Registers IkarisMC's built-in commands (/ikaris, /tps, /tpsbar, /threads, /entities, /creator, /ping, /uptime, /ram)
 * and lifecycle hooks into the patched Leaf server.
 */
public final class IkarisServerHooks implements Listener {
    private static final Logger LOGGER = LoggerFactory.getLogger(IkarisServerHooks.class);
    private static final long START_MS = System.currentTimeMillis();
    private static final Map<UUID, BossBar> TPS_BARS = new ConcurrentHashMap<>();
    private static final Map<UUID, Integer> LAST_TAB_PING = new ConcurrentHashMap<>();
    private static final Set<String> PLUGIN_SHOW_COMMANDS = Set.of(
            "pl", "plugins", "bukkit:pl", "bukkit:plugins",
            "ver", "version", "bukkit:ver", "bukkit:version",
            "about", "bukkit:about", "icanhasbukkit",
            "paper:version", "purpur:version", "leaf:version"
    );
    private static final Set<String> NON_OP_HIDDEN_COMMANDS = Set.of(
            "ikaris", "tps", "tpsbar", "threads", "entities", "ram", "uptime",
            "timings", "paper", "purpur", "leaf", "spigot", "bukkit:help", "bukkit:?",
            "minecraft:help", "minecraft:me", "minecraft:tell", "minecraft:teammsg",
            "minecraft:tm", "minecraft:trigger", "minecraft:w", "minecraft:msg"
    );
    private static final List<String> TPSBAR_OPTIONS = List.of("on", "off");
    private static final IkarisServerHooks LISTENER = new IkarisServerHooks();
    private static volatile boolean commandsRegistered = false;
    private static volatile boolean serverBooted = false;
    private static volatile boolean listenersRegistered = false;
    private static volatile Plugin internalPlugin;
    private static volatile boolean externalTabLogged = false;
    private static final Set<String> EXTERNAL_TAB_PLUGINS = Set.of("tab", "tablist", "animatedtab", "bungeetablistplus", "titlemanager", "nametagedit");

    private IkarisServerHooks() {}

    /**
     * Called by the patched CraftServer constructor after its command infrastructure exists.
     * Reflection keeps this overlay independent of CraftServer implementation details at compile time.
     */
    public static void onCraftServerInit(Object craftServer) {
        if (craftServer == null) {
            LOGGER.warn("CraftServer initialization hook received a null server instance.");
            return;
        }
        try {
            // Sync server.properties <-> bukkit.yml before CraftServer loads dimensions.
            com.ikaris.gameplay.IkarisDimensionManager.loadFromServerProperties();
        } catch (Throwable ignored) {
        }
        try {
            Object commandMap = craftServer.getClass().getMethod("getCommandMap").invoke(craftServer);
            if (commandMap instanceof org.bukkit.command.CommandMap map) {
                registerCommands(map);
            } else {
                LOGGER.warn("Could not register IkarisMC commands: CraftServer.getCommandMap() returned an unsupported value.");
            }
        } catch (ReflectiveOperationException ex) {
            LOGGER.error("Could not access CraftServer command map; IkarisMC commands were not registered.", ex);
        }
    }

    /** Called once the dedicated server has completed its startup initialization. */
    public static synchronized void onServerStarted() {
        if (serverBooted) return;
        serverBooted = true;
        try {
            onServerBoot();
            registerListeners();
            com.ikaris.core.concurrent.IkarisPluginProfiler.refreshPluginPrefixes();
            LOGGER.info("IkarisMC server lifecycle hooks registered.");
        } catch (Throwable error) {
            serverBooted = false;
            LOGGER.error("IkarisMC startup initialization failed.", error);
            throw new IllegalStateException("IkarisMC startup initialization failed", error);
        }
    }

    public static void onServerBoot() {
        IkarisBrand.verifyIntegrity();
        com.ikaris.core.concurrent.IkarisPluginProfiler.captureMainThread(Thread.currentThread());
        IkarisConfig.load();
        com.ikaris.gameplay.IkarisDimensionManager.loadFromServerProperties();
        IkarisProfiles.applyIfNeeded();
        IkarisAuditLogger.initLogFiles();
        IkarisExecutors.init();
        IkarisWatchdog.printBanner();
        IkarisWatchdog.start();
        IkarisPerformanceMonitor.start();
        IkarisNetworkManager.onBootAsync();
        com.ikaris.core.network.IkarisMetricsServer.setDimensionToggleHandler((dim, enabled) -> {
            World.Environment env = "nether".equals(dim) ? World.Environment.NETHER : World.Environment.THE_END;
            return com.ikaris.gameplay.IkarisDimensionManager.setEnabled(env, enabled);
        });
        com.ikaris.core.network.IkarisMetricsServer.setFeatureToggleHandler((key, enabled) -> {
            String cfgKey = switch (key) {
                case "lag-shield" -> "lag-guard.runaway-shield-enabled";
                case "right-click-harvest" -> "gameplay.right-click-harvest";
                case "sit-on-stairs" -> "gameplay.sit-on-stairs";
                case "lock-item-frames" -> "gameplay.lock-item-frames";
                case "leash-villagers" -> "gameplay.leash-villagers";
                case "death-graves" -> "gameplay.death-graves";
                case "armor-stand-poses" -> "gameplay.armor-stand-poses";
                case "tree-timber" -> "gameplay.tree-timber";
                case "fast-leaf-decay" -> "gameplay.fast-leaf-decay";
                case "xp-bottling" -> "gameplay.xp-bottling";
                default -> null;
            };
            if (cfgKey == null) return false;
            Plugin pl = internalPlugin;
            if (pl != null && pl.isEnabled()) {
                Bukkit.getScheduler().runTask(pl, () -> IkarisConfig.applyValues(Map.of(cfgKey, enabled)));
            } else {
                IkarisConfig.applyValues(Map.of(cfgKey, enabled));
            }
            return true;
        });
        com.ikaris.core.network.IkarisMetricsServer.setPlayerKickHandler((name, reason) -> {
            Plugin pl = internalPlugin;
            if (pl == null || !pl.isEnabled()) return false;
            Player target = Bukkit.getPlayerExact(name);
            if (target == null || !target.isOnline()) return false;
            String safeReason = (reason == null || reason.isBlank()) ? "Kicked from IkarisMC dashboard" : reason;
            Bukkit.getScheduler().runTask(pl, () -> {
                if (target.isOnline()) target.kickPlayer(safeReason);
            });
            return true;
        });
        com.ikaris.core.network.IkarisMetricsServer.setLogSupplier(IkarisAuditLogger::recentLines);
        com.ikaris.core.network.IkarisMetricsServer.setRedactedConfigSupplier(IkarisConfig::readRawYamlText);
        com.ikaris.core.network.IkarisMetricsServer.setReportTextSupplier(() -> {
            var tick = com.ikaris.core.concurrent.IkarisTickProfiler.cached();
            var mem = com.ikaris.core.concurrent.IkarisMemoryGuard.snapshot();
            var shield = com.ikaris.entity.IkarisLagShield.snapshot();
            return String.format(java.util.Locale.ROOT,
                    "IkarisMC %s Diagnostic Report\nSmoothness: %d/100 | MSPT avg=%.2f p95=%.2f p99=%.2f jitter=%.2f\nHeap: %d/%d MB (%.1f%%) GC=%.1f%% Status=%s\nLag Shield: %d alerts, %d trimmed, last=%s\nOrphan loader: %s\n",
                    IkarisBrand.VERSION, tick.smoothnessScore(), tick.avgMs(), tick.p95Ms(), tick.p99Ms(), tick.jitterMs(),
                    mem.usedMb(), mem.maxMb(), mem.usedPercent(), mem.gcTimePercent(), mem.status().label(),
                    shield.totalAlerts(), shield.totalTrimmed(), shield.lastAlert(), shield.orphanChunkLoader());
        });
        IkarisAPI.setProvider(new IkarisAPI.Provider() {
            @Override public String version() { return IkarisBrand.VERSION; }
            @Override public String brand() { return IkarisBrand.SERVER_BRAND; }
            @Override public String creator() { return IkarisBrand.creator(); }
            @Override public double peakMspt() { return IkarisPerformanceMonitor.peakMspt(); }
            @Override public String lastHotspot() { return IkarisPerformanceMonitor.lastHotspot(); }
            @Override public int totalTrackedMobs() { return IkarisEntityManager.lastTotalMobs(); }
            @Override public int throttledMobCount() { return IkarisEntityManager.lastThrottledMobs(); }
            @Override public boolean saveSmoothingActive() { return IkarisPerformanceMonitor.isSaveSmoothingActive(); }
            @Override public List<HotspotSnapshot> topHotspots(World world, int limit) {
                return IkarisPerformanceMonitor.snapshotHotspots(world, limit);
            }
            @Override public double msptP95() { return com.ikaris.core.concurrent.IkarisTickProfiler.snapshot().p95Ms(); }
            @Override public double msptP99() { return com.ikaris.core.concurrent.IkarisTickProfiler.snapshot().p99Ms(); }
            @Override public double msptJitter() { return com.ikaris.core.concurrent.IkarisTickProfiler.snapshot().jitterMs(); }
            @Override public int smoothnessScore() { return com.ikaris.core.concurrent.IkarisTickProfiler.snapshot().smoothnessScore(); }
            @Override public double gcTimePercent() { return com.ikaris.core.concurrent.IkarisMemoryGuard.snapshot().gcTimePercent(); }
            @Override public double heapUsedPercent() { return com.ikaris.core.concurrent.IkarisMemoryGuard.snapshot().usedPercent(); }
            @Override public int spikeCount60s() { return com.ikaris.core.concurrent.IkarisTickProfiler.snapshot().spikesOver50Ms(); }
            @Override public boolean burstSmoothingActive() { return com.ikaris.core.concurrent.IkarisBurstGuard.isBurstActive(); }
            @Override public String memoryStatus() { return com.ikaris.core.concurrent.IkarisMemoryGuard.snapshot().status().label(); }
        });
        LOGGER.info("IkarisMC ({}) initialized | {} | Effective CPUs: {} | Workers: {} | ChunkWorkers: {} | LeafPathfinding: {}",
                IkarisBrand.SERVER_BRAND, IkarisBrand.madeBy(), IkarisExecutors.effectiveCpuCount(),
                IkarisExecutors.workerCount(), IkarisExecutors.chunkWorkerCount(),
                IkarisCpuBudgetManager.leafPathfindingThreads());
        if (IkarisProfiles.resolve(IkarisConfig.performanceProfile()) == IkarisProfiles.Tier.LOW_END) {
            IkarisAdaptiveScaler.clampToConfiguredMax();
        }

    }

    private static void scheduleTpsBars(Plugin plugin) {
        Bukkit.getScheduler().runTaskTimer(plugin, () -> {
            try {
                if (TPS_BARS.isEmpty() || internalPlugin == null) return;
                double[] tps = Bukkit.getTPS();
                double curTps = tps.length > 0 ? Math.min(20.0, tps[0]) : 20.0;
                double mspt = Bukkit.getAverageTickTime();
                Runtime rt = Runtime.getRuntime();
                long usedMb = (rt.totalMemory() - rt.freeMemory()) / (1024 * 1024);
                long maxMb = rt.maxMemory() / (1024 * 1024);
                BarColor color = curTps >= 19.0 ? BarColor.GREEN : (curTps >= 16.0 ? BarColor.YELLOW : BarColor.RED);
                String title = String.format("TPS: %.1f | MSPT: %.1f ms | RAM: %d/%d MB", curTps, mspt, usedMb, maxMb);
                double progress = Math.max(0.0, Math.min(1.0, curTps / 20.0));
                for (var entry : TPS_BARS.entrySet()) {
                    Player p = Bukkit.getPlayer(entry.getKey());
                    BossBar bar = entry.getValue();
                    if (p == null || !p.isOnline()) {
                        bar.removeAll();
                        TPS_BARS.remove(entry.getKey());
                        continue;
                    }
                    bar.setTitle(title);
                    bar.setColor(color);
                    bar.setProgress(progress);
                }
            } catch (Throwable t) {
                LOGGER.debug("TPS bar update skipped: {}", t.getMessage());
            }
        }, 20L, 20L);
    }

    public static void registerListeners() {
        if (listenersRegistered) return;
        listenersRegistered = true;
        org.bukkit.plugin.PluginDescriptionFile desc = new org.bukkit.plugin.PluginDescriptionFile(
                "IkarisMC", IkarisBrand.VERSION, "com.ikaris.core.IkarisServerHooks");
        java.util.logging.Logger jul = java.util.logging.Logger.getLogger("IkarisMC");
        Plugin internal = (Plugin) java.lang.reflect.Proxy.newProxyInstance(
                Plugin.class.getClassLoader(),
                new Class<?>[]{Plugin.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "isEnabled" -> true;
                    case "getName", "toString" -> "IkarisMC";
                    case "getDescription", "getPluginMeta" -> desc;
                    case "getLogger" -> jul;
                    case "getServer" -> Bukkit.getServer();
                    case "hashCode" -> System.identityHashCode(proxy);
                    case "equals" -> args != null && args.length == 1 && proxy == args[0];
                    default -> method.getReturnType() == boolean.class ? false
                            : (method.getReturnType() == int.class ? 0 : null);
                });
        registerListeners(internal);
    }

    public static void registerListeners(Plugin plugin) {
        internalPlugin = plugin;
        Bukkit.getPluginManager().registerEvents(LISTENER, plugin);
        IkarisAuditLogger.register(plugin);
        IkarisLagGuard.register(plugin);
        IkarisGameplayManager.register(plugin);
        com.ikaris.gameplay.IkarisVanillaPlus.register(plugin);
        com.ikaris.gameplay.IkarisDimensionManager.register(plugin);
        IkarisNetworkManager.register(plugin);
        IkarisAntiCheatBridge.register(plugin);
        IkarisSecurityMonitor.register(plugin);
        Bukkit.getPluginManager().registerEvents(new IkarisEntityManager.Recovery(), plugin);
        scheduleTpsBars(plugin);
        IkarisAutoRestart.start(plugin);
        Bukkit.getScheduler().runTask(plugin, IkarisLeafBridge::importMissingDefaultsFromServerYamls);
        Bukkit.getScheduler().runTaskTimer(plugin, () -> {
            boolean doTab = IkarisConfig.tabPingIndicator() && !hasExternalTabPlugin();
            for (Player p : Bukkit.getOnlinePlayers()) {
                if (p == null || !p.isOnline()) continue;
                com.ikaris.core.network.IkarisPingMonitor.record(p.getUniqueId(), Math.max(0, p.getPing()));
                if (doTab) {
                    updateTabPing(p);
                }
            }
        }, 40L, 40L);
    }

    private static volatile boolean externalTabCached = false;
    private static volatile long externalTabNextCheckMs = 0L;

    private static boolean hasExternalTabPlugin() {
        long now = System.currentTimeMillis();
        if (now < externalTabNextCheckMs) return externalTabCached;
        externalTabNextCheckMs = now + 30_000L;
        for (Plugin pl : Bukkit.getPluginManager().getPlugins()) {
            if (pl.isEnabled() && EXTERNAL_TAB_PLUGINS.contains(pl.getName().toLowerCase(java.util.Locale.ROOT))) {
                if (!externalTabLogged) {
                    externalTabLogged = true;
                    LOGGER.info("External tab plugin '{}' detected; disabling built-in IkarisMC tab ping indicator.", pl.getName());
                }
                externalTabCached = true;
                return true;
            }
        }
        externalTabCached = false;
        return false;
    }

    private static int bucket(int ping) {
        return ping <= 60 ? 0 : (ping <= 150 ? 1 : 2);
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onPlayerQuitCleanup(org.bukkit.event.player.PlayerQuitEvent event) {
        UUID id = event.getPlayer().getUniqueId();
        LAST_TAB_PING.remove(id);
        com.ikaris.core.network.IkarisPingMonitor.remove(id);
        BossBar bar = TPS_BARS.remove(id);
        if (bar != null) bar.removeAll();
    }

    private static void updateTabPing(Player p) {
        if (p == null || !p.isOnline()) return;
        int ping = Math.max(0, p.getPing());
        // Avoid re-broadcasting the tab entry to every player for tiny ping jitter.
        Integer last = LAST_TAB_PING.get(p.getUniqueId());
        if (last != null && Math.abs(last - ping) < 15 && bucket(last) == bucket(ping)) return;
        LAST_TAB_PING.put(p.getUniqueId(), ping);
        String color = ping <= 60 ? "\u00A7a" : (ping <= 150 ? "\u00A7e" : "\u00A7c");
        String current = p.getPlayerListName();
        if (current == null || current.isEmpty()) current = p.getName();
        String base = current.replaceFirst("\\s*\u00A78\\[\u00A7[aec]\\d+ms\u00A78\\]$", "");
        String updated = base + " \u00A78[" + color + ping + "ms\u00A78]";
        if (!updated.equals(current)) {
            p.setPlayerListName(updated);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onPlayerJoinTabPing(PlayerJoinEvent event) {
        com.ikaris.core.concurrent.IkarisNmsHooks.onBurstSignal(com.ikaris.core.concurrent.IkarisNmsHooks.BurstKind.JOIN);
        if (!IkarisConfig.tabPingIndicator() || hasExternalTabPlugin() || internalPlugin == null) return;
        Player p = event.getPlayer();
        Bukkit.getScheduler().runTaskLater(internalPlugin, () -> {
            if (IkarisConfig.tabPingIndicator() && !hasExternalTabPlugin()) {
                updateTabPing(p);
            }
        }, 10L);
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onPlayerTeleportBurst(org.bukkit.event.player.PlayerTeleportEvent event) {
        com.ikaris.core.concurrent.IkarisNmsHooks.onBurstSignal(com.ikaris.core.concurrent.IkarisNmsHooks.BurstKind.TELEPORT);
    }

    private static boolean isAdmin(CommandSender sender, String extraPerm) {
        return sender.isOp() || sender.hasPermission("ikaris.admin") || sender.hasPermission(extraPerm);
    }

    private static boolean isNamespaceBlocked(String lowerCmd) {
        return lowerCmd.startsWith("bukkit:") || lowerCmd.startsWith("spigot:")
                || lowerCmd.startsWith("paper:") || lowerCmd.startsWith("purpur:")
                || lowerCmd.startsWith("leaf:") || lowerCmd.startsWith("ikaris:");
    }

    private static boolean isRestrictedUnusedCommand(String lowerCmd) {
        return PLUGIN_SHOW_COMMANDS.contains(lowerCmd)
                || NON_OP_HIDDEN_COMMANDS.contains(lowerCmd)
                || isNamespaceBlocked(lowerCmd);
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onAdminOnlyCommand(PlayerCommandPreprocessEvent event) {
        Player player = event.getPlayer();
        String msg = event.getMessage().trim().toLowerCase();
        String cmd = msg.startsWith("/") ? msg.substring(1).split("\\s+")[0] : "";
        boolean whitelistedOp = canShowPlugins(player);

        if (IkarisConfig.restrictSeedCommand() && ("seed".equals(cmd) || "minecraft:seed".equals(cmd))) {
            if (!whitelistedOp && !isAdmin(player, "ikaris.seed")) {
                event.setCancelled(true);
                player.sendMessage(ChatColor.RED + "No permission.");
                return;
            }
            if (IkarisConfig.pluginShowWhitelistEnabled() && !whitelistedOp) {
                event.setCancelled(true);
                player.sendMessage(ChatColor.RED + "No permission.");
                return;
            }
        }
        if (IkarisConfig.pluginShowWhitelistEnabled() && isRestrictedUnusedCommand(cmd) && !whitelistedOp) {
            event.setCancelled(true);
            player.sendMessage(ChatColor.RED + "No permission.");
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onCommandSend(PlayerCommandSendEvent event) {
        Player player = event.getPlayer();
        boolean whitelistedOp = canShowPlugins(player);
        if (IkarisConfig.pluginShowWhitelistEnabled() && whitelistedOp) {
            return;
        }
        if (!IkarisConfig.pluginShowWhitelistEnabled() && player.isOp()) {
            return;
        }

        if (IkarisConfig.restrictSeedCommand()) {
            event.getCommands().remove("seed");
            event.getCommands().remove("minecraft:seed");
        }
        event.getCommands().removeIf(cmd -> isRestrictedUnusedCommand(cmd.toLowerCase()));
    }

    private static boolean canShowPlugins(Player player) {
        return player.isOp()
                && IkarisConfig.isPluginShowWhitelisted(player.getName(), player.getUniqueId().toString());
    }

    /** Internal lifecycle plugin handle for scheduling Bukkit-safe callbacks. */
    public static Plugin internalPlugin() {
        return internalPlugin;
    }

    public static void onServerTick() {
        com.ikaris.core.concurrent.IkarisTickBudget.onTick();
        long tickNo = com.ikaris.core.concurrent.IkarisTickBudget.tickNumber();
        if (tickNo % 100L == 0L) {
            // Pull exact per-tick CPU durations (Paper/Leaf 5-second window = 100 ticks at 20 TPS),
            // NOT tick-to-tick sleep intervals (which are always 50.0 ms on a healthy 20 TPS server).
            com.ikaris.core.concurrent.IkarisTickProfiler.recordBatchNanos(Bukkit.getTickTimes());
        }
        if (tickNo % 20L == 0L) {
            com.ikaris.core.concurrent.IkarisTickProfiler.updateLiveAvgMspt(Bukkit.getAverageTickTime());
        }
        IkarisWatchdog.beat();
        // Phase-staggered 1s housekeeping slots: no two subsystems share the same tick.
        if (com.ikaris.core.concurrent.IkarisTickBudget.shouldRunPhase(20, com.ikaris.core.concurrent.IkarisTickBudget.PHASE_TIMINGS)) {
            com.ikaris.core.concurrent.IkarisChunkTimings.tick();
            com.ikaris.core.concurrent.IkarisEntityTimings.tick();
        }
        if (com.ikaris.core.concurrent.IkarisTickBudget.shouldRunPhase(40, com.ikaris.core.concurrent.IkarisTickBudget.PHASE_MEMORY)) {
            com.ikaris.core.concurrent.IkarisMemoryGuard.sample();
        }
        if (com.ikaris.core.concurrent.IkarisTickBudget.shouldRunPhase(20, com.ikaris.core.concurrent.IkarisTickBudget.PHASE_BURST)) {
            int chunks = 0;
            for (World w : Bukkit.getWorlds()) chunks += w.getChunkCount();
            com.ikaris.core.concurrent.IkarisBurstGuard.sampleChunks(chunks);
        }
        if (com.ikaris.core.concurrent.IkarisTickBudget.shouldRunPhase(20, com.ikaris.core.concurrent.IkarisTickBudget.PHASE_PERF_HOUSEKEEPING)) {
            com.ikaris.core.concurrent.IkarisTickProfiler.Snapshot snap = com.ikaris.core.concurrent.IkarisTickProfiler.cached();
            double[] tpsArr = Bukkit.getTPS();
            double curTps = tpsArr.length > 0 ? Math.min(20.0D, tpsArr[0]) : 20.0D;
            double avgMspt = Bukkit.getAverageTickTime();
            int chunksNow = 0;
            int entitiesNow = 0;
            for (World w : Bukkit.getWorlds()) {
                chunksNow += w.getChunkCount();
                entitiesNow += w.getEntityCount();
            }
            com.ikaris.core.network.IkarisMetricsServer.updateCachedWorldStats(
                    curTps, avgMspt, Bukkit.getOnlinePlayers().size(), chunksNow, entitiesNow);
            boolean dashHealthy = curTps >= 19.0D && avgMspt < 35.0D;
            String dashHotspot = dashHealthy ? "None (healthy)" : IkarisPerformanceMonitor.lastHotspot();
            var shieldSnap = com.ikaris.entity.IkarisLagShield.snapshot();
            List<com.ikaris.core.network.IkarisMetricsServer.PlayerEntry> pEntries = new ArrayList<>();
            int pCap = 0;
            for (Player pl : Bukkit.getOnlinePlayers()) {
                if (pl == null || !pl.isOnline()) continue;
                pEntries.add(new com.ikaris.core.network.IkarisMetricsServer.PlayerEntry(pl.getName(), Math.max(0, pl.getPing())));
                if (++pCap >= 50) break;
            }
            com.ikaris.core.network.IkarisMetricsServer.updateCachedDashboardContext(
                    dashHotspot,
                    com.ikaris.gameplay.IkarisDimensionManager.allowNether(),
                    com.ikaris.gameplay.IkarisDimensionManager.allowEnd(),
                    shieldSnap.totalAlerts(),
                    shieldSnap.totalTrimmed(),
                    shieldSnap.lastAlert(),
                    pEntries);
            java.util.Map<String, Boolean> featStates = new java.util.LinkedHashMap<>();
            featStates.put("lag-shield", IkarisConfig.runawayShieldEnabled());
            featStates.put("right-click-harvest", IkarisConfig.rightClickHarvest());
            featStates.put("sit-on-stairs", IkarisConfig.sitOnStairs());
            featStates.put("lock-item-frames", IkarisConfig.lockItemFrames());
            featStates.put("leash-villagers", IkarisConfig.leashVillagers());
            featStates.put("death-graves", IkarisConfig.deathGraves());
            featStates.put("armor-stand-poses", IkarisConfig.armorStandPoses());
            featStates.put("tree-timber", IkarisConfig.treeTimber());
            featStates.put("fast-leaf-decay", IkarisConfig.fastLeafDecay());
            featStates.put("xp-bottling", IkarisConfig.xpBottling());
            com.ikaris.core.network.IkarisMetricsServer.updateCachedFeatureStates(featStates);
            int bkHours = IkarisConfig.autoBackupHours();
            if (bkHours > 0) {
                long nowMs = System.currentTimeMillis();
                long intervalMs = bkHours * 3_600_000L;
                if (lastAutoBackupMs == 0L) lastAutoBackupMs = nowMs;
                else if ((nowMs - lastAutoBackupMs) >= intervalMs) {
                    lastAutoBackupMs = nowMs;
                    IkarisQolCommands.triggerScheduledBackup();
                }
            }
            com.ikaris.core.network.IkarisChunkPacer.updateFromLive(
                    IkarisProfiles.resolve(IkarisConfig.performanceProfile()), avgMspt);
            if (snap.samples() > 0) {
                com.ikaris.core.concurrent.IkarisEntityBudget.update(
                        Math.max(snap.p95Ms(), avgMspt), snap.jitterMs(), com.ikaris.core.concurrent.IkarisBurstGuard.isBurstActive());
            }
            // Opt-in richer Discord alerts (memory leak suspect & sustained high ping/jitter)
            if (IkarisConfig.discordWebhookEnabled() && IkarisConfig.discordWebhookMemoryLeakAlerts()) {
                var mem = com.ikaris.core.concurrent.IkarisMemoryGuard.snapshot();
                if (mem.status() == com.ikaris.core.concurrent.IkarisMemoryGuard.Status.LEAK_SUSPECT) {
                    com.ikaris.core.network.IkarisDiscordAlerts.send("memory_leak", "IkarisMC Memory Leak Suspect",
                            String.format("Heap: %d/%d MB (%.0f%%) | GC: %.1f%% | Rising baseline streak: %d",
                                    mem.usedMb(), mem.maxMb(), mem.usedPercent(), mem.gcTimePercent(), mem.risingBaselineStreak()),
                            0xE67E22);
                }
            }
            if (IkarisConfig.discordWebhookEnabled() && IkarisConfig.discordWebhookHighPingAlerts()) {
                var ping = com.ikaris.core.network.IkarisPingMonitor.globalSnapshot(avgMspt);
                if (ping.players() > 0 && ping.avgMs() >= IkarisConfig.discordWebhookHighPingMs()) {
                    if (++highPingStreak >= 3) {
                        com.ikaris.core.network.IkarisDiscordAlerts.send("high_ping", "IkarisMC Sustained High Ping Alert",
                                String.format("Players: %d | Avg: %.0fms | p95: %dms | Jitter: %.1fms | MSPT: %.1fms | %s",
                                        ping.players(), ping.avgMs(), ping.p95Ms(), ping.avgJitterMs(), avgMspt, ping.diagnosis()),
                                0xF1C40F);
                    }
                } else {
                    highPingStreak = 0;
                }
            } else {
                highPingStreak = 0;
            }
        }
        IkarisPerformanceMonitor.onTick();
        IkarisEntityManager.tick();
        IkarisLagGuard.tick();
        com.ikaris.entity.IkarisLagShield.tick();
        IkarisAdaptiveScaler.tick();
    }

    private static int highPingStreak = 0;
    private static long lastAutoBackupMs = 0L;

    public static long uptimeMs() {
        return Math.max(0L, System.currentTimeMillis() - START_MS);
    }

    public static void onServerShutdown() {
        IkarisIdentity.printShutdownBanner();
        highPingStreak = 0;
        lastAutoBackupMs = 0L;
        try {
            IkarisAdaptiveScaler.shutdown(); // never leave a temporarily lowered mob cap behind
        } catch (Throwable ignored) {
        }
        for (BossBar bar : TPS_BARS.values()) bar.removeAll();
        TPS_BARS.clear();
        IkarisAutoRestart.clearBar();
        IkarisNetworkManager.onShutdown();
        com.ikaris.core.network.IkarisMetricsServer.clearHandlers();
        com.ikaris.core.network.IkarisMetricsServer.clearHistory();
        com.ikaris.core.network.IkarisMetricsServer.stop();
        com.ikaris.core.network.IkarisChunkPacer.reset();
        com.ikaris.core.concurrent.IkarisPluginProfiler.shutdown();
        IkarisWatchdog.stop();
        IkarisEntityManager.clear();
        IkarisLagGuard.clear();
        com.ikaris.entity.IkarisLagShield.clear();
        com.ikaris.gameplay.IkarisVanillaPlus.clear();
        com.ikaris.gameplay.IkarisDimensionManager.clear();
        com.ikaris.core.concurrent.IkarisEntityTimings.clear();
        com.ikaris.core.concurrent.IkarisEntityBudget.reset();
        com.ikaris.core.concurrent.IkarisTickProfiler.reset();
        com.ikaris.core.concurrent.IkarisTickBudget.reset();
        com.ikaris.core.concurrent.IkarisMemoryGuard.reset();
        com.ikaris.core.concurrent.IkarisBurstGuard.reset();
        com.ikaris.core.network.IkarisPingMonitor.clear();
        IkarisAuditLogger.shutdown();
        IkarisExecutors.shutdown();
    }

    public static void registerCommands(org.bukkit.command.CommandMap map) {
        Command tpsCmd = new Command("tps") {
            @Override
            public boolean execute(CommandSender sender, String label, String[] args) {
                if (!isAdmin(sender, "ikaris.tps")) {
                    sender.sendMessage(ChatColor.RED + "No permission.");
                    return true;
                }
                double[] tps = Bukkit.getTPS();
                double t1 = tps.length > 0 ? Math.min(20.0, tps[0]) : 20.0;
                double t5 = tps.length > 1 ? Math.min(20.0, tps[1]) : 20.0;
                double t15 = tps.length > 2 ? Math.min(20.0, tps[2]) : 20.0;
                int chunks = 0;
                int entities = 0;
                for (World w : Bukkit.getWorlds()) {
                    chunks += w.getChunkCount();
                    entities += w.getEntityCount();
                }
                String cause = IkarisPerformanceMonitor.diagnoseBottleneck();
                boolean healthy = "Healthy".equals(cause) && t1 >= 19.5;
                String reason = healthy ? "Healthy" : cause;
                if (!healthy && !"None".equals(IkarisPerformanceMonitor.lastHotspot())) {
                    reason += " (Hotspot: " + IkarisPerformanceMonitor.lastHotspot() + ")";
                }
                ChatColor reasonColor = healthy ? ChatColor.GREEN : ChatColor.RED;
                sender.sendMessage(ChatColor.AQUA + String.format(
                        "TPS (1m, 5m, 15m): %.2f, %.2f, %.2f", t1, t5, t15));
                sender.sendMessage(ChatColor.GRAY + String.format(
                        "Chunks Loaded: %d | Loaded Entities: %d", chunks, entities));
                sender.sendMessage(ChatColor.GRAY + "Reason: " + reasonColor + reason);
                return true;
            }
        };
        tpsCmd.setPermission("ikaris.admin");
        map.register("ikaris", tpsCmd);
        map.getKnownCommands().put("tps", tpsCmd);

        Command seedCmd = map.getCommand("seed");
        if (seedCmd != null) seedCmd.setPermission("ikaris.admin");

        if (commandsRegistered) return;
        commandsRegistered = true;

        Command creatorCmd = new Command("creator") {
            @Override
            public boolean execute(CommandSender sender, String label, String[] args) {
                sender.sendMessage(ChatColor.AQUA + IkarisBrand.SERVER_BRAND + " " + ChatColor.GOLD + IkarisBrand.madeBy());
                return true;
            }
        };
        creatorCmd.setAliases(List.of("creators"));
        map.register("ikaris", creatorCmd);

        map.register("ikaris", new Command("threads") {
            @Override
            public boolean execute(CommandSender sender, String label, String[] args) {
                sender.sendMessage(ChatColor.AQUA + String.format(
                        "IkarisMC Multithreading | CPUs: %d | Workers: %d (tasks %d) | Chunk: %d (tasks %d) | Compute queue: %d | Done: %d | Rejected: %d/%d | Budget: %d%% | Background: %s | IO: %d/64",
                        IkarisExecutors.effectiveCpuCount(), IkarisExecutors.workerCount(), IkarisExecutors.activeWorkerTasks(),
                        IkarisExecutors.chunkWorkerCount(), IkarisExecutors.activeChunkTasks(), IkarisExecutors.computeQueueSize(),
                        IkarisExecutors.completedComputeCount(), IkarisExecutors.rejectedComputeCount(), IkarisExecutors.rejectedIoCount(),
                        com.ikaris.core.concurrent.IkarisTickBudget.scalePercent(),
                        IkarisExecutors.isBackgroundThrottled() ? "PAUSED" : "ACTIVE", IkarisExecutors.ioQueueSize()));
                return true;
            }
        });

        map.register("ikaris", new Command("ping") {
            @Override
            public boolean execute(CommandSender sender, String label, String[] args) {
                if (sender instanceof Player p) {
                    sender.sendMessage(ChatColor.GREEN + "Ping: " + p.getPing() + " ms");
                } else {
                    sender.sendMessage("Console ping: 0 ms");
                }
                return true;
            }
        });

        map.register("ikaris", new Command("uptime") {
            @Override
            public boolean execute(CommandSender sender, String label, String[] args) {
                long sec = Math.max(0L, (System.currentTimeMillis() - START_MS) / 1000L);
                long h = sec / 3600, m = (sec % 3600) / 60, s = sec % 60;
                sender.sendMessage(ChatColor.AQUA + String.format("Uptime: %dh %dm %ds", h, m, s));
                return true;
            }
        });

        map.register("ikaris", new Command("ram") {
            @Override
            public boolean execute(CommandSender sender, String label, String[] args) {
                Runtime rt = Runtime.getRuntime();
                long used = (rt.totalMemory() - rt.freeMemory()) / (1024 * 1024);
                long total = rt.totalMemory() / (1024 * 1024);
                long max = rt.maxMemory() / (1024 * 1024);
                sender.sendMessage(ChatColor.AQUA + String.format("RAM: %d MB used / %d MB allocated / %d MB max", used, total, max));
                return true;
            }
        });

        IkarisEntityManager.registerCommand(map);
        IkarisQolCommands.register(map);

        Command tpsBarCmd = new Command("tpsbar") {
            @Override
            public boolean execute(CommandSender sender, String label, String[] args) {
                if (!isAdmin(sender, "ikaris.tpsbar")) {
                    sender.sendMessage(ChatColor.RED + "No permission.");
                    return true;
                }
                if (!(sender instanceof Player p)) return true;
                String mode = args.length > 0 ? args[0].toLowerCase() : "toggle";
                if ("off".equals(mode)) {
                    BossBar existing = TPS_BARS.remove(p.getUniqueId());
                    if (existing != null) existing.removeAll();
                    p.sendMessage(ChatColor.YELLOW + "TPS bar disabled.");
                    return true;
                }
                if ("on".equals(mode)) {
                    if (!TPS_BARS.containsKey(p.getUniqueId())) {
                        BossBar bar = Bukkit.createBossBar("TPS: 20.0 | MSPT: 0.0 ms", BarColor.GREEN, BarStyle.SOLID);
                        bar.addPlayer(p);
                        TPS_BARS.put(p.getUniqueId(), bar);
                    }
                    p.sendMessage(ChatColor.GREEN + "TPS bar enabled.");
                    return true;
                }
                BossBar existing = TPS_BARS.remove(p.getUniqueId());
                if (existing != null) {
                    existing.removeAll();
                    p.sendMessage(ChatColor.YELLOW + "TPS bar disabled.");
                } else {
                    BossBar bar = Bukkit.createBossBar("TPS: 20.0 | MSPT: 0.0 ms", BarColor.GREEN, BarStyle.SOLID);
                    bar.addPlayer(p);
                    TPS_BARS.put(p.getUniqueId(), bar);
                    p.sendMessage(ChatColor.GREEN + "TPS bar enabled.");
                }
                return true;
            }

            @Override
            public List<String> tabComplete(CommandSender sender, String alias, String[] args) {
                if (!isAdmin(sender, "ikaris.tpsbar")) return List.of();
                if (args.length == 1) {
                    String prefix = args[0].toLowerCase();
                    List<String> out = new ArrayList<>();
                    for (String opt : TPSBAR_OPTIONS) {
                        if (opt.startsWith(prefix)) out.add(opt);
                    }
                    return out;
                }
                return List.of();
            }
        };
        tpsBarCmd.setPermission("ikaris.admin");
        map.register("ikaris", tpsBarCmd);
    }
}
