package com.ikaris.core;

import com.ikaris.core.concurrent.IkarisBurstGuard;
import com.ikaris.core.concurrent.IkarisCpuBudgetManager;
import com.ikaris.core.concurrent.IkarisExecutors;
import com.ikaris.core.concurrent.IkarisMemoryGuard;
import com.ikaris.core.concurrent.IkarisPerformanceMonitor;
import com.ikaris.core.concurrent.IkarisTickBudget;
import com.ikaris.core.concurrent.IkarisTickProfiler;
import com.ikaris.core.config.IkarisConfig;
import com.ikaris.core.config.IkarisProfiles;
import com.ikaris.core.network.IkarisChunkPacer;
import com.ikaris.core.network.IkarisLanBroadcaster;
import com.ikaris.core.network.IkarisMetricsServer;
import com.ikaris.core.network.IkarisNetworkManager;
import org.bukkit.Bukkit;
import org.bukkit.ChatColor;
import org.bukkit.command.CommandSender;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.lang.management.ManagementFactory;
import java.util.ArrayList;
import java.util.List;

/**
 * Central visual & NMS identity engine for IkarisMC:
 *   - Stylized ANSI-aware console startup banner and shutdown summary card
 *   - Early-boot-safe SystemReport / CrashReport diagnostic block (net.minecraft.SystemReport)
 *   - Default MOTD for brand-new servers (never overwrites an existing server.properties)
 *   - Centralized F3 client brand resolver backed by IkarisBrand integrity checks
 *   - Formatted /ikaris about identity card
 */
public final class IkarisIdentity {

    private static final Logger LOGGER = LoggerFactory.getLogger(IkarisIdentity.class);

    public static final String BASE_API_LINE = "Paper/Leaf 26.3 API Compatible";
    public static final String GITHUB_URL = "https://github.com/IgrisYT1/IkarisMC";
    public static final String DEFAULT_MOTD = "\u00A7b\u00A7lIkarisMC \u00A78\u2022 \u00A77Smooth TPS Server \u00A78| \u00A7f" + IkarisBrand.VERSION;

    private static final String ANSI_RESET = "\u001B[0m";
    private static final String ANSI_CYAN = "\u001B[36m";
    private static final String ANSI_BRIGHT_CYAN = "\u001B[96m";
    private static final String ANSI_BOLD = "\u001B[1m";
    private static final String ANSI_DIM = "\u001B[90m";
    private static final String ANSI_GREEN = "\u001B[92m";

    private IkarisIdentity() {}

    /** Resolves the client F3 debug screen brand (verified via IkarisBrand). */
    public static String f3Brand() {
        try {
            IkarisBrand.verifyIntegrity();
        } catch (Throwable ignored) {
            return IkarisBrand.SERVER_BRAND;
        }
        return IkarisBrand.SERVER_BRAND;
    }

    /** True only when stdout appears to support ANSI colors cleanly (never pollutes file logs). */
    public static boolean detectAnsiSupport() {
        if (System.getenv("NO_COLOR") != null) return false;
        String forced = System.getProperty("ikaris.ansiBanner");
        if (forced != null) return Boolean.parseBoolean(forced);
        String term = System.getenv("TERM");
        if ("dumb".equalsIgnoreCase(term)) return false;
        if (System.console() != null) return true;
        return System.getenv("WT_SESSION") != null
                || System.getenv("ANSICON") != null
                || "ON".equalsIgnoreCase(System.getenv("ConEmuANSI"));
    }

    /** Prints the stylized IkarisMC startup banner once on boot (suppressible via -Dikaris.noBanner=true). */
    public static void printStartupBanner() {
        if (Boolean.parseBoolean(System.getProperty("ikaris.noBanner", "false"))) return;
        IkarisBrand.verifyIntegrity();
        String os = System.getProperty("os.name", "Unknown") + " " + System.getProperty("os.arch", "");
        String java = "Java " + System.getProperty("java.version", "?");
        int cpus = IkarisCpuBudgetManager.availableProcessors();
        long maxHeapMb = Runtime.getRuntime().maxMemory() / (1024L * 1024L);
        IkarisProfiles.Tier tier = IkarisProfiles.resolve(IkarisConfig.performanceProfile());
        String profile = tier == null ? "custom" : tier.id();
        String hostMode = IkarisNetworkManager.isContainerOrPanelHost() ? "VPS / Panel" : "Local / Dedicated";
        List<String> lines = formatStartupBanner(detectAnsiSupport(), os.trim(), java, cpus, maxHeapMb, profile, hostMode);
        for (String line : lines) {
            LOGGER.info(line);
        }
    }

    /** Pure deterministic banner formatter used at runtime and by unit tests. */
    public static List<String> formatStartupBanner(
            boolean ansi, String osName, String javaVersion, int cpus, long maxHeapMb, String profile, String hostMode) {
        String c = ansi ? ANSI_CYAN : "";
        String bc = ansi ? ANSI_BRIGHT_CYAN + ANSI_BOLD : "";
        String d = ansi ? ANSI_DIM : "";
        String g = ansi ? ANSI_GREEN : "";
        String r = ansi ? ANSI_RESET : "";

        String border = c + "+--------------------------------------------------------------+" + r;
        String[] art = {
            " ___ _  __    _    ____  ___ ____  __  __  ____ ",
            "|_ _| |/ /   / \\  |  _ \\|_ _/ ___||  \\/  |/ ___|",
            " | || ' /   / _ \\ | |_) || |\\___ \\| |\\/| | |    ",
            " | || . \\  / ___ \\|  _ < | | ___) | |  | | |___ ",
            "|___|_|\\_\\/_/   \\_\\_| \\_\\___|____/|_|  |_|\\____|"
        };
        String title = IkarisBrand.SERVER_BRAND + " v" + IkarisBrand.VERSION + " | " + IkarisBrand.madeBy();
        String envLine = String.format("%s | %s | %d CPUs | %d MB", safe(osName), safe(javaVersion), cpus, maxHeapMb);
        String modeLine = String.format("Profile: %s | Mode: %s", safe(profile), safe(hostMode));
        String engineLine = "Engines: TickProfiler, BurstGuard, ChunkPacer, AsyncPath";

        List<String> out = new ArrayList<>();
        out.add(border);
        for (String row : art) {
            out.add(boxRow(c, bc, r, row));
        }
        out.add(boxRow(c, r, r, ""));
        out.add(boxRow(c, r, r, title));
        out.add(boxRow(c, d, r, BASE_API_LINE));
        out.add(border);
        out.add(boxRow(c, r, r, envLine));
        out.add(boxRow(c, r, r, modeLine));
        out.add(boxRow(c, g, r, engineLine));
        out.add(border);
        return out;
    }

    /** Logs a compact IkarisMC shutdown summary card before telemetry stores are cleared. */
    public static void printShutdownBanner() {
        try {
            IkarisTickProfiler.Snapshot snap = IkarisTickProfiler.snapshot();
            long uptimeMs = IkarisServerHooks.uptimeMs();
            List<String> lines = formatShutdownBanner(
                    detectAnsiSupport(),
                    uptimeMs,
                    snap.smoothnessScore(),
                    snap.spikesOver50Ms(),
                    IkarisBurstGuard.totalBurstsDetected(),
                    IkarisPerformanceMonitor.peakMspt());
            for (String line : lines) {
                LOGGER.info(line);
            }
        } catch (Throwable ignored) {
        }
    }

    /** Pure deterministic shutdown card formatter used at runtime and by unit tests. */
    public static List<String> formatShutdownBanner(
            boolean ansi, long uptimeMs, int smoothness, int spikes, long totalBursts, double peakMspt) {
        String c = ansi ? ANSI_CYAN : "";
        String bc = ansi ? ANSI_BRIGHT_CYAN + ANSI_BOLD : "";
        String r = ansi ? ANSI_RESET : "";
        String border = c + "+--------------------------------------------------------------+" + r;
        String head = IkarisBrand.SERVER_BRAND + " v" + IkarisBrand.VERSION + " shutting down cleanly";
        String stats = String.format("Uptime: %s | Smoothness: %d/100 | Peak MSPT: %.1fms", formatUptime(uptimeMs), smoothness, peakMspt);
        String counts = String.format("Spikes (>50ms): %d | Bursts Absorbed: %d", spikes, totalBursts);
        List<String> out = new ArrayList<>();
        out.add(border);
        out.add(boxRow(c, bc, r, head));
        out.add(boxRow(c, r, r, stats));
        out.add(boxRow(c, r, r, counts));
        out.add(border);
        return out;
    }

    /**
     * Early-boot-safe diagnostic block injected into net.minecraft.SystemReport crash reports.
     * Never throws and never touches Bukkit APIs so early startup crashes report cleanly.
     */
    public static String crashReportDetails() {
        try {
            IkarisTickProfiler.Snapshot snap = IkarisTickProfiler.cached();
            IkarisMemoryGuard.Snapshot mem = IkarisMemoryGuard.snapshot();
            Runtime rt = Runtime.getRuntime();
            long usedMb = Math.max(0L, (rt.totalMemory() - rt.freeMemory()) / (1024L * 1024L));
            long maxMb = Math.max(1L, rt.maxMemory() / (1024L * 1024L));
            int cpus = IkarisCpuBudgetManager.availableProcessors();
            String burst = IkarisBurstGuard.isBurstActive() ? "SMOOTHING" : "idle";
            long uptimeSec = ManagementFactory.getRuntimeMXBean().getUptime() / 1000L;
            return String.format(
                    "%s %s (%s) | CPUs: %d | Uptime: %ds | Heap: %d/%d MB | Smoothness: %d/100 | MSPT p95: %.1fms | Jitter: %.1fms | Burst: %s | Memory: %s",
                    IkarisBrand.SERVER_BRAND, IkarisBrand.VERSION, IkarisBrand.madeBy(),
                    cpus, uptimeSec, usedMb, maxMb,
                    snap.smoothnessScore(), snap.p95Ms(), snap.jitterMs(),
                    burst, mem.status().label());
        } catch (Throwable t) {
            return IkarisBrand.SERVER_BRAND + " " + IkarisBrand.VERSION + " (details unavailable: " + t.getClass().getSimpleName() + ")";
        }
    }

    /** Sends the formatted /ikaris about identity & live status card. */
    public static void sendAboutCard(CommandSender sender) {
        double[] tps = Bukkit.getTPS();
        double curTps = tps.length > 0 ? Math.min(20.0D, tps[0]) : 20.0D;
        double avgMspt = Bukkit.getAverageTickTime();
        IkarisTickProfiler.Snapshot snap = IkarisTickProfiler.snapshot();
        IkarisMemoryGuard.Snapshot mem = IkarisMemoryGuard.snapshot();
        IkarisProfiles.Tier tier = IkarisProfiles.resolve(IkarisConfig.performanceProfile());
        String hostMode = IkarisNetworkManager.isContainerOrPanelHost() ? "VPS / Panel" : "Local / Dedicated";
        String lanState = IkarisLanBroadcaster.isActive() ? "ON" : "OFF";
        String metricsState = IkarisMetricsServer.isRunning() ? "ON" : "OFF";

        sender.sendMessage(ChatColor.DARK_GRAY + "+--------------------------------------------------+");
        sender.sendMessage(ChatColor.AQUA + "" + ChatColor.BOLD + IkarisBrand.SERVER_BRAND + " v" + IkarisBrand.VERSION
                + ChatColor.DARK_GRAY + " | " + ChatColor.GOLD + IkarisBrand.madeBy());
        sender.sendMessage(ChatColor.GRAY + BASE_API_LINE + " | F3 Brand: " + ChatColor.WHITE + f3Brand());
        sender.sendMessage(ChatColor.GRAY + String.format(
                "Health: TPS %.2f | MSPT %.1fms | Smoothness %d/100 | Budget %d%%",
                curTps, avgMspt, snap.smoothnessScore(), IkarisTickBudget.scalePercent()));
        sender.sendMessage(ChatColor.GRAY + String.format(
                "Host: %s | Profile: %s | %d CPUs | Heap %.0f%% (%s)",
                hostMode, tier == null ? "custom" : tier.id(),
                IkarisExecutors.effectiveCpuCount(), mem.usedPercent(), mem.status().label()));
        sender.sendMessage(ChatColor.GRAY + String.format(
                "Services: ChunkPacer %d%% | LAN %s | Metrics %s | Burst %s",
                IkarisChunkPacer.pacingPercent(), lanState, metricsState,
                IkarisBurstGuard.isBurstActive() ? "SMOOTHING" : "idle"));
        sender.sendMessage(ChatColor.GRAY + "Engines: " + ChatColor.GREEN
                + "AsyncPathfinding, TickProfiler, BurstGuard, MemoryGuard, FastMath, GoalThrottle, MapLUT, CrashReportHook");
        sender.sendMessage(ChatColor.GRAY + "Uptime: " + ChatColor.WHITE + formatUptime(IkarisServerHooks.uptimeMs())
                + ChatColor.DARK_GRAY + " | " + ChatColor.AQUA + GITHUB_URL);
        sender.sendMessage(ChatColor.DARK_GRAY + "+--------------------------------------------------+");
    }

    public static String formatUptime(long uptimeMs) {
        long sec = Math.max(0L, uptimeMs / 1000L);
        long h = sec / 3600L;
        long m = (sec % 3600L) / 60L;
        long s = sec % 60L;
        return String.format("%dh %dm %ds", h, m, s);
    }

    private static final int INNER_WIDTH = 62;

    private static String boxRow(String borderColor, String textColor, String reset, String text) {
        String clipped = truncate(safeRaw(text), INNER_WIDTH - 4);
        int pad = (INNER_WIDTH - 2) - clipped.length();
        return borderColor + "|  " + reset + textColor + clipped + reset + (pad > 0 ? " ".repeat(pad) : "") + borderColor + "|" + reset;
    }

    private static String safeRaw(String s) {
        return s == null ? "" : s;
    }

    private static String safe(String s) {
        return s == null || s.isBlank() ? "unknown" : s.trim();
    }

    private static String truncate(String s, int max) {
        return s.length() <= max ? s : s.substring(0, Math.max(0, max - 3)) + "...";
    }
}
