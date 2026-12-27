package com.ikaris.command;

import com.ikaris.core.concurrent.IkarisExecutors;
import com.ikaris.core.concurrent.IkarisPerformanceMonitor;
import com.ikaris.core.IkarisServerHooks;
import com.ikaris.core.config.IkarisConfig;
import com.ikaris.core.network.IkarisNetworkManager;
import com.ikaris.entity.IkarisEntityManager;
import org.bukkit.Bukkit;
import org.bukkit.ChatColor;
import org.bukkit.World;
import org.bukkit.command.Command;
import org.bukkit.command.CommandMap;
import org.bukkit.command.CommandSender;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/**
 * Registers IkarisMC's core management command (/ikaris reload|report|hotspots|backup) with tab-completion.
 */
public final class IkarisQolCommands {

    private static final List<String> SUBCOMMANDS = List.of("about", "backup", "bench", "cmdwhitelist", "dashboard", "dimension", "doctor", "ec", "grave", "help", "host", "hotspots", "perf", "phases", "ping", "playit", "plugins", "reload", "report", "setup", "sit", "tune", "worlds", "yaml");
    private static final List<String> HELP_SECTIONS = List.of("alerts", "display", "gameplay", "lag-guard", "logging", "network", "performance", "security", "server-yamls", "world-rules", "experimental-unsafe");
    private static final AtomicBoolean BACKUP_RUNNING = new AtomicBoolean(false);
    private static final DateTimeFormatter BACKUP_TS = DateTimeFormatter.ofPattern("yyyy-MM-dd_HH-mm-ss");

    private IkarisQolCommands() {}

    /** Runs an automatic scheduled backup in the background (called from IkarisServerHooks). */
    public static void triggerScheduledBackup() {
        if (!BACKUP_RUNNING.compareAndSet(false, true)) return;
        IkarisExecutors.runIo(() -> runBackupAsync(null)).whenComplete((ignored, failure) -> {
            if (failure != null) BACKUP_RUNNING.set(false);
        });
    }

    public static void register(CommandMap map) {
        Command ikarisCmd = new Command("ikaris") {
            @Override
            public boolean execute(CommandSender sender, String label, String[] args) {
                if (!sender.hasPermission("ikaris.admin") && !sender.isOp()) {
                    sender.sendMessage(ChatColor.RED + "No permission.");
                    return true;
                }
                if (args.length > 0 && (args[0].equalsIgnoreCase("about") || args[0].equalsIgnoreCase("info") || args[0].equalsIgnoreCase("brand"))) {
                    com.ikaris.core.IkarisIdentity.sendAboutCard(sender);
                    return true;
                }
                if (args.length > 0 && args[0].equalsIgnoreCase("bench")) {
                    IkarisDiagnostics.runBenchmarkAsync(sender);
                    return true;
                }
                if (args.length > 0 && args[0].equalsIgnoreCase("dashboard")) {
                    IkarisDiagnostics.sendDashboardInfo(sender);
                    return true;
                }
                if (args.length > 0 && args[0].equalsIgnoreCase("ec")) {
                    com.ikaris.gameplay.IkarisVanillaPlus.handleEnderChestCommand(sender);
                    return true;
                }
                if (args.length > 0 && args[0].equalsIgnoreCase("grave")) {
                    com.ikaris.gameplay.IkarisVanillaPlus.handleGraveCommand(sender);
                    return true;
                }
                if (args.length > 0 && args[0].equalsIgnoreCase("setup")) {
                    IkarisDiagnostics.handleSetup(sender, args);
                    return true;
                }
                if (args.length > 0 && args[0].equalsIgnoreCase("sit")) {
                    com.ikaris.gameplay.IkarisVanillaPlus.handleSitCommand(sender);
                    return true;
                }
                if (args.length > 0 && args[0].equalsIgnoreCase("worlds")) {
                    IkarisDiagnostics.sendWorldsSummary(sender);
                    return true;
                }
                if (args.length > 0 && (args[0].equalsIgnoreCase("dimension") || args[0].equalsIgnoreCase("dim"))) {
                    com.ikaris.gameplay.IkarisDimensionManager.handleCommand(sender, args);
                    return true;
                }
                if (args.length > 0 && args[0].equalsIgnoreCase("reload")) {
                    IkarisConfig.load();
                    com.ikaris.gameplay.IkarisDimensionManager.loadFromServerProperties();
                    boolean profileChanged = com.ikaris.core.config.IkarisProfiles.applyIfNeeded();
                    sender.sendMessage(ChatColor.GREEN + "Reloaded ikaris/ikaris.yml and server.properties dimension toggles!"
                            + (profileChanged ? ChatColor.YELLOW + " Profile YAML updated — restart once for every change to take effect." : ""));
                    return true;
                }
                if (args.length > 0 && (args[0].equalsIgnoreCase("host") || args[0].equalsIgnoreCase("net"))) {
                    handleHostCommand(sender, args);
                    return true;
                }
                if (args.length > 0 && (args[0].equalsIgnoreCase("perf") || args[0].equalsIgnoreCase("telemetry"))) {
                    sendPerfTelemetry(sender);
                    return true;
                }
                if (args.length > 0 && args[0].equalsIgnoreCase("phases")) {
                    sendPhasesReport(sender, args.length > 1 ? args[1] : null);
                    return true;
                }
                if (args.length > 0 && args[0].equalsIgnoreCase("ping")) {
                    sendPingReport(sender, args.length > 1 ? args[1] : null);
                    return true;
                }
                if (args.length > 0 && args[0].equalsIgnoreCase("plugins")) {
                    handlePluginLagCommand(sender, args);
                    return true;
                }
                if (args.length > 0 && args[0].equalsIgnoreCase("tune")) {
                    IkarisHostTuner.run(sender, args.length > 1 ? args[1] : "all");
                    return true;
                }
                if (args.length > 0 && args[0].equalsIgnoreCase("yaml")) {
                    handleYamlCommand(sender, args);
                    return true;
                }
                if (args.length > 0 && args[0].equalsIgnoreCase("report")) {
                    double[] tps = Bukkit.getTPS();
                    double curTps = tps.length > 0 ? Math.min(20.0, tps[0]) : 20.0;
                    double mspt = Bukkit.getAverageTickTime();
                    boolean healthy = curTps >= 19.0 && mspt < 35.0;
                    String hotspotText = healthy ? "None (healthy)" : IkarisPerformanceMonitor.lastHotspot();
                    World mainW = Bukkit.getWorlds().isEmpty() ? null : Bukkit.getWorlds().get(0);
                    String dist = mainW != null ? (mainW.getViewDistance() + "v/" + mainW.getSimulationDistance() + "s") : "n/a";
                    com.ikaris.core.concurrent.IkarisTickProfiler.Snapshot snap = com.ikaris.core.concurrent.IkarisTickProfiler.snapshot();
                    com.ikaris.core.concurrent.IkarisMemoryGuard.Snapshot mem = com.ikaris.core.concurrent.IkarisMemoryGuard.snapshot();
                    com.ikaris.core.network.IkarisPingMonitor.GlobalPingSnapshot pingSnap = com.ikaris.core.network.IkarisPingMonitor.globalSnapshot(mspt);
                    var pluginSnap = com.ikaris.core.concurrent.IkarisPluginProfiler.snapshot(1);
                    String pluginSummary = !pluginSnap.topPlugins().isEmpty()
                            ? String.format(" | Top Plugin: %s (%.0f%%)", pluginSnap.topPlugins().get(0).plugin(), pluginSnap.topPlugins().get(0).percent())
                            : "";
                    sender.sendMessage(ChatColor.AQUA + String.format(
                            "IkarisMC Report | TPS: %.2f | MSPT: %.2fms (Peak: %.2fms) | Dist: %s | Hotspot: %s | Bottleneck: %s",
                            curTps, mspt, IkarisPerformanceMonitor.peakMspt(), dist,
                            hotspotText, IkarisPerformanceMonitor.diagnoseBottleneck()));
                    sender.sendMessage(ChatColor.GRAY + String.format(
                            "Smoothness: %d/100 | p95: %.1fms | p99: %.1fms | Jitter: %.1fms | Budget: %d%% | AI range: %d%% | Pacing: %d%% | Burst: %s | Mem: %s (%.0f%%, GC %.1f%%)",
                            snap.smoothnessScore(), snap.p95Ms(), snap.p99Ms(), snap.jitterMs(),
                            com.ikaris.core.concurrent.IkarisTickBudget.scalePercent(),
                            com.ikaris.core.concurrent.IkarisEntityBudget.rangeScalePercent(),
                            com.ikaris.core.network.IkarisChunkPacer.pacingPercent(),
                            com.ikaris.core.concurrent.IkarisBurstGuard.isBurstActive() ? "SMOOTHING" : "idle",
                            mem.status().label(), mem.usedPercent(), mem.gcTimePercent()));
                    sender.sendMessage(ChatColor.GRAY + String.format(
                            "Throttled AI: %d/%d | CPU: %d | Workers: %d (tasks %d) | Chunk: %d (tasks %d) | Compute queue: %d | Background: %s | IO: %d/64",
                            IkarisEntityManager.lastThrottledMobs(), IkarisEntityManager.lastTotalMobs(),
                            IkarisExecutors.effectiveCpuCount(), IkarisExecutors.workerCount(), IkarisExecutors.activeWorkerTasks(),
                            IkarisExecutors.chunkWorkerCount(), IkarisExecutors.activeChunkTasks(), IkarisExecutors.computeQueueSize(),
                            IkarisExecutors.isBackgroundThrottled() ? "PAUSED" : "ACTIVE", IkarisExecutors.ioQueueSize()));
                    com.ikaris.core.config.IkarisProfiles.Tier tier = com.ikaris.core.config.IkarisProfiles.resolve(IkarisConfig.performanceProfile());
                    String pingSummary = pingSnap.players() > 0
                            ? String.format(" | Ping: avg %.0fms, p95 %dms, jitter %.1fms", pingSnap.avgMs(), pingSnap.p95Ms(), pingSnap.avgJitterMs())
                            : "";
                    var shield = com.ikaris.entity.IkarisLagShield.snapshot();
                    sender.sendMessage(ChatColor.GRAY + String.format(
                            "Profile: %s | Governor level: %d/3 | Chunk timing: %s | Lag Shield: %d/%d | Heap max: %d MB%s%s",
                            tier == null ? "custom" : tier.id(), com.ikaris.core.concurrent.IkarisAdaptiveScaler.pressureLevel(),
                            com.ikaris.core.concurrent.IkarisChunkTimings.isSampling() ? "sampling" : "idle",
                            shield.totalAlerts(), shield.totalTrimmed(),
                            Runtime.getRuntime().maxMemory() / (1024L * 1024L), pingSummary, pluginSummary));
                    if (!"None".equals(shield.orphanChunkLoader())) {
                        sender.sendMessage(ChatColor.YELLOW + "Orphan Chunk Loader: " + shield.orphanChunkLoader());
                    }
                    return true;
                }
                if (args.length > 0 && args[0].equalsIgnoreCase("doctor")) {
                    IkarisDoctor.run(sender);
                    return true;
                }
                if (args.length > 0 && args[0].equalsIgnoreCase("hotspots")) {
                    String worldArg = null;
                    boolean showAll = false;
                    if (args.length > 1) {
                        if ("all".equalsIgnoreCase(args[1])) {
                            showAll = true;
                        } else {
                            worldArg = args[1];
                            if (args.length > 2 && "all".equalsIgnoreCase(args[2])) {
                                showAll = true;
                            }
                        }
                    }
                    IkarisPerformanceMonitor.sendTopHotspotsAsync(sender, worldArg, showAll);
                    return true;
                }
                if (args.length > 0 && args[0].equalsIgnoreCase("cmdwhitelist")) {
                    handlePluginWhitelist(sender, args);
                    return true;
                }
                if (args.length > 0 && args[0].equalsIgnoreCase("playit")) {
                    IkarisNetworkManager.installPlayitAsync(sender);
                    return true;
                }
                if (args.length > 0 && args[0].equalsIgnoreCase("help")) {
                    sendTogglesHelp(sender, args.length > 1 ? args[1].toLowerCase() : null);
                    return true;
                }
                if (args.length > 0 && args[0].equalsIgnoreCase("backup")) {
                    if (args.length > 1 && args[1].equalsIgnoreCase("preview")) {
                        IkarisDiagnostics.previewBackup(sender, args.length > 2 ? args[2] : null);
                        return true;
                    }
                    if (!BACKUP_RUNNING.compareAndSet(false, true)) {
                        sender.sendMessage(ChatColor.YELLOW + "A backup is already running.");
                        return true;
                    }
                    sender.sendMessage(ChatColor.AQUA + "Starting async config & players backup...");
                    IkarisExecutors.runIo(() -> runBackupAsync(sender)).whenComplete((ignored, failure) -> {
                        if (failure != null) {
                            BACKUP_RUNNING.set(false);
                            sendToSender(sender, ChatColor.RED + "Backup could not be queued: " + failure.getMessage());
                        }
                    });
                    return true;
                }
                sender.sendMessage(ChatColor.AQUA + "IkarisMC | /ikaris <" + String.join("|", SUBCOMMANDS) + "> | /tps | /tpsbar | /threads | /entities | /creator");
                return true;
            }

            @Override
            public List<String> tabComplete(CommandSender sender, String alias, String[] args) {
                if (!sender.hasPermission("ikaris.admin") && !sender.isOp()) return List.of();
                if (args.length == 1) {
                    String prefix = args[0].toLowerCase();
                    List<String> out = new ArrayList<>();
                    for (String sub : SUBCOMMANDS) {
                        if (sub.startsWith(prefix)) out.add(sub);
                    }
                    return out;
                }
                if (args.length == 2 && args[0].equalsIgnoreCase("backup")) {
                    return "preview".startsWith(args[1].toLowerCase()) ? List.of("preview") : List.of();
                }
                if (args.length == 2 && args[0].equalsIgnoreCase("grave")) {
                    return "back".startsWith(args[1].toLowerCase()) ? List.of("back") : List.of();
                }
                if (args.length == 2 && args[0].equalsIgnoreCase("setup")) {
                    String prefix = args[1].toLowerCase();
                    List<String> out = new ArrayList<>();
                    for (String pr : IkarisDiagnostics.PRESET_NAMES) {
                        if (pr.startsWith(prefix)) out.add(pr);
                    }
                    return out;
                }
                if (args.length == 2 && args[0].equalsIgnoreCase("host")) {
                    return "lan".startsWith(args[1].toLowerCase()) ? List.of("lan") : List.of();
                }
                if (args.length == 3 && args[0].equalsIgnoreCase("host") && args[1].equalsIgnoreCase("lan")) {
                    String prefix = args[2].toLowerCase();
                    List<String> out = new ArrayList<>();
                    for (String act : List.of("off", "on")) {
                        if (act.startsWith(prefix)) out.add(act);
                    }
                    return out;
                }
                if (args.length == 2 && (args[0].equalsIgnoreCase("dimension") || args[0].equalsIgnoreCase("dim"))) {
                    String prefix = args[1].toLowerCase();
                    List<String> out = new ArrayList<>();
                    for (String act : List.of("end", "nether", "status")) {
                        if (act.startsWith(prefix)) out.add(act);
                    }
                    return out;
                }
                if (args.length == 3 && (args[0].equalsIgnoreCase("dimension") || args[0].equalsIgnoreCase("dim"))
                        && (args[1].equalsIgnoreCase("nether") || args[1].equalsIgnoreCase("end"))) {
                    String prefix = args[2].toLowerCase();
                    List<String> out = new ArrayList<>();
                    for (String act : List.of("evacuate", "off", "on")) {
                        if (act.startsWith(prefix)) out.add(act);
                    }
                    return out;
                }
                if (args.length == 2 && args[0].equalsIgnoreCase("yaml")) {
                    String prefix = args[1].toLowerCase();
                    List<String> out = new ArrayList<>();
                    for (String act : List.of("list", "sync")) {
                        if (act.startsWith(prefix)) out.add(act);
                    }
                    return out;
                }
                if (args.length == 2 && args[0].equalsIgnoreCase("plugins")) {
                    String prefix = args[1].toLowerCase();
                    List<String> out = new ArrayList<>();
                    for (String act : List.of("reset", "start", "stop")) {
                        if (act.startsWith(prefix)) out.add(act);
                    }
                    return out;
                }
                if (args.length == 2 && args[0].equalsIgnoreCase("tune")) {
                    String prefix = args[1].toLowerCase();
                    List<String> out = new ArrayList<>();
                    for (String act : List.of("all", "chunks", "jvm", "network")) {
                        if (act.startsWith(prefix)) out.add(act);
                    }
                    return out;
                }
                if (args.length == 2 && args[0].equalsIgnoreCase("help")) {
                    String prefix = args[1].toLowerCase();
                    List<String> out = new ArrayList<>();
                    for (String sec : HELP_SECTIONS) {
                        if (sec.startsWith(prefix)) out.add(sec);
                    }
                    return out;
                }
                if (args.length == 2 && args[0].equalsIgnoreCase("cmdwhitelist")) {
                    String prefix = args[1].toLowerCase();
                    List<String> out = new ArrayList<>();
                    for (String act : List.of("add", "list", "remove")) {
                        if (act.startsWith(prefix)) out.add(act);
                    }
                    return out;
                }
                if (args.length == 3 && args[0].equalsIgnoreCase("cmdwhitelist")) {
                    String prefix = args[2].toLowerCase();
                    List<String> out = new ArrayList<>();
                    if (args[1].equalsIgnoreCase("remove")) {
                        for (String entry : IkarisConfig.listPluginShowWhitelist()) {
                            if (entry.startsWith(prefix)) out.add(entry);
                        }
                    } else if (args[1].equalsIgnoreCase("add")) {
                        for (org.bukkit.entity.Player pl : Bukkit.getOnlinePlayers()) {
                            if (pl.getName().toLowerCase().startsWith(prefix)) out.add(pl.getName());
                        }
                    }
                    return out;
                }
                if (args.length == 2 && args[0].equalsIgnoreCase("hotspots")) {
                    String prefix = args[1].toLowerCase();
                    List<String> out = new ArrayList<>();
                    if ("all".startsWith(prefix)) out.add("all");
                    for (World w : Bukkit.getWorlds()) {
                        if (w.getName().toLowerCase().startsWith(prefix)) out.add(w.getName());
                    }
                    return out;
                }
                if (args.length == 3 && args[0].equalsIgnoreCase("hotspots") && !"all".equalsIgnoreCase(args[1])) {
                    String prefix = args[2].toLowerCase();
                    if ("all".startsWith(prefix)) return List.of("all");
                }
                if (args.length == 2 && args[0].equalsIgnoreCase("phases")) {
                    String prefix = args[1].toLowerCase();
                    List<String> out = new ArrayList<>();
                    for (World w : Bukkit.getWorlds()) {
                        if (w.getName().toLowerCase().startsWith(prefix)) out.add(w.getName());
                    }
                    return out;
                }
                if (args.length == 2 && args[0].equalsIgnoreCase("ping")) {
                    String prefix = args[1].toLowerCase();
                    List<String> out = new ArrayList<>();
                    for (org.bukkit.entity.Player pl : Bukkit.getOnlinePlayers()) {
                        if (pl.getName().toLowerCase().startsWith(prefix)) out.add(pl.getName());
                    }
                    return out;
                }
                return List.of();
            }
        };
        ikarisCmd.setPermission("ikaris.admin");
        map.register("ikaris", ikarisCmd);
    }



    private static void handlePluginWhitelist(CommandSender sender, String[] args) {
        if (args.length < 2 || args[1].equalsIgnoreCase("list")) {
            List<String> list = IkarisConfig.listPluginShowWhitelist();
            sender.sendMessage(ChatColor.AQUA + "Command Whitelist (players/cmd-whitelist.json): "
                    + (list.isEmpty() ? ChatColor.GRAY + "(empty)" : ChatColor.GREEN + String.join(", ", list)));
            return;
        }
        if (args.length < 3) {
            sender.sendMessage(ChatColor.YELLOW + "Usage: /ikaris cmdwhitelist <add|remove|list> <player|uuid>");
            return;
        }
        String action = args[1].toLowerCase();
        String target = args[2];
        if ("add".equals(action)) {
            if (IkarisConfig.addPluginShowWhitelist(target)) {
                refreshOnlineCommands(target);
                sender.sendMessage(ChatColor.GREEN + "Added '" + target + "' to players/cmd-whitelist.json.");
            } else {
                sender.sendMessage(ChatColor.YELLOW + "'" + target + "' is already in players/cmd-whitelist.json.");
            }
        } else if ("remove".equals(action)) {
            if (IkarisConfig.removePluginShowWhitelist(target)) {
                refreshOnlineCommands(target);
                sender.sendMessage(ChatColor.GREEN + "Removed '" + target + "' from players/cmd-whitelist.json.");
            } else {
                sender.sendMessage(ChatColor.YELLOW + "'" + target + "' was not in players/cmd-whitelist.json.");
            }
        } else {
            sender.sendMessage(ChatColor.YELLOW + "Usage: /ikaris cmdwhitelist <add|remove|list> <player|uuid>");
        }
    }

    private static void refreshOnlineCommands(String target) {
        if (target == null || target.isBlank()) return;
        for (org.bukkit.entity.Player online : Bukkit.getOnlinePlayers()) {
            if (online.getName().equalsIgnoreCase(target)
                    || online.getUniqueId().toString().equalsIgnoreCase(target)) {
                online.updateCommands();
            }
        }
    }

    private static void sendPerfTelemetry(CommandSender sender) {
        com.ikaris.core.concurrent.IkarisTickProfiler.Snapshot snap = com.ikaris.core.concurrent.IkarisTickProfiler.snapshot();
        com.ikaris.core.concurrent.IkarisMemoryGuard.Snapshot mem = com.ikaris.core.concurrent.IkarisMemoryGuard.snapshot();
        int score = snap.smoothnessScore();
        ChatColor scoreColor = score >= 85 ? ChatColor.GREEN : (score >= 60 ? ChatColor.YELLOW : ChatColor.RED);
        ChatColor memColor = switch (mem.status()) {
            case HEALTHY -> ChatColor.GREEN;
            case ELEVATED -> ChatColor.YELLOW;
            case GC_PRESSURE, LEAK_SUSPECT -> ChatColor.RED;
        };
        sender.sendMessage(ChatColor.AQUA + "=== IkarisMC Smoothness Telemetry (" + snap.samples() + " ticks / 60s window) ===");
        sender.sendMessage(ChatColor.GRAY + "Smoothness: " + scoreColor + score + "/100"
                + ChatColor.GRAY + " | Tick Budget: " + ChatColor.YELLOW + com.ikaris.core.concurrent.IkarisTickBudget.scalePercent() + "%"
                + ChatColor.GRAY + " | Burst Guard: "
                + (com.ikaris.core.concurrent.IkarisBurstGuard.isBurstActive()
                        ? (ChatColor.YELLOW + "SMOOTHING (" + com.ikaris.core.concurrent.IkarisBurstGuard.lastReason() + ")")
                        : (ChatColor.GREEN + "IDLE"))
                + ChatColor.GRAY + " (total=" + com.ikaris.core.concurrent.IkarisBurstGuard.totalBurstsDetected() + ")");
        sender.sendMessage(ChatColor.GRAY + String.format(
                "MSPT avg=%.1f | p50=%.1f | p95=%.1f | p99=%.1f | max=%.1f | jitter=%.1fms",
                snap.avgMs(), snap.p50Ms(), snap.p95Ms(), snap.p99Ms(), snap.maxMs(), snap.jitterMs()));
        sender.sendMessage(ChatColor.GRAY + String.format(
                "Spikes (>50ms): %d | Hitches (>100ms): %d | History (20s): %s",
                snap.spikesOver50Ms(), snap.hitchesOver100Ms(),
                snap.sparkline().isEmpty() ? "(warming up)" : (ChatColor.AQUA + snap.sparkline())));
        sender.sendMessage(ChatColor.GRAY + "Memory: " + memColor + mem.status().label()
                + ChatColor.GRAY + String.format(" | Heap: %d/%d MB (%.0f%%) | Alloc: %.1f MB/s | GC: %.1f%% (%d pauses, %dms) | Leak streak: %d",
                mem.usedMb(), mem.maxMb(), mem.usedPercent(), mem.allocRateMbPerSec(),
                mem.gcTimePercent(), mem.recentGcCount(), mem.recentGcTimeMs(), mem.risingBaselineStreak()));
        sender.sendMessage(ChatColor.GRAY + String.format(
                "Anti-bufferbloat chunk pacing: %d%% (target %.0f chunks/s, base %.0f) | Plugin profiler: %s",
                com.ikaris.core.network.IkarisChunkPacer.pacingPercent(),
                com.ikaris.core.network.IkarisChunkPacer.effectiveSendRate(),
                com.ikaris.core.network.IkarisChunkPacer.configuredSendRate(),
                com.ikaris.core.concurrent.IkarisPluginProfiler.isSampling() ? "sampling" : "idle"));
    }

    private static void handleHostCommand(CommandSender sender, String[] args) {
        if (args.length >= 2 && args[1].equalsIgnoreCase("lan")) {
            String mode = args.length >= 3 ? args[2].toLowerCase(java.util.Locale.ROOT) : "status";
            if ("on".equals(mode)) {
                int port = Bukkit.getPort() > 0 ? Bukkit.getPort() : 25565;
                com.ikaris.core.network.IkarisLanBroadcaster.configure(true, IkarisNetworkManager.safeMotd(), port);
                sender.sendMessage(com.ikaris.core.network.IkarisLanBroadcaster.isActive()
                        ? ChatColor.GREEN + "LAN world discovery ON — friends on the same Wi-Fi/hotspot will see this server in Multiplayer -> LAN Worlds."
                        : ChatColor.YELLOW + "LAN broadcast skipped (container/panel host detected or multicast unavailable). Normal host mode stays active.");
                return;
            }
            if ("off".equals(mode)) {
                com.ikaris.core.network.IkarisLanBroadcaster.stop();
                sender.sendMessage(ChatColor.YELLOW + "LAN world discovery OFF.");
                return;
            }
        }
        var st = IkarisNetworkManager.hostStatus();
        sender.sendMessage(ChatColor.AQUA + "=== IkarisMC Multiplayer & Local Hosting Status ===");
        sender.sendMessage(ChatColor.GRAY + "Host Mode: " + (st.containerOrPanel()
                ? ChatColor.GREEN + "VPS / Panel (normal host mode — local helpers auto-skipped)"
                : ChatColor.YELLOW + "Local / Dedicated Machine"));
        sender.sendMessage(ChatColor.GRAY + String.format("Same-Wi-Fi (LAN) Join: %s%s:%d%s | LAN Broadcast: %s",
                ChatColor.YELLOW, st.lanIp(), st.port(), ChatColor.GRAY,
                st.lanBroadcastActive() ? ChatColor.GREEN + "ON" : ChatColor.RED + "OFF"));
        sender.sendMessage(ChatColor.GRAY + "Router UPnP: " + (st.cgnatDetected() ? ChatColor.RED : ChatColor.YELLOW) + st.upnpStatus());
        sender.sendMessage(ChatColor.GRAY + "Playit.gg Tunnel: " + (st.playitInstalled()
                ? ChatColor.GREEN + "Installed (plugins/playit-minecraft-plugin.jar)"
                : ChatColor.GRAY + "Not installed — run /ikaris playit for CGNAT / mobile hotspot hosting"));
        sender.sendMessage(ChatColor.GRAY + "Login IP Throttle: " + (IkarisConfig.connectionThrottlePerIp()
                ? ChatColor.GREEN + "ON (" + IkarisConfig.maxConnectionsPerIpPerSec() + "/s)"
                : ChatColor.RED + "OFF"));
        sender.sendMessage(ChatColor.DARK_GRAY + "Toggle live: /ikaris host lan on|off | Guide: docs/LOCAL-HOSTING-GUIDE.md");
    }

    private static void handlePluginLagCommand(CommandSender sender, String[] args) {
        String action = args.length > 1 ? args[1].toLowerCase(java.util.Locale.ROOT) : "status";
        switch (action) {
            case "start" -> {
                com.ikaris.core.concurrent.IkarisPluginProfiler.setEnabled(true);
                sender.sendMessage(ChatColor.GREEN + "Started opt-in plugin lag sampling (200ms background stack samples). Run /ikaris plugins after a few seconds.");
                return;
            }
            case "stop" -> {
                com.ikaris.core.concurrent.IkarisPluginProfiler.setEnabled(false);
                sender.sendMessage(ChatColor.YELLOW + "Stopped plugin lag sampling.");
                return;
            }
            case "reset" -> {
                com.ikaris.core.concurrent.IkarisPluginProfiler.reset();
                sender.sendMessage(ChatColor.GREEN + "Cleared plugin lag attribution samples.");
                return;
            }
            default -> {}
        }
        var snap = com.ikaris.core.concurrent.IkarisPluginProfiler.snapshot(10);
        sender.sendMessage(ChatColor.AQUA + "=== IkarisMC Plugin-Lag Attribution ===");
        sender.sendMessage(ChatColor.GRAY + "Status: " + (snap.active() ? ChatColor.GREEN + "SAMPLING" : ChatColor.YELLOW + "IDLE")
                + ChatColor.GRAY + " | Samples: " + snap.totalSamples()
                + (snap.sparkHint().isEmpty() ? "" : " | " + snap.sparkHint()));
        if (snap.topPlugins().isEmpty()) {
            sender.sendMessage(ChatColor.GRAY + "No plugin samples recorded yet. Use /ikaris plugins start (or set performance.plugin-lag-attribution: true).");
            return;
        }
        for (var hit : snap.topPlugins()) {
            sender.sendMessage(ChatColor.YELLOW + String.format("  %s -> %.1f%% (%d samples)%s",
                    hit.plugin(), hit.percent(), hit.samples(),
                    hit.topFrame().isEmpty() ? "" : ChatColor.GRAY + " [" + hit.topFrame() + "]"));
        }
    }

    private static void sendPhasesReport(CommandSender sender, String worldFilter) {
        boolean wasEmpty = !com.ikaris.core.concurrent.IkarisEntityTimings.hasData();
        com.ikaris.core.concurrent.IkarisEntityTimings.requestSampling(120_000L);
        String scope = (worldFilter != null && !worldFilter.isBlank()) ? " (" + worldFilter + ")" : " (all worlds)";
        sender.sendMessage(ChatColor.AQUA + "=== IkarisMC Phase & Entity Timings" + scope + " ===");
        sender.sendMessage(ChatColor.GRAY + String.format(
                "Adaptive AI Range: %d%% (mob=%.0fm, villager=%.0fm) | GoalSelector rate: %d | Sampling: %s",
                com.ikaris.core.concurrent.IkarisEntityBudget.rangeScalePercent(),
                com.ikaris.core.concurrent.IkarisEntityBudget.effectiveMobRange(IkarisConfig.entityActivationRange()),
                com.ikaris.core.concurrent.IkarisEntityBudget.effectiveVillagerRange(IkarisConfig.villagerActivationRange()),
                com.ikaris.core.concurrent.IkarisNmsHooks.goalSelectorRate(3),
                com.ikaris.core.concurrent.IkarisEntityTimings.active() ? "active" : "off"));

        var phases = com.ikaris.core.concurrent.IkarisEntityTimings.phases(worldFilter);
        if (phases.isEmpty()) {
            sender.sendMessage(ChatColor.GRAY + (wasEmpty
                    ? "Started 2-minute sampling window. Run /ikaris phases again after NMS timing hooks record samples."
                    : "No recent phase samples recorded yet."));
            return;
        }
        for (var ps : phases) {
            sender.sendMessage(ChatColor.YELLOW + String.format(
                    "  [%s] %-14s avg=%.2fms | peak=%.2fms (%d samples)",
                    ps.world(), ps.phase().label(), ps.avgMs(), ps.peakMs(), ps.samples()));
        }
        var topTypes = com.ikaris.core.concurrent.IkarisEntityTimings.topEntityTypes(worldFilter, 8);
        if (!topTypes.isEmpty()) {
            sender.sendMessage(ChatColor.AQUA + "Top Entity Types:");
            for (var es : topTypes) {
                sender.sendMessage(ChatColor.GRAY + String.format(
                        "  [%s] %s -> avg=%.3fms | peak=%.3fms (%d samples)",
                        es.world(), es.entityType(), es.avgMs(), es.peakMs(), es.samples()));
            }
        }
    }

    private static void sendPingReport(CommandSender sender, String targetName) {
        double mspt = Bukkit.getAverageTickTime();
        if (targetName != null && !targetName.isBlank()) {
            org.bukkit.entity.Player target = Bukkit.getPlayerExact(targetName);
            if (target == null || !target.isOnline()) {
                sender.sendMessage(ChatColor.RED + "Player '" + targetName + "' is not online.");
                return;
            }
            int livePing = Math.max(0, target.getPing());
            com.ikaris.core.network.IkarisPingMonitor.record(target.getUniqueId(), livePing);
            var snap = com.ikaris.core.network.IkarisPingMonitor.playerSnapshot(target.getUniqueId());
            if (snap == null) {
                sender.sendMessage(ChatColor.GREEN + target.getName() + " ping: " + livePing + " ms");
                return;
            }
            ChatColor pingColor = snap.currentMs() <= 60 ? ChatColor.GREEN : (snap.currentMs() <= 150 ? ChatColor.YELLOW : ChatColor.RED);
            sender.sendMessage(ChatColor.AQUA + "IkarisMC Ping | " + target.getName() + ": " + pingColor + snap.currentMs() + "ms"
                    + ChatColor.GRAY + String.format(" (avg %.0fms | min %dms | max %dms | jitter %.1fms | %d samples)",
                    snap.avgMs(), snap.minMs(), snap.maxMs(), snap.jitterMs(), snap.samples()));
            sender.sendMessage(ChatColor.GRAY + String.format(
                    "Server MSPT: %.1fms (~%.1fms server-induced floor) | Rest is network distance / ISP routing.",
                    mspt, Math.max(0.0D, mspt * 0.5D)));
            return;
        }
        var global = com.ikaris.core.network.IkarisPingMonitor.globalSnapshot(mspt);
        sender.sendMessage(ChatColor.AQUA + "=== IkarisMC Ping & Latency Diagnostics ===");
        if (global.players() == 0) {
            sender.sendMessage(ChatColor.GRAY + "No player ping samples yet. Current server MSPT: "
                    + String.format("%.1fms (~%.1fms server-induced floor).", mspt, global.serverInducedMs()));
            return;
        }
        sender.sendMessage(ChatColor.GRAY + String.format(
                "Players: %d | min=%dms | avg=%.0fms | p95=%dms | max=%dms | jitter=%.1fms",
                global.players(), global.minMs(), global.avgMs(), global.p95Ms(), global.maxMs(), global.avgJitterMs()));
        sender.sendMessage(ChatColor.GRAY + String.format(
                "Server MSPT: %.1fms (~%.1fms server-induced) | Diagnosis: ",
                mspt, global.serverInducedMs())
                + (global.diagnosis().startsWith("Low") ? ChatColor.GREEN : ChatColor.YELLOW) + global.diagnosis());
        if (global.avgMs() >= 100.0D || global.avgJitterMs() >= 20.0D) {
            sender.sendMessage(ChatColor.DARK_GRAY + "Tip: See docs/LOW-PING-GUIDE.md for TCP BBR, region & compression tuning.");
        }
    }

    private static void handleYamlCommand(CommandSender sender, String[] args) {
        String action = args.length > 1 ? args[1].toLowerCase(java.util.Locale.ROOT) : "list";
        if ("sync".equals(action)) {
            IkarisConfig.load();
            com.ikaris.core.config.IkarisLeafBridge.importMissingDefaultsFromServerYamls();
            sender.sendMessage(ChatColor.GREEN + "Synced all server YAML files <-> ikaris/ikaris.yml (server-yamls.*).");
            return;
        }
        var mirrored = com.ikaris.core.config.IkarisLeafBridge.listMirroredYamls();
        sender.sendMessage(ChatColor.AQUA + "=== Mirrored Server YAML Files in ikaris/ikaris.yml (" + mirrored.size() + ") ===");
        if (mirrored.isEmpty()) {
            sender.sendMessage(ChatColor.GRAY + "No server YAML files found yet.");
            return;
        }
        for (var m : mirrored) {
            sender.sendMessage(ChatColor.YELLOW + "  server-yamls." + m.alias()
                    + ChatColor.GRAY + " -> " + m.relativePath() + " (" + m.keyCount() + " keys)");
        }
        sender.sendMessage(ChatColor.DARK_GRAY + "Run /ikaris yaml sync to mirror new keys and push edits back.");
    }

    private static void sendTogglesHelp(CommandSender sender, String sectionFilter) {
        org.bukkit.configuration.file.YamlConfiguration cfg = IkarisConfig.rawConfig();
        if (sectionFilter == null) {
            sender.sendMessage(ChatColor.AQUA + "=== IkarisMC Key Features (ikaris/ikaris.yml) ===");
            sender.sendMessage(ChatColor.GOLD + "[Optimization] " + ChatColor.GRAY
                    + "adaptive-distance=" + fmt(IkarisConfig.adaptiveDistanceEnabled())
                    + ", async-pathfinding=" + fmt(IkarisConfig.asyncPathfinding())
                    + ", dab=" + fmt(IkarisConfig.dabEnabled())
                    + ", ai-opt=" + fmt(IkarisConfig.entityAiOptimizer())
                    + ", simd-map=" + fmt(IkarisConfig.simdMapRendering())
                    + ", auto-restart=" + ChatColor.YELLOW + (IkarisConfig.autoRestartHours() <= 0 ? "OFF" : IkarisConfig.autoRestartHours() + "h") + ChatColor.GRAY);
            sender.sendMessage(ChatColor.GOLD + "[Threading] " + ChatColor.GRAY
                    + "worker=" + fmtAuto(IkarisConfig.workerThreads())
                    + ", chunk=" + fmtAuto(IkarisConfig.chunkThreads())
                    + ", pathfinding=" + fmtAuto(IkarisConfig.pathfindingThreads()));
            sender.sendMessage(ChatColor.GOLD + "[Lag Guard] " + ChatColor.GRAY
                    + "enabled=" + fmt(IkarisConfig.lagGuardEnabled())
                    + ", mspt=" + ChatColor.YELLOW + IkarisConfig.lagGuardMsptThreshold()
                    + ChatColor.GRAY + ", mob-cleanup=" + fmt(IkarisConfig.lagGuardMobCapCleanup())
                    + ", hopper=" + fmt(IkarisConfig.lagGuardHopperThrottle())
                    + ", redstone=" + fmt(IkarisConfig.lagGuardRedstoneThrottle()));
            sender.sendMessage(ChatColor.GOLD + "[Quality of Life] " + ChatColor.GRAY
                    + "double-doors=" + fmt(IkarisConfig.doubleDoorSync())
                    + ", silk-spawners=" + fmt(IkarisConfig.silkTouchSpawners())
                    + ", fast-restock=" + fmt(IkarisConfig.fastVillagerRestock())
                    + ", death-coords=" + fmt(IkarisConfig.deathCoordsMessage())
                    + ", head-drops=" + fmt(IkarisConfig.playerHeadDrops()));
            sender.sendMessage(ChatColor.GOLD + "[Display & Alerts] " + ChatColor.GRAY
                    + "tab-ping=" + fmt(IkarisConfig.tabPingIndicator())
                    + ", discord-webhook=" + fmt(IkarisConfig.discordWebhookEnabled())
                    + ", tps-alerts=" + fmt(IkarisConfig.discordWebhookTpsAlerts()));
            sender.sendMessage(ChatColor.GOLD + "[Security & Network] " + ChatColor.GRAY
                    + "cmd-whitelist=" + fmt(IkarisConfig.pluginShowWhitelistEnabled())
                    + ", restrict-seed=" + fmt(IkarisConfig.restrictSeedCommand())
                    + ", ip-throttle=" + fmt(IkarisConfig.connectionThrottlePerIp())
                    + ", auto-upnp=" + fmt(IkarisConfig.autoUpnp()));
            sender.sendMessage(ChatColor.DARK_GRAY + "Full section view: /ikaris help <" + String.join("|", HELP_SECTIONS) + ">");
            return;
        }

        sender.sendMessage(ChatColor.AQUA + "=== IkarisMC [" + sectionFilter + "] ===");
        boolean matched = false;
        for (String sec : HELP_SECTIONS) {
            if (!sec.equalsIgnoreCase(sectionFilter)) continue;
            org.bukkit.configuration.ConfigurationSection cs = cfg.getConfigurationSection(sec);
            if (cs == null) continue;
            matched = true;
            List<String> keys = new ArrayList<>(cs.getKeys(true));
            java.util.Collections.sort(keys);
            for (String key : keys) {
                if (cs.isConfigurationSection(key)) continue;
                Object val = cs.get(key);
                String formatted = (val instanceof Boolean b) ? fmt(b) : (ChatColor.YELLOW + String.valueOf(val));
                sender.sendMessage(ChatColor.GRAY + "  " + key + ": " + formatted);
            }
        }
        if (!matched) {
            sender.sendMessage(ChatColor.RED + "Unknown section. Use: " + String.join(", ", HELP_SECTIONS));
        }
    }

    private static String fmt(boolean b) {
        return b ? (ChatColor.GREEN + "ON" + ChatColor.GRAY) : (ChatColor.RED + "OFF" + ChatColor.GRAY);
    }

    private static String fmtAuto(int v) {
        return ChatColor.YELLOW + (v <= 0 ? "auto" : String.valueOf(v)) + ChatColor.GRAY;
    }

    private static void runBackupAsync(CommandSender sender) {
        Path tmpZip = null;
        try {
            Path backupDir = Path.of("backups");
            Files.createDirectories(backupDir);
            Path outZip = backupDir.resolve("ikaris-backup-" + LocalDateTime.now().format(BACKUP_TS) + ".zip");
            tmpZip = backupDir.resolve(outZip.getFileName() + ".tmp");
            String[] targets = {
                    "ikaris", "players", "config",
                    "server.properties", "bukkit.yml", "spigot.yml", "purpur.yml",
                    "commands.yml", "permissions.yml"
            };
            int count = 0;
            try (ZipOutputStream zos = new ZipOutputStream(Files.newOutputStream(tmpZip))) {
                for (String t : targets) {
                    Path p = Path.of(t);
                    if (!Files.exists(p)) continue;
                    if (Files.isDirectory(p)) {
                        try (var walk = Files.walk(p)) {
                            for (Path file : walk.filter(Files::isRegularFile).toList()) {
                                if (file.getFileName().toString().endsWith(".tmp")) continue;
                                addZipEntry(zos, file);
                                count++;
                            }
                        }
                    } else {
                        addZipEntry(zos, p);
                        count++;
                    }
                }
            }
            try {
                Files.move(tmpZip, outZip, java.nio.file.StandardCopyOption.REPLACE_EXISTING, java.nio.file.StandardCopyOption.ATOMIC_MOVE);
            } catch (java.nio.file.AtomicMoveNotSupportedException ex) {
                Files.move(tmpZip, outZip, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
            }
            tmpZip = null;
            int pruned = IkarisDiagnostics.pruneOldBackups(backupDir, IkarisConfig.autoBackupKeep());
            long kb = Files.size(outZip) / 1024;
            if (sender != null) {
                sendToSender(sender, ChatColor.GREEN + "Backup complete: " + outZip + " (" + count + " files, " + kb + " KB)"
                        + (pruned > 0 ? " | pruned " + pruned + " old archive(s)" : ""));
            }
        } catch (Exception e) {
            if (sender != null) {
                sendToSender(sender, ChatColor.RED + "Backup failed: " + e.getMessage());
            }
        } finally {
            if (tmpZip != null) {
                try { Files.deleteIfExists(tmpZip); } catch (IOException ignored) {}
            }
            BACKUP_RUNNING.set(false);
        }
    }


    private static void sendToSender(CommandSender sender, String message) {
        if (Bukkit.isPrimaryThread()) {
            if (sender instanceof org.bukkit.entity.Player pl && !pl.isOnline()) return;
            sender.sendMessage(message);
            return;
        }
        org.bukkit.plugin.Plugin plugin = IkarisServerHooks.internalPlugin();
        if (plugin != null && plugin.isEnabled()) {
            Bukkit.getScheduler().runTask(plugin, () -> {
                if (sender instanceof org.bukkit.entity.Player pl && !pl.isOnline()) return;
                sender.sendMessage(message);
            });
        }
    }

    private static void addZipEntry(ZipOutputStream zos, Path file) throws IOException {
        String entryName = file.toString().replace('\\', '/');
        zos.putNextEntry(new ZipEntry(entryName));
        Files.copy(file, zos);
        zos.closeEntry();
    }
}
