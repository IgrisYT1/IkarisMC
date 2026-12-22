package com.ikaris.core.concurrent;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * IkarisMC-special zero-allocation per-world tick-phase and entity-type profiler.
 *
 * Unlike random-tick-only timing, this tracks where real main-thread time goes:
 *   - World phases: ENTITIES, BLOCK_ENTITIES, RANDOM_TICKS, CHUNK_SOURCE, MISC
 *   - Per entity-type EMA cost (fixed 128-slot open-addressing table per world)
 *
 * Cost model:
 *   - Idle (outside sampling): one volatile boolean read via {@link #active()}.
 *   - Sampling: exponentially weighted moving average (recent samples dominate)
 *     with automatic 60-second expiry and stale-world reclamation.
 *
 * Completely owned by IkarisMC (no Leaf modifications required) and 100% plugin/farm safe.
 */
public final class IkarisEntityTimings {

    public enum Phase {
        ENTITIES("entities"),
        BLOCK_ENTITIES("block-entities"),
        RANDOM_TICKS("random-ticks"),
        CHUNK_SOURCE("chunk-source"),
        MISC("misc");

        private final String label;
        Phase(String label) { this.label = label; }
        public String label() { return label; }
    }

    public record PhaseSnapshot(String world, Phase phase, double avgMs, double peakMs, long samples) {}
    public record EntityTypeSnapshot(String world, String entityType, double avgMs, double peakMs, long samples) {}

    private static final int TYPE_CAPACITY = 128; // power of two
    private static final int TYPE_MASK = TYPE_CAPACITY - 1;
    private static final long ENTRY_TTL_MS = 60_000L;
    private static final double ALPHA = 0.12D;
    private static final int PHASE_COUNT = Phase.values().length;

    private static final Map<String, WorldProfile> WORLDS = new ConcurrentHashMap<>();
    private static volatile boolean active;
    private static volatile long activeUntilMs;
    private static volatile boolean alwaysOn;
    private static volatile boolean disabled;

    private static final class WorldProfile {
        final double[] phaseAvgNanos = new double[PHASE_COUNT];
        final double[] phasePeakNanos = new double[PHASE_COUNT];
        final long[] phaseSamples = new long[PHASE_COUNT];
        final long[] phaseStampMs = new long[PHASE_COUNT];

        final String[] typeKeys = new String[TYPE_CAPACITY];
        final double[] typeAvgNanos = new double[TYPE_CAPACITY];
        final double[] typePeakNanos = new double[TYPE_CAPACITY];
        final long[] typeSamples = new long[TYPE_CAPACITY];
        final long[] typeStampMs = new long[TYPE_CAPACITY];
        int typeUsed;

        void recordPhase(int ordinal, long nanos, long nowMs) {
            if (phaseSamples[ordinal] == 0L) {
                phaseAvgNanos[ordinal] = nanos;
                phasePeakNanos[ordinal] = nanos;
            } else {
                phaseAvgNanos[ordinal] += (nanos - phaseAvgNanos[ordinal]) * ALPHA;
                phasePeakNanos[ordinal] = Math.max(nanos, phasePeakNanos[ordinal] * 0.995D);
            }
            phaseSamples[ordinal]++;
            phaseStampMs[ordinal] = nowMs;
        }

        WorldProfile recordType(String entityType, long nanos, long nowMs) {
            int slot = findType(entityType);
            if (slot < 0) {
                if (typeUsed >= TYPE_CAPACITY * 7 / 10) {
                    WorldProfile rebuilt = rebuildWithoutExpiredTypes(nowMs);
                    if (rebuilt.typeUsed >= TYPE_CAPACITY * 7 / 10) return rebuilt;
                    rebuilt.insertFreshType(entityType, nanos, nowMs);
                    return rebuilt;
                }
                insertFreshType(entityType, nanos, nowMs);
                return this;
            }
            typeAvgNanos[slot] += (nanos - typeAvgNanos[slot]) * ALPHA;
            typePeakNanos[slot] = Math.max(nanos, typePeakNanos[slot] * 0.995D);
            typeSamples[slot]++;
            typeStampMs[slot] = nowMs;
            return this;
        }

        private int findType(String key) {
            int i = (key.hashCode() & 0x7FFFFFFF) & TYPE_MASK;
            for (int p = 0; p < TYPE_CAPACITY; p++) {
                String k = typeKeys[i];
                if (k == null) return -1;
                if (k.equals(key)) return i;
                i = (i + 1) & TYPE_MASK;
            }
            return -1;
        }

        private int insertType(String key) {
            int i = (key.hashCode() & 0x7FFFFFFF) & TYPE_MASK;
            while (typeKeys[i] != null) i = (i + 1) & TYPE_MASK;
            typeKeys[i] = key;
            typeUsed++;
            return i;
        }

        private void insertFreshType(String key, long nanos, long nowMs) {
            int slot = insertType(key);
            typeAvgNanos[slot] = nanos;
            typePeakNanos[slot] = nanos;
            typeSamples[slot] = 1L;
            typeStampMs[slot] = nowMs;
        }

        private WorldProfile rebuildWithoutExpiredTypes(long nowMs) {
            WorldProfile next = new WorldProfile();
            System.arraycopy(phaseAvgNanos, 0, next.phaseAvgNanos, 0, PHASE_COUNT);
            System.arraycopy(phasePeakNanos, 0, next.phasePeakNanos, 0, PHASE_COUNT);
            System.arraycopy(phaseSamples, 0, next.phaseSamples, 0, PHASE_COUNT);
            System.arraycopy(phaseStampMs, 0, next.phaseStampMs, 0, PHASE_COUNT);
            for (int i = 0; i < TYPE_CAPACITY; i++) {
                String k = typeKeys[i];
                if (k == null || nowMs - typeStampMs[i] > ENTRY_TTL_MS) continue;
                int slot = next.insertType(k);
                next.typeAvgNanos[slot] = typeAvgNanos[i];
                next.typePeakNanos[slot] = typePeakNanos[i];
                next.typeSamples[slot] = typeSamples[i];
                next.typeStampMs[slot] = typeStampMs[i];
            }
            return next;
        }

        boolean hasLiveEntries(long nowMs) {
            for (int i = 0; i < PHASE_COUNT; i++) {
                if (phaseSamples[i] > 0L && nowMs - phaseStampMs[i] <= ENTRY_TTL_MS) return true;
            }
            for (int i = 0; i < TYPE_CAPACITY; i++) {
                if (typeKeys[i] != null && nowMs - typeStampMs[i] <= ENTRY_TTL_MS) return true;
            }
            return false;
        }
    }

    private IkarisEntityTimings() {}

    /** Single volatile read on the hot path when idle. */
    public static boolean active() {
        return active;
    }

    public static void configure(String mode) {
        String m = mode == null ? "auto" : mode.trim().toLowerCase(Locale.ROOT);
        alwaysOn = m.equals("on");
        disabled = m.equals("off");
        if (disabled) {
            active = false;
            clear();
        } else if (alwaysOn) {
            active = true;
        }
    }

    public static void requestSampling(long durationMs) {
        if (disabled) return;
        long until = System.currentTimeMillis() + Math.max(1_000L, durationMs);
        if (until > activeUntilMs) activeUntilMs = until;
        active = true;
    }

    public static void tick() {
        long now = System.currentTimeMillis();
        if (!alwaysOn && !disabled && active && now >= activeUntilMs) {
            active = false;
        }
        if (!WORLDS.isEmpty() && (!active || (now % 30_000L) < 1_000L)) {
            WORLDS.entrySet().removeIf(entry -> !entry.getValue().hasLiveEntries(now));
        }
    }

    public static void recordPhaseNanos(String worldName, Phase phase, long nanos) {
        if (worldName == null || phase == null || nanos <= 0L || disabled) return;
        recordPhaseNanos(worldName, phase, nanos, System.currentTimeMillis());
    }

    public static void recordPhaseNanos(String worldName, Phase phase, long nanos, long nowMs) {
        if (worldName == null || phase == null || nanos <= 0L || disabled) return;
        WorldProfile profile = WORLDS.get(worldName);
        if (profile == null) profile = WORLDS.computeIfAbsent(worldName, k -> new WorldProfile());
        profile.recordPhase(phase.ordinal(), nanos, nowMs);
    }

    public static void recordEntityTypeNanos(String worldName, String entityType, long nanos) {
        if (worldName == null || entityType == null || entityType.isEmpty() || nanos <= 0L || disabled) return;
        recordEntityTypeNanos(worldName, entityType, nanos, System.currentTimeMillis());
    }

    public static void recordEntityTypeNanos(String worldName, String entityType, long nanos, long nowMs) {
        if (worldName == null || entityType == null || entityType.isEmpty() || nanos <= 0L || disabled) return;
        WorldProfile profile = WORLDS.get(worldName);
        if (profile == null) profile = WORLDS.computeIfAbsent(worldName, k -> new WorldProfile());
        WorldProfile updated = profile.recordType(entityType, nanos, nowMs);
        if (updated != profile) {
            WORLDS.put(worldName, updated);
        }
    }

    public static List<PhaseSnapshot> phases(String worldFilter) {
        if (WORLDS.isEmpty()) return List.of();
        long now = System.currentTimeMillis();
        List<PhaseSnapshot> out = new ArrayList<>();
        Phase[] all = Phase.values();
        for (Map.Entry<String, WorldProfile> entry : WORLDS.entrySet()) {
            String w = entry.getKey();
            if (worldFilter != null && !worldFilter.isBlank() && !w.equalsIgnoreCase(worldFilter)) continue;
            WorldProfile p = entry.getValue();
            for (int i = 0; i < PHASE_COUNT; i++) {
                if (p.phaseSamples[i] <= 0L || now - p.phaseStampMs[i] > ENTRY_TTL_MS) continue;
                out.add(new PhaseSnapshot(w, all[i],
                        p.phaseAvgNanos[i] / 1_000_000.0D,
                        p.phasePeakNanos[i] / 1_000_000.0D,
                        p.phaseSamples[i]));
            }
        }
        out.sort(Comparator.comparingDouble(PhaseSnapshot::avgMs).reversed());
        return out;
    }

    public static List<EntityTypeSnapshot> topEntityTypes(String worldFilter, int limit) {
        if (limit <= 0 || WORLDS.isEmpty()) return List.of();
        long now = System.currentTimeMillis();
        List<EntityTypeSnapshot> out = new ArrayList<>();
        for (Map.Entry<String, WorldProfile> entry : WORLDS.entrySet()) {
            String w = entry.getKey();
            if (worldFilter != null && !worldFilter.isBlank() && !w.equalsIgnoreCase(worldFilter)) continue;
            WorldProfile p = entry.getValue();
            for (int i = 0; i < TYPE_CAPACITY; i++) {
                String k = p.typeKeys[i];
                if (k == null || p.typeSamples[i] <= 0L || now - p.typeStampMs[i] > ENTRY_TTL_MS) continue;
                out.add(new EntityTypeSnapshot(w, k,
                        p.typeAvgNanos[i] / 1_000_000.0D,
                        p.typePeakNanos[i] / 1_000_000.0D,
                        p.typeSamples[i]));
            }
        }
        out.sort(Comparator.comparingDouble(EntityTypeSnapshot::avgMs).reversed());
        return out.size() > limit ? new ArrayList<>(out.subList(0, limit)) : out;
    }

    public static boolean hasData() {
        return !WORLDS.isEmpty();
    }

    public static void clear() {
        WORLDS.clear();
    }
}
