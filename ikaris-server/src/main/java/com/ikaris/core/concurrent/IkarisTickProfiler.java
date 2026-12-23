package com.ikaris.core.concurrent;

import java.util.Arrays;

/**
 * IkarisMC signature zero-allocation tick telemetry engine.
 *
 * Records tick-to-tick wall-clock intervals into a fixed 1,200-tick (60 seconds at 20 TPS)
 * circular ring buffer with zero heap allocations on the tick hot path. Computes exact
 * rolling percentiles (p50/p95/p99/max), jitter (standard deviation), spike (>50 ms) and
 * hitch (>100 ms) counts, plus a compact 20-bucket sparkline histogram.
 *
 * Completely read-only and independent of Bukkit/NMS, so plugin and farm behavior is untouched.
 */
public final class IkarisTickProfiler {

    public static final int WINDOW_TICKS = 1200; // 60 seconds at 20 TPS
    private static final long SPIKE_THRESHOLD_NANOS = 50_000_000L;  // 50 ms (below 20 TPS)
    private static final long HITCH_THRESHOLD_NANOS = 100_000_000L; // 100 ms (severe stall)
    private static final long MAX_PLAUSIBLE_GAP_NANOS = 30_000_000_000L; // ignore suspend/startup gaps > 30s
    private static final char[] SPARK_CHARS = {'▁', '▂', '▃', '▄', '▅', '▆', '▇', '█'};

    private static final long[] RING = new long[WINDOW_TICKS];
    private static final long[] SORT_SCRATCH = new long[WINDOW_TICKS];
    private static final Object SNAPSHOT_LOCK = new Object();

    private static long lastTickNanos = 0L;
    private static int writeIndex = 0;
    private static int sampleCount = 0;
    private static long totalTicksRecorded = 0L;
    private static volatile double lastTickMs = 0.0D;
    private static volatile double liveAvgMspt = 0.0D;
    private static volatile long lastSpikeNanos = 0L;
    private static volatile Snapshot cachedSnapshot = Snapshot.EMPTY;
    private static int ticksSinceSnapshot = 0;

    /** Immutable rolling tick telemetry summary. */
    public record Snapshot(
            int samples,
            double avgMs,
            double p50Ms,
            double p95Ms,
            double p99Ms,
            double maxMs,
            double jitterMs,
            int spikesOver50Ms,
            int hitchesOver100Ms,
            String sparkline
    ) {
        public static final Snapshot EMPTY = new Snapshot(0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0, 0, "");

        /** Smoothness score from 0 (severely unstable) to 100 (locked 20 TPS with near-zero jitter). */
        public int smoothnessScore() {
            if (samples == 0) return 100;
            double penalty = 0.0;
            if (p95Ms > 40.0) penalty += (p95Ms - 40.0) * 1.8;
            if (p99Ms > 50.0) penalty += (p99Ms - 50.0) * 0.9;
            penalty += jitterMs * 1.2;
            penalty += hitchesOver100Ms * 4.0;
            penalty += Math.min(20.0, spikesOver50Ms * 0.5);
            return (int) Math.max(0L, Math.min(100L, Math.round(100.0 - penalty)));
        }
    }

    private IkarisTickProfiler() {}

    /**
     * Records a batch of real per-tick CPU durations in nanoseconds (e.g. Paper/Leaf's
     * {@code Bukkit.getTickTimes()} 5-second window) rather than wall-clock sleep intervals,
     * so a healthy 20 TPS server (~50 ms interval, ~2 ms CPU work) is accurately measured.
     */
    public static void recordBatchNanos(long[] durationsNanos) {
        if (durationsNanos == null || durationsNanos.length == 0) return;
        int added = 0;
        synchronized (SNAPSHOT_LOCK) {
            for (long d : durationsNanos) {
                if (d <= 0L || d > MAX_PLAUSIBLE_GAP_NANOS) continue;
                RING[writeIndex] = d;
                writeIndex = (writeIndex + 1) % WINDOW_TICKS;
                if (sampleCount < WINDOW_TICKS) sampleCount++;
                totalTicksRecorded++;
                lastTickMs = d / 1_000_000.0D;
                if (d > SPIKE_THRESHOLD_NANOS) lastSpikeNanos = d;
                added++;
            }
        }
        if (added > 0) {
            ticksSinceSnapshot = 0;
            recomputeSnapshot();
        }
    }

    /** Updates the live 5-second average CPU MSPT from {@code Bukkit.getAverageTickTime()}. */
    public static void updateLiveAvgMspt(double avgMspt) {
        if (avgMspt >= 0.0D && Double.isFinite(avgMspt)) {
            liveAvgMspt = avgMspt;
        }
    }

    public static double liveAvgMspt() {
        return liveAvgMspt;
    }

    /** Hot path for wall-clock duration recording (kept for direct callers/tests). */
    public static void recordTick() {
        recordTickNanos(System.nanoTime());
    }

    /** Deterministic overload used by tests and callers that already hold a monotonic timestamp. */
    public static void recordTickNanos(long nowNanos) {
        long prev = lastTickNanos;
        lastTickNanos = nowNanos;
        if (prev == 0L) return;

        long delta = nowNanos - prev;
        if (delta <= 0L || delta > MAX_PLAUSIBLE_GAP_NANOS) return;

        recordIntervalNanos(delta);
    }

    /** Directly records a single tick CPU duration in nanoseconds. Zero heap allocations. */
    public static void recordIntervalNanos(long intervalNanos) {
        if (intervalNanos <= 0L || intervalNanos > MAX_PLAUSIBLE_GAP_NANOS) return;
        synchronized (SNAPSHOT_LOCK) {
            RING[writeIndex] = intervalNanos;
            writeIndex = (writeIndex + 1) % WINDOW_TICKS;
            if (sampleCount < WINDOW_TICKS) sampleCount++;
            totalTicksRecorded++;
        }
        lastTickMs = intervalNanos / 1_000_000.0D;
        if (intervalNanos > SPIKE_THRESHOLD_NANOS) {
            lastSpikeNanos = intervalNanos;
        }
        // Recompute percentiles lazily once per second (20 ticks) so normal ticks stay O(1).
        if (++ticksSinceSnapshot >= 20) {
            ticksSinceSnapshot = 0;
            recomputeSnapshot();
        }
    }

    /** Forces an immediate snapshot refresh (used by commands and tests). */
    public static Snapshot snapshot() {
        if (sampleCount == 0) return Snapshot.EMPTY;
        if (ticksSinceSnapshot > 0 || cachedSnapshot.samples() != sampleCount) {
            recomputeSnapshot();
        }
        return cachedSnapshot;
    }

    /** Returns the most recently cached snapshot without recomputing or sorting. */
    public static Snapshot cached() {
        return cachedSnapshot;
    }

    public static double lastTickMs() {
        return lastTickMs;
    }

    public static double lastSpikeMs() {
        return lastSpikeNanos / 1_000_000.0D;
    }

    public static long totalTicksRecorded() {
        return totalTicksRecorded;
    }

    public static void reset() {
        synchronized (SNAPSHOT_LOCK) {
            Arrays.fill(RING, 0L);
            Arrays.fill(SORT_SCRATCH, 0L);
            lastTickNanos = 0L;
            writeIndex = 0;
            sampleCount = 0;
            totalTicksRecorded = 0L;
            lastTickMs = 0.0D;
            liveAvgMspt = 0.0D;
            lastSpikeNanos = 0L;
            ticksSinceSnapshot = 0;
            cachedSnapshot = Snapshot.EMPTY;
        }
    }

    private static void recomputeSnapshot() {
        int n;
        long sum = 0L;
        int spikes = 0;
        int hitches = 0;
        String sparkline;

        synchronized (SNAPSHOT_LOCK) {
            n = sampleCount;
            if (n == 0) {
                cachedSnapshot = Snapshot.EMPTY;
                return;
            }
            for (int i = 0; i < n; i++) {
                long v = RING[i];
                SORT_SCRATCH[i] = v;
                sum += v;
                if (v > SPIKE_THRESHOLD_NANOS) spikes++;
                if (v > HITCH_THRESHOLD_NANOS) hitches++;
            }
            sparkline = buildSparklineLocked(n);
            Arrays.sort(SORT_SCRATCH, 0, n);
            double mean = (double) sum / n;
            double varSum = 0.0D;
            for (int i = 0; i < n; i++) {
                double diff = SORT_SCRATCH[i] - mean;
                varSum += diff * diff;
            }
            double stddev = Math.sqrt(varSum / n);
            double p50 = percentile(SORT_SCRATCH, n, 0.50D);
            double p95 = percentile(SORT_SCRATCH, n, 0.95D);
            double p99 = percentile(SORT_SCRATCH, n, 0.99D);
            double max = SORT_SCRATCH[n - 1];

            cachedSnapshot = new Snapshot(
                    n,
                    mean / 1_000_000.0D,
                    p50 / 1_000_000.0D,
                    p95 / 1_000_000.0D,
                    p99 / 1_000_000.0D,
                    max / 1_000_000.0D,
                    stddev / 1_000_000.0D,
                    spikes,
                    hitches,
                    sparkline
            );
        }
    }

    /** Produces a 20-character sparkline from the most recent ticks in chronological order. */
    private static String buildSparklineLocked(int n) {
        final int buckets = 20;
        final int lookback = Math.min(n, 400); // up to last 20 seconds
        char[] out = new char[buckets];
        int start = (writeIndex - lookback + WINDOW_TICKS) % WINDOW_TICKS;
        for (int b = 0; b < buckets; b++) {
            int from = (b * lookback) / buckets;
            int to = Math.max(from + 1, ((b + 1) * lookback) / buckets);
            if (to > lookback) to = lookback;
            long peak = 0L;
            for (int k = from; k < to; k++) {
                long v = RING[(start + k) % WINDOW_TICKS];
                if (v > peak) peak = v;
            }
            double ms = peak / 1_000_000.0D;
            // Scale smoothly: 0-20ms -> 0, 20-65ms -> 1..7, >=65ms -> 7
            int level;
            if (ms <= 20.0D) level = 0;
            else if (ms >= 65.0D) level = SPARK_CHARS.length - 1;
            else level = 1 + (int) (((ms - 20.0D) / 45.0D) * (SPARK_CHARS.length - 2));
            out[b] = SPARK_CHARS[Math.max(0, Math.min(SPARK_CHARS.length - 1, level))];
        }
        return new String(out);
    }

    private static double percentile(long[] sorted, int n, double p) {
        if (n == 1) return sorted[0];
        int idx = (int) Math.ceil(p * n) - 1;
        if (idx < 0) idx = 0;
        if (idx >= n) idx = n - 1;
        return sorted[idx];
    }
}
