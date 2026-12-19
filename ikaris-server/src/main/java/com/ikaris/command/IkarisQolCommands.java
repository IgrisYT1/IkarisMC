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

    private static final List<String> SUBCOMMANDS = List.of("backup", "cmdwhitelist", "help", "hotspots", "playit", "reload", "report");
    private static final List<String> HELP_SECTIONS = List.of("alerts", "display", "gameplay", "lag-guard", "logging", "network", "performance", "security", "world-rules", "experimental-unsafe");
    private static final AtomicBoolean BACKUP_RUNNING = new AtomicBoolean(false);
    private static final DateTimeFormatter BACKUP_TS = DateTimeFormatter.ofPattern("yyyy-MM-dd_HH-mm-ss");

    private IkarisQolCommands() {}

    public static void register(CommandMap map) {
        Command ikarisCmd = new Command("ikaris") {
            @Override
            public boolean execute(CommandSender sender, String label, String[] args) {
                if (!sender.hasPermission("ikaris.admin") && !sender.isOp()) {
                    sender.sendMessage(ChatColor.RED + "No permission.");
                    return true;
                }
                if (args.length > 0 && args[0].equalsIgnoreCase("reload")) {
                    IkarisConfig.load();
                    sender.sendMessage(ChatColor.GREEN + "Reloaded ikaris/ikaris.yml!");
                    return true;
                }
                if (args.length > 0 && args[0].equalsIgnoreCase("report")) {
                    double[] tps = Bukkit.getTPS();
                    double curTps = tps.length > 0 ? Math.min(20.0, tps[0]) : 20.0;
                    double mspt = Bukkit.getAverageTickTime();
                    World mainW = Bukkit.getWorlds().isEmpty() ? null : Bukkit.getWorlds().get(0);
                    String dist = mainW != null ? (mainW.getViewDistance() + "v/" + mainW.getSimulationDistance() + "s") : "n/a";
                    sender.sendMessage(ChatColor.AQUA + String.format(
                            "IkarisMC Report | TPS: %.2f | MSPT: %.2fms (Peak: %.2fms) | Dist: %s | Hotspot: %s | Bottleneck: %s",
                            curTps, mspt, IkarisPerformanceMonitor.peakMspt(), dist,
                            IkarisPerformanceMonitor.lastHotspot(), IkarisPerformanceMonitor.diagnoseBottleneck()));
                    sender.sendMessage(ChatColor.GRAY + String.format(
                            "Throttled AI: %d/%d | CPU: %d | Workers: %d (tasks %d) | Chunk: %d (tasks %d) | Compute queue: %d | Background: %s | IO: %d/64",
                            IkarisEntityManager.lastThrottledMobs(), IkarisEntityManager.lastTotalMobs(),
                            IkarisExecutors.effectiveCpuCount(), IkarisExecutors.workerCount(), IkarisExecutors.activeWorkerTasks(),
                            IkarisExecutors.chunkWorkerCount(), IkarisExecutors.activeChunkTasks(), IkarisExecutors.computeQueueSize(),
                            IkarisExecutors.isBackgroundThrottled() ? "PAUSED" : "ACTIVE", IkarisExecutors.ioQueueSize()));
                    return true;
                }
                if (args.length > 0 && args[0].equalsIgnoreCase("hotspots")) {
                    IkarisPerformanceMonitor.sendTopHotspotsAsync(sender, args.length > 1 ? args[1] : null);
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
                sender.sendMessage(ChatColor.AQUA + "IkarisMC | /ikaris <backup|help|hotspots|playit|cmdwhitelist|reload|report> | /tps | /tpsbar | /threads | /entities | /creator");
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
                    for (World w : Bukkit.getWorlds()) {
                        if (w.getName().toLowerCase().startsWith(prefix)) out.add(w.getName());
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
                sender.sendMessage(ChatColor.GREEN + "Added '" + target + "' to players/cmd-whitelist.json.");
            } else {
                sender.sendMessage(ChatColor.YELLOW + "'" + target + "' is already in players/cmd-whitelist.json.");
            }
        } else if ("remove".equals(action)) {
            if (IkarisConfig.removePluginShowWhitelist(target)) {
                sender.sendMessage(ChatColor.GREEN + "Removed '" + target + "' from players/cmd-whitelist.json.");
            } else {
                sender.sendMessage(ChatColor.YELLOW + "'" + target + "' was not in players/cmd-whitelist.json.");
            }
        } else {
            sender.sendMessage(ChatColor.YELLOW + "Usage: /ikaris cmdwhitelist <add|remove|list> <player|uuid>");
        }
    }

    private static void sendTogglesHelp(CommandSender sender, String sectionFilter) {
        java.io.File file = new java.io.File("ikaris", "ikaris.yml");
        org.bukkit.configuration.file.YamlConfiguration cfg = org.bukkit.configuration.file.YamlConfiguration.loadConfiguration(file);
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
        try {
            Path backupDir = Path.of("backups");
            Files.createDirectories(backupDir);
            Path outZip = backupDir.resolve("ikaris-backup-" + LocalDateTime.now().format(BACKUP_TS) + ".zip");
            String[] targets = {"ikaris", "players", "config", "server.properties", "bukkit.yml", "spigot.yml", "purpur.yml"};
            int count = 0;
            try (ZipOutputStream zos = new ZipOutputStream(Files.newOutputStream(outZip))) {
                for (String t : targets) {
                    Path p = Path.of(t);
                    if (!Files.exists(p)) continue;
                    if (Files.isDirectory(p)) {
                        try (var walk = Files.walk(p)) {
                            for (Path file : walk.filter(Files::isRegularFile).toList()) {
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
            long kb = Files.size(outZip) / 1024;
            sendToSender(sender, ChatColor.GREEN + "Backup complete: " + outZip + " (" + count + " files, " + kb + " KB)");
        } catch (Exception e) {
            sendToSender(sender, ChatColor.RED + "Backup failed: " + e.getMessage());
        } finally {
            BACKUP_RUNNING.set(false);
        }
    }


    private static void sendToSender(CommandSender sender, String message) {
        if (Bukkit.isPrimaryThread()) {
            sender.sendMessage(message);
            return;
        }
        org.bukkit.plugin.Plugin plugin = IkarisServerHooks.internalPlugin();
        if (plugin != null && plugin.isEnabled()) {
            Bukkit.getScheduler().runTask(plugin, () -> sender.sendMessage(message));
        }
    }

    private static void addZipEntry(ZipOutputStream zos, Path file) throws IOException {
        String entryName = file.toString().replace('\\', '/');
        zos.putNextEntry(new ZipEntry(entryName));
        Files.copy(file, zos);
        zos.closeEntry();
    }
}
