package com.ikaris.core;

import com.ikaris.core.concurrent.IkarisExecutors;
import com.ikaris.core.concurrent.IkarisPerformanceMonitor;
import com.ikaris.core.config.IkarisConfig;
import org.bukkit.Bukkit;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.player.AsyncPlayerChatEvent;
import org.bukkit.event.player.PlayerCommandPreprocessEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerKickEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.server.ServerCommandEvent;
import org.bukkit.event.world.WorldSaveEvent;
import org.bukkit.plugin.Plugin;

import java.io.PrintWriter;
import java.io.StringWriter;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.LocalDateTime;
import java.time.Instant;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Asynchronous categorized file logger:
 * - logs/general.log (overall audit log for all events, alongside logs/latest.log)
 * - logs/players.log + logs/players/<PlayerName>.log (per-player activity logs)
 * - logs/chat.log, logs/commands.log, logs/deaths.log, logs/kicks.log, logs/world_save.log, logs/tps_drop.log, logs/crash.log
 * (Server files ops.json, whitelist.json, banned-players.json, banned-ips.json, and usercache.json live in players/.)
 */
public final class IkarisAuditLogger implements Listener {

    private static final DateTimeFormatter TS_FMT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");
    private static final IkarisAuditLogger INSTANCE = new IkarisAuditLogger();
    private static final Path ALL_PLAYERS_FILE = Path.of("players", "players-names.txt");
    private static final Set<String> KNOWN_PLAYERS = ConcurrentHashMap.newKeySet();
    /** Per-file line buffers: lines stay in order and each file is opened once per flush instead of once per line. */
    /** Per-file bounded FIFO queue with O(1) size tracking (ConcurrentLinkedQueue.size() is O(N)). */
    private static final class BoundedLogQueue {
        private final ConcurrentLinkedQueue<String> queue = new ConcurrentLinkedQueue<>();
        private final java.util.concurrent.atomic.AtomicInteger size = new java.util.concurrent.atomic.AtomicInteger();

        void offer(String line) {
            if (size.get() >= MAX_BUFFERED_LINES) return;
            queue.add(line);
            size.incrementAndGet();
        }

        boolean isEmpty() {
            return size.get() <= 0;
        }

        String poll() {
            String item = queue.poll();
            if (item != null) size.decrementAndGet();
            return item;
        }
    }

    private static final Map<Path, BoundedLogQueue> BUFFERS = new ConcurrentHashMap<>();
    private static final AtomicBoolean FLUSHER_STARTED = new AtomicBoolean(false);
    private static final int MAX_BUFFERED_LINES = 20_000;
    private static final int MAX_RECENT_LINES = 120;
    private static final java.util.concurrent.ConcurrentLinkedDeque<String> RECENT_LINES = new java.util.concurrent.ConcurrentLinkedDeque<>();
    private static final java.util.concurrent.atomic.AtomicInteger RECENT_SIZE = new java.util.concurrent.atomic.AtomicInteger();
    private static volatile boolean shuttingDown = false;
    private static volatile long lastFlushWarnMs = 0L;

    private IkarisAuditLogger() {}

    /** Returns up to the latest 120 formatted audit/event lines (zero disk I/O). */
    public static java.util.List<String> recentLines() {
        return java.util.List.copyOf(RECENT_LINES);
    }

    private static void recordRecent(String line) {
        if (line == null || line.isBlank()) return;
        RECENT_LINES.addLast(line.trim());
        if (RECENT_SIZE.incrementAndGet() > MAX_RECENT_LINES) {
            if (RECENT_LINES.pollFirst() != null) RECENT_SIZE.decrementAndGet();
        }
    }

    public static void initLogFiles() {
        shuttingDown = false;
        IkarisExecutors.runIo(() -> {
            try {
                Files.createDirectories(Path.of("players"));
                if (Files.exists(ALL_PLAYERS_FILE)) {
                    for (String line : Files.readAllLines(ALL_PLAYERS_FILE, StandardCharsets.UTF_8)) {
                        String trimmed = line.trim();
                        if (!trimmed.isEmpty() && !trimmed.startsWith("#")) KNOWN_PLAYERS.add(trimmed);
                    }
                } else {
                    Files.createFile(ALL_PLAYERS_FILE);
                }
                Path logsDir = Path.of("logs");
                Files.createDirectories(logsDir);
                Files.createDirectories(logsDir.resolve("players"));
                for (String name : new String[]{
                        "general.log", "chat.log", "commands.log", "players.log",
                        "deaths.log", "kicks.log", "world_save.log", "tps_drop.log", "crash.log"
                }) {
                    Path p = logsDir.resolve(name);
                    if (!Files.exists(p)) {
                        Files.createFile(p);
                    }
                }
                pruneOldLogs(logsDir, IkarisConfig.logRetentionDays());
            } catch (Exception ignored) {}
        });
    }

    private static void pruneOldLogs(Path logsDir, int retentionDays) {
        if (retentionDays <= 0) return;
        Instant cutoff = Instant.now().minus(retentionDays, ChronoUnit.DAYS);
        try (var stream = Files.walk(logsDir, 2)) {
            stream.filter(Files::isRegularFile).forEach(p -> {
                String name = p.getFileName().toString();
                boolean isArchive = name.endsWith(".log.gz");
                boolean isPlayerLog = p.getParent() != null && "players".equals(p.getParent().getFileName().toString()) && name.endsWith(".log");
                if (!isArchive && !isPlayerLog) return;
                try {
                    if (Files.getLastModifiedTime(p).toInstant().isBefore(cutoff)) {
                        Files.deleteIfExists(p);
                    }
                } catch (Exception ignored) {}
            });
        } catch (Exception ignored) {}
    }

    public static void register(Plugin plugin) {
        if (plugin != null) {
            Bukkit.getPluginManager().registerEvents(INSTANCE, plugin);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onChat(AsyncPlayerChatEvent event) {
        if (!IkarisConfig.auditChatLog()) return;
        String name = event.getPlayer().getName();
        String msg = name + ": " + event.getMessage();
        logCategoryAndGeneral("chat.log", "CHAT", msg);
        logPlayer(name, "CHAT: " + event.getMessage());
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onPlayerCommand(PlayerCommandPreprocessEvent event) {
        if (!IkarisConfig.auditCommandLog()) return;
        String name = event.getPlayer().getName();
        String msg = name + " issued: " + event.getMessage();
        logCategoryAndGeneral("commands.log", "CMD", msg);
        logPlayer(name, "CMD: " + event.getMessage());
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onConsoleCommand(ServerCommandEvent event) {
        if (!IkarisConfig.auditCommandLog()) return;
        logCategoryAndGeneral("commands.log", "CMD", "CONSOLE issued: /" + event.getCommand());
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onPlayerJoin(PlayerJoinEvent event) {
        var p = event.getPlayer();
        String ip = p.getAddress() != null && p.getAddress().getAddress() != null
                ? p.getAddress().getAddress().getHostAddress() : "unknown";
        String msg = "JOIN " + p.getName() + " (" + p.getUniqueId() + ") from " + ip;
        logCategoryAndGeneral("players.log", "PLAYER", msg);
        logPlayer(p.getName(), msg);
        if (KNOWN_PLAYERS.add(p.getName())) {
            appendLine(ALL_PLAYERS_FILE, p.getName() + System.lineSeparator());
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onPlayerQuit(PlayerQuitEvent event) {
        var p = event.getPlayer();
        String msg = "QUIT " + p.getName() + " (" + p.getUniqueId() + ")";
        logCategoryAndGeneral("players.log", "PLAYER", msg);
        logPlayer(p.getName(), msg);
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onPlayerKick(PlayerKickEvent event) {
        var p = event.getPlayer();
        String msg = p.getName() + " kicked: " + event.getReason();
        logCategoryAndGeneral("kicks.log", "KICK", msg);
        logPlayer(p.getName(), "KICK: " + event.getReason());
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onPlayerDeath(PlayerDeathEvent event) {
        var p = event.getEntity();
        String deathMsg = event.getDeathMessage() != null ? event.getDeathMessage() : (p.getName() + " died");
        logCategoryAndGeneral("deaths.log", "DEATH", deathMsg);
        logPlayer(p.getName(), "DEATH: " + deathMsg);
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onWorldSave(WorldSaveEvent event) {
        IkarisPerformanceMonitor.notifyWorldSave();
        double mspt = Bukkit.getAverageTickTime();
        String flag = mspt > 45.0 ? " [HIGH-MSPT]" : "";
        logCategoryAndGeneral("world_save.log", "WORLD", String.format(
                "Saved world '%s' (chunks=%d, entities=%d, mspt=%.2fms)%s",
                event.getWorld().getName(), event.getWorld().getChunkCount(),
                event.getWorld().getEntityCount(), mspt, flag));
    }

    public static void logCrash(String context, Throwable error) {
        StringWriter sw = new StringWriter();
        if (error != null) error.printStackTrace(new PrintWriter(sw));
        String msg = context + (error != null ? " -> " + sw : "");
        logCategoryAndGeneral("crash.log", "CRASH", msg);
    }

    public static void logGeneral(String msg) {
        if (!IkarisConfig.auditEnabled() || msg == null) return;
        String line = "[" + LocalDateTime.now().format(TS_FMT) + "] " + msg + System.lineSeparator();
        recordRecent(line);
        appendLine(Path.of("logs", "general.log"), line);
    }

    public static void logCategoryAndGeneral(String fileName, String tag, String msg) {
        if (!IkarisConfig.auditEnabled()) return;
        String ts = "[" + LocalDateTime.now().format(TS_FMT) + "] ";
        String line = ts + msg + System.lineSeparator();
        String generalLine = ts + "[" + tag + "] " + msg + System.lineSeparator();
        recordRecent(generalLine);
        appendLine(Path.of("logs", fileName), line);
        appendLine(Path.of("logs", "general.log"), generalLine);
    }

    private static void logPlayer(String playerName, String msg) {
        if (!IkarisConfig.auditEnabled() || !IkarisConfig.auditPlayerLogs() || playerName == null) return;
        String safeName = playerName.replaceAll("[^a-zA-Z0-9_.-]", "_").replace("..", "_");
        if (safeName.isEmpty() || safeName.startsWith(".")) safeName = "_" + safeName;
        String line = "[" + LocalDateTime.now().format(TS_FMT) + "] " + msg + System.lineSeparator();
        appendLine(Path.of("logs", "players", safeName + ".log"), line);
    }

    private static void appendLine(Path p, String line) {
        BoundedLogQueue queue = BUFFERS.computeIfAbsent(p, k -> new BoundedLogQueue());
        queue.offer(line);
        if (!shuttingDown && FLUSHER_STARTED.compareAndSet(false, true)) {
            IkarisExecutors.scheduledPool().scheduleWithFixedDelay(() -> {
                try {
                    flush();
                } catch (Throwable ignored) {
                }
            }, 2, 2, TimeUnit.SECONDS);
        }
    }

    /** Marks logger as shutting down and writes every buffered line without restarting executors. */
    public static void shutdown() {
        shuttingDown = true;
        flush();
    }

    /** Writes every buffered line. Also called on shutdown so no log line is lost. */
    public static synchronized void flush() {
        for (Map.Entry<Path, BoundedLogQueue> entry : BUFFERS.entrySet()) {
            BoundedLogQueue queue = entry.getValue();
            if (queue.isEmpty()) continue;
            StringBuilder sb = new StringBuilder();
            String line;
            while ((line = queue.poll()) != null) sb.append(line);
            if (sb.isEmpty()) continue;
            try {
                Path p = entry.getKey();
                if (p.getParent() != null) Files.createDirectories(p.getParent());
                Files.writeString(p, sb.toString(), StandardCharsets.UTF_8,
                        StandardOpenOption.CREATE, StandardOpenOption.APPEND);
            } catch (Exception ex) {
                long now = System.currentTimeMillis();
                if (now - lastFlushWarnMs > 60_000L) {
                    lastFlushWarnMs = now;
                    System.err.println("[IkarisMC] Failed to flush audit log " + entry.getKey() + ": " + ex.getMessage());
                }
            }
        }
    }
}
