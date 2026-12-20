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
    private static final IkarisLagGuard INSTANCE = new IkarisLagGuard();
    private static final Map<Long, Long> REDSTONE_COOLDOWN = new ConcurrentHashMap<>();
    private static final Queue<Entity> PENDING_REMOVALS = new ConcurrentLinkedQueue<>();
    private static final AtomicBoolean SCAN_IN_FLIGHT = new AtomicBoolean(false);
    private static volatile long lastMobCapCheckMs = 0L;
    private static int tickCounter = 0;
    private static final int MAX_SCAN_CHUNKS = 1500;
    private static long scanRound = 0L;

    private IkarisLagGuard() {}

    public static void register(Plugin plugin) {
        if (plugin != null) {
            Bukkit.getPluginManager().registerEvents(INSTANCE, plugin);
        }
    }

    public static void tick() {
        int budget = MAX_REMOVALS_PER_TICK;
        Entity rem;
        while (budget > 0 && (rem = PENDING_REMOVALS.poll()) != null) {
            if (rem.isValid()) {
                rem.remove();
                budget--;
            }
        }

        if ((++tickCounter % 20) != 0) return;
        if (!IkarisConfig.lagGuardEnabled() || !IkarisConfig.lagGuardMobCapCleanup()
                || Bukkit.getOnlinePlayers().isEmpty() || IkarisExecutors.isBackgroundThrottled()) return;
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
                    List<Mob> list = new ArrayList<>();
                    for (Entity e : c.getEntities()) {
                        if (isTrimCandidate(e)) list.add((Mob) e);
                    }
                    if (list.size() > cap) {
                        chunkMobs.add(list.toArray(new Mob[0]));
                    }
                }
            }
            IkarisExecutors.runWorker(() -> {
                try {
                    if (!chunkMobs.isEmpty()) {
                        IkarisDiscordAlerts.send("lag_guard", "IkarisMC LagGuard Triggered",
                                String.format("MSPT exceeded %.1fms — trimming excess unnamed mobs in %d dense chunk(s).",
                                        IkarisConfig.lagGuardMsptThreshold(), chunkMobs.size()),
                                0xF39C12);
                    }
                    for (Mob[] arr : chunkMobs) {
                        for (int i = cap; i < arr.length; i++) {
                            PENDING_REMOVALS.offer(arr[i]);
                        }
                    }
                } finally {
                    SCAN_IN_FLIGHT.set(false);
                }
            }).whenComplete((ignored, failure) -> {
                if (failure != null) SCAN_IN_FLIGHT.set(false);
            });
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
        long key = (((long) b.getX() & 0x3FFFFFFL) << 38)
                | (((long) b.getZ() & 0x3FFFFFFL) << 12)
                | ((long) b.getY() & 0xFFFL);
        long now = System.currentTimeMillis();
        Long prev = REDSTONE_COOLDOWN.get(key);
        if (prev != null && (now - prev) < 250L) {
            event.setNewCurrent(event.getOldCurrent());
        } else {
            REDSTONE_COOLDOWN.put(key, now);
            if (REDSTONE_COOLDOWN.size() > 8192) REDSTONE_COOLDOWN.clear();
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onHopperMove(InventoryMoveItemEvent event) {
        if (!IkarisConfig.lagGuardEnabled() || !IkarisConfig.lagGuardHopperThrottle()) return;
        if (Bukkit.getAverageTickTime() > IkarisConfig.lagGuardMsptThreshold() + 10.0) {
            if ((System.nanoTime() & 1L) == 0L) {
                event.setCancelled(true);
            }
        }
    }
}
