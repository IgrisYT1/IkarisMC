package com.ikaris.entity;

import com.ikaris.core.concurrent.IkarisExecutors;
import com.ikaris.core.concurrent.IkarisPerformanceMonitor;
import com.ikaris.core.config.IkarisConfig;
import org.bukkit.Bukkit;
import org.bukkit.ChatColor;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Item;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Mob;
import org.bukkit.entity.Player;
import org.bukkit.entity.Villager;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Queue;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * High-Throughput Parallel Entity Activation Optimizer:
 * - Skips completely when 0 players are online or during world-save smoothing
 * - Uses flat primitive coordinate arrays (minimal GC)
 * - Splits large worlds across {@link IkarisExecutors#workerPool()} in parallel 256-mob slices
 * - Applies setAware() and stuck-pathfinding backoff with a per-tick budget (max 250/tick)
 */
public final class IkarisEntityManager {

    private static final int SLICE_SIZE = 256;
    private static final int MAX_COMMITS_PER_TICK = 250;
    private static final AtomicInteger LAST_TOTAL = new AtomicInteger();
    private static final AtomicInteger LAST_THROTTLED = new AtomicInteger();
    private static final AtomicBoolean SCAN_IN_FLIGHT = new AtomicBoolean(false);
    private static final Queue<Mob> pendingPause = new ConcurrentLinkedQueue<>();
    private static final Queue<Mob> pendingWake = new ConcurrentLinkedQueue<>();
    private static final Queue<Mob> pendingStopPath = new ConcurrentLinkedQueue<>();
    private static final Map<UUID, long[]> stuckTracker = new ConcurrentHashMap<>();
    private static volatile long lastScanMs = 0L;

    private IkarisEntityManager() {}

    public static void tick() {
        int budget = MAX_COMMITS_PER_TICK;
        Mob m;
        while (budget > 0 && (m = pendingPause.poll()) != null) {
            if (m.isValid() && m.isAware()) {
                m.setAware(false);
                budget--;
            }
        }
        while (budget > 0 && (m = pendingWake.poll()) != null) {
            if (m.isValid() && !m.isAware()) {
                m.setAware(true);
                budget--;
            }
        }
        while (budget > 0 && (m = pendingStopPath.poll()) != null) {
            if (m.isValid() && m.getPathfinder().hasPath()) {
                m.getPathfinder().stopPathfinding();
                budget--;
            }
        }

        if (!IkarisConfig.entityAiOptimizer() || Bukkit.getOnlinePlayers().isEmpty() || IkarisPerformanceMonitor.isSaveSmoothingActive()) return;

        double mspt = Bukkit.getAverageTickTime();
        double[] tpsArr = Bukkit.getTPS();
        double tps = tpsArr.length > 0 ? Math.min(20.0D, tpsArr[0]) : 20.0D;
        final boolean denseCapActive = tps < 18.5D;
        long interval = (mspt > 38.0) ? 1000L : ((mspt < 25.0 && LAST_TOTAL.get() < 200) ? 4000L : 2000L);
        long now = System.currentTimeMillis();
        if (now - lastScanMs < interval || !SCAN_IN_FLIGHT.compareAndSet(false, true)) return;
        lastScanMs = now;

        List<World> worlds = Bukkit.getWorlds();
        if (worlds.isEmpty()) {
            SCAN_IN_FLIGHT.set(false);
            return;
        }

        record WorldBatch(double[] pCoords, Mob[] mobs, UUID[] mobIds, double[] mCoords,
                          boolean[] aware, boolean[] villager, boolean[] boxed, boolean[] hasPath) {}
        List<WorldBatch> batches = new ArrayList<>(worlds.size());

        boolean boxCheck = IkarisConfig.villagerBoxAiPause();
        boolean stuckCheck = IkarisConfig.stuckMobAiBackoff();
        for (World w : worlds) {
            List<Player> players = w.getPlayers();
            if (players.isEmpty()) continue;
            double[] pCoords = new double[players.size() * 3];
            for (int i = 0; i < players.size(); i++) {
                Location l = players.get(i).getLocation();
                int idx = i * 3;
                pCoords[idx] = l.getX();
                pCoords[idx + 1] = l.getY();
                pCoords[idx + 2] = l.getZ();
            }
            List<Mob> mobList = new ArrayList<>();
            for (Entity e : w.getEntities()) {
                if (e instanceof Mob mob && !mob.isDead()) mobList.add(mob);
            }
            if (mobList.isEmpty()) continue;
            int n = mobList.size();
            Mob[] mobs = mobList.toArray(new Mob[0]);
            UUID[] mobIds = new UUID[n];
            double[] mCoords = new double[n * 3];
            boolean[] aware = new boolean[n];
            boolean[] villager = new boolean[n];
            boolean[] boxed = new boolean[n];
            boolean[] hasPath = new boolean[n];
            for (int i = 0; i < n; i++) {
                Mob mob = mobs[i];
                // Capture all Bukkit entity identity on the server thread. Worker
                // threads below operate only on primitive snapshots and UUIDs.
                mobIds[i] = mob.getUniqueId();
                Location ml = mob.getLocation();
                int idx = i * 3;
                mCoords[idx] = ml.getX();
                mCoords[idx + 1] = ml.getY();
                mCoords[idx + 2] = ml.getZ();
                aware[i] = mob.isAware();
                villager[i] = (mob instanceof Villager);
                boxed[i] = boxCheck && villager[i] && isBoxedVillager(ml);
                hasPath[i] = stuckCheck && aware[i] && !villager[i] && mob.getPathfinder().hasPath();
            }
            batches.add(new WorldBatch(pCoords, mobs, mobIds, mCoords, aware, villager, boxed, hasPath));
        }

        if (batches.isEmpty()) {
            SCAN_IN_FLIGHT.set(false);
            return;
        }

        double range = IkarisConfig.entityActivationRange();
        double rangeSq = range * range;
        double vRange = IkarisConfig.villagerActivationRange();
        double vRangeSq = vRange * vRange;
        int denseCap = IkarisConfig.denseMobAiCapPerChunk();

        IkarisExecutors.runWorker(() -> {
            try {
                AtomicInteger total = new AtomicInteger(0);
                AtomicInteger throttled = new AtomicInteger(0);
                List<CompletableFuture<Void>> sliceFutures = new ArrayList<>();

                for (WorldBatch wb : batches) {
                    int mCount = wb.mobs().length;
                    total.addAndGet(mCount);

                    Map<Long, Integer> chunkSeq = new HashMap<>();
                    int[] inChunkIndex = new int[mCount];
                    double[] mc = wb.mCoords();
                    for (int i = 0; i < mCount; i++) {
                        int mi = i * 3;
                        int cx = ((int) Math.floor(mc[mi])) >> 4;
                        int cz = ((int) Math.floor(mc[mi + 2])) >> 4;
                        long chunkKey = (((long) cx) << 32) | (cz & 0xffffffffL);
                        inChunkIndex[i] = chunkSeq.merge(chunkKey, 1, Integer::sum);
                    }

                    for (int start = 0; start < mCount; start += SLICE_SIZE) {
                        final int s = start;
                        final int end = Math.min(mCount, start + SLICE_SIZE);
                        sliceFutures.add(IkarisExecutors.runWorker(() -> {
                            double[] pc = wb.pCoords();
                            for (int i = s; i < end; i++) {
                                int mi = i * 3;
                                double mx = mc[mi], my = mc[mi + 1], mz = mc[mi + 2];
                                double minSq = Double.MAX_VALUE;
                                for (int p = 0; p < pc.length; p += 3) {
                                    double dx = mx - pc[p];
                                    double dy = my - pc[p + 1];
                                    double dz = mz - pc[p + 2];
                                    double d = dx * dx + dy * dy + dz * dz;
                                    if (d < minSq) minSq = d;
                                }
                                double limitSq = wb.villager()[i] ? vRangeSq : rangeSq;
                                boolean nearPlayerVillager = wb.villager()[i] && minSq <= 64.0D;
                                boolean shouldPause = !nearPlayerVillager && (wb.boxed()[i] || (minSq > limitSq) || (denseCapActive && inChunkIndex[i] > denseCap));
                                if (shouldPause) {
                                    throttled.incrementAndGet();
                                    if (wb.aware()[i]) pendingPause.offer(wb.mobs()[i]);
                                } else {
                                    if (!wb.aware()[i]) {
                                        pendingWake.offer(wb.mobs()[i]);
                                    } else if (wb.hasPath()[i]) {
                                        long packedPos = (((long) (int) Math.floor(mx)) << 38)
                                                | (((long) ((int) Math.floor(my) & 0xFFF)) << 26)
                                                | ((long) ((int) Math.floor(mz) & 0x3FFFFFF));
                                        UUID id = wb.mobIds()[i];
                                        long[] state = stuckTracker.computeIfAbsent(id, k -> new long[]{packedPos, 0L});
                                        if (state[0] == packedPos) {
                                            state[1]++;
                                            if (state[1] >= 2L) {
                                                state[1] = 0L;
                                                pendingStopPath.offer(wb.mobs()[i]);
                                            }
                                        } else {
                                            state[0] = packedPos;
                                            state[1] = 0L;
                                        }
                                    }
                                }
                            }
                        }));
                    }
                }

                CompletableFuture.allOf(sliceFutures.toArray(new CompletableFuture[0])).join();
                LAST_TOTAL.set(total.get());
                LAST_THROTTLED.set(throttled.get());
                if (stuckTracker.size() > 4096) {
                    stuckTracker.clear();
                }
            } finally {
                SCAN_IN_FLIGHT.set(false);
            }
        }).whenComplete((ignored, failure) -> {
            // The task body cannot execute its finally block if the executor rejects
            // submission, so release the scan gate here as well.
            if (failure != null) SCAN_IN_FLIGHT.set(false);
        });
    }

    private static boolean isBoxedVillager(Location loc) {
        Block feet = loc.getBlock();
        Block head = feet.getRelative(0, 1, 0);
        int blockedSides = 0;
        int[][] dirs = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}};
        for (int[] d : dirs) {
            Block adjFeet = feet.getRelative(d[0], 0, d[1]);
            Block adjHead = head.getRelative(d[0], 0, d[1]);
            if (!adjFeet.isPassable() || !adjHead.isPassable()) {
                blockedSides++;
            }
        }
        return blockedSides == 4;
    }

    public static int lastTotalMobs() { return LAST_TOTAL.get(); }
    public static int lastThrottledMobs() { return LAST_THROTTLED.get(); }

    public static void registerCommand(org.bukkit.command.CommandMap map) {
        map.register("ikaris", new Command("entities") {
            @Override
            public boolean execute(CommandSender sender, String label, String[] args) {
                List<World> targetWorlds;
                String scope;
                if (args.length > 0 && !args[0].isBlank()) {
                    World w = Bukkit.getWorld(args[0]);
                    if (w == null) {
                        String available = String.join(", ", Bukkit.getWorlds().stream().map(World::getName).toList());
                        sender.sendMessage(ChatColor.RED + "World '" + args[0] + "' not found. Available: " + available);
                        return true;
                    }
                    targetWorlds = List.of(w);
                    scope = w.getName();
                } else {
                    targetWorlds = Bukkit.getWorlds();
                    scope = "all worlds";
                }

                int total = 0;
                int items = 0;
                for (World w : targetWorlds) {
                    for (Entity e : w.getEntities()) {
                        if (e instanceof LivingEntity) total++;
                        else if (e instanceof Item) items++;
                    }
                }
                sender.sendMessage(ChatColor.AQUA + String.format(
                        "IkarisMC Entities (%s) | Living: %d | Items: %d | Throttled AI (>%.0fm / cap %d): %d/%d",
                        scope, total, items, IkarisConfig.entityActivationRange(), IkarisConfig.denseMobAiCapPerChunk(),
                        LAST_THROTTLED.get(), LAST_TOTAL.get()));
                return true;
            }

            @Override
            public List<String> tabComplete(CommandSender sender, String alias, String[] args) {
                if (args.length == 1) {
                    String prefix = args[0].toLowerCase();
                    List<String> out = new ArrayList<>();
                    for (World w : Bukkit.getWorlds()) {
                        if (w.getName().toLowerCase().startsWith(prefix)) out.add(w.getName());
                    }
                    return out;
                }
                return List.of();
            }
        });
    }
}
