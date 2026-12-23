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
    private static final AtomicBoolean SCAN_IN_FLIGHT = new AtomicBoolean(false);
    private static volatile double peakMspt = 0.0;
    private static volatile long lastDropLogMs = 0L;
    private static volatile String lastHotspot = "None";
    private static volatile long pauseScansUntilMs = 0L;
    private static final int AUTO_SCAN_CHUNK_BUDGET = 1200;
    private static long scanRound = 0L;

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
        lastDropLogMs = 0L;
    }

    /** Called on the main server tick; worker threads never query Bukkit state. */
    public static void onTick() {
        double[] tpsArr = Bukkit.getTPS();
        double tps = tpsArr.length > 0 ? Math.min(20.0, tpsArr[0]) : 20.0;
        double mspt = Bukkit.getAverageTickTime();
        IkarisExecutors.updateTickPressure(mspt, tps,
                Math.min(45.0D, IkarisConfig.adaptiveDegradeMspt() + 5.0D),
                Math.min(32.0D, IkarisConfig.adaptiveRecoverMspt() + 2.0D));
        if (mspt > peakMspt) peakMspt = mspt;

        long now = System.currentTimeMillis();
        if (!IkarisConfig.tpsDropMonitor() || (tps >= 18.0 && mspt <= 45.0)) return;
        if (now - lastDropLogMs < 10_000L || isSaveSmoothingActive() || IkarisBurstGuard.isBurstActive()) return;
        if (!SCAN_IN_FLIGHT.compareAndSet(false, true)) return;
        lastDropLogMs = now;
        IkarisChunkTimings.requestSampling(120_000L); // lag detected: start measuring chunk tick time
        if (IkarisConfig.pluginLagAttribution() && mspt > 55.0D) {
            IkarisPluginProfiler.requestSpikeBurst(10_000L);
        }
        try {
            scan(tps, mspt, !IkarisExecutors.isBackgroundThrottled());
        } catch (RuntimeException failure) {
            SCAN_IN_FLIGHT.set(false);
            org.slf4j.LoggerFactory.getLogger(IkarisPerformanceMonitor.class).warn("Hotspot scan skipped", failure);
        }
    }

    private static void scan(double tps, double mspt, boolean sample) {
        final double peak = peakMspt;
        int players = Bukkit.getOnlinePlayers().size();
        scanRound++;

        int chunks = 0;
        int entities = 0;
        List<ChunkEntitiesSnapshot> snapshots = new ArrayList<>();
        for (World w : Bukkit.getWorlds()) {
            if (!sample) {
                chunks += w.getChunkCount();
                entities += w.getEntityCount();
                continue;
            }
            Chunk[] loaded = w.getLoadedChunks();
            chunks += loaded.length;
            entities += w.getEntityCount();
            String wName = w.getName();
            // The automatic scan runs on the server thread exactly when the server is struggling, so it
            // visits at most AUTO_SCAN_CHUNK_BUDGET chunks per world per scan (rotating sample).
            int stride = Math.max(1, (loaded.length + AUTO_SCAN_CHUNK_BUDGET - 1) / AUTO_SCAN_CHUNK_BUDGET);
            int phase = stride > 1 ? (int) (scanRound % stride) : 0;
            for (int ci = phase; ci < loaded.length; ci += stride) {
                Chunk c = loaded[ci];
                if (!c.isEntitiesLoaded()) continue;
                Entity[] ce = c.getEntities();
                int tiles = c.getTileEntities(false).length;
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
        Runnable report = () -> {
            try {
                List<ChunkEntitiesSnapshot> topList = topKSnapshots(snapshots, 3);
                int topN = topList.size();
                StringBuilder top3 = new StringBuilder();
                for (int i = 0; i < topN; i++) {
                    ChunkEntitiesSnapshot s = topList.get(i);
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
                    lastHotspot = sample ? "None" : "Skipped during overload";
                    top3.append(lastHotspot);
                }

                String hotspot = lastHotspot;
                String cause = diagnoseBottleneck(mspt, totalEntities, totalChunks);
                String line = String.format("[%s] TPS=%.2f MSPT=%.2fms Peak=%.2fms Players=%d Entities=%d Chunks=%d TopHotspots=[%s] Cause=%s%n",
                        LocalDateTime.now().format(TS_FMT), tps, mspt, peak,
                        players, totalEntities, totalChunks, top3, cause);
                IkarisAuditLogger.logCategoryAndGeneral("tps_drop.log", "TPS", line.trim());
                org.bukkit.plugin.Plugin plugin = IkarisServerHooks.internalPlugin();
                if (plugin != null && plugin.isEnabled()) {
                    Bukkit.getScheduler().runTask(plugin,
                            () -> Bukkit.getPluginManager().callEvent(
                                    new IkarisTpsDropEvent(tps, mspt, peak, hotspot, cause)));
                }
                if (IkarisConfig.discordWebhookTpsAlerts() && tps < IkarisConfig.discordWebhookTpsThreshold()) {
                    IkarisDiscordAlerts.send("tps_drop", "IkarisMC TPS Drop Alert",
                            String.format("TPS: %.2f | MSPT: %.2fms | Players: %d | Top Hotspot: %s | Cause: %s",
                                    tps, mspt, players, lastHotspot, cause),
                            0xE74C3C);
                }
            } catch (RuntimeException failure) {
                org.slf4j.LoggerFactory.getLogger(IkarisPerformanceMonitor.class).warn("TPS report failed", failure);
            }
        };
        // Under pressure the chunk pool rejects work; the lightweight report has no chunks to sort.
        (sample ? IkarisExecutors.runChunk(report) : IkarisExecutors.runIo(report))
                .whenComplete((ignored, failure) -> SCAN_IN_FLIGHT.set(false));
    }

    /** O(N log K) top-K selector by entity + tile-entity score. */
    private static List<ChunkEntitiesSnapshot> topKSnapshots(List<ChunkEntitiesSnapshot> all, int k) {
        if (all.isEmpty() || k <= 0) return List.of();
        java.util.PriorityQueue<ChunkEntitiesSnapshot> heap = new java.util.PriorityQueue<>(
                k + 1, Comparator.comparingInt(ChunkEntitiesSnapshot::score));
        for (ChunkEntitiesSnapshot s : all) {
            if (heap.size() < k) {
                heap.offer(s);
            } else if (s.score() > heap.peek().score()) {
                heap.poll();
                heap.offer(s);
            }
        }
        List<ChunkEntitiesSnapshot> top = new ArrayList<>(heap);
        top.sort(Comparator.comparingInt(ChunkEntitiesSnapshot::score).reversed());
        return top;
    }

    private static final int HOTSPOT_MIN_SCORE = 25;
    private static final double HOTSPOT_MIN_MS = 0.50D;

    /** True when a chunk is heavy enough (entity/tile score or measured tick time) to be treated as a lag hotspot. */
    public static boolean isHotspotCandidate(int score, double avgMs) {
        return score >= HOTSPOT_MIN_SCORE || avgMs >= HOTSPOT_MIN_MS;
    }

    /** Snapshots loaded chunks on the calling tick thread and ranks lag hotspots on ikaris-chunk-*. */
    public static void sendTopHotspotsAsync(CommandSender sender, String worldName) {
        sendTopHotspotsAsync(sender, worldName, false);
    }

    /**
     * When {@code showAll} is false and the server is healthy (TPS &gt;= 19.0, MSPT &lt; 35 ms),
     * only chunks exceeding {@link #HOTSPOT_MIN_SCORE} or {@link #HOTSPOT_MIN_MS} are listed as hotspots.
     */
    public static void sendTopHotspotsAsync(CommandSender sender, String worldName, boolean showAll) {
        if (IkarisExecutors.isBackgroundThrottled()) {
            sender.sendMessage(ChatColor.RED + "Hotspot scan is temporarily paused while the server recovers from tick overload.");
            return;
        }
        double[] tpsArr = Bukkit.getTPS();
        final double curTps = tpsArr.length > 0 ? Math.min(20.0D, tpsArr[0]) : 20.0D;
        final double curMspt = Bukkit.getAverageTickTime();
        final boolean serverHealthy = curTps >= 19.0D && curMspt < 35.0D;

        List<World> targetWorlds;
        if (worldName != null && !worldName.isBlank()) {
            World specific = Bukkit.getWorld(worldName);
            if (specific == null) {
                java.util.StringJoiner joiner = new java.util.StringJoiner(", ");
                for (World w : Bukkit.getWorlds()) joiner.add(w.getName());
                sender.sendMessage(ChatColor.RED + "World '" + worldName + "' not found. Available: " + joiner);
                return;
            }
            targetWorlds = List.of(specific);
        } else {
            targetWorlds = Bukkit.getWorlds();
        }
        boolean timingWasEmpty = !IkarisChunkTimings.hasData();
        // Only start the 2-minute sampling window when server is lagging or admin explicitly asks for all chunks.
        if (!serverHealthy || showAll) {
            IkarisChunkTimings.requestSampling(120_000L);
        }
        List<ChunkEntitiesSnapshot> snapshots = new ArrayList<>();
        for (World w : targetWorlds) {
            String wName = w.getName();
            for (Chunk c : w.getLoadedChunks()) {
                if (!c.isEntitiesLoaded()) continue;
                Entity[] ce = c.getEntities();
                int tiles = c.getTileEntities(false).length;
                if (ce.length == 0 && tiles == 0) continue;
                EntityType[] types = new EntityType[ce.length];
                for (int i = 0; i < ce.length; i++) {
                    types[i] = ce[i].getType();
                }
                snapshots.add(new ChunkEntitiesSnapshot(wName, c.getX(), c.getZ(), tiles, types));
            }
        }
        IkarisExecutors.runChunk(() -> {
            record RankedChunk(ChunkEntitiesSnapshot snap, double avgMs, double rank) {}
            boolean hasTimings = IkarisChunkTimings.hasData();
            // Entities and tile entities dominate chunk cost; measured random-tick time is added as a bonus
            // (1 ms of random ticking counts as 1000 points). Lookup avgMs ONCE per chunk.
            java.util.PriorityQueue<RankedChunk> heap = new java.util.PriorityQueue<>(
                    6, Comparator.comparingDouble(RankedChunk::rank));
            for (ChunkEntitiesSnapshot s : snapshots) {
                double ms = hasTimings ? IkarisChunkTimings.avgMs(s.world(), s.x(), s.z()) : -1.0D;
                if (!showAll && serverHealthy && !isHotspotCandidate(s.score(), ms)) continue;
                double rank = s.score() + Math.max(0.0D, ms) * 1000.0D;
                if (heap.size() < 5) {
                    heap.offer(new RankedChunk(s, ms, rank));
                } else if (rank > heap.peek().rank()) {
                    heap.poll();
                    heap.offer(new RankedChunk(s, ms, rank));
                }
            }
            List<RankedChunk> ranked = new ArrayList<>(heap);
            ranked.sort(Comparator.comparingDouble(RankedChunk::rank).reversed());
            int limit = ranked.size();
            List<String> lines = new ArrayList<>(limit);
            List<ChunkEntitiesSnapshot> topSnaps = new ArrayList<>(limit);
            for (int i = 0; i < limit; i++) {
                RankedChunk rc = ranked.get(i);
                ChunkEntitiesSnapshot snapshot = rc.snap();
                topSnaps.add(snapshot);
                String dominant = snapshot.types().length > 0 ? dominantType(snapshot.types()) : "TILES";
                String msptTag = rc.avgMs() >= 0.0D ? String.format(" | %.2fms", rc.avgMs()) : "";
                lines.add(String.format("#%d %s (%d, %d) -> Entities: %d (%s) | Tiles: %d%s",
                        i + 1, snapshot.world(), snapshot.x(), snapshot.z(),
                        snapshot.types().length, dominant, snapshot.tileEntities(), msptTag));
            }
            org.bukkit.plugin.Plugin plugin = IkarisServerHooks.internalPlugin();
            if (plugin == null || !plugin.isEnabled()) return;
            Bukkit.getScheduler().runTask(plugin, () -> {
                if (sender instanceof org.bukkit.entity.Player pl && !pl.isOnline()) return;
                String scope = (worldName != null && !worldName.isBlank()) ? " in " + worldName : " (all worlds)";
                if (limit == 0) {
                    if (serverHealthy && !showAll) {
                        sender.sendMessage(ChatColor.GREEN + String.format(
                                "No lag hotspots detected%s — server is healthy (TPS: %.2f, MSPT: %.1fms).",
                                scope, curTps, curMspt));
                        sender.sendMessage(ChatColor.GRAY + "Use /ikaris hotspots all to inspect the busiest chunks anyway.");
                    } else {
                        sender.sendMessage(ChatColor.GRAY + "No loaded chunks with entities or tile entities" + scope + ".");
                    }
                    return;
                }
                String label = (serverHealthy && showAll) ? " Busiest Chunks (non-lagging)" : " Top " + limit + " Chunk Hotspots";
                sender.sendMessage(ChatColor.AQUA + String.format("IkarisMC%s%s | TPS: %.2f | MSPT: %.1fms:",
                        label, scope, curTps, curMspt));
                if (timingWasEmpty && IkarisChunkTimings.isSampling()) {
                    sender.sendMessage(ChatColor.GRAY + "Chunk tick timing is now being sampled for 2 minutes; run this again for ms values.");
                }
                for (int i = 0; i < limit; i++) {
                    ChunkEntitiesSnapshot snapshot = topSnaps.get(i);
                    int tpX = snapshot.x() * 16 + 8;
                    int tpZ = snapshot.z() * 16 + 8;
                    String line = ChatColor.YELLOW + lines.get(i) + " ";
                    if (sender instanceof org.bukkit.entity.Player player && player.getWorld().getName().equals(snapshot.world())) {
                        World w = player.getWorld();
                        int tpY = (w.getEnvironment() == World.Environment.NETHER)
                                ? 100
                                : Math.max(w.getMinHeight() + 1, w.getHighestBlockYAt(tpX, tpZ) + 1);
                        net.md_5.bungee.api.chat.TextComponent message = new net.md_5.bungee.api.chat.TextComponent(line);
                        net.md_5.bungee.api.chat.TextComponent teleport = new net.md_5.bungee.api.chat.TextComponent(ChatColor.GREEN + "[TP]");
                        teleport.setClickEvent(new net.md_5.bungee.api.chat.ClickEvent(
                                net.md_5.bungee.api.chat.ClickEvent.Action.RUN_COMMAND,
                                "/tp " + tpX + " " + tpY + " " + tpZ));
                        teleport.setHoverEvent(new net.md_5.bungee.api.chat.HoverEvent(
                                net.md_5.bungee.api.chat.HoverEvent.Action.SHOW_TEXT,
                                new net.md_5.bungee.api.chat.ComponentBuilder("Click to teleport to (" + tpX + ", " + tpY + ", " + tpZ + ")").create()));
                        message.addExtra(teleport);
                        player.spigot().sendMessage(message);
                    } else {
                        sender.sendMessage(line + "[" + snapshot.world() + ": " + tpX + ", " + tpZ + "]");
                    }
                }
            });
        }).whenComplete((ignored, failure) -> {
            if (failure != null) {
                org.bukkit.plugin.Plugin plugin = IkarisServerHooks.internalPlugin();
                if (plugin != null && plugin.isEnabled()) {
                    Bukkit.getScheduler().runTask(plugin, () -> {
                        if (sender instanceof org.bukkit.entity.Player pl && !pl.isOnline()) return;
                        sender.sendMessage(ChatColor.RED + "Hotspot scan could not complete: " + failure.getMessage());
                    });
                }
            }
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
        if (limit <= 0) return List.of();
        List<World> worlds = world != null ? List.of(world) : Bukkit.getWorlds();
        List<HotspotSnapshot> out = new ArrayList<>();
        for (World w : worlds) {
            String wName = w.getName();
            for (Chunk c : w.getLoadedChunks()) {
                if (!c.isEntitiesLoaded()) continue;
                Entity[] ce = c.getEntities();
                int tiles = c.getTileEntities(false).length;
                if (ce.length == 0 && tiles == 0) continue;
                EntityType[] types = new EntityType[ce.length];
                for (int i = 0; i < ce.length; i++) types[i] = ce[i].getType();
                String dom = types.length > 0 ? dominantType(types) : "TILES";
                int score = types.length + (tiles * 2);
                out.add(new HotspotSnapshot(wName, c.getX(), c.getZ(), types.length, tiles, dom, score));
            }
        }
        out.sort(Comparator.comparingInt(HotspotSnapshot::score).reversed());
        int end = Math.min(limit, out.size());
        return end == out.size() ? out : new ArrayList<>(out.subList(0, end));
    }

    public static double peakMspt() { return peakMspt; }
    public static String lastHotspot() { return lastHotspot; }

    public static String diagnoseBottleneck() {
        double mspt = Bukkit.getAverageTickTime();
        int chunks = 0;
        int entities = 0;
        for (World w : Bukkit.getWorlds()) {
            chunks += w.getChunkCount();
            entities += w.getEntityCount();
        }
        return diagnoseBottleneck(mspt, entities, chunks);
    }

    private static String diagnoseBottleneck(double mspt, int entities, int chunks) {
        IkarisMemoryGuard.Snapshot mem = IkarisMemoryGuard.snapshot();
        if (mspt < 35.0 && mem.status() == IkarisMemoryGuard.Status.HEALTHY) return "Healthy";
        if (mem.status() == IkarisMemoryGuard.Status.GC_PRESSURE || IkarisMemoryGuard.hadRecentGcSpike()) {
            return String.format("GC pause pressure (%.1f%% GC, %.0f%% heap)", mem.gcTimePercent(), mem.usedPercent());
        }
        if (mem.status() == IkarisMemoryGuard.Status.LEAK_SUSPECT) {
            return String.format("Possible memory leak (%.0f%% heap, streak %d)", mem.usedPercent(), mem.risingBaselineStreak());
        }
        if (IkarisBurstGuard.isBurstActive()) {
            return IkarisBurstGuard.lastReason();
        }
        if (entities > 1500 && IkarisEntityManager.lastThrottledMobs() < entities / 3) {
            return "High active entity count (" + entities + ")";
        }
        if (chunks > 2000) return "High loaded chunk count (" + chunks + ")";
        if (IkarisExecutors.ioQueueSize() >= 48) return "Heavy async I/O queue (" + IkarisExecutors.ioQueueSize() + "/64)";
        return "Main tick / plugin workload";
    }
}
