package com.ikaris.core.concurrent;

/**
 * IkarisMC signature join, teleport &amp; chunk-load burst smoother.
 *
 * Tracks recent join events, teleport events, and sudden chunk-count deltas using pure
 * primitive counters (zero allocations). When a burst is detected, it enters a short
 * smoothing window (default 3 seconds) so optional IkarisMC background scans step aside
 * and leave 100% of CPU headroom for smooth chunk loading and player movement.
 *
 * Never cancels, delays, or alters any player login, teleport, or plugin event.
 */
public final class IkarisBurstGuard {

    private static final long WINDOW_MS = 1000L;
    private static final long COOLDOWN_MS = 3000L;

    private static final int JOIN_BURST_THRESHOLD = 3;      // >= 3 joins within 1s
    private static final int TELEPORT_BURST_THRESHOLD = 5;  // >= 5 teleports within 1s
    private static final int CHUNK_DELTA_THRESHOLD = 64;    // >= 64 net new chunks loaded within 1s

    private static long windowStartMs = 0L;
    private static int windowJoins = 0;
    private static int windowTeleports = 0;
    private static int lastChunkCount = -1;

    private static volatile long burstActiveUntilMs = 0L;
    private static volatile String lastReason = "None";
    private static volatile long totalBurstsDetected = 0L;

    private IkarisBurstGuard() {}

    public static void recordJoin() {
        recordJoin(System.currentTimeMillis());
    }

    static void recordJoin(long nowMs) {
        rollWindow(nowMs);
        if (++windowJoins >= JOIN_BURST_THRESHOLD) {
            trigger("Join burst (" + windowJoins + "/s)", nowMs);
        }
    }

    public static void recordTeleport() {
        recordTeleport(System.currentTimeMillis());
    }

    static void recordTeleport(long nowMs) {
        rollWindow(nowMs);
        if (++windowTeleports >= TELEPORT_BURST_THRESHOLD) {
            trigger("Teleport burst (" + windowTeleports + "/s)", nowMs);
        }
    }

    /** Called about once per second with the total loaded chunk count across worlds. */
    public static void sampleChunks(int totalLoadedChunks) {
        sampleChunks(totalLoadedChunks, System.currentTimeMillis());
    }

    static void sampleChunks(int totalLoadedChunks, long nowMs) {
        if (lastChunkCount >= 0) {
            int delta = totalLoadedChunks - lastChunkCount;
            if (delta >= CHUNK_DELTA_THRESHOLD) {
                trigger("Chunk load burst (+" + delta + " chunks)", nowMs);
            }
        }
        lastChunkCount = totalLoadedChunks;
    }

    /** Direct trigger used by NMS chunk-load burst hooks without altering delta tracking. */
    public static void triggerChunkBurst() {
        trigger("Chunk load burst", System.currentTimeMillis());
    }

    private static void rollWindow(long nowMs) {
        if (nowMs - windowStartMs >= WINDOW_MS) {
            windowStartMs = nowMs;
            windowJoins = 0;
            windowTeleports = 0;
        }
    }

    private static void trigger(String reason, long nowMs) {
        long until = nowMs + COOLDOWN_MS;
        boolean newlyActive = nowMs >= burstActiveUntilMs;
        if (until > burstActiveUntilMs) burstActiveUntilMs = until;
        lastReason = reason;
        if (newlyActive) totalBurstsDetected++;
    }

    public static boolean isBurstActive() {
        return System.currentTimeMillis() < burstActiveUntilMs;
    }

    static boolean isBurstActiveAt(long nowMs) {
        return nowMs < burstActiveUntilMs;
    }

    public static String lastReason() {
        return lastReason;
    }

    public static long totalBurstsDetected() {
        return totalBurstsDetected;
    }

    public static void reset() {
        windowStartMs = 0L;
        windowJoins = 0;
        windowTeleports = 0;
        lastChunkCount = -1;
        burstActiveUntilMs = 0L;
        lastReason = "None";
        totalBurstsDetected = 0L;
    }
}
