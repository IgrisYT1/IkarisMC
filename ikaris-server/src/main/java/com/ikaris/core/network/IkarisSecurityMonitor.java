package com.ikaris.core.network;

import com.ikaris.core.IkarisAuditLogger;
import com.ikaris.core.config.IkarisConfig;
import org.bukkit.BanList;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Statistic;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.entity.CreatureSpawnEvent;
import org.bukkit.event.player.PlayerBucketEmptyEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.plugin.Plugin;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Alt-account / ban-evader IP cluster detector and new-player grief early-warning system.
 */
public final class IkarisSecurityMonitor implements Listener {

    private static final IkarisSecurityMonitor LISTENER = new IkarisSecurityMonitor();
    private static final Path IP_HISTORY_FILE = Path.of("players", "ip-history.json");
    private static final Path PLAYER_IPS_FILE = Path.of("players", "player-ips.json");
    private static final Map<String, Set<String>> IP_TO_PLAYERS = new ConcurrentHashMap<>();
    private static final Map<String, Set<String>> PLAYER_TO_IPS = new ConcurrentHashMap<>();
    private static final Map<UUID, long[]> TNT_BURST = new ConcurrentHashMap<>();
    private static final Object SAVE_LOCK = new Object();
    private static final Pattern ENTRY = Pattern.compile("^\\s*\"([^\"]+)\"\\s*:\\s*\\[(.*)]\\s*,?\\s*$");
    private static final Pattern QUOTED = Pattern.compile("\"([^\"]*)\"");

    private IkarisSecurityMonitor() {}

    public static void register(Plugin plugin) {
        if (plugin == null) return;
        initIpFiles();
        loadIpHistory();
        Bukkit.getPluginManager().registerEvents(LISTENER, plugin);
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onPlayerJoin(PlayerJoinEvent event) {
        Player player = event.getPlayer();
        if (player.getAddress() == null || player.getAddress().getAddress() == null) return;
        String ip = player.getAddress().getAddress().getHostAddress();
        String name = player.getName();

        Set<String> known = IP_TO_PLAYERS.computeIfAbsent(ip, k -> ConcurrentHashMap.newKeySet());
        if (IkarisConfig.altAccountDiscordAlerts()) {
            for (String prev : known) {
                if (prev.equalsIgnoreCase(name)) continue;
                boolean banned = Bukkit.getBanList(BanList.Type.NAME).isBanned(prev)
                        || Bukkit.getBanList(BanList.Type.IP).isBanned(ip);
                boolean suspect = IkarisAntiCheatBridge.isSuspect(prev);
                if (banned || suspect) {
                    String reason = banned ? "banned" : "anticheat-flagged";
                    IkarisAuditLogger.logGeneral(String.format(
                            "[ALT-ALERT] %s joined from same IP as %s player %s (%s)",
                            name, reason, prev, ip));
                    sendAlert(IkarisConfig.altAccountDiscordWebhookUrl(),
                            "alt:" + name.toLowerCase(),
                            "Alt / Ban-Evader Detected",
                            name + " joined from the same IP as " + reason + " player `" + prev + "`.",
                            0xF59E0B);
                    break;
                }
            }
        }
        boolean ipAdded = known.add(name);
        boolean playerAdded = PLAYER_TO_IPS.computeIfAbsent(name, k -> ConcurrentHashMap.newKeySet()).add(ip);
        if (ipAdded || playerAdded) {
            saveIpHistoryAsync();
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onQuit(PlayerQuitEvent event) {
        TNT_BURST.remove(event.getPlayer().getUniqueId());
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onBlockPlace(BlockPlaceEvent event) {
        if (!IkarisConfig.griefWarningDiscordAlerts()) return;
        Player p = event.getPlayer();
        if (!isNewPlayer(p)) return;
        Material type = event.getBlockPlaced().getType();
        if (type == Material.TNT) {
            long now = System.currentTimeMillis();
            long[] state = TNT_BURST.compute(p.getUniqueId(), (k, old) -> {
                if (old == null || (now - old[0]) > 30_000L) return new long[]{now, 1L};
                old[1]++;
                return old;
            });
            if (state[1] >= 3) {
                Location loc = event.getBlockPlaced().getLocation();
                alertGrief(p, "placed " + state[1] + "x TNT", loc);
            }
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onLavaEmpty(PlayerBucketEmptyEvent event) {
        if (!IkarisConfig.griefWarningDiscordAlerts()) return;
        if (event.getBucket() != Material.LAVA_BUCKET) return;
        Player p = event.getPlayer();
        if (!isNewPlayer(p)) return;
        alertGrief(p, "poured lava", event.getBlock().getLocation());
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onWitherSpawn(CreatureSpawnEvent event) {
        if (!IkarisConfig.griefWarningDiscordAlerts()) return;
        if (event.getEntityType() != EntityType.WITHER || event.getSpawnReason() != CreatureSpawnEvent.SpawnReason.BUILD_WITHER) {
            return;
        }
        Location loc = event.getLocation();
        if (loc.getWorld() == null) return;
        for (Player p : loc.getWorld().getPlayers()) {
            if (p.getLocation().distanceSquared(loc) <= 256.0 && isNewPlayer(p)) {
                alertGrief(p, "spawned a Wither", loc);
                break;
            }
        }
    }

    private static boolean isNewPlayer(Player p) {
        if (p.isOp() || p.hasPermission("ikaris.admin")) return false;
        int ticks = p.getStatistic(Statistic.PLAY_ONE_MINUTE);
        long minutes = ticks / (20L * 60L);
        return minutes < IkarisConfig.griefWarningMaxPlaytimeMinutes();
    }

    private static void alertGrief(Player p, String action, Location loc) {
        String world = loc.getWorld() != null ? loc.getWorld().getName() : "world";
        String coords = String.format("%s (%d, %d, %d)", world, loc.getBlockX(), loc.getBlockY(), loc.getBlockZ());
        IkarisAuditLogger.logGeneral(String.format("[GRIEF-WARN] New player %s %s at %s", p.getName(), action, coords));
        sendAlert(IkarisConfig.griefWarningDiscordWebhookUrl(),
                "grief:" + p.getUniqueId(),
                "New-Player Grief Warning",
                "New player `" + p.getName() + "` " + action + " at `" + coords + "`.",
                0xEF4444);
    }

    private static void sendAlert(String dedicatedUrl, String key, String title, String msg, int color) {
        IkarisDiscordAlerts.sendWithFallback(dedicatedUrl, key, title, msg, color);
    }

    private static void initIpFiles() {
        try {
            Files.createDirectories(IP_HISTORY_FILE.getParent());
            if (!Files.exists(IP_HISTORY_FILE)) Files.writeString(IP_HISTORY_FILE, "{}\n", StandardCharsets.UTF_8);
            if (!Files.exists(PLAYER_IPS_FILE)) Files.writeString(PLAYER_IPS_FILE, "{}\n", StandardCharsets.UTF_8);
        } catch (Throwable ignored) {}
    }

    private static void loadIpHistory() {
        try {
            if (!Files.exists(IP_HISTORY_FILE)) return;
            String raw = Files.readString(IP_HISTORY_FILE, StandardCharsets.UTF_8).trim();
            if (raw.length() < 2) return;
            // One entry per line: "key": ["a", "b"]. Quoted parsing keeps IPv6 addresses (which contain ':') intact.
            for (String line : raw.split("\\R")) {
                Matcher entry = ENTRY.matcher(line);
                if (!entry.matches()) continue;
                String ip = entry.group(1);
                Set<String> set = IP_TO_PLAYERS.computeIfAbsent(ip, k -> ConcurrentHashMap.newKeySet());
                Matcher names = QUOTED.matcher(entry.group(2));
                while (names.find()) {
                    String clean = names.group(1).trim();
                    if (clean.isEmpty()) continue;
                    set.add(clean);
                    PLAYER_TO_IPS.computeIfAbsent(clean, k -> ConcurrentHashMap.newKeySet()).add(ip);
                }
            }
        } catch (Throwable ignored) {}
    }

    private static final java.util.concurrent.atomic.AtomicBoolean SAVE_DIRTY = new java.util.concurrent.atomic.AtomicBoolean(false);
    private static final java.util.concurrent.atomic.AtomicBoolean SAVE_IN_FLIGHT = new java.util.concurrent.atomic.AtomicBoolean(false);

    private static void saveIpHistoryAsync() {
        SAVE_DIRTY.set(true);
        if (!SAVE_IN_FLIGHT.compareAndSet(false, true)) return;
        com.ikaris.core.concurrent.IkarisExecutors.runIo(() -> {
            try {
                while (SAVE_DIRTY.compareAndSet(true, false)) {
                    flushIpHistoryNow();
                }
            } finally {
                SAVE_IN_FLIGHT.set(false);
                if (SAVE_DIRTY.get()) saveIpHistoryAsync();
            }
        }).whenComplete((ignored, failure) -> {
            if (failure != null) SAVE_IN_FLIGHT.set(false);
        });
    }

    private static void flushIpHistoryNow() {
        synchronized (SAVE_LOCK) {
            try {
                Files.createDirectories(IP_HISTORY_FILE.getParent());
                writeAtomic(IP_HISTORY_FILE, serializeMapOfSets(IP_TO_PLAYERS));
                writeAtomic(PLAYER_IPS_FILE, serializeMapOfSets(PLAYER_TO_IPS));
            } catch (Throwable ignored) {}
        }
    }

    static String serializeMapOfSets(Map<String, Set<String>> map) {
        StringBuilder sb = new StringBuilder("{\n");
        boolean firstEntry = true;
        for (Map.Entry<String, Set<String>> e : map.entrySet()) {
            if (!firstEntry) sb.append(",\n");
            firstEntry = false;
            sb.append("  \"").append(escapeJsonKey(e.getKey())).append("\": [");
            Set<String> values = new LinkedHashSet<>(e.getValue());
            boolean firstVal = true;
            for (String v : values) {
                if (!firstVal) sb.append(", ");
                firstVal = false;
                sb.append("\"").append(escapeJsonKey(v)).append("\"");
            }
            sb.append("]");
        }
        if (!firstEntry) sb.append("\n");
        sb.append("}\n");
        return sb.toString();
    }

    private static String escapeJsonKey(String s) {
        if (s == null) return "";
        return s.replace("\\", "\\\\").replace("\"", "\\\"");
    }

    /** Writes to a temp file first so a crash or concurrent read never sees a half-written JSON file. */
    private static void writeAtomic(Path target, String content) throws java.io.IOException {
        Path tmp = target.resolveSibling(target.getFileName() + ".tmp");
        Files.writeString(tmp, content, StandardCharsets.UTF_8);
        try {
            Files.move(tmp, target, java.nio.file.StandardCopyOption.REPLACE_EXISTING, java.nio.file.StandardCopyOption.ATOMIC_MOVE);
        } catch (java.nio.file.AtomicMoveNotSupportedException ex) {
            Files.move(tmp, target, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
        }
    }
}
