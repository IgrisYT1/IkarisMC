package com.ikaris.command;

import com.ikaris.core.concurrent.IkarisCpuBudgetManager;
import com.ikaris.core.config.IkarisConfig;
import com.ikaris.core.config.IkarisProfiles;
import com.ikaris.core.network.IkarisChunkPacer;
import com.ikaris.core.network.IkarisPingMonitor;
import org.bukkit.Bukkit;
import org.bukkit.ChatColor;
import org.bukkit.command.CommandSender;

import java.io.IOException;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import java.util.Properties;

/**
 * /ikaris tune [jvm|network|chunks|all]: read-only host-tuning helper generating exact
 * copy-paste JVM flags, server.properties latency settings, Chunky pre-gen commands,
 * Paper anti-bufferbloat chunk limits, and Linux TCP BBR sysctl settings.
 */
public final class IkarisHostTuner {

    public record HostAdvice(
            String osName,
            int cpus,
            long heapMb,
            String tierId,
            String jvmFlags,
            String serverProps,
            String paperChunkLimits,
            String chunkyCommands,
            String sysctlBlock
    ) {}

    private IkarisHostTuner() {}

    /** Pure computation helper suitable for deterministic unit tests. */
    public static HostAdvice compute(String osName, int cpus, long maxHeapMb, IkarisProfiles.Tier tier, Properties props) {
        int safeCpus = Math.max(1, cpus);
        long safeHeapMb = Math.max(512L, maxHeapMb);
        long recommendedXms = Math.max(512L, (safeHeapMb / 256L) * 256L);
        String tierId = tier == null ? "custom" : tier.id();

        boolean bigHeap = recommendedXms >= 12288L;
        String g1New = bigHeap ? "-XX:G1NewSizePercent=40 -XX:G1MaxNewSizePercent=50" : "-XX:G1NewSizePercent=30 -XX:G1MaxNewSizePercent=40";
        String g1Reserve = bigHeap ? "-XX:G1ReservePercent=15" : "-XX:G1ReservePercent=20";
        String g1HeapRegion = bigHeap ? "-XX:G1HeapRegionSize=16M" : "-XX:G1HeapRegionSize=8M";
        String jvm = "java -Xms" + recommendedXms + "M -Xmx" + recommendedXms + "M "
                + "-XX:+UseG1GC -XX:+ParallelRefProcEnabled -XX:MaxGCPauseMillis=200 "
                + "-XX:+UnlockExperimentalVMOptions -XX:+UseCompactObjectHeaders -XX:+DisableExplicitGC "
                + g1New + " " + g1HeapRegion + " " + g1Reserve
                + " -jar ikaris-server.jar --nogui";

        IkarisProfiles.Tier effective = tier != null ? tier : IkarisProfiles.Tier.BALANCED;
        int view = switch (effective) {
            case LOW_END -> 8;
            case BALANCED -> 10;
            case HIGH_END -> 12;
        };
        int sim = switch (effective) {
            case LOW_END -> 6;
            case BALANCED -> 8;
            case HIGH_END -> 10;
        };
        int comp = props != null ? parseInt(props.getProperty("network-compression-threshold", "256"), 256) : 256;
        String compHint = (comp == 0 || comp > 512) ? "256  # (changed from " + comp + ")" : String.valueOf(comp);
        String serverProps = "view-distance=" + view + " | simulation-distance=" + sim
                + " | sync-chunk-writes=false | network-compression-threshold=" + compHint;

        IkarisChunkPacer.PacingProfile p = IkarisChunkPacer.profileFor(effective);
        String paperChunks = String.format(Locale.ROOT,
                "chunk-loading-basic: send-rate=%.0f, load-rate=%.0f, gen-rate=%.0f | advanced: concurrent-loads=%d, concurrent-gens=%d",
                p.maxChunkSendRate(), p.maxChunkLoadRate(), p.maxChunkGenerateRate(),
                p.maxConcurrentChunkLoads(), p.maxConcurrentChunkGenerates());

        int radius = switch (effective) {
            case LOW_END -> 2500;
            case BALANCED -> 4000;
            case HIGH_END -> 6000;
        };
        String chunky = "/worldborder set " + (radius * 2) + " | /chunky radius " + radius + " | /chunky start";

        boolean isLinux = osName != null && osName.toLowerCase(Locale.ROOT).contains("linux");
        String sysctl = isLinux
                ? "sudo sysctl -w net.core.default_qdisc=fq net.ipv4.tcp_congestion_control=bbr"
                : "Host OS is " + (osName == null ? "non-Linux" : osName) + " — enable TCP BBR if you move to a Linux VPS/panel.";

        return new HostAdvice(osName == null ? "unknown" : osName, safeCpus, safeHeapMb, tierId,
                jvm, serverProps, paperChunks, chunky, sysctl);
    }

    static void run(CommandSender sender, String topic) {
        String mode = (topic == null || topic.isBlank()) ? "all" : topic.trim().toLowerCase(Locale.ROOT);
        int cpus = IkarisCpuBudgetManager.availableProcessors();
        long heapMb = Runtime.getRuntime().maxMemory() / (1024L * 1024L);
        String os = System.getProperty("os.name", "unknown");
        IkarisProfiles.Tier tier = IkarisProfiles.resolve(IkarisConfig.performanceProfile());
        Properties props = loadServerProperties();
        HostAdvice a = compute(os, cpus, heapMb, tier, props);

        sender.sendMessage(ChatColor.AQUA + String.format(
                "=== IkarisMC Host Tuning (%s | %d CPU(s) | %d MB heap | profile=%s) ===",
                a.osName(), a.cpus(), a.heapMb(), a.tierId()));

        if ("all".equals(mode) || "jvm".equals(mode)) {
            sender.sendMessage(ChatColor.GOLD + "[JVM Java 25] " + ChatColor.GRAY + a.jvmFlags());
        }
        if ("all".equals(mode) || "network".equals(mode)) {
            sender.sendMessage(ChatColor.GOLD + "[server.properties] " + ChatColor.GRAY + a.serverProps());
            sender.sendMessage(ChatColor.GOLD + "[TCP BBR] " + ChatColor.GRAY + a.sysctlBlock());
            var ping = IkarisPingMonitor.globalSnapshot(Bukkit.getAverageTickTime());
            if (ping.players() > 0 && ping.avgMs() >= 120.0D && Bukkit.getAverageTickTime() < 25.0D) {
                sender.sendMessage(ChatColor.YELLOW + "[Ping Note] Server MSPT is smooth — high ping (" + Math.round(ping.avgMs())
                        + "ms avg) is region/ISP distance (India: Mumbai/Singapore).");
            }
        }
        if ("all".equals(mode) || "chunks".equals(mode)) {
            sender.sendMessage(ChatColor.GOLD + "[paper-global.yml] " + ChatColor.GRAY + a.paperChunkLimits());
            sender.sendMessage(ChatColor.GOLD + "[Chunky Pre-gen] " + ChatColor.GRAY + a.chunkyCommands());
        }
        if (!List.of("all", "jvm", "network", "chunks").contains(mode)) {
            sender.sendMessage(ChatColor.YELLOW + "Usage: /ikaris tune [all|jvm|network|chunks]");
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

    private static int parseInt(String raw, int fallback) {
        try {
            return Integer.parseInt(raw.trim());
        } catch (Exception ex) {
            return fallback;
        }
    }
}
