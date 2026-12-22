package com.ikaris.command;

import com.ikaris.core.concurrent.IkarisCpuBudgetManager;
import com.ikaris.core.config.IkarisConfig;
import com.ikaris.core.config.IkarisProfiles;
import org.bukkit.Bukkit;
import org.bukkit.ChatColor;
import org.bukkit.command.CommandSender;

import java.io.IOException;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Properties;

/**
 * /ikaris doctor: read-only checklist of settings that commonly cost TPS or weaken security.
 * It never changes anything; every line explains what to do.
 */
final class IkarisDoctor {

    private IkarisDoctor() {}

    static void run(CommandSender sender) {
        List<String> findings = new ArrayList<>();
        Properties props = loadServerProperties();
        IkarisProfiles.Tier tier = IkarisProfiles.resolve(IkarisConfig.performanceProfile());
        int cpus = IkarisCpuBudgetManager.availableProcessors();
        long heapMb = Runtime.getRuntime().maxMemory() / (1024L * 1024L);

        if (Runtime.version().feature() < 25) {
            findings.add(bad("Java " + Runtime.version().feature() + " detected; IkarisMC targets Java 25 (compact object headers, newer GC)."));
        }
        if (heapMb < 1024) {
            findings.add(bad("Max heap is only " + heapMb + " MB. Give the server at least 1 GB (about 75% of the container memory)."));
        }
        int view = intProp(props, "view-distance", 10);
        int sim = intProp(props, "simulation-distance", 10);
        if (tier == IkarisProfiles.Tier.LOW_END && (view > 10 || sim > 8)) {
            findings.add(warn("server.properties has view-distance=" + view + ", simulation-distance=" + sim
                    + ". On this hardware 8/6 keeps TPS stable; the load governor lowers them under pressure but starting lower is cheaper."));
        } else if (tier == IkarisProfiles.Tier.BALANCED && (view > 12 || sim > 10)) {
            findings.add(warn("server.properties has view-distance=" + view + ", simulation-distance=" + sim
                    + ". On balanced hardware 10/8 gives smoother TPS with fewer chunk spikes."));
        }
        boolean behindProxy = behindProxy();
        if ("false".equalsIgnoreCase(props.getProperty("online-mode", "true")) && !behindProxy) {
            findings.add(bad("online-mode=false without a proxy: anyone can join as any player name. Enable online-mode or put a Velocity/BungeeCord proxy in front."));
        }
        if ("true".equalsIgnoreCase(props.getProperty("sync-chunk-writes", "true"))) {
            findings.add(warn("sync-chunk-writes=true in server.properties causes synchronous disk stalls during saves. Set sync-chunk-writes=false on SSD/NVMe/Linux hosts (or keep true only if you have no UPS and accept stalls)."));
        }
        int compThreshold = intProp(props, "network-compression-threshold", 256);
        if (compThreshold == -1 && !behindProxy) {
            findings.add(warn("network-compression-threshold=-1 without a proxy sends uncompressed packets to players, increasing bandwidth and lag."));
        } else if (compThreshold == 0) {
            findings.add(warn("network-compression-threshold=0 compresses every tiny packet (high CPU waste). Use 256 (or -1 behind a local proxy)."));
        } else if (compThreshold > 512) {
            findings.add(warn("network-compression-threshold=" + compThreshold + " is above 512 bytes; slower or high-ping connections benefit from 256-512."));
        }
        double avgMspt = Bukkit.getAverageTickTime();
        var pingSnap = com.ikaris.core.network.IkarisPingMonitor.globalSnapshot(avgMspt);
        if (pingSnap.players() > 0 && avgMspt < 25.0D && pingSnap.avgMs() >= 120.0D) {
            findings.add(info(String.format(
                    "Average ping is %.0fms while server MSPT is smooth (%.1fms). This is host distance/ISP routing — see docs/LOW-PING-GUIDE.md.",
                    pingSnap.avgMs(), avgMspt)));
        }
        if ("true".equalsIgnoreCase(props.getProperty("enable-rcon", "false"))) {
            findings.add(info("enable-rcon=true: make sure rcon.port is firewalled and uses a strong unique password."));
        }
        if (IkarisConfig.autoRestartHours() > 0 && !"1".equals(System.getenv("IKARIS_RESTART"))) {
            findings.add(warn("performance.auto-restart-hours only stops the server. Start it with IKARIS_RESTART=1 (launch/start.sh or start.bat) or a panel that restarts on exit."));
        }
        if (IkarisConfig.asyncPathfinding() && cpus <= 2) {
            findings.add(info("Async pathfinding is automatically disabled on " + cpus + " CPU(s); that is intended."));
        }
        List<String> unboundedWorlds = new ArrayList<>();
        for (org.bukkit.World w : Bukkit.getWorlds()) {
            if (w.getWorldBorder().getSize() > 1_000_000D) unboundedWorlds.add(w.getName());
        }
        if (!unboundedWorlds.isEmpty()) {
            findings.add(warn("World(s) without a practical world border: " + String.join(", ", unboundedWorlds)
                    + ". Set a border and pre-generate it (Chunky): chunk generation is the biggest TPS cost on weak CPUs."));
        }
        if (Bukkit.getPluginManager().getPlugins().length > 80) {
            findings.add(info(Bukkit.getPluginManager().getPlugins().length + " plugins are loaded. Use /spark profiler to find the heaviest ones."));
        }
        if (IkarisConfig.performanceProfile().equals("custom")) {
            findings.add(info("performance.profile is custom: IkarisMC will not manage any server YAML values."));
        }

        sender.sendMessage(ChatColor.AQUA + "IkarisMC Doctor | profile " + (tier == null ? "custom" : tier.id())
                + " | " + cpus + " CPU(s) | " + heapMb + " MB heap | chunk-timing=" + IkarisConfig.chunkTimingMode());
        if (findings.isEmpty()) {
            sender.sendMessage(ChatColor.GREEN + "No problems found.");
            return;
        }
        findings.forEach(sender::sendMessage);
    }

    private static String bad(String m) { return ChatColor.RED + "[FIX] " + ChatColor.GRAY + m; }
    private static String warn(String m) { return ChatColor.YELLOW + "[WARN] " + ChatColor.GRAY + m; }
    private static String info(String m) { return ChatColor.AQUA + "[INFO] " + ChatColor.GRAY + m; }

    private static boolean behindProxy() {
        try {
            Path spigot = Path.of("spigot.yml");
            if (Files.exists(spigot)) {
                var cfg = org.bukkit.configuration.file.YamlConfiguration.loadConfiguration(spigot.toFile());
                if (cfg.getBoolean("settings.bungeecord", false)) return true;
            }
            Path paperGlobal = Path.of("config", "paper-global.yml");
            if (Files.exists(paperGlobal)) {
                var cfg = org.bukkit.configuration.file.YamlConfiguration.loadConfiguration(paperGlobal.toFile());
                if (cfg.getBoolean("proxies.velocity.enabled", false)
                        || cfg.getBoolean("proxies.bungee-cord.online-mode", false) && isBungeeEnabled()) {
                    return true;
                }
            }
        } catch (Throwable ignored) {
        }
        return false;
    }

    private static boolean isBungeeEnabled() {
        Path spigot = Path.of("spigot.yml");
        if (!Files.exists(spigot)) return false;
        try {
            var cfg = org.bukkit.configuration.file.YamlConfiguration.loadConfiguration(spigot.toFile());
            return cfg.getBoolean("settings.bungeecord", false);
        } catch (Throwable ignored) {
            return false;
        }
    }

    private static Properties loadServerProperties() {
        Properties props = new Properties();
        Path file = Path.of("server.properties");
        if (!Files.exists(file)) return props;
        try (Reader reader = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
            props.load(reader);
        } catch (IOException ignored) {
        }
        return props;
    }

    private static int intProp(Properties props, String key, int fallback) {
        try {
            return Integer.parseInt(props.getProperty(key, String.valueOf(fallback)).trim());
        } catch (NumberFormatException ex) {
            return fallback;
        }
    }
}
