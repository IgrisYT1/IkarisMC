package com.ikaris.core.network;

import com.ikaris.core.concurrent.IkarisBurstGuard;
import com.ikaris.core.config.IkarisProfiles;

/**
 * Safe anti-bufferbloat chunk-burst pacing calculator.
 *
 * Computes recommended Paper {@code config/paper-global.yml} chunk-loading limits per hardware
 * tier and tracks burst-aware pacing targets without reordering Netty packets or breaking
 * ProtocolLib/GrimAC/Vulcan hooks.
 */
public final class IkarisChunkPacer {

    public record PacingProfile(
            double maxChunkSendRate,
            double maxChunkLoadRate,
            double maxChunkGenerateRate,
            int maxConcurrentChunkLoads,
            int maxConcurrentChunkGenerates
    ) {}

    private static volatile double configuredSendRate = 60.0D;
    private static volatile double effectiveSendRate = 60.0D;
    private static volatile int pacingPercent = 100;
    private static volatile boolean pacingActive = false;
    private static volatile boolean pacingEnabled = true;

    private IkarisChunkPacer() {}

    /** Enables or disables live NMS chunk-batch pacing (true by default). */
    public static void setPacingEnabled(boolean enabled) {
        pacingEnabled = enabled;
    }

    public static boolean isPacingEnabled() {
        return pacingEnabled;
    }

    /**
     * Real NMS hook invoked from {@code PlayerChunkSender#onChunkBatchReceivedByClient(float)}.
     * When healthy ({@code pacingPercent == 100}) returns the client's requested batch unchanged.
     * Under burst/jitter/MSPT pressure gently scales batch size (floor 1.0) to prevent upload
     * bufferbloat and keep player ping steady — without touching Netty packet order.
     */
    public static float paceBatchSize(float desiredChunksPerTick) {
        if (!pacingEnabled || desiredChunksPerTick <= 1.0F || !Float.isFinite(desiredChunksPerTick)) {
            return desiredChunksPerTick;
        }
        int pct = pacingPercent;
        if (pct >= 100) return desiredChunksPerTick;
        return Math.max(1.0F, desiredChunksPerTick * (pct / 100.0F));
    }

    /** Verified Paper {@code config/paper-global.yml} chunk-loading defaults per hardware tier. */
    public static PacingProfile profileFor(IkarisProfiles.Tier tier) {
        if (tier == null) return new PacingProfile(60.0D, 75.0D, 25.0D, 0, 0);
        return switch (tier) {
            case LOW_END -> new PacingProfile(35.0D, 45.0D, 12.0D, 2, 1);
            case BALANCED -> new PacingProfile(55.0D, 75.0D, 25.0D, 4, 2);
            case HIGH_END -> new PacingProfile(75.0D, 100.0D, -1.0D, 0, 0);
        };
    }

    /** Updates live pacing telemetry from burst state, jitter, MSPT, and optional heap pressure. */
    public static void update(double baseSendRate, boolean burstActive, double avgJitterMs, double avgMspt) {
        update(baseSendRate, burstActive, avgJitterMs, avgMspt, 0.0D);
    }

    public static void update(double baseSendRate, boolean burstActive, double avgJitterMs, double avgMspt, double heapUsedPct) {
        double safeBase = baseSendRate > 0.0D ? baseSendRate : 60.0D;
        configuredSendRate = safeBase;
        int pct = computePacingPercent(burstActive, avgJitterMs, avgMspt, heapUsedPct);
        pacingPercent = pct;
        pacingActive = pct < 100;
        effectiveSendRate = Math.max(15.0D, safeBase * (pct / 100.0D));
    }

    public static void updateFromLive(IkarisProfiles.Tier tier, double avgMspt) {
        double base = profileFor(tier).maxChunkSendRate();
        double jitter = IkarisPingMonitor.globalSnapshot(avgMspt).avgJitterMs();
        double heapPct = com.ikaris.core.concurrent.IkarisMemoryGuard.snapshot().usedPercent();
        update(base, IkarisBurstGuard.isBurstActive(), jitter, avgMspt, heapPct);
    }

    /** Pure deterministic curve: gently lowers burst chunk-send target when uplink/CPU is stressed. */
    public static int computePacingPercent(boolean burstActive, double avgJitterMs, double avgMspt) {
        return computePacingPercent(burstActive, avgJitterMs, avgMspt, 0.0D);
    }

    public static int computePacingPercent(boolean burstActive, double avgJitterMs, double avgMspt, double heapUsedPct) {
        int pct = 100;
        if (burstActive) pct = Math.min(pct, 65);
        if (avgJitterMs >= 35.0D) pct = Math.min(pct, 55);
        else if (avgJitterMs >= 20.0D) pct = Math.min(pct, 75);
        if (avgMspt >= 45.0D) pct = Math.min(pct, 60);
        else if (avgMspt >= 38.0D) pct = Math.min(pct, 80);
        if (avgMspt >= 42.0D && heapUsedPct >= 85.0D) pct = Math.min(pct, 50);
        return Math.max(40, pct);
    }

    public static double configuredSendRate() { return configuredSendRate; }
    public static double effectiveSendRate() { return effectiveSendRate; }
    public static int pacingPercent() { return pacingPercent; }
    public static boolean isPacingActive() { return pacingActive; }

    public static void reset() {
        configuredSendRate = 60.0D;
        effectiveSendRate = 60.0D;
        pacingPercent = 100;
        pacingActive = false;
        pacingEnabled = true;
    }
}
