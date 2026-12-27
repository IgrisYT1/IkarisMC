package com.ikaris.command;

import com.ikaris.core.IkarisServerHooks;
import com.ikaris.core.concurrent.IkarisEntityTimings;
import com.ikaris.core.concurrent.IkarisExecutors;
import com.ikaris.core.concurrent.IkarisMemoryGuard;
import com.ikaris.core.concurrent.IkarisTickProfiler;
import com.ikaris.core.config.IkarisConfig;
import com.ikaris.core.network.IkarisMetricsServer;
import org.bukkit.Bukkit;
import org.bukkit.ChatColor;
import org.bukkit.World;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * Diagnostics, benchmarking, setup presets, dashboard info, and backup preview utilities.
 * All heavy work runs off the main server thread so live gameplay never stalls.
 */
public final class IkarisDiagnostics {

    private static final AtomicBoolean BENCH_RUNNING = new AtomicBoolean(false);
    public static final List<String> PRESET_NAMES = List.of("lan", "low-end", "pvp", "smp");

    private IkarisDiagnostics() {}

    /** /ikaris worlds — per-world health & entity summary. */
    public static void sendWorldsSummary(CommandSender sender) {
        List<World> worlds = Bukkit.getWorlds();
        sender.sendMessage(ChatColor.AQUA + "=== IkarisMC Worlds Health (" + worlds.size() + ") ===");
        if (worlds.isEmpty()) {
            sender.sendMessage(ChatColor.GRAY + "No worlds loaded.");
            return;
        }
        for (World w : worlds) {
            if (w == null) continue;
            double border = w.getWorldBorder() != null ? w.getWorldBorder().getSize() : 0.0D;
            String borderText = border > 0 && border < 50_000_000.0D ? String.format("%.0f", border) : "none";
            String phaseInfo = "";
            var phases = IkarisEntityTimings.phases(w.getName());
            if (!phases.isEmpty()) {
                double sumMs = 0.0D;
                for (var p : phases) sumMs += p.avgMs();
                phaseInfo = String.format(" | timed=%.2fms", sumMs);
            }
            sender.sendMessage(ChatColor.YELLOW + "  " + w.getName()
                    + ChatColor.GRAY + " (" + w.getEnvironment().name() + ") "
                    + String.format("chunks=%d | entities=%d | players=%d | dist=%dv/%ds | border=%s%s",
                    w.getChunkCount(), w.getEntityCount(), w.getPlayers().size(),
                    w.getViewDistance(), w.getSimulationDistance(), borderText, phaseInfo));
        }
    }

    /** /ikaris dashboard — prints exact access URL, SSH tunnel, and no-port host guidance. */
    public static void sendDashboardInfo(CommandSender sender) {
        sender.sendMessage(ChatColor.AQUA + "=== IkarisMC Live Web Dashboard ===");
        if (!IkarisMetricsServer.isRunning()) {
            sender.sendMessage(ChatColor.YELLOW + "Status: OFF");
            sender.sendMessage(ChatColor.GRAY + "Enable in ikaris/ikaris.yml -> network.metrics-enabled: true, set a strong network.metrics-token, then run /ikaris reload.");
            return;
        }
        String bind = IkarisMetricsServer.activeBind();
        int port = IkarisMetricsServer.port();
        boolean hasToken = !IkarisConfig.metricsToken().isEmpty();
        sender.sendMessage(ChatColor.GREEN + "Status: RUNNING on http://" + bind + ":" + port + "/");
        sender.sendMessage(ChatColor.GRAY + "Token Auth: " + (hasToken ? ChatColor.GREEN + "ENABLED" : ChatColor.RED + "NONE (set network.metrics-token!)"));
        sender.sendMessage(ChatColor.GRAY + "Local PC: open http://127.0.0.1:" + port + "/");
        sender.sendMessage(ChatColor.GRAY + "VPS (SSH, no firewall port): ssh -L " + port + ":127.0.0.1:" + port + " user@your-vps");
        sender.sendMessage(ChatColor.GRAY + "Zero-port HTTPS (Cloudflare Tunnel): cloudflared tunnel --url http://127.0.0.1:" + port);
        sender.sendMessage(ChatColor.DARK_GRAY + "Guide: docs/LOCAL-HOSTING-GUIDE.md");
    }

    /** /ikaris bench — short read-only async CPU + disk + memory benchmark. */
    public static void runBenchmarkAsync(CommandSender sender) {
        if (!BENCH_RUNNING.compareAndSet(false, true)) {
            sender.sendMessage(ChatColor.YELLOW + "A benchmark is already running.");
            return;
        }
        sender.sendMessage(ChatColor.AQUA + "Running short read-only IkarisMC benchmark (off main thread)...");
        IkarisExecutors.runIo(() -> {
            try {
                // 1. Single-thread CPU integer/trig micro-benchmark (~150-300 ms off-thread)
                long cpuStart = System.nanoTime();
                double acc = 0.0D;
                for (int i = 1; i <= 250_000; i++) {
                    acc += Math.sin(i * 0.001D) * Math.sqrt(i);
                }
                double cpuMs = (System.nanoTime() - cpuStart) / 1_000_000.0D;

                // 2. Small disk write/read latency check (1 MB temp file, immediately removed)
                Path tmp = Path.of("ikaris", ".bench.tmp");
                byte[] buf = new byte[1024 * 1024];
                double writeMs = -1.0D;
                double readMs = -1.0D;
                try {
                    if (tmp.getParent() != null) Files.createDirectories(tmp.getParent());
                    long w0 = System.nanoTime();
                    Files.write(tmp, buf);
                    writeMs = (System.nanoTime() - w0) / 1_000_000.0D;
                    long r0 = System.nanoTime();
                    byte[] readBack = Files.readAllBytes(tmp);
                    readMs = (System.nanoTime() - r0) / 1_000_000.0D;
                    if (readBack.length != buf.length) acc = -acc;
                } finally {
                    try { Files.deleteIfExists(tmp); } catch (IOException ignored) {}
                }

                var tick = IkarisTickProfiler.snapshot();
                var mem = IkarisMemoryGuard.snapshot();
                String result = String.format(Locale.ROOT,
                        "IkarisMC Bench | CPU 250k math: %.1fms | Disk 1MB W/R: %.1f/%.1fms | MSPT avg=%.1f p95=%.1f jitter=%.1fms | Smooth: %d/100 | Heap: %.0f%% GC: %.1f%%%s",
                        cpuMs, writeMs, readMs, tick.avgMs(), tick.p95Ms(), tick.jitterMs(),
                        tick.smoothnessScore(), mem.usedPercent(), mem.gcTimePercent(),
                        Double.isNaN(acc) ? " (nan)" : "");
                sendMain(sender, ChatColor.GREEN + result);
            } catch (Throwable t) {
                sendMain(sender, ChatColor.RED + "Benchmark failed: " + t.getMessage());
            } finally {
                BENCH_RUNNING.set(false);
            }
        }).whenComplete((v, err) -> {
            if (err != null) {
                BENCH_RUNNING.set(false);
                sendMain(sender, ChatColor.RED + "Benchmark could not be queued: " + err.getMessage());
            }
        });
    }

    /** Pure preset builder used by /ikaris setup and unit tests. */
    public static Map<String, Object> presetValues(String presetName) {
        if (presetName == null) return null;
        String p = presetName.trim().toLowerCase(Locale.ROOT);
        Map<String, Object> m = new LinkedHashMap<>();
        switch (p) {
            case "smp" -> {
                m.put("performance.profile", "auto");
                m.put("gameplay.right-click-harvest", true);
                m.put("gameplay.armor-stand-poses", true);
                m.put("gameplay.sit-on-stairs", true);
                m.put("gameplay.lock-item-frames", true);
                m.put("gameplay.leash-villagers", true);
                m.put("gameplay.sleep-percentage", 50);
                m.put("gameplay.death-graves", true);
                m.put("gameplay.grave-compass", true);
                m.put("gameplay.fast-leaf-decay", true);
                m.put("lag-guard.runaway-shield-enabled", true);
            }
            case "pvp" -> {
                m.put("performance.profile", "balanced");
                m.put("gameplay.death-graves", false);
                m.put("gameplay.sit-on-stairs", false);
                m.put("gameplay.player-head-drops", true);
                m.put("gameplay.ender-pearl-damage", true);
                m.put("gameplay.sleep-percentage", 0);
                m.put("lag-guard.runaway-shield-enabled", true);
                m.put("security.cmd-whitelist-enabled", true);
                m.put("security.restrict-seed-command", true);
            }
            case "low-end" -> {
                m.put("performance.profile", "low-end");
                m.put("performance.chunk-timing", "auto");
                m.put("lag-guard.runaway-shield-enabled", true);
                m.put("logging.retention-days", 7);
                m.put("logging.auto-backup-keep", 3);
                m.put("gameplay.right-click-harvest", true);
            }
            case "lan" -> {
                m.put("performance.profile", "auto");
                m.put("network.lan-broadcast", true);
                m.put("network.auto-upnp", true);
                m.put("security.connection-throttle-per-ip", true);
                m.put("gameplay.right-click-harvest", true);
                m.put("gameplay.sit-on-stairs", true);
                m.put("gameplay.sleep-percentage", 50);
                m.put("gameplay.death-graves", true);
            }
            default -> {
                return null;
            }
        }
        return m;
    }

    /** /ikaris setup [smp|pvp|low-end|lan] — safe preset wizard (never wipes secrets or webhooks). */
    public static void handleSetup(CommandSender sender, String[] args) {
        if (args.length < 2) {
            sender.sendMessage(ChatColor.AQUA + "=== IkarisMC Quick Setup Wizard ===");
            sender.sendMessage(ChatColor.YELLOW + "  /ikaris setup smp" + ChatColor.GRAY + "     — Balanced Survival SMP + Vanilla+ QoL (graves, compass, sit, harvest, leaf decay)");
            sender.sendMessage(ChatColor.YELLOW + "  /ikaris setup pvp" + ChatColor.GRAY + "     — Competitive PvP (no graves/sit, player heads, strict security, Lag Shield)");
            sender.sendMessage(ChatColor.YELLOW + "  /ikaris setup low-end" + ChatColor.GRAY + " — 1–2 vCPU / 1–4 GB tuning + shorter log/backup retention");
            sender.sendMessage(ChatColor.YELLOW + "  /ikaris setup lan" + ChatColor.GRAY + "     — Friends/Home hosting (LAN broadcast + UPnP + IP throttle + SMP QoL)");
            sender.sendMessage(ChatColor.DARK_GRAY + "Preserves all Discord webhooks, tokens, and custom YAML edits.");
            return;
        }
        String preset = args[1].toLowerCase(Locale.ROOT);
        Map<String, Object> vals = presetValues(preset);
        if (vals == null) {
            sender.sendMessage(ChatColor.RED + "Unknown preset. Choose: " + String.join(", ", PRESET_NAMES));
            return;
        }
        IkarisConfig.applyValues(vals);
        boolean profileChanged = com.ikaris.core.config.IkarisProfiles.applyIfNeeded();
        sender.sendMessage(ChatColor.GREEN + "Applied IkarisMC '" + preset + "' preset (" + vals.size() + " settings saved atomically)."
                + (profileChanged ? ChatColor.YELLOW + " Restart once so profile YAML updates load." : ""));
    }

    /** /ikaris backup preview [filename] — read-only dry-run listing of a backup archive. */
    public static void previewBackup(CommandSender sender, String fileName) {
        Path backupDir = Path.of("backups");
        if (!Files.isDirectory(backupDir)) {
            sender.sendMessage(ChatColor.GRAY + "No backups/ folder exists yet. Run /ikaris backup first.");
            return;
        }
        try {
            Path target;
            if (fileName == null || fileName.isBlank()) {
                List<Path> zips = listBackupZips(backupDir);
                if (zips.isEmpty()) {
                    sender.sendMessage(ChatColor.GRAY + "No backup archives found in backups/.");
                    return;
                }
                target = zips.get(0);
            } else {
                String safe = Path.of(fileName).getFileName().toString();
                target = backupDir.resolve(safe);
                if (!Files.isRegularFile(target)) {
                    sender.sendMessage(ChatColor.RED + "Backup not found: backups/" + safe);
                    return;
                }
            }
            List<String> entries = new ArrayList<>();
            long totalBytes = 0L;
            try (ZipFile zf = new ZipFile(target.toFile())) {
                var en = zf.entries();
                while (en.hasMoreElements()) {
                    ZipEntry ze = en.nextElement();
                    if (ze.isDirectory()) continue;
                    entries.add(ze.getName());
                    if (ze.getSize() > 0) totalBytes += ze.getSize();
                }
            }
            sender.sendMessage(ChatColor.AQUA + "=== Backup Preview (read-only): " + target.getFileName() + " ===");
            sender.sendMessage(ChatColor.GRAY + String.format("Files: %d | Uncompressed: %d KB | Archive: %d KB",
                    entries.size(), totalBytes / 1024L, Files.size(target) / 1024L));
            int shown = Math.min(12, entries.size());
            for (int i = 0; i < shown; i++) {
                sender.sendMessage(ChatColor.GRAY + "  - " + entries.get(i));
            }
            if (entries.size() > shown) {
                sender.sendMessage(ChatColor.DARK_GRAY + "  ... and " + (entries.size() - shown) + " more file(s).");
            }
        } catch (IOException ex) {
            sender.sendMessage(ChatColor.RED + "Could not read backup archive: " + ex.getMessage());
        }
    }

    /** Deletes oldest backup archives beyond {@code keepCount} (0 = keep all). */
    public static int pruneOldBackups(Path backupDir, int keepCount) {
        if (keepCount <= 0 || backupDir == null || !Files.isDirectory(backupDir)) return 0;
        int deleted = 0;
        try {
            List<Path> zips = listBackupZips(backupDir);
            for (int i = keepCount; i < zips.size(); i++) {
                if (Files.deleteIfExists(zips.get(i))) deleted++;
            }
        } catch (IOException ignored) {}
        return deleted;
    }

    private static List<Path> listBackupZips(Path backupDir) throws IOException {
        List<Path> zips = new ArrayList<>();
        try (var stream = Files.list(backupDir)) {
            stream.filter(p -> Files.isRegularFile(p) && p.getFileName().toString().endsWith(".zip"))
                    .forEach(zips::add);
        }
        zips.sort(Comparator.comparing(p -> {
            try { return Files.getLastModifiedTime(p).toMillis(); } catch (IOException e) { return 0L; }
        }, Comparator.reverseOrder()));
        return zips;
    }

    private static void sendMain(CommandSender sender, String msg) {
        if (Bukkit.isPrimaryThread()) {
            if (sender instanceof Player p && !p.isOnline()) return;
            sender.sendMessage(msg);
            return;
        }
        var plugin = IkarisServerHooks.internalPlugin();
        if (plugin != null && plugin.isEnabled()) {
            Bukkit.getScheduler().runTask(plugin, () -> {
                if (sender instanceof Player p && !p.isOnline()) return;
                sender.sendMessage(msg);
            });
        }
    }
}
