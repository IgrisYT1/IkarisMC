package com.ikaris.entity;

import com.ikaris.core.IkarisAuditLogger;
import com.ikaris.core.config.IkarisConfig;
import com.ikaris.core.network.IkarisDiscordAlerts;
import org.bukkit.Bukkit;
import org.bukkit.ChatColor;
import org.bukkit.Chunk;
import org.bukkit.World;
import org.bukkit.entity.AbstractArrow;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Item;
import org.bukkit.entity.Player;
import org.bukkit.entity.TNTPrimed;
import org.bukkit.entity.Vehicle;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Per-chunk runaway / lag-machine shield.
 *
 * Watches loaded chunks on a low-overhead rotating scan (every 100 ticks / 5s) for extreme
 * single-chunk pile-ups (arrows/projectiles, primed TNT chains, stacked empty vehicles, or
 * runaway ground item dumps). Only the offending chunk is trimmed down to its safe threshold —
 * normal farms, bases, named items, and ridden vehicles are never touched.
 */
public final class IkarisLagShield {

    private static final Logger LOGGER = LoggerFactory.getLogger(IkarisLagShield.class);
    private static final long ALERT_COOLDOWN_MS = 30_000L;
    private static final int MAX_RECENT_ALERTS = 5;
    private static final int MAX_SCAN_CHUNKS = 800;

    public record ChunkKey(UUID worldId, int chunkX, int chunkZ, String kind) {}

    public record AlertSnapshot(
            String world,
            int chunkX,
            int chunkZ,
            String kind,
            int peakCount,
            int removed,
            long timestampMs
    ) {
        public String summary() {
            return String.format("%s (%d,%d) %s: %d (trimmed %d)", world, chunkX, chunkZ, kind, peakCount, removed);
        }
    }

    public record ShieldSnapshot(
            boolean enabled,
            long totalAlerts,
            long totalTrimmed,
            String lastAlert,
            List<AlertSnapshot> recentAlerts
    ) {
        public static final ShieldSnapshot EMPTY = new ShieldSnapshot(true, 0L, 0L, "None", List.of());
    }

    /** Pure threshold decision record used at runtime and by deterministic unit tests. */
    public record ExcessPlan(int arrowsToRemove, int itemsToRemove, int tntToRemove, int vehiclesToRemove) {
        public boolean hasExcess() {
            return arrowsToRemove > 0 || itemsToRemove > 0 || tntToRemove > 0 || vehiclesToRemove > 0;
        }
        public int totalToRemove() {
            return arrowsToRemove + itemsToRemove + tntToRemove + vehiclesToRemove;
        }
    }

    private static final Map<ChunkKey, Long> COOLDOWN_MS = new ConcurrentHashMap<>();
    private static final List<AlertSnapshot> RECENT_ALERTS = new CopyOnWriteArrayList<>();
    private static final AtomicLong TOTAL_ALERTS = new AtomicLong();
    private static final AtomicLong TOTAL_TRIMMED = new AtomicLong();
    private static volatile String lastAlertSummary = "None";
    private static volatile int tickCounter = 0;
    private static volatile long scanRound = 0L;

    private IkarisLagShield() {}

    /** Pure deterministic excess calculator. */
    public static ExcessPlan evaluateChunkCounts(
            int arrows, int maxArrows,
            int items, int maxItems,
            int tnt, int maxTnt,
            int vehicles, int maxVehicles) {
        return new ExcessPlan(
                excess(arrows, maxArrows),
                excess(items, maxItems),
                excess(tnt, maxTnt),
                excess(vehicles, maxVehicles)
        );
    }

    private static int excess(int count, int limit) {
        if (limit <= 0 || count <= limit) return 0;
        return count - limit;
    }

    public static ShieldSnapshot snapshot() {
        return new ShieldSnapshot(
                IkarisConfig.runawayShieldEnabled(),
                TOTAL_ALERTS.get(),
                TOTAL_TRIMMED.get(),
                lastAlertSummary,
                List.copyOf(RECENT_ALERTS)
        );
    }

    public static void clear() {
        COOLDOWN_MS.clear();
        RECENT_ALERTS.clear();
        TOTAL_ALERTS.set(0L);
        TOTAL_TRIMMED.set(0L);
        lastAlertSummary = "None";
        tickCounter = 0;
        scanRound = 0L;
    }

    /** Called every server tick from IkarisServerHooks; runs a bounded scan once every 5 seconds. */
    public static void tick() {
        if ((++tickCounter % 100) != 0) return;
        if (!IkarisConfig.runawayShieldEnabled()) return;
        if (Bukkit.getOnlinePlayers().isEmpty()) return;

        int maxArrows = IkarisConfig.runawayShieldMaxArrows();
        int maxItems = IkarisConfig.runawayShieldMaxItems();
        int maxTnt = IkarisConfig.runawayShieldMaxTnt();
        int maxVehicles = IkarisConfig.runawayShieldMaxVehicles();
        long now = System.currentTimeMillis();

        if (COOLDOWN_MS.size() > 1024) {
            COOLDOWN_MS.entrySet().removeIf(e -> (now - e.getValue()) > ALERT_COOLDOWN_MS * 2L);
        }

        scanRound++;
        for (World world : Bukkit.getWorlds()) {
            Chunk[] loaded = world.getLoadedChunks();
            if (loaded.length == 0) continue;
            int stride = Math.max(1, (loaded.length + MAX_SCAN_CHUNKS - 1) / MAX_SCAN_CHUNKS);
            for (int i = (int) (scanRound % stride); i < loaded.length; i += stride) {
                Chunk chunk = loaded[i];
                if (!chunk.isEntitiesLoaded()) continue;
                inspectChunk(world, chunk, maxArrows, maxItems, maxTnt, maxVehicles, now);
            }
        }
    }

    private static void inspectChunk(
            World world, Chunk chunk,
            int maxArrows, int maxItems, int maxTnt, int maxVehicles, long now) {
        Entity[] entities = chunk.getEntities();
        int minLimit = Integer.MAX_VALUE;
        if (maxArrows > 0) minLimit = Math.min(minLimit, maxArrows);
        if (maxItems > 0) minLimit = Math.min(minLimit, maxItems);
        if (maxTnt > 0) minLimit = Math.min(minLimit, maxTnt);
        if (maxVehicles > 0) minLimit = Math.min(minLimit, maxVehicles);
        if (minLimit == Integer.MAX_VALUE || entities.length <= minLimit) {
            return;
        }

        List<Entity> arrows = new ArrayList<>();
        List<Entity> items = new ArrayList<>();
        List<Entity> tnts = new ArrayList<>();
        List<Entity> vehicles = new ArrayList<>();

        for (Entity e : entities) {
            if (e == null || !e.isValid()) continue;
            if (e instanceof AbstractArrow) {
                arrows.add(e);
            } else if (e instanceof TNTPrimed) {
                tnts.add(e);
            } else if (e instanceof Item item) {
                if (item.getCustomName() == null) items.add(item);
            } else if (e instanceof Vehicle) {
                // Never delete ridden vehicles or named display/farm minecarts.
                if (e.getPassengers().isEmpty() && e.getCustomName() == null) {
                    vehicles.add(e);
                }
            }
        }

        ExcessPlan plan = evaluateChunkCounts(
                arrows.size(), maxArrows,
                items.size(), maxItems,
                tnts.size(), maxTnt,
                vehicles.size(), maxVehicles
        );
        if (!plan.hasExcess()) return;

        mitigateCategory(world, chunk, "TNT", tnts, plan.tntToRemove(), now);
        mitigateCategory(world, chunk, "Arrows", arrows, plan.arrowsToRemove(), now);
        mitigateCategory(world, chunk, "Vehicles", vehicles, plan.vehiclesToRemove(), now);
        mitigateCategory(world, chunk, "Items", items, plan.itemsToRemove(), now);
    }

    private static void mitigateCategory(
            World world, Chunk chunk, String kind, List<Entity> list, int excess, long now) {
        if (excess <= 0) return;
        int removed = 0;
        for (int i = list.size() - 1; i >= 0 && removed < excess; i--) {
            Entity e = list.get(i);
            if (e.isValid()) {
                e.remove();
                removed++;
            }
        }
        if (removed <= 0) return;
        TOTAL_TRIMMED.addAndGet(removed);

        ChunkKey key = new ChunkKey(world.getUID(), chunk.getX(), chunk.getZ(), kind);
        Long prev = COOLDOWN_MS.get(key);
        if (prev != null && (now - prev) < ALERT_COOLDOWN_MS) return;
        COOLDOWN_MS.put(key, now);

        AlertSnapshot alert = new AlertSnapshot(
                world.getName(), chunk.getX(), chunk.getZ(), kind, list.size(), removed, now);
        recordAlert(alert);

        String msg = "Lag Shield contained runaway " + alert.summary();
        LOGGER.warn(msg);
        IkarisAuditLogger.logCategoryAndGeneral("tps_drop.log", "LAG_SHIELD", msg);
        IkarisDiscordAlerts.send("lag_shield", "IkarisMC Lag-Machine Shield",
                String.format("Chunk `%s (%d, %d)` hit **%d %s** — trimmed **%d** excess entities without affecting nearby farms.",
                        world.getName(), chunk.getX(), chunk.getZ(), list.size(), kind, removed),
                0xE74C3C);
        for (Player p : Bukkit.getOnlinePlayers()) {
            if (p != null && p.isOnline() && (p.isOp() || p.hasPermission("ikaris.admin"))) {
                p.sendMessage(ChatColor.RED + "[LagShield] " + ChatColor.YELLOW + alert.summary());
            }
        }
    }

    /** Records an alert snapshot (also reusable by tests/metrics). */
    public static void recordAlert(AlertSnapshot alert) {
        if (alert == null) return;
        TOTAL_ALERTS.incrementAndGet();
        lastAlertSummary = alert.summary();
        RECENT_ALERTS.add(0, alert);
        while (RECENT_ALERTS.size() > MAX_RECENT_ALERTS) {
            RECENT_ALERTS.remove(RECENT_ALERTS.size() - 1);
        }
    }
}
