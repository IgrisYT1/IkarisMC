package com.ikaris.core.concurrent;

import com.ikaris.core.config.IkarisConfig;

/**
 * Config-gated helpers invoked by IkarisMC's Leaf 26.3 / NMS hooks.
 */
public final class IkarisNmsHooks {

    private static final int TABLE_SIZE = 4096;
    private static final float[] SIN_TABLE = new float[TABLE_SIZE];
    private static final float RAD_TO_INDEX = 4096.0F / ((float) Math.PI * 2.0F);

    private IkarisNmsHooks() {}

    static {
        for (int i = 0; i < TABLE_SIZE; i++) {
            SIN_TABLE[i] = (float) Math.sin((i * Math.PI * 2.0D) / TABLE_SIZE);
        }
    }

    public static float fastSin(float value) {
        if (!IkarisConfig.fastMathTrig()) return (float) Math.sin(value);
        return SIN_TABLE[(int) (value * RAD_TO_INDEX) & (TABLE_SIZE - 1)];
    }

    public static float fastSin(double value) {
        if (!IkarisConfig.fastMathTrig()) return (float) Math.sin(value);
        return SIN_TABLE[(int) ((float) value * RAD_TO_INDEX) & (TABLE_SIZE - 1)];
    }

    public static float fastCos(float value) {
        if (!IkarisConfig.fastMathTrig()) return (float) Math.cos(value);
        return SIN_TABLE[(int) (value * RAD_TO_INDEX + 1024.0F) & (TABLE_SIZE - 1)];
    }

    public static float fastCos(double value) {
        if (!IkarisConfig.fastMathTrig()) return (float) Math.cos(value);
        return SIN_TABLE[(int) ((float) value * RAD_TO_INDEX + 1024.0F) & (TABLE_SIZE - 1)];
    }

    /** Throttles idle GoalSelector new-goal evaluation without slowing active goals. */
    public static int goalSelectorRate(int defaultRate) {
        if (!IkarisConfig.goalSelectorThrottling()) return defaultRate;
        return Math.max(defaultRate, 4);
    }
}
