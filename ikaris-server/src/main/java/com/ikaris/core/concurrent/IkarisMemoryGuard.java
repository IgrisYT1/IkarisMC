package com.ikaris.core.concurrent;

import java.lang.management.GarbageCollectorMXBean;
import java.lang.management.ManagementFactory;
import java.lang.management.MemoryMXBean;
import java.lang.management.MemoryUsage;
import java.util.List;

/**
 * IkarisMC signature heap &amp; GC pressure early-warning monitor.
 *
 * Samples JVM MemoryMXBean and GarbageCollectorMXBean every ~2 seconds with zero System.gc()
 * calls and zero gameplay/plugin interference. Computes:
 *  - Current heap utilization %
 *  - Allocation rate (MB/s)
 *  - GC time percentage over the sample window (to attribute pauses accurately)
 *  - Post-GC baseline slope (flags sustained leak suspects before OutOfMemoryError)
 */
public final class IkarisMemoryGuard {

    public enum Status {
        HEALTHY("Healthy"),
        ELEVATED("Elevated"),
        GC_PRESSURE("GC Pressure"),
        LEAK_SUSPECT("Leak Suspect");

        private final String label;
        Status(String label) { this.label = label; }
        public String label() { return label; }
    }

    public record Snapshot(
            Status status,
            long usedMb,
            long maxMb,
            double usedPercent,
            double allocRateMbPerSec,
            double gcTimePercent,
            long recentGcCount,
            long recentGcTimeMs,
            int risingBaselineStreak
    ) {
        public static final Snapshot EMPTY = new Snapshot(Status.HEALTHY, 0, 0, 0, 0, 0, 0, 0, 0);
    }

    private static final long MIB = 1024L * 1024L;
    private static final MemoryMXBean MEMORY_BEAN = ManagementFactory.getMemoryMXBean();
    private static final List<GarbageCollectorMXBean> GC_BEANS = ManagementFactory.getGarbageCollectorMXBeans();

    private static long lastSampleMs = 0L;
    private static long lastUsedBytes = -1L;
    private static long lastGcCount = -1L;
    private static long lastGcTimeMs = -1L;
    private static long lastPostGcBaselineBytes = -1L;
    private static int risingBaselineStreak = 0;

    private static volatile Snapshot snapshot = Snapshot.EMPTY;
    private static volatile boolean pressureHigh = false;
    private static volatile boolean recentGcSpike = false;

    private IkarisMemoryGuard() {}

    /** Periodic low-overhead sample (safe to call every 1–2 seconds on the server or scheduler thread). */
    public static void sample() {
        long now = System.currentTimeMillis();
        MemoryUsage heap = MEMORY_BEAN.getHeapMemoryUsage();
        long usedBytes = Math.max(0L, heap.getUsed());
        long maxBytes = heap.getMax() > 0L ? heap.getMax() : Runtime.getRuntime().maxMemory();

        long totalGcCount = 0L;
        long totalGcTimeMs = 0L;
        for (GarbageCollectorMXBean gc : GC_BEANS) {
            long c = gc.getCollectionCount();
            long t = gc.getCollectionTime();
            if (c > 0L) totalGcCount += c;
            if (t > 0L) totalGcTimeMs += t;
        }

        sampleValues(now, usedBytes, maxBytes, totalGcCount, totalGcTimeMs);
    }

    /** Deterministic sampling core for unit testing without mutating JVM heap. */
    static void sampleValues(long nowMs, long usedBytes, long maxBytes, long totalGcCount, long totalGcTimeMs) {
        long safeMax = Math.max(MIB, maxBytes);
        double usedPct = (usedBytes * 100.0D) / safeMax;

        if (lastSampleMs == 0L || nowMs <= lastSampleMs) {
            lastSampleMs = nowMs;
            lastUsedBytes = usedBytes;
            lastGcCount = totalGcCount;
            lastGcTimeMs = totalGcTimeMs;
            snapshot = new Snapshot(Status.HEALTHY, usedBytes / MIB, safeMax / MIB, usedPct, 0.0D, 0.0D, 0L, 0L, 0);
            return;
        }

        double elapsedSec = Math.max(0.05D, (nowMs - lastSampleMs) / 1000.0D);
        double elapsedMs = nowMs - lastSampleMs;
        long dGcCount = Math.max(0L, totalGcCount - lastGcCount);
        long dGcTimeMs = Math.max(0L, totalGcTimeMs - lastGcTimeMs);
        double gcPct = Math.min(100.0D, (dGcTimeMs * 100.0D) / elapsedMs);

        // Estimate allocation rate only when heap grew (skip drops caused by GC cycles).
        double allocRateMbPerSec = 0.0D;
        if (dGcCount == 0L && usedBytes > lastUsedBytes) {
            allocRateMbPerSec = ((usedBytes - lastUsedBytes) / (double) MIB) / elapsedSec;
        } else if (dGcCount > 0L) {
            // Retain previous allocation rate smoothly if a collection just occurred.
            allocRateMbPerSec = snapshot.allocRateMbPerSec() * 0.85D;
        }

        // Track post-GC heap baseline: if each collection leaves progressively less free heap,
        // flag a leak suspect before the JVM starts thrashing.
        if (dGcCount > 0L) {
            if (lastPostGcBaselineBytes > 0L && usedBytes > lastPostGcBaselineBytes + (8L * MIB)) {
                risingBaselineStreak++;
            } else if (lastPostGcBaselineBytes > 0L && usedBytes < lastPostGcBaselineBytes) {
                risingBaselineStreak = 0;
            }
            lastPostGcBaselineBytes = usedBytes;
        }

        Status status = classify(usedPct, gcPct, risingBaselineStreak);
        recentGcSpike = dGcTimeMs >= 80L;
        pressureHigh = (status == Status.GC_PRESSURE || status == Status.LEAK_SUSPECT);

        lastSampleMs = nowMs;
        lastUsedBytes = usedBytes;
        lastGcCount = totalGcCount;
        lastGcTimeMs = totalGcTimeMs;

        snapshot = new Snapshot(
                status,
                usedBytes / MIB,
                safeMax / MIB,
                usedPct,
                allocRateMbPerSec,
                gcPct,
                dGcCount,
                dGcTimeMs,
                risingBaselineStreak
        );
    }

    static Status classify(double usedPct, double gcPct, int leakStreak) {
        if (gcPct >= 15.0D || usedPct >= 92.0D) return Status.GC_PRESSURE;
        if (leakStreak >= 6 && usedPct >= 75.0D) return Status.LEAK_SUSPECT;
        if (gcPct >= 7.0D || usedPct >= 82.0D) return Status.ELEVATED;
        return Status.HEALTHY;
    }

    public static Snapshot snapshot() {
        return snapshot;
    }

    public static boolean isPressureHigh() {
        return pressureHigh;
    }

    /** True if the most recent sample window contained >= 80 ms of GC stop-the-world time. */
    public static boolean hadRecentGcSpike() {
        return recentGcSpike;
    }

    public static void reset() {
        lastSampleMs = 0L;
        lastUsedBytes = -1L;
        lastGcCount = -1L;
        lastGcTimeMs = -1L;
        lastPostGcBaselineBytes = -1L;
        risingBaselineStreak = 0;
        pressureHigh = false;
        recentGcSpike = false;
        snapshot = Snapshot.EMPTY;
    }
}
