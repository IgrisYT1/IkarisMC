package com.ikaris.core.network;

import com.ikaris.core.concurrent.IkarisMemoryGuard;
import com.ikaris.core.concurrent.IkarisTickProfiler;

import java.util.Arrays;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * IkarisMC-special read-only ping &amp; jitter telemetry monitor.
 *
 * Never alters packet order, Netty flushing, or anti-cheat hooks. Tracks per-player
 * smoothed ping and jitter (|ping - prevPing|) so admins can immediately separate:
 *   - Server-induced latency (MSPT/GC stall pushing every player's ping up together)
 *   - Network / ISP / routing latency (server MSPT is smooth, specific player's ping spikes)
 */
public final class IkarisPingMonitor {

    private static final double ALPHA = 0.25D;
    private static final int MAX_TRACKED_PLAYERS = 2048;

    private static final class PlayerPingState {
        int lastPing;
        double avgPing;
        double jitter;
        int minPing = Integer.MAX_VALUE;
        int maxPing;
        int samples;
    }

    public record PlayerPingSnapshot(int currentMs, double avgMs, double jitterMs, int minMs, int maxMs, int samples) {}
    public record GlobalPingSnapshot(int players, int minMs, double avgMs, int p95Ms, int maxMs, double avgJitterMs, double serverInducedMs, String diagnosis) {}

    private static final Map<UUID, PlayerPingState> PLAYERS = new ConcurrentHashMap<>();

    private IkarisPingMonitor() {}

    public static void record(UUID playerId, int rawPingMs) {
        if (playerId == null) return;
        int ping = Math.max(0, rawPingMs);
        if (PLAYERS.size() >= MAX_TRACKED_PLAYERS && !PLAYERS.containsKey(playerId)) return;

        PLAYERS.compute(playerId, (id, st) -> {
            if (st == null) {
                st = new PlayerPingState();
                st.lastPing = ping;
                st.avgPing = ping;
                st.jitter = 0.0D;
                st.minPing = ping;
                st.maxPing = ping;
                st.samples = 1;
                return st;
            }
            int diff = Math.abs(ping - st.lastPing);
            st.lastPing = ping;
            st.avgPing += (ping - st.avgPing) * ALPHA;
            st.jitter += (diff - st.jitter) * ALPHA;
            if (ping < st.minPing) st.minPing = ping;
            if (ping > st.maxPing) st.maxPing = ping;
            st.samples++;
            return st;
        });
    }

    public static void remove(UUID playerId) {
        if (playerId != null) PLAYERS.remove(playerId);
    }

    public static PlayerPingSnapshot playerSnapshot(UUID playerId) {
        if (playerId == null) return null;
        PlayerPingState st = PLAYERS.get(playerId);
        if (st == null || st.samples == 0) return null;
        return new PlayerPingSnapshot(st.lastPing, st.avgPing, st.jitter, st.minPing, st.maxPing, st.samples);
    }

    public static GlobalPingSnapshot globalSnapshot(double avgMspt) {
        if (PLAYERS.isEmpty()) {
            return new GlobalPingSnapshot(0, 0, 0.0D, 0, 0, 0.0D, Math.max(0.0D, avgMspt * 0.5D), "No players");
        }
        int[] values = new int[PLAYERS.size()];
        int n = 0;
        int min = Integer.MAX_VALUE;
        int max = 0;
        long sum = 0L;
        double jitterSum = 0.0D;
        for (PlayerPingState st : PLAYERS.values()) {
            if (n >= values.length) break;
            int p = st.lastPing;
            values[n++] = p;
            sum += p;
            jitterSum += st.jitter;
            if (p < min) min = p;
            if (p > max) max = p;
        }
        if (n == 0) {
            return new GlobalPingSnapshot(0, 0, 0.0D, 0, 0, 0.0D, Math.max(0.0D, avgMspt * 0.5D), "No players");
        }
        Arrays.sort(values, 0, n);
        int p95Idx = Math.max(0, Math.min(n - 1, (int) Math.ceil(0.95D * n) - 1));
        int p95 = values[p95Idx];
        double avg = (double) sum / n;
        double avgJitter = jitterSum / n;
        double serverInduced = Math.max(0.0D, avgMspt * 0.5D);
        String diagnosis = diagnose(avgMspt, avg, avgJitter, min, max);
        return new GlobalPingSnapshot(n, min, avg, p95, max, avgJitter, serverInduced, diagnosis);
    }

    static String diagnose(double avgMspt, double avgPing, double avgJitter, int minPing, int maxPing) {
        if (IkarisMemoryGuard.hadRecentGcSpike() || avgMspt >= 40.0D) {
            return "Server-side latency (MSPT/GC stall raising player pings)";
        }
        IkarisTickProfiler.Snapshot tick = IkarisTickProfiler.cached();
        if (tick.samples() > 0 && tick.jitterMs() >= 12.0D) {
            return "Server tick jitter adding ping wobble";
        }
        if (avgMspt < 25.0D && maxPing - minPing >= 80) {
            return "Network / player distance (server tick is smooth)";
        }
        if (avgPing <= 60.0D && avgJitter <= 15.0D) {
            return "Low & stable";
        }
        if (avgMspt < 25.0D && avgPing >= 120.0D) {
            return "Host distance / ISP routing (consider closer region or TCP BBR)";
        }
        if (avgJitter >= 25.0D) {
            return "High network jitter (Wi-Fi, relay, or outbound bufferbloat)";
        }
        return "Normal";
    }

    public static void clear() {
        PLAYERS.clear();
    }
}
