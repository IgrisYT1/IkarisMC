package com.ikaris.core.concurrent;

import com.ikaris.core.config.IkarisConfig;

/**
 * IkarisMC-special config-gated NMS hook helpers and adaptive hot-path accelerators.
 *
 * All timing and burst hooks reduce to a single volatile boolean read when idle and
 * never alter plugin events or vanilla farm mechanics.
 */
public final class IkarisNmsHooks {

    public enum BurstKind { JOIN, TELEPORT, CHUNK_LOAD }

    private static final int TABLE_SIZE = 65536; // matches vanilla Mth.sin precision (256 KB)
    private static final int TABLE_MASK = TABLE_SIZE - 1;
    private static final float[] SIN_TABLE = new float[TABLE_SIZE];
    private static final float RAD_TO_INDEX = TABLE_SIZE / ((float) Math.PI * 2.0F);
    private static final int COS_OFFSET = TABLE_SIZE / 4; // 16384

    private IkarisNmsHooks() {}

    static {
        for (int i = 0; i < TABLE_SIZE; i++) {
            SIN_TABLE[i] = (float) Math.sin((i * Math.PI * 2.0D) / TABLE_SIZE);
        }
    }

    public static float fastSin(float value) {
        if (!IkarisConfig.fastMathTrig()) return (float) Math.sin(value);
        return SIN_TABLE[(int) (value * RAD_TO_INDEX) & TABLE_MASK];
    }

    public static float fastSin(double value) {
        if (!IkarisConfig.fastMathTrig()) return (float) Math.sin(value);
        return SIN_TABLE[(int) ((float) value * RAD_TO_INDEX) & TABLE_MASK];
    }

    public static float fastCos(float value) {
        if (!IkarisConfig.fastMathTrig()) return (float) Math.cos(value);
        return SIN_TABLE[(int) (value * RAD_TO_INDEX + COS_OFFSET) & TABLE_MASK];
    }

    public static float fastCos(double value) {
        if (!IkarisConfig.fastMathTrig()) return (float) Math.cos(value);
        return SIN_TABLE[(int) ((float) value * RAD_TO_INDEX + COS_OFFSET) & TABLE_MASK];
    }

    /**
     * Load-adaptive idle GoalSelector new-goal evaluation rate without slowing active goals:
     *   - Healthy (p95 <= 30 ms, no burst): crisp rate 2
     *   - Elevated (30–42 ms): balanced rate 4
     *   - Overload / burst (>= 42 ms or burst active): smooth rate 6
     */
    public static int goalSelectorRate(int defaultRate) {
        if (!IkarisConfig.goalSelectorThrottling()) return defaultRate;
        IkarisTickProfiler.Snapshot snap = IkarisTickProfiler.cached();
        double liveAvg = IkarisTickProfiler.liveAvgMspt();
        double p95 = snap.samples() > 0 ? Math.max(snap.p95Ms(), liveAvg) : liveAvg;
        return adaptiveGoalSelectorRate(defaultRate, p95, IkarisBurstGuard.isBurstActive());
    }

    /** Deterministic curve used by unit tests and runtime evaluation. */
    public static int adaptiveGoalSelectorRate(int defaultRate, double p95Ms, boolean burstActive) {
        int desired;
        if (burstActive || p95Ms >= 42.0D) desired = 6;
        else if (p95Ms > 30.0D) desired = 4;
        else desired = 2;
        return Math.max(defaultRate, desired);
    }

    /** Fast-path helper: skips allocating hot events only when zero plugins listen. */
    public static boolean shouldSkipEmptyEvent(int registeredListenerCount) {
        return registeredListenerCount <= 0;
    }

    /** Records a world tick-phase duration when IkarisEntityTimings sampling is active. */
    public static void onWorldPhaseNanos(String worldName, IkarisEntityTimings.Phase phase, long nanos) {
        if (!IkarisEntityTimings.active()) return;
        IkarisEntityTimings.recordPhaseNanos(worldName, phase, nanos);
    }

    /** Records a single entity-type tick duration when IkarisEntityTimings sampling is active. */
    public static void onEntityTypeTickNanos(String worldName, String entityType, long nanos) {
        if (!IkarisEntityTimings.active()) return;
        IkarisEntityTimings.recordEntityTypeNanos(worldName, entityType, nanos);
    }

    /** Instant signal channel feeding join/teleport/chunk bursts straight into IkarisBurstGuard. */
    public static void onBurstSignal(BurstKind kind) {
        if (kind == null) return;
        switch (kind) {
            case JOIN -> IkarisBurstGuard.recordJoin();
            case TELEPORT -> IkarisBurstGuard.recordTeleport();
            case CHUNK_LOAD -> IkarisBurstGuard.triggerChunkBurst();
        }
    }
}
