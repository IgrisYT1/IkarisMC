package com.ikaris.entity;

import com.ikaris.core.concurrent.IkarisExecutors;
import com.ikaris.core.network.IkarisDiscordAlerts;
import com.ikaris.core.config.IkarisConfig;
import org.bukkit.Bukkit;
import org.bukkit.Chunk;
import org.bukkit.World;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Mob;
import org.bukkit.entity.Monster;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockRedstoneEvent;
import org.bukkit.event.inventory.InventoryMoveItemEvent;
import org.bukkit.plugin.Plugin;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Queue;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Dynamic MSPT protection:
 * - Offloads chunk mob-cap filtering to {@link IkarisExecutors#workerPool()}
 * - Drains entity removals with a per-tick budget (max 100/tick) to prevent cleanup spikes
 * - Throttles rapid redstone/hopper clocks when MSPT exceeds threshold
 * (Ground-item clearing is left to ClearLag so there is zero overlap.)
 */
public final class IkarisLagGuard implements Listener {

    private static final int MAX_REMOVALS_PER_TICK = 100;
    private static final int MAX_PENDING_REMOVALS = 4096;
    private static final IkarisLagGuard INSTANCE = new IkarisLagGuard();
    private static final Map<RedstoneKey, Long> REDSTONE_COOLDOWN = new ConcurrentHashMap<>();
    private static final Queue<Entity> PENDING_REMOVALS = new ConcurrentLinkedQueue<>();
    private static final java.util.concurrent.atomic.AtomicInteger PENDING_COUNT = new java.util.concurrent.atomic.AtomicInteger();
    private static final AtomicBoolean SCAN_IN_FLIGHT = new AtomicBoolean(false);
    private static volatile long lastMobCapCheckMs = 0L;
    private static int tickCounter = 0;
    private static int hopperToggle = 0;
    private static final int MAX_SCAN_CHUNKS = 1500;
    private static long scanRound = 0L;

    private record RedstoneKey(java.util.UUID worldId, long packedPos) {}

    private IkarisLagGuard() {}

    public static void register(Plugin plugin) {
        if (plugin != null) {
            Bukkit.getPluginManager().registerEvents(INSTANCE, plugin);
        }
    }

    public static void tick() {
        int budget = com.ikaris.core.concurrent.IkarisTickBudget.scaledBudget(MAX_REMOVALS_PER_TICK, 20);
        Entity rem;
        while (budget > 0 && (rem = PENDING_REMOVALS.poll()) != null) {
            PENDING_COUNT.decrementAndGet();
            if (rem.isValid()) {
                rem.remove();
                budget--;
            }
        }

        if ((++tickCounter % 20) != 0) return;
        // LagGuard is emergency spike protection, so it must NOT disable itself when
        // IkarisExecutors pauses optional background work at the exact same MSPT threshold.
        if (!IkarisConfig.lagGuardEnabled() || !IkarisConfig.lagGuardMobCapCleanup()
                || Bukkit.getOnlinePlayers().isEmpty()) return;
        long now = System.currentTimeMillis();

        if (now - lastMobCapCheckMs >= 10_000L
                && Bukkit.getAverageTickTime() > IkarisConfig.lagGuardMsptThreshold()
                && SCAN_IN_FLIGHT.compareAndSet(false, true)) {
            lastMobCapCheckMs = now;
            int cap = IkarisConfig.maxMobsPerChunk();
            List<Mob[]> chunkMobs = new ArrayList<>();
            scanRound++;
            for (World w : Bukkit.getWorlds()) {
                Chunk[] loaded = w.getLoadedChunks();
                // Bounded rotating sample: this scan runs on the server thread while it is already struggling.
                int stride = Math.max(1, (loaded.length + MAX_SCAN_CHUNKS - 1) / MAX_SCAN_CHUNKS);
                for (int ci = (int) (scanRound % stride); ci < loaded.length; ci += stride) {
                    Chunk c = loaded[ci];
                    if (!c.isEntitiesLoaded()) continue;
                    List<Mob> list = new ArrayList<>();
                    for (Entity e : c.getEntities()) {
                        if (isTrimCandidate(e)) list.add((Mob) e);
                    }
                    if (list.size() > cap) {
                        chunkMobs.add(list.toArray(new Mob[0]));
                    }
                }
            }
            if (chunkMobs.isEmpty()) {
                SCAN_IN_FLIGHT.set(false);
                return;
            }
            Runnable enqueue = () -> {
                try {
                    IkarisDiscordAlerts.send("lag_guard", "IkarisMC LagGuard Triggered",
                            String.format("MSPT exceeded %.1fms — trimming excess unnamed hostile mobs in %d dense chunk(s).",
                                    IkarisConfig.lagGuardMsptThreshold(), chunkMobs.size()),
                            0xF39C12);
                    for (Mob[] arr : chunkMobs) {
                        for (int i = cap; i < arr.length; i++) {
                            if (PENDING_COUNT.get() >= MAX_PENDING_REMOVALS) return;
                            PENDING_REMOVALS.offer(arr[i]);
                            PENDING_COUNT.incrementAndGet();
                        }
                    }
                } finally {
                    SCAN_IN_FLIGHT.set(false);
                }
            };
            if (IkarisExecutors.isBackgroundThrottled()) {
                // Directly enqueue collected trim candidates when optional workers are paused.
                enqueue.run();
            } else {
                IkarisExecutors.runWorker(enqueue).whenComplete((ignored, failure) -> {
                    if (failure != null) enqueue.run();
                });
            }
        }
    }

    /**
     * Only plain hostile mobs are ever trimmed. Animals, villagers, golems, pets, leashed or ridden mobs,
     * bosses and named mobs are never touched, so breeders, trading halls and iron farms stay intact.
     */
    private static boolean isTrimCandidate(Entity e) {
        if (!(e instanceof Monster mob) || e instanceof org.bukkit.entity.Boss) return false;
        return mob.getCustomName() == null && !mob.isPersistent() && !mob.isLeashed()
                && !mob.isInsideVehicle() && mob.getPassengers().isEmpty();
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onRedstone(BlockRedstoneEvent event) {
        if (!IkarisConfig.lagGuardEnabled() || !IkarisConfig.lagGuardRedstoneThrottle()) return;
        if (Bukkit.getAverageTickTime() < IkarisConfig.lagGuardMsptThreshold()) return;
        var b = event.getBlock();
        long packed = (((long) b.getX() & 0x3FFFFFFL) << 38)
                | (((long) b.getZ() & 0x3FFFFFFL) << 12)
                | ((long) b.getY() & 0xFFFL);
        RedstoneKey key = new RedstoneKey(b.getWorld().getUID(), packed);
        long now = System.currentTimeMillis();
        Long prev = REDSTONE_COOLDOWN.get(key);
        if (prev != null && (now - prev) < 250L) {
            event.setNewCurrent(event.getOldCurrent());
        } else {
            if (REDSTONE_COOLDOWN.size() > 8192) {
                REDSTONE_COOLDOWN.entrySet().removeIf(entry -> (now - entry.getValue()) >= 250L);
            }
            REDSTONE_COOLDOWN.put(key, now);
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onHopperMove(InventoryMoveItemEvent event) {
        if (!IkarisConfig.lagGuardEnabled() || !IkarisConfig.lagGuardHopperThrottle()) return;
        if (Bukkit.getAverageTickTime() > IkarisConfig.lagGuardMsptThreshold() + 10.0) {
            if ((hopperToggle++ & 1) == 0) {
                event.setCancelled(true);
            }
        }
    }

    public static void clear() {
        PENDING_REMOVALS.clear();
        PENDING_COUNT.set(0);
        REDSTONE_COOLDOWN.clear();
    }
}
