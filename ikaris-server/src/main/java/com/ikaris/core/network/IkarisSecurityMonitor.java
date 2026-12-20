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
        boolean hasDedicated = dedicatedUrl != null && !dedicatedUrl.isEmpty();
        if (!hasDedicated && !IkarisConfig.discordWebhookEnabled()) return;
        String url = hasDedicated ? dedicatedUrl : IkarisConfig.discordWebhookUrl();
        IkarisDiscordAlerts.sendToUrl(url, key, title, msg, color);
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

    private static void saveIpHistoryAsync() {
        com.ikaris.core.concurrent.IkarisExecutors.runIo(() -> {
            synchronized (SAVE_LOCK) {
            try {
                Files.createDirectories(IP_HISTORY_FILE.getParent());
                StringBuilder sb = new StringBuilder("{\n");
                int i = 0;
                int size = IP_TO_PLAYERS.size();
                for (Map.Entry<String, Set<String>> e : IP_TO_PLAYERS.entrySet()) {
                    sb.append("  \"").append(e.getKey()).append("\": [");
                    Set<String> names = new LinkedHashSet<>(e.getValue());
                    int j = 0;
                    for (String n : names) {
                        sb.append("\"").append(n.replace("\"", "")).append("\"");
                        if (++j < names.size()) sb.append(", ");
                    }
                    sb.append("]");
                    if (++i < size) sb.append(",");
                    sb.append("\n");
                }
                sb.append("}\n");
                writeAtomic(IP_HISTORY_FILE, sb.toString());

                StringBuilder psb = new StringBuilder("{\n");
                int pi = 0;
                int psize = PLAYER_TO_IPS.size();
                for (Map.Entry<String, Set<String>> e : PLAYER_TO_IPS.entrySet()) {
                    psb.append("  \"").append(e.getKey().replace("\"", "")).append("\": [");
                    Set<String> ips = new LinkedHashSet<>(e.getValue());
                    int pj = 0;
                    for (String addr : ips) {
                        psb.append("\"").append(addr.replace("\"", "")).append("\"");
                        if (++pj < ips.size()) psb.append(", ");
                    }
                    psb.append("]");
                    if (++pi < psize) psb.append(",");
                    psb.append("\n");
                }
                psb.append("}\n");
                writeAtomic(PLAYER_IPS_FILE, psb.toString());
            } catch (Throwable ignored) {}
            }
        });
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
