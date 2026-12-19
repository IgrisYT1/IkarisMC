package com.ikaris.core.concurrent;

import com.ikaris.api.HotspotSnapshot;
import com.ikaris.api.IkarisTpsDropEvent;
import com.ikaris.core.IkarisAuditLogger;
import com.ikaris.core.IkarisServerHooks;
import com.ikaris.core.network.IkarisDiscordAlerts;
import com.ikaris.core.config.IkarisConfig;
import com.ikaris.entity.IkarisEntityManager;
import org.bukkit.Bukkit;
import org.bukkit.ChatColor;
import org.bukkit.Chunk;
import org.bukkit.World;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Entity;
import org.bukkit.entity.EntityType;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Monitors server TPS/MSPT and offloads TPS drop & hotspot chunk diagnostics to ikaris-worker-* / ikaris-io-*.
 */
public final class IkarisPerformanceMonitor {

    private static final DateTimeFormatter TS_FMT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");
    private static final AtomicBoolean HOTSPOT_SCAN_REQUESTED = new AtomicBoolean(false);
    private static final AtomicBoolean SCAN_IN_FLIGHT = new AtomicBoolean(false);
    private static volatile double peakMspt = 0.0;
    private static volatile long lastDropLogMs = 0L;
    private static volatile String lastHotspot = "None";
    private static volatile long pauseScansUntilMs = 0L;

    private record ChunkEntitiesSnapshot(String world, int x, int z, int tileEntities, EntityType[] types) {
        int score() { return types.length + (tileEntities * 2); }
    }

    private IkarisPerformanceMonitor() {}

    public static void notifyWorldSave() {
        if (IkarisConfig.worldSaveSmoothing()) {
            pauseScansUntilMs = System.currentTimeMillis() + 1500L;
        }
    }

    public static boolean isSaveSmoothingActive() {
        return System.currentTimeMillis() < pauseScansUntilMs;
    }

    /** Initializes the monitor. Bukkit metrics are sampled only from the server thread. */
    public static void start() {
        HOTSPOT_SCAN_REQUESTED.set(false);
        lastDropLogMs = 0L;
    }

    /** Called on the main server tick; worker threads never query Bukkit state. */
    public static void onTick() {
        double[] tpsArr = Bukkit.getTPS();
        double tps = tpsArr.length > 0 ? Math.min(20.0, tpsArr[0]) : 20.0;
        double mspt = Bukkit.getAverageTickTime();
        IkarisExecutors.updateTickPressure(mspt, tps);
        if (mspt > peakMspt) peakMspt = mspt;

        long now = System.currentTimeMillis();
        if (IkarisConfig.tpsDropMonitor() && (tps < 18.0 || mspt > 45.0)
                && now - lastDropLogMs >= 10_000L) {
            lastDropLogMs = now;
            HOTSPOT_SCAN_REQUESTED.set(true);
        }
        if (isSaveSmoothingActive()) return;
        if (IkarisExecutors.isBackgroundThrottled()) {
            HOTSPOT_SCAN_REQUESTED.set(true);
            return;
        }
        if (!HOTSPOT_SCAN_REQUESTED.compareAndSet(true, false)) return;
        if (!SCAN_IN_FLIGHT.compareAndSet(false, true)) return;

        int players = Bukkit.getOnlinePlayers().size();

        int chunks = 0;
        int entities = 0;
        List<ChunkEntitiesSnapshot> snapshots = new ArrayList<>();
        for (World w : Bukkit.getWorlds()) {
            Chunk[] loaded = w.getLoadedChunks();
            chunks += loaded.length;
            entities += w.getEntityCount();
            String wName = w.getName();
            for (Chunk c : loaded) {
                Entity[] ce = c.getEntities();
                int tiles = c.getTileEntities().length;
                if (ce.length > 0 || tiles > 0) {
                    EntityType[] types = new EntityType[ce.length];
                    for (int i = 0; i < ce.length; i++) {
                        types[i] = ce[i].getType();
                    }
                    snapshots.add(new ChunkEntitiesSnapshot(wName, c.getX(), c.getZ(), tiles, types));
                }
            }
        }

        final int totalChunks = chunks;
        final int totalEntities = entities;
        IkarisExecutors.runChunk(() -> {
            try {
                snapshots.sort(Comparator.comparingInt(ChunkEntitiesSnapshot::score).reversed());
                int topN = Math.min(3, snapshots.size());
                StringBuilder top3 = new StringBuilder();
                for (int i = 0; i < topN; i++) {
                    ChunkEntitiesSnapshot s = snapshots.get(i);
                    String dom = s.types().length > 0 ? dominantType(s.types()) : "TILES";
                    String entry = String.format("#%d:%s(%d,%d:%d %s,tiles=%d)",
                            i + 1, s.world(), s.x(), s.z(), s.types().length, dom, s.tileEntities());
                    if (i == 0) {
                        lastHotspot = String.format("%s(%d,%d:%d %s)",
                                s.world(), s.x(), s.z(), s.types().length, dom);
                    } else {
                        top3.append(" | ");
                    }
                    top3.append(entry);
                }
                if (topN == 0) {
                    lastHotspot = "None";
                    top3.append("None");
                }

                String cause = diagnoseBottleneck(mspt, totalEntities, totalChunks);
                String line = String.format("[%s] TPS=%.2f MSPT=%.2fms Peak=%.2fms Players=%d Entities=%d Chunks=%d TopHotspots=[%s] Cause=%s%n",
                        LocalDateTime.now().format(TS_FMT), tps, mspt, peakMspt,
                        players, totalEntities, totalChunks, top3, cause);
                IkarisAuditLogger.logCategoryAndGeneral("tps_drop.log", "TPS", line.trim());
                org.bukkit.plugin.Plugin plugin = IkarisServerHooks.internalPlugin();
                if (plugin != null && plugin.isEnabled()) {
                    Bukkit.getScheduler().runTask(plugin,
                            () -> Bukkit.getPluginManager().callEvent(
                                    new IkarisTpsDropEvent(tps, mspt, peakMspt, lastHotspot, cause)));
                }
                if (IkarisConfig.discordWebhookTpsAlerts() && tps < IkarisConfig.discordWebhookTpsThreshold()) {
                    IkarisDiscordAlerts.send("tps_drop", "IkarisMC TPS Drop Alert",
                            String.format("TPS: %.2f | MSPT: %.2fms | Players: %d | Top Hotspot: %s | Cause: %s",
                                    tps, mspt, players, lastHotspot, cause),
                            0xE74C3C);
                }
            } finally {
                SCAN_IN_FLIGHT.set(false);
            }
        }).whenComplete((ignored, failure) -> {
            // Also release the gate if the bounded executor rejects this scan.
            if (failure != null) SCAN_IN_FLIGHT.set(false);
        });
    }

    /** Snapshots loaded chunks on the calling tick thread and ranks the top 5 laggiest chunks on ikaris-worker-*. */
    public static void sendTopHotspotsAsync(CommandSender sender, String worldName) {
        if (IkarisExecutors.isBackgroundThrottled()) {
            sender.sendMessage(ChatColor.RED + "Hotspot scan is temporarily paused while the server recovers from tick overload.");
            return;
        }
        List<World> targetWorlds;
        if (worldName != null && !worldName.isBlank()) {
            World specific = Bukkit.getWorld(worldName);
            if (specific == null) {
                String available = String.join(", ", Bukkit.getWorlds().stream().map(World::getName).toList());
                sender.sendMessage(ChatColor.RED + "World '" + worldName + "' not found. Available: " + available);
                return;
            }
            targetWorlds = List.of(specific);
        } else {
            targetWorlds = Bukkit.getWorlds();
        }
        List<ChunkEntitiesSnapshot> snapshots = new ArrayList<>();
        for (World w : targetWorlds) {
            String wName = w.getName();
            for (Chunk c : w.getLoadedChunks()) {
                Entity[] ce = c.getEntities();
                int tiles = c.getTileEntities().length;
                if (ce.length == 0 && tiles == 0) continue;
                EntityType[] types = new EntityType[ce.length];
                for (int i = 0; i < ce.length; i++) {
                    types[i] = ce[i].getType();
                }
                snapshots.add(new ChunkEntitiesSnapshot(wName, c.getX(), c.getZ(), tiles, types));
            }
        }
        IkarisExecutors.runChunk(() -> {
            snapshots.sort(Comparator.comparingInt(ChunkEntitiesSnapshot::score).reversed());
            int limit = Math.min(5, snapshots.size());
            List<String> lines = new ArrayList<>(limit);
            for (int i = 0; i < limit; i++) {
                ChunkEntitiesSnapshot snapshot = snapshots.get(i);
                String dominant = snapshot.types().length > 0 ? dominantType(snapshot.types()) : "TILES";
                lines.add(String.format("#%d %s (%d, %d) -> Entities: %d (%s) | Tiles: %d",
                        i + 1, snapshot.world(), snapshot.x(), snapshot.z(),
                        snapshot.types().length, dominant, snapshot.tileEntities()));
            }
            org.bukkit.plugin.Plugin plugin = IkarisServerHooks.internalPlugin();
            if (plugin == null || !plugin.isEnabled()) return;
            Bukkit.getScheduler().runTask(plugin, () -> {
                String scope = (worldName != null && !worldName.isBlank()) ? " in " + worldName : " (all worlds)";
                sender.sendMessage(ChatColor.AQUA + "IkarisMC Top " + limit + " Chunk Hotspots" + scope + ":");
                if (limit == 0) {
                    sender.sendMessage(ChatColor.GRAY + "No entities or tile entities loaded.");
                    return;
                }
                for (int i = 0; i < limit; i++) {
                    ChunkEntitiesSnapshot snapshot = snapshots.get(i);
                    int tpX = snapshot.x() * 16 + 8;
                    int tpZ = snapshot.z() * 16 + 8;
                    String line = ChatColor.YELLOW + lines.get(i) + " ";
                    if (sender instanceof org.bukkit.entity.Player player) {
                        net.md_5.bungee.api.chat.TextComponent message = new net.md_5.bungee.api.chat.TextComponent(line);
                        net.md_5.bungee.api.chat.TextComponent teleport = new net.md_5.bungee.api.chat.TextComponent(ChatColor.GREEN + "[TP]");
                        teleport.setClickEvent(new net.md_5.bungee.api.chat.ClickEvent(
                                net.md_5.bungee.api.chat.ClickEvent.Action.RUN_COMMAND,
                                "/tp " + tpX + " 100 " + tpZ));
                        teleport.setHoverEvent(new net.md_5.bungee.api.chat.HoverEvent(
                                net.md_5.bungee.api.chat.HoverEvent.Action.SHOW_TEXT,
                                new net.md_5.bungee.api.chat.ComponentBuilder("Click to teleport to (" + tpX + ", 100, " + tpZ + ")").create()));
                        message.addExtra(teleport);
                        player.spigot().sendMessage(message);
                    } else {
                        sender.sendMessage(line + "[tp " + tpX + " ~ " + tpZ + "]");
                    }
                }
            });
        });
    }

    private static String dominantType(EntityType[] types) {
        Map<EntityType, Integer> counts = new EnumMap<>(EntityType.class);
        EntityType best = EntityType.UNKNOWN;
        int bestCount = 0;
        for (EntityType type : types) {
            int c = counts.merge(type, 1, Integer::sum);
            if (c > bestCount) {
                bestCount = c;
                best = type;
            }
        }
        return best.name();
    }


    public static List<HotspotSnapshot> snapshotHotspots(World world, int limit) {
        List<World> worlds = world != null ? List.of(world) : Bukkit.getWorlds();
        List<HotspotSnapshot> out = new ArrayList<>();
        for (World w : worlds) {
            String wName = w.getName();
            for (Chunk c : w.getLoadedChunks()) {
                Entity[] ce = c.getEntities();
                int tiles = c.getTileEntities().length;
                if (ce.length == 0 && tiles == 0) continue;
                EntityType[] types = new EntityType[ce.length];
                for (int i = 0; i < ce.length; i++) types[i] = ce[i].getType();
                String dom = types.length > 0 ? dominantType(types) : "TILES";
                int score = types.length + (tiles * 2);
                out.add(new HotspotSnapshot(wName, c.getX(), c.getZ(), types.length, tiles, dom, score));
            }
        }
        out.sort(Comparator.comparingInt(HotspotSnapshot::score).reversed());
        return out.subList(0, Math.min(Math.max(0, limit), out.size()));
    }

    public static double peakMspt() { return peakMspt; }
    public static String lastHotspot() { return lastHotspot; }

    public static String diagnoseBottleneck() {
        double mspt = Bukkit.getAverageTickTime();
        int chunks = 0;
        int entities = 0;
        for (World w : Bukkit.getWorlds()) {
            chunks += w.getLoadedChunks().length;
            entities += w.getEntityCount();
        }
        return diagnoseBottleneck(mspt, entities, chunks);
    }

    private static String diagnoseBottleneck(double mspt, int entities, int chunks) {
        if (mspt < 35.0) return "Healthy";
        if (entities > 1500 && IkarisEntityManager.lastThrottledMobs() < entities / 3) {
            return "High active entity count (" + entities + ")";
        }
        if (chunks > 2000) return "High loaded chunk count (" + chunks + ")";
        if (IkarisExecutors.ioQueueSize() > 512) return "Heavy async I/O queue (" + IkarisExecutors.ioQueueSize() + ")";
        return "Main tick / plugin workload";
    }
}
