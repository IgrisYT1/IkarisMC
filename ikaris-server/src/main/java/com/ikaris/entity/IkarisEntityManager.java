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
import org.bukkit.entity.Boss;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Item;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Mob;
import org.bukkit.entity.Player;
import org.bukkit.entity.Tameable;
import org.bukkit.NamespacedKey;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.entity.Villager;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Queue;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ArrayBlockingQueue;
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
    private static final Queue<Mob> pendingPause = new ArrayBlockingQueue<>(8192);
    private static final Queue<Mob> pendingWake = new ArrayBlockingQueue<>(8192);
    private static final Queue<Mob> pendingStopPath = new ArrayBlockingQueue<>(8192);
    /**
     * Marks mobs whose AI WE paused (stored on the entity, so it survives restarts and chunk unloads).
     * Only marked mobs are ever woken, so mobs made unaware by other plugins are never touched.
     */
    private static final NamespacedKey PAUSED_KEY = new NamespacedKey("ikaris", "ai_paused");
    private static final Map<UUID, long[]> stuckTracker = new ConcurrentHashMap<>();
    private static volatile long lastScanMs = 0L;

    private IkarisEntityManager() {}

    private static boolean checkLoaded = true;

    private static void wake(Mob mob) {
        var data = mob.getPersistentDataContainer();
        if (!data.has(PAUSED_KEY, PersistentDataType.BYTE)) return;
        if (!mob.isAware()) mob.setAware(true);
        data.remove(PAUSED_KEY);
    }

    public static final class Recovery implements org.bukkit.event.Listener {
        @org.bukkit.event.EventHandler
        public void onLoad(org.bukkit.event.world.EntitiesLoadEvent event) {
            for (var entity : event.getEntities()) if (entity instanceof Mob mob) wake(mob);
        }
    }

    private static boolean exemptMob(Mob mob) {
        return mob.isLeashed() || mob.isInsideVehicle() || !mob.getPassengers().isEmpty()
                || mob instanceof Boss || (mob instanceof Tameable t && t.isTamed());
    }

    public static void tick() {
        if (!IkarisConfig.entityAiOptimizer()) {
            pendingPause.clear();
            pendingStopPath.clear();
            pendingWake.clear();
            if (checkLoaded) {
                for (World world : Bukkit.getWorlds()) {
                    for (Mob current : world.getEntitiesByClass(Mob.class)) wake(current);
                }
                checkLoaded = false;
            }
            if (!SCAN_IN_FLIGHT.get()) {
                LAST_TOTAL.set(0);
                LAST_THROTTLED.set(0);
                stuckTracker.clear();
            }
            return;
        }
        checkLoaded = true;
        int budget = MAX_COMMITS_PER_TICK;
        Mob mob;
        while (budget > 0 && (mob = pendingWake.poll()) != null) {
            budget--;
            if (mob.isValid()) wake(mob);
        }
        while (budget > 0 && (mob = pendingPause.poll()) != null) {
            budget--;
            if (mob.isValid() && mob.isAware() && !exemptMob(mob)) {
                mob.getPersistentDataContainer().set(PAUSED_KEY, PersistentDataType.BYTE, (byte) 1);
                mob.setAware(false);
            }
        }
        while (budget > 0 && (mob = pendingStopPath.poll()) != null) {
            budget--;
            if (IkarisConfig.stuckMobAiBackoff() && mob.isValid() && !exemptMob(mob) && mob.getPathfinder().hasPath()) {
                mob.getPathfinder().stopPathfinding();
            }
        }
        if (Bukkit.getOnlinePlayers().isEmpty() || IkarisPerformanceMonitor.isSaveSmoothingActive()
                || IkarisExecutors.isBackgroundThrottled()) return;

        double mspt = Bukkit.getAverageTickTime();
        double[] tpsArr = Bukkit.getTPS();
        double tps = tpsArr.length > 0 ? Math.min(20.0D, tpsArr[0]) : 20.0D;
        final boolean denseCapActive = tps < 18.5D;
        long interval = (mspt > 38.0) ? 1000L : ((mspt < 25.0 && LAST_TOTAL.get() < 200) ? 4000L : 2000L);
        long now = System.currentTimeMillis();
        if (now - lastScanMs < interval || !SCAN_IN_FLIGHT.compareAndSet(false, true)) return;
        lastScanMs = now;

        try {
            scan(denseCapActive);
        } catch (RuntimeException failure) {
            SCAN_IN_FLIGHT.set(false);
            org.slf4j.LoggerFactory.getLogger(IkarisEntityManager.class).warn("Mob scan skipped", failure);
        }
    }

    private static void scan(boolean denseCapActive) {
        // Bukkit world/entity access and snapshot creation deliberately remain on
        // the primary thread. Worker threads below only inspect primitive snapshots.
        record WorldBatch(double[] pCoords, Mob[] mobs, UUID[] mobIds, double[] mCoords,
                          boolean[] aware, boolean[] exempt, boolean[] ours, boolean[] villager, boolean[] boxed, boolean[] hasPath,
                          int[] inChunkIndex) {}
        List<WorldBatch> batches = new ArrayList<>();
        boolean boxCheck = IkarisConfig.villagerBoxAiPause();
        boolean stuckCheck = IkarisConfig.stuckMobAiBackoff();

        for (World world : Bukkit.getWorlds()) {
            List<Player> players = world.getPlayers();
            if (players.isEmpty()) continue;
            double[] playerCoords = new double[players.size() * 3];
            for (int i = 0; i < players.size(); i++) {
                Player player = players.get(i);
                int index = i * 3;
                playerCoords[index] = player.getX();
                playerCoords[index + 1] = player.getY();
                playerCoords[index + 2] = player.getZ();
            }

            // Filters by class before copying, instead of copying every entity (items, XP, ...) first.
            List<Mob> mobList = new ArrayList<>();
            for (Mob current : world.getEntitiesByClass(Mob.class)) {
                if (!current.isDead()) mobList.add(current);
            }
            if (mobList.isEmpty()) continue;

            int count = mobList.size();
            Mob[] mobs = mobList.toArray(new Mob[0]);
            UUID[] mobIds = new UUID[count];
            double[] mobCoords = new double[count * 3];
            boolean[] aware = new boolean[count];
            boolean[] exempt = new boolean[count];
            boolean[] ours = new boolean[count];
            boolean[] villagers = new boolean[count];
            boolean[] boxed = new boolean[count];
            boolean[] hasPath = new boolean[count];
            int[] inChunkIndex = new int[count];
            Map<Long, Integer> chunkCounts = new HashMap<>();

            for (int i = 0; i < count; i++) {
                Mob current = mobs[i];
                mobIds[i] = current.getUniqueId();
                int index = i * 3;
                double x = current.getX();
                double y = current.getY();
                double z = current.getZ();
                mobCoords[index] = x;
                mobCoords[index + 1] = y;
                mobCoords[index + 2] = z;
                aware[i] = current.isAware();
                ours[i] = current.getPersistentDataContainer().has(PAUSED_KEY, PersistentDataType.BYTE);
                // Never pause leashed, ridden/riding, tamed or boss mobs.
                exempt[i] = exemptMob(current);
                villagers[i] = current instanceof Villager;
                boxed[i] = boxCheck && villagers[i] && isBoxedVillager(current.getLocation());
                hasPath[i] = stuckCheck && aware[i] && !villagers[i] && current.getPathfinder().hasPath();

                int chunkX = ((int) Math.floor(x)) >> 4;
                int chunkZ = ((int) Math.floor(z)) >> 4;
                long key = (((long) chunkX) << 32) | (chunkZ & 0xffffffffL);
                inChunkIndex[i] = chunkCounts.merge(key, 1, Integer::sum);
            }
            batches.add(new WorldBatch(playerCoords, mobs, mobIds, mobCoords, aware, exempt, ours,
                    villagers, boxed, hasPath, inChunkIndex));
        }

        if (batches.isEmpty()) {
            LAST_TOTAL.set(0);
            LAST_THROTTLED.set(0);
            SCAN_IN_FLIGHT.set(false);
            return;
        }

        final double range = IkarisConfig.entityActivationRange();
        final double rangeSq = range * range;
        final double villagerRange = IkarisConfig.villagerActivationRange();
        final double villagerRangeSq = villagerRange * villagerRange;
        final int denseCap = IkarisConfig.denseMobAiCapPerChunk();
        final AtomicInteger throttled = new AtomicInteger();
        final int total = batches.stream().mapToInt(batch -> batch.mobs().length).sum();
        final int globalSliceSize = Math.max(SLICE_SIZE, (total + 127) / 128);
        List<CompletableFuture<Void>> tasks = new ArrayList<>();

        // Submit independent slices directly. Do not submit child tasks from a
        // worker and then join them: that pattern deadlocks a one-thread budget.
        for (WorldBatch batch : batches) {
            int count = batch.mobs().length;
            int sliceSize = globalSliceSize;
            for (int start = 0; start < count; start += sliceSize) {
                final int from = start;
                final int to = Math.min(count, start + sliceSize);
                tasks.add(IkarisExecutors.runWorker(() -> {
                    double[] playerCoords = batch.pCoords();
                    double[] mobCoords = batch.mCoords();
                    for (int i = from; i < to; i++) {
                        int index = i * 3;
                        double x = mobCoords[index];
                        double y = mobCoords[index + 1];
                        double z = mobCoords[index + 2];
                        double minDistanceSq = Double.MAX_VALUE;
                        for (int p = 0; p < playerCoords.length; p += 3) {
                            double dx = x - playerCoords[p];
                            double dy = y - playerCoords[p + 1];
                            double dz = z - playerCoords[p + 2];
                            double distanceSq = dx * dx + dy * dy + dz * dz;
                            if (distanceSq < minDistanceSq) minDistanceSq = distanceSq;
                        }

                        boolean villager = batch.villager()[i];
                        double limitSq = villager ? villagerRangeSq : rangeSq;
                        boolean nearVillager = villager && minDistanceSq <= 64.0D;
                        if (batch.exempt()[i] && !batch.ours()[i]) continue;
                        // A mob that is unaware but not paused by us belongs to another plugin: leave it alone.
                        if (!batch.aware()[i] && !batch.ours()[i]) continue;
                        boolean shouldPause = !batch.exempt()[i] && !nearVillager && (batch.boxed()[i]
                                || minDistanceSq > limitSq
                                || (denseCapActive && batch.inChunkIndex()[i] > denseCap));
                        if (shouldPause) {
                            throttled.incrementAndGet();
                            if (batch.aware()[i]) pendingPause.offer(batch.mobs()[i]);
                        } else if (batch.ours()[i]) {
                            pendingWake.offer(batch.mobs()[i]);
                        } else if (batch.hasPath()[i]) {
                            long packedPos = (((long) (int) Math.floor(x)) << 38)
                                    | (((long) ((int) Math.floor(y) & 0xFFF)) << 26)
                                    | ((long) ((int) Math.floor(z) & 0x3FFFFFF));
                            UUID id = batch.mobIds()[i];
                            long[] state = stuckTracker.computeIfAbsent(id, ignored -> new long[]{packedPos, 0L});
                            if (state[0] == packedPos) {
                                state[1]++;
                                if (state[1] >= 2L) {
                                    state[1] = 0L;
                                    pendingStopPath.offer(batch.mobs()[i]);
                                }
                            } else {
                                state[0] = packedPos;
                                state[1] = 0L;
                            }
                        }
                    }
                }));
            }
        }

        CompletableFuture.allOf(tasks.toArray(new CompletableFuture[0])).whenComplete((ignored, failure) -> {
            LAST_TOTAL.set(total);
            LAST_THROTTLED.set(throttled.get());
            if (stuckTracker.size() > 4096) stuckTracker.clear();
            if (failure != null) {
                // This optimizer is optional; queue saturation skips a scan rather
                // than running extra work on the server thread.
                org.slf4j.LoggerFactory.getLogger(IkarisEntityManager.class)
                        .debug("IKARISMC entity snapshot work was partially rejected", failure);
            }
            SCAN_IN_FLIGHT.set(false);
        });
    }

    private static boolean isBoxedVillager(Location loc) {
        Block feet = loc.getBlock();
        Block head = feet.getRelative(0, 1, 0);
        int blockedSides = 0;
        int[][] dirs = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}};
        for (int[] d : dirs) {
            if (!loc.getWorld().isChunkLoaded((feet.getX() + d[0]) >> 4, (feet.getZ() + d[1]) >> 4)) return false;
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
