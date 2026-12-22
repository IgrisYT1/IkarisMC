package com.ikaris.core.concurrent;

/**
 * IkarisMC-special adaptive entity activation-range scaler.
 *
 * Smoothly tightens only distant mob AI activation radii during sustained MSPT pressure
 * (before the load governor ever touches view or simulation distance) and restores them
 * step-by-step once TPS stabilizes.
 *
 * Strict gameplay guarantees:
 *   - Never goes below safe close-range floors (24 blocks for normal mobs, 16 for villagers).
 *   - Never alters mob caps, spawners, breeding, iron farms, bosses, pets, or plugin-owned mobs.
 *   - Uses hysteresis so activation range never oscillates.
 */
public final class IkarisEntityBudget {

    private static final double MIN_SCALE = 0.72D; // at most 28% tighter under critical pressure
    private static final double STEP_DOWN = 0.07D;
    private static final double STEP_UP = 0.05D;
    private static final double MOB_FLOOR_BLOCKS = 24.0D;
    private static final double VILLAGER_FLOOR_BLOCKS = 16.0D;
    private static final int HEALTHY_WINDOWS_TO_RESTORE = 3;

    private static volatile double rangeScale = 1.0D; // 0.72 .. 1.00
    private static int healthyStreak = 0;

    private IkarisEntityBudget() {}

    /** Updates the scale factor (typically once per 1–5 second window). */
    public static void update(double p95Ms, double jitterMs, boolean burstActive) {
        if (p95Ms >= 38.0D || burstActive || jitterMs >= 16.0D) {
            healthyStreak = 0;
            double target = p95Ms >= 46.0D ? MIN_SCALE : (p95Ms >= 41.0D ? 0.84D : 0.92D);
            if (burstActive) target = Math.min(target, 0.88D);
            if (rangeScale > target) {
                rangeScale = Math.max(target, rangeScale - STEP_DOWN);
            }
            return;
        }
        if (p95Ms <= 30.0D && jitterMs <= 8.0D) {
            if (++healthyStreak >= HEALTHY_WINDOWS_TO_RESTORE) {
                healthyStreak = 0;
                if (rangeScale < 1.0D) {
                    rangeScale = Math.min(1.0D, rangeScale + STEP_UP);
                }
            }
        } else {
            healthyStreak = 0;
        }
    }

    /** Returns the effective mob AI activation radius, never dropping below 24 blocks (unless configured lower). */
    public static double effectiveMobRange(double configuredRange) {
        if (rangeScale >= 0.999D) return configuredRange;
        double floor = Math.min(configuredRange, MOB_FLOOR_BLOCKS);
        return Math.max(floor, configuredRange * rangeScale);
    }

    /** Returns the effective villager AI activation radius, never dropping below 16 blocks (unless configured lower). */
    public static double effectiveVillagerRange(double configuredRange) {
        if (rangeScale >= 0.999D) return configuredRange;
        double floor = Math.min(configuredRange, VILLAGER_FLOOR_BLOCKS);
        return Math.max(floor, configuredRange * rangeScale);
    }

    public static double rangeScale() {
        return rangeScale;
    }

    public static int rangeScalePercent() {
        return (int) Math.round(rangeScale * 100.0D);
    }

    public static void reset() {
        rangeScale = 1.0D;
        healthyStreak = 0;
    }
}
