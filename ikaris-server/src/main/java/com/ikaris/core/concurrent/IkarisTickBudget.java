package com.ikaris.core.concurrent;

/**
 * IkarisMC signature phase-staggered cooperative tick-budget scheduler.
 *
 * Prevents periodic micro-stutter spikes by:
 *  1) Assigning each internal IkarisMC subsystem its own tick phase offset so heavy scans
 *     never collide on the same modulo tick (e.g., tick 100, 200, 300...).
 *  2) Dynamically scaling internal commit budgets (AI pause/wake commits, LagGuard entity trims)
 *     between 20% and 100% based on rolling p95 MSPT, jitter, burst state, and GC pressure.
 *
 * Never delays, cancels, or modifies any plugin task or vanilla game mechanic.
 */
public final class IkarisTickBudget {

    // Non-overlapping phase slots over a 20-tick (1 second) cycle.
    public static final int PHASE_TIMINGS = 2;
    public static final int PHASE_MEMORY = 7;
    public static final int PHASE_BURST = 12;
    public static final int PHASE_PERF_HOUSEKEEPING = 17;

    private static long tickNumber = 0L;
    private static volatile double scaleFactor = 1.0D; // 0.20 .. 1.00

    private IkarisTickBudget() {}

    /** Advances the global phase counter once per server tick and updates the budget scale factor. */
    public static void onTick() {
        tickNumber++;
        if (tickNumber % 5L != 0L) return; // recalculate 4x/second (ultra-cheap)
        IkarisTickProfiler.Snapshot snap = IkarisTickProfiler.cached();
        double liveAvg = IkarisTickProfiler.liveAvgMspt();
        double p95 = snap.samples() > 0 ? Math.max(snap.p95Ms(), liveAvg) : liveAvg;
        boolean burst = IkarisBurstGuard.isBurstActive();
        boolean memPressure = IkarisMemoryGuard.isPressureHigh();
        scaleFactor = computeScale(p95, snap.jitterMs(), burst, memPressure);
    }

    /** Deterministic budget curve: full speed under 35 ms p95, smoothly tapered under load. */
    public static double computeScale(double p95Ms, double jitterMs, boolean burstActive, boolean memoryPressure) {
        double scale;
        if (p95Ms <= 32.0D) scale = 1.00D;
        else if (p95Ms >= 50.0D) scale = 0.25D;
        else scale = 1.00D - ((p95Ms - 32.0D) / 18.0D) * 0.75D;

        if (jitterMs > 10.0D) {
            scale -= Math.min(0.20D, (jitterMs - 10.0D) * 0.01D);
        }
        if (burstActive) {
            scale = Math.min(scale, 0.35D);
        }
        if (memoryPressure) {
            scale = Math.min(scale, 0.40D);
        }
        return Math.max(0.20D, Math.min(1.00D, scale));
    }

    /** Returns true only on the caller's unique staggered phase slot within the given period. */
    public static boolean shouldRunPhase(int periodTicks, int phaseOffset) {
        if (periodTicks <= 1) return true;
        int offset = ((phaseOffset % periodTicks) + periodTicks) % periodTicks;
        return (tickNumber % periodTicks) == offset;
    }

    /** Scales a base per-tick commit budget (always returning at least minBudget). */
    public static int scaledBudget(int baseBudget, int minBudget) {
        int scaled = (int) Math.round(baseBudget * scaleFactor);
        return Math.max(minBudget, Math.min(baseBudget, scaled));
    }

    public static double scaleFactor() {
        return scaleFactor;
    }

    public static int scalePercent() {
        return (int) Math.round(scaleFactor * 100.0D);
    }

    public static long tickNumber() {
        return tickNumber;
    }

    public static void reset() {
        tickNumber = 0L;
        scaleFactor = 1.0D;
    }
}
