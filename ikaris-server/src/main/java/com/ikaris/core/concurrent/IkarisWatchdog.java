package com.ikaris.core.concurrent;

import com.ikaris.core.IkarisAuditLogger;
import com.ikaris.core.IkarisServerHooks;
import org.bukkit.Bukkit;
import org.bukkit.plugin.Plugin;
import com.ikaris.core.network.IkarisDiscordAlerts;
import com.ikaris.core.IkarisBrand;
import com.ikaris.core.config.IkarisConfig;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.lang.management.ManagementFactory;
import java.lang.management.ThreadInfo;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.concurrent.TimeUnit;

/**
 * Prints the IkarisMC startup banner and monitors main-thread heartbeat ticks
 * to dump stall diagnostics into logs/tps_drop.log if a tick freezes.
 */
public final class IkarisWatchdog {

    private static final Logger LOGGER = LoggerFactory.getLogger(IkarisWatchdog.class);
    private static final DateTimeFormatter TS_FMT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");
    private static volatile long lastTickMs = System.currentTimeMillis();
    private static volatile long lastStallReportMs = 0L;
    private static volatile long lastEmergencySaveMs = 0L;
    private static volatile Thread mainTickThread;
    private static volatile boolean stopped;
    private static volatile java.util.concurrent.ScheduledFuture<?> watchdogTask;
    private static volatile java.util.concurrent.ScheduledFuture<?> profilerTask;

    private IkarisWatchdog() {}

    public static void printBanner() {
        LOGGER.info("==========================================================");
        IkarisBrand.verifyIntegrity();
        LOGGER.info("  {} {} (Paperweight) | {}",
                IkarisBrand.SERVER_BRAND, IkarisBrand.VERSION, IkarisBrand.madeBy());
        LOGGER.info("  Workers: {} | ChunkWorkers: {} | CPUs: {}",
                IkarisExecutors.workerCount(), IkarisExecutors.chunkWorkerCount(),
                Runtime.getRuntime().availableProcessors());
        LOGGER.info("==========================================================");
    }

    public static synchronized void start() {
        // Chain to the previous handler instead of replacing it, so Paper/other plugins keep theirs.
        if (watchdogTask != null) watchdogTask.cancel(false);
        if (profilerTask != null) profilerTask.cancel(false);
        final Thread.UncaughtExceptionHandler previous = Thread.getDefaultUncaughtExceptionHandler();
        Thread.setDefaultUncaughtExceptionHandler((t, e) -> {
            IkarisAuditLogger.logCrash("Uncaught exception on thread " + t.getName(), e);
            if (previous != null) previous.uncaughtException(t, e);
        });
        stopped = false;
        lastTickMs = System.currentTimeMillis();
        watchdogTask = IkarisExecutors.scheduledPool().scheduleAtFixedRate(() -> {
            try {
                check();
            } catch (Throwable ignored) {
                // An exception must never cancel the periodic watchdog task.
            }
        }, 4, 2, TimeUnit.SECONDS);
        profilerTask = IkarisExecutors.scheduledPool().scheduleAtFixedRate(() -> {
            try {
                if (!stopped) IkarisPluginProfiler.sampleIfDue(System.currentTimeMillis());
            } catch (Throwable ignored) {
            }
        }, 200, 200, TimeUnit.MILLISECONDS);
    }

    public static synchronized void stop() {
        stopped = true;
        if (watchdogTask != null) {
            watchdogTask.cancel(false);
            watchdogTask = null;
        }
        if (profilerTask != null) {
            profilerTask.cancel(false);
            profilerTask = null;
        }
    }

    private static void check() {
        {
            if (!IkarisConfig.watchdogEnabled() || stopped) return;
            // No heartbeat yet: the server is still booting/loading worlds, which is not a stall.
            if (mainTickThread == null) return;
            // An empty server may legitimately pause ticking (pause-when-empty-seconds); not a stall either.
            if (Bukkit.getOnlinePlayers().isEmpty()) {
                lastTickMs = System.currentTimeMillis();
                return;
            }
            long now = System.currentTimeMillis();
            long elapsed = now - lastTickMs;
            long threshold = IkarisConfig.watchdogStallMs();
            if (elapsed > threshold && (now - lastStallReportMs) > 15_000L) {
                lastStallReportMs = now;
                StringBuilder sb = new StringBuilder();
                sb.append("[").append(LocalDateTime.now().format(TS_FMT)).append("] ")
                  .append("WATCHDOG: Main thread stalled for ").append(elapsed).append(" ms!\n");
                Thread t = mainTickThread;
                if (t != null) {
                    ThreadInfo info = ManagementFactory.getThreadMXBean().getThreadInfo(t.threadId(), 80);
                    if (info != null) {
                        sb.append("  Thread: ").append(info.getThreadName())
                          .append(" (state=").append(info.getThreadState());
                        if (info.getLockName() != null) {
                            sb.append(", waitingOn=").append(info.getLockName());
                        }
                        if (info.getLockOwnerName() != null) {
                            sb.append(", owner=").append(info.getLockOwnerName());
                        }
                        sb.append(")\n");
                        for (StackTraceElement ste : info.getStackTrace()) {
                            sb.append("    at ").append(ste).append("\n");
                        }
                    }
                }
                LOGGER.warn("Main tick stalled for {} ms — wrote thread dump to logs/tps_drop.log", elapsed);
                String dump = sb.toString();
                IkarisExecutors.runIo(() -> {
                    try {
                        Path log = Path.of("logs", "tps_drop.log");
                        IkarisAuditLogger.logCategoryAndGeneral("crash.log", "STALL", "Main thread stalled for " + elapsed + " ms");
                        IkarisDiscordAlerts.send("watchdog_stall", "IkarisMC Watchdog Stall",
                                "Main server tick froze for **" + elapsed + " ms**. Thread dump saved to `logs/tps_drop.log`.",
                                0xC0392B);
                        Files.createDirectories(log.getParent());
                        Files.writeString(log, dump, StandardCharsets.UTF_8,
                                StandardOpenOption.CREATE, StandardOpenOption.APPEND);
                    } catch (Exception ignored) {}
                });
            }
            long emergencyMs = IkarisConfig.emergencySaveStallMs();
            if (emergencyMs > 0L && elapsed >= emergencyMs && (now - lastEmergencySaveMs) > 60_000L) {
                lastEmergencySaveMs = now;
                LOGGER.error("Main tick stalled for {} ms (>= {} ms) — triggering pre-crash emergency player save!", elapsed, emergencyMs);
                IkarisAuditLogger.logCategoryAndGeneral("crash.log", "EMERGENCY_SAVE",
                        "Main thread stalled for " + elapsed + " ms — queuing Bukkit.savePlayers()");
                IkarisDiscordAlerts.sendWithFallback(IkarisConfig.emergencySaveDiscordWebhookUrl(),
                        "emergency_save",
                        "IkarisMC Pre-Crash Emergency Save",
                        "Main server tick froze for **" + elapsed + " ms** (threshold: " + emergencyMs + " ms). Queuing `Bukkit.savePlayers()`.",
                        0x991B1B);
                Plugin plugin = IkarisServerHooks.internalPlugin();
                if (plugin != null && plugin.isEnabled()) {
                    Bukkit.getScheduler().runTask(plugin, () -> {
                        try {
                            Bukkit.savePlayers();
                        } catch (Throwable ignored) {}
                    });
                }
            }
        }
    }

    public static void beat() {
        mainTickThread = Thread.currentThread();
        lastTickMs = System.currentTimeMillis();
    }
}
