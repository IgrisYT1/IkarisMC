package com.ikaris.core.concurrent;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Cheap, bounded, self-expiring per-chunk tick timing fed by the optional ServerLevel#tickChunk patch
 * (patches/0005). It measures the chunk's <em>random-tick / weather</em> work, not entity or block-entity
 * ticking, so /ikaris hotspots uses it only as a bonus on top of the entity/tile-entity score.
 *
 * Cost model:
 *  - Disabled (default outside lag): the patch performs one volatile boolean read per chunk tick.
 *  - Enabled: two nanoTime calls plus one allocation-free open-addressing table update per chunk tick.
 *  - Memory: a fixed 8,192-slot table per world; entries not updated for 60 s are dropped when it fills,
 *    so new chunks are always tracked and unloaded chunks never pile up.
 *  - Values are exponentially weighted (recent samples dominate) instead of an average since boot.
 *
 * Each world is ticked by one thread, so a world's table has a single writer; readers (commands, async
 * report workers) tolerate slightly stale numbers.
 */
public final class IkarisChunkTimings {

    private static final int CAPACITY = 8192; // power of two
    private static final int MASK = CAPACITY - 1;
    private static final long ENTRY_TTL_MS = 60_000L;
    private static final double ALPHA = 0.10D;
    private static final long NO_KEY = Long.MIN_VALUE;

    private static final Map<String, WorldTable> WORLDS = new ConcurrentHashMap<>();
    private static volatile boolean active;
    private static volatile long activeUntilMs;
    private static volatile boolean alwaysOn;
    private static volatile boolean disabled;

    public record ChunkTimingSnapshot(String world, int x, int z, double avgMs, double peakMs, long samples) {}

    private static final class WorldTable {
        final long[] keys = new long[CAPACITY];
        final double[] avgNanos = new double[CAPACITY];
        final double[] peakNanos = new double[CAPACITY];
        final long[] samples = new long[CAPACITY];
        final long[] stampMs = new long[CAPACITY];
        int used;

        WorldTable() {
            java.util.Arrays.fill(keys, NO_KEY);
        }

        WorldTable record(long key, long nanos, long nowMs) {
            int slot = find(key);
            if (slot < 0) {
                if (used >= CAPACITY * 7 / 10) {
                    WorldTable rebuilt = rebuildWithoutExpired(nowMs);
                    if (rebuilt.used >= CAPACITY * 7 / 10) return rebuilt; // genuinely full of live chunks: skip, never block
                    rebuilt.insertFresh(key, nanos, nowMs);
                    return rebuilt;
                }
                insertFresh(key, nanos, nowMs);
                return this;
            }
            avgNanos[slot] += (nanos - avgNanos[slot]) * ALPHA;
            peakNanos[slot] = Math.max(nanos, peakNanos[slot] * 0.995D);
            samples[slot]++;
            stampMs[slot] = nowMs;
            return this;
        }

        private void insertFresh(long key, long nanos, long nowMs) {
            int slot = insert(key);
            avgNanos[slot] = nanos;
            peakNanos[slot] = nanos;
            samples[slot] = 1L;
            stampMs[slot] = nowMs;
        }

        int find(long key) {
            int i = mix(key) & MASK;
            for (int probes = 0; probes < CAPACITY; probes++) {
                long k = keys[i];
                if (k == key) return i;
                if (k == NO_KEY) return -1;
                i = (i + 1) & MASK;
            }
            return -1;
        }

        int insert(long key) {
            int i = mix(key) & MASK;
            while (keys[i] != NO_KEY) i = (i + 1) & MASK;
            keys[i] = key;
            used++;
            return i;
        }

        /**
         * Builds a fresh table containing only non-expired entries so concurrent readers
         * in top()/avgMs() never observe a partially cleared keys[] array.
         */
        WorldTable rebuildWithoutExpired(long nowMs) {
            WorldTable next = new WorldTable();
            for (int i = 0; i < CAPACITY; i++) {
                long k = keys[i];
                if (k == NO_KEY || nowMs - stampMs[i] > ENTRY_TTL_MS) continue;
                int slot = next.insert(k);
                next.avgNanos[slot] = avgNanos[i];
                next.peakNanos[slot] = peakNanos[i];
                next.samples[slot] = samples[i];
                next.stampMs[slot] = stampMs[i];
            }
            return next;
        }

        boolean hasLiveEntries(long nowMs) {
            for (int i = 0; i < CAPACITY; i++) {
                if (keys[i] != NO_KEY && nowMs - stampMs[i] <= ENTRY_TTL_MS) return true;
            }
            return false;
        }
    }

    private IkarisChunkTimings() {}

    private static int mix(long key) {
        key ^= key >>> 33;
        key *= 0xff51afd7ed558ccdL;
        key ^= key >>> 33;
        return (int) key;
    }

    public static long packKey(int chunkX, int chunkZ) {
        return (((long) chunkX) << 32) | (chunkZ & 0xFFFFFFFFL);
    }

    /** Hot path used by the patch: a single volatile read. */
    public static boolean active() {
        return active;
    }

    /**
     * Applies performance.chunk-timing: "auto" samples on demand, "on" always samples, "off" never does.
     * Called on boot and reload.
     */
    public static void configure(String mode) {
        String m = mode == null ? "auto" : mode.trim().toLowerCase(java.util.Locale.ROOT);
        alwaysOn = m.equals("on");
        disabled = m.equals("off");
        if (disabled) {
            active = false;
            clear();
        } else if (alwaysOn) {
            active = true;
        }
    }

    /** Samples for the given time (auto mode), e.g. after a lag spike or a /ikaris hotspots request. */
    public static void requestSampling(long durationMs) {
        if (disabled) return;
        long until = System.currentTimeMillis() + Math.max(1_000L, durationMs);
        if (until > activeUntilMs) activeUntilMs = until;
        active = true;
    }

    /** Server-thread housekeeping, called about once a second. Turns sampling off and reclaims stale world tables. */
    public static void tick() {
        long now = System.currentTimeMillis();
        if (!alwaysOn && !disabled && active && now >= activeUntilMs) {
            active = false;
        }
        if (!WORLDS.isEmpty() && (!active || (now % 30_000L) < 1_000L)) {
            WORLDS.entrySet().removeIf(entry -> !entry.getValue().hasLiveEntries(now));
        }
    }

    public static boolean isSampling() {
        return active;
    }

    /** Records one chunk tick in nanoseconds. Only called while {@link #active()} is true. */
    public static void recordNanos(String worldName, int chunkX, int chunkZ, long nanos) {
        if (worldName == null || nanos <= 0L || disabled) return;
        recordNanos(worldName, chunkX, chunkZ, nanos, System.currentTimeMillis());
    }

    /** Records one chunk tick with a caller-supplied epoch timestamp (avoids repeated clock reads in batch updates). */
    public static void recordNanos(String worldName, int chunkX, int chunkZ, long nanos, long nowMs) {
        if (worldName == null || nanos <= 0L || disabled) return;
        WorldTable table = WORLDS.get(worldName);
        if (table == null) table = WORLDS.computeIfAbsent(worldName, k -> new WorldTable());
        WorldTable updated = table.record(packKey(chunkX, chunkZ), nanos, nowMs);
        if (updated != table) {
            WORLDS.put(worldName, updated);
        }
    }

    public static boolean hasData() {
        return !WORLDS.isEmpty();
    }

    /** Recent average random-tick time of one chunk in milliseconds, or -1.0 when it has no recent samples. */
    public static double avgMs(String worldName, int chunkX, int chunkZ) {
        if (worldName == null) return -1.0D;
        WorldTable table = WORLDS.get(worldName);
        if (table == null) return -1.0D;
        long key = packKey(chunkX, chunkZ);
        int slot = table.find(key);
        if (slot < 0 || table.samples[slot] <= 0L) return -1.0D;
        if (System.currentTimeMillis() - table.stampMs[slot] > ENTRY_TTL_MS) return -1.0D;
        return table.avgNanos[slot] / 1_000_000.0D;
    }

    public static List<ChunkTimingSnapshot> top(String worldFilter, int limit) {
        if (limit <= 0 || WORLDS.isEmpty()) return List.of();
        long now = System.currentTimeMillis();
        List<ChunkTimingSnapshot> out = new ArrayList<>();
        for (Map.Entry<String, WorldTable> entry : WORLDS.entrySet()) {
            String world = entry.getKey();
            if (worldFilter != null && !worldFilter.isBlank() && !world.equalsIgnoreCase(worldFilter)) continue;
            WorldTable t = entry.getValue();
            for (int i = 0; i < CAPACITY; i++) {
                long key = t.keys[i];
                if (key == NO_KEY || t.samples[i] <= 0L || now - t.stampMs[i] > ENTRY_TTL_MS) continue;
                out.add(new ChunkTimingSnapshot(world, (int) (key >> 32), (int) key,
                        t.avgNanos[i] / 1_000_000.0D, t.peakNanos[i] / 1_000_000.0D, t.samples[i]));
            }
        }
        out.sort(Comparator.comparingDouble(ChunkTimingSnapshot::avgMs).reversed());
        return out.size() > limit ? new ArrayList<>(out.subList(0, limit)) : out;
    }

    public static void clear() {
        WORLDS.clear();
    }
}
