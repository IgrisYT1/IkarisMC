package com.ikaris.core.network;

import com.ikaris.core.concurrent.IkarisBurstGuard;
import com.ikaris.core.concurrent.IkarisEntityBudget;
import com.ikaris.core.concurrent.IkarisMemoryGuard;
import com.ikaris.core.concurrent.IkarisPluginProfiler;
import com.ikaris.core.concurrent.IkarisTickBudget;
import com.ikaris.core.concurrent.IkarisTickProfiler;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Optional, off-by-default Prometheus &amp; JSON metrics endpoint powered by JDK's built-in
 * {@link HttpServer} (zero extra dependencies, defaults to {@code 127.0.0.1:9100}).
 *
 * Reads ONLY cached thread-safe snapshots — never touches Bukkit worlds or entities from HTTP threads.
 */
public final class IkarisMetricsServer {

    private static final Logger LOGGER = LoggerFactory.getLogger(IkarisMetricsServer.class);
    private static volatile HttpServer server;
    private static volatile ExecutorService executor;
    private static volatile String activeBind = "";
    private static volatile int activePort = 0;
    private static volatile String authToken = "";

    // Cached server-thread gauges updated once per second from IkarisServerHooks.
    private static volatile double cachedTps = 20.0D;
    private static volatile double cachedMspt = 0.0D;
    private static volatile int cachedPlayers = 0;
    private static volatile int cachedChunks = 0;
    private static volatile int cachedEntities = 0;

    private IkarisMetricsServer() {}

    public static void updateCachedWorldStats(double tps, double mspt, int players, int chunks, int entities) {
        cachedTps = Math.max(0.0D, Math.min(20.0D, tps));
        cachedMspt = Math.max(0.0D, mspt);
        cachedPlayers = Math.max(0, players);
        cachedChunks = Math.max(0, chunks);
        cachedEntities = Math.max(0, entities);
    }

    public static synchronized void configure(boolean enabled, String bind, int port, String token) {
        if (!enabled) {
            stop();
            return;
        }
        String safeBind = (bind == null || bind.isBlank()) ? "127.0.0.1" : bind.trim();
        int safePort = Math.max(1024, Math.min(65535, port));
        authToken = token == null ? "" : token.trim();

        if (server != null && safeBind.equals(activeBind) && safePort == activePort) {
            return;
        }
        stop();
        ExecutorService exec = Executors.newSingleThreadExecutor(r -> {
            Thread t = new Thread(r, "ikaris-metrics");
            t.setDaemon(true);
            return t;
        });
        try {
            HttpServer http = HttpServer.create(new InetSocketAddress(safeBind, safePort), 0);
            http.setExecutor(exec);
            http.createContext("/metrics", ex -> handle(ex, "text/plain; version=0.0.4; charset=utf-8", renderPrometheus()));
            http.createContext("/metrics.json", ex -> handle(ex, "application/json; charset=utf-8", renderJson()));
            http.createContext("/health", ex -> handle(ex, "application/json; charset=utf-8", "{\"status\":\"ok\"}\n"));
            http.start();
            server = http;
            executor = exec;
            activeBind = safeBind;
            activePort = safePort;
            LOGGER.info("IkarisMC metrics endpoint listening on http://{}:{}/metrics (Prometheus & /metrics.json)", safeBind, safePort);
        } catch (IOException ex) {
            exec.shutdownNow();
            LOGGER.warn("Could not start IkarisMC metrics server on {}:{}: {}", safeBind, safePort, ex.getMessage());
        }
    }

    public static synchronized void stop() {
        if (server != null) {
            try {
                server.stop(0);
            } catch (Throwable ignored) {
            }
            server = null;
        }
        if (executor != null) {
            try {
                executor.shutdownNow();
            } catch (Throwable ignored) {
            }
            executor = null;
        }
        activeBind = "";
        activePort = 0;
    }

    public static boolean isRunning() {
        return server != null;
    }

    public static int port() {
        return activePort;
    }

    private static void handle(HttpExchange ex, String contentType, String body) throws IOException {
        try {
            if (!isAuthorized(ex.getRequestHeaders().getFirst("Authorization"))) {
                byte[] denied = "{\"error\":\"unauthorized\"}\n".getBytes(StandardCharsets.UTF_8);
                ex.getResponseHeaders().set("Content-Type", "application/json; charset=utf-8");
                ex.sendResponseHeaders(401, denied.length);
                try (OutputStream os = ex.getResponseBody()) {
                    os.write(denied);
                }
                return;
            }
            byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
            ex.getResponseHeaders().set("Content-Type", contentType);
            ex.sendResponseHeaders(200, bytes.length);
            try (OutputStream os = ex.getResponseBody()) {
                os.write(bytes);
            }
        } finally {
            ex.close();
        }
    }

    static boolean isAuthorized(String header) {
        String token = authToken;
        if (token == null || token.isEmpty()) return true;
        if (header == null) return false;
        byte[] expected = ("Bearer " + token).getBytes(StandardCharsets.UTF_8);
        byte[] actual = header.getBytes(StandardCharsets.UTF_8);
        return MessageDigest.isEqual(expected, actual);
    }

    public static String renderPrometheus() {
        IkarisTickProfiler.Snapshot tick = IkarisTickProfiler.cached();
        IkarisMemoryGuard.Snapshot mem = IkarisMemoryGuard.snapshot();
        IkarisPingMonitor.GlobalPingSnapshot ping = IkarisPingMonitor.globalSnapshot(cachedMspt);
        StringBuilder sb = new StringBuilder(1024);
        gauge(sb, "ikaris_tps", "Current 1m server TPS", cachedTps);
        gauge(sb, "ikaris_mspt_avg", "Average tick time in milliseconds", cachedMspt);
        gauge(sb, "ikaris_mspt_p95", "95th percentile tick time in ms", tick.p95Ms());
        gauge(sb, "ikaris_mspt_p99", "99th percentile tick time in ms", tick.p99Ms());
        gauge(sb, "ikaris_mspt_jitter", "Tick time jitter in ms", tick.jitterMs());
        gauge(sb, "ikaris_smoothness_score", "IkarisMC smoothness score (0-100)", tick.smoothnessScore());
        gauge(sb, "ikaris_spikes_60s", "Ticks over 50ms in 60s window", tick.spikesOver50Ms());
        gauge(sb, "ikaris_tick_budget_percent", "Dynamic housekeeping budget percent", IkarisTickBudget.scalePercent());
        gauge(sb, "ikaris_entity_range_percent", "Adaptive distant AI range percent", IkarisEntityBudget.rangeScalePercent());
        gauge(sb, "ikaris_burst_active", "1 when burst smoothing is active", IkarisBurstGuard.isBurstActive() ? 1 : 0);
        gauge(sb, "ikaris_chunk_pacing_percent", "Anti-bufferbloat chunk pacing percent", IkarisChunkPacer.pacingPercent());
        gauge(sb, "ikaris_heap_used_bytes", "Used JVM heap bytes", mem.usedMb() * 1024L * 1024L);
        gauge(sb, "ikaris_heap_max_bytes", "Max JVM heap bytes", mem.maxMb() * 1024L * 1024L);
        gauge(sb, "ikaris_gc_time_percent", "Recent GC CPU percentage", mem.gcTimePercent());
        gauge(sb, "ikaris_players_online", "Online player count", cachedPlayers);
        gauge(sb, "ikaris_chunks_loaded", "Total loaded chunks across worlds", cachedChunks);
        gauge(sb, "ikaris_entities_loaded", "Total loaded entities across worlds", cachedEntities);
        gauge(sb, "ikaris_ping_avg_ms", "Average player ping in ms", ping.avgMs());
        gauge(sb, "ikaris_ping_p95_ms", "95th percentile player ping in ms", ping.p95Ms());
        gauge(sb, "ikaris_ping_jitter_ms", "Average player ping jitter in ms", ping.avgJitterMs());
        return sb.toString();
    }

    public static String renderJson() {
        IkarisTickProfiler.Snapshot tick = IkarisTickProfiler.cached();
        IkarisMemoryGuard.Snapshot mem = IkarisMemoryGuard.snapshot();
        IkarisPingMonitor.GlobalPingSnapshot ping = IkarisPingMonitor.globalSnapshot(cachedMspt);
        IkarisPluginProfiler.Snapshot plugins = IkarisPluginProfiler.snapshot(3);
        StringBuilder topPlugins = new StringBuilder("[");
        for (int i = 0; i < plugins.topPlugins().size(); i++) {
            var hit = plugins.topPlugins().get(i);
            if (i > 0) topPlugins.append(',');
            topPlugins.append(String.format(Locale.ROOT,
                    "{\"plugin\":\"%s\",\"percent\":%.1f,\"samples\":%d}",
                    esc(hit.plugin()), hit.percent(), hit.samples()));
        }
        topPlugins.append(']');
        return String.format(Locale.ROOT,
                "{\"tps\":%.2f,\"mspt\":%.2f,\"p95Ms\":%.2f,\"p99Ms\":%.2f,\"jitterMs\":%.2f,"
                        + "\"smoothness\":%d,\"spikes60s\":%d,\"tickBudgetPct\":%d,\"entityRangePct\":%d,"
                        + "\"burstActive\":%s,\"chunkPacingPct\":%d,\"heapUsedMb\":%d,\"heapMaxMb\":%d,"
                        + "\"gcPct\":%.1f,\"memoryStatus\":\"%s\",\"players\":%d,\"chunks\":%d,\"entities\":%d,"
                        + "\"pingAvgMs\":%.1f,\"pingP95Ms\":%d,\"pingJitterMs\":%.1f,\"diagnosis\":\"%s\",\"topPlugins\":%s}\n",
                cachedTps, cachedMspt, tick.p95Ms(), tick.p99Ms(), tick.jitterMs(),
                tick.smoothnessScore(), tick.spikesOver50Ms(), IkarisTickBudget.scalePercent(),
                IkarisEntityBudget.rangeScalePercent(), IkarisBurstGuard.isBurstActive(),
                IkarisChunkPacer.pacingPercent(), mem.usedMb(), mem.maxMb(), mem.gcTimePercent(),
                esc(mem.status().label()), cachedPlayers, cachedChunks, cachedEntities,
                ping.avgMs(), ping.p95Ms(), ping.avgJitterMs(), esc(ping.diagnosis()), topPlugins);
    }

    private static void gauge(StringBuilder sb, String name, String help, double value) {
        sb.append("# HELP ").append(name).append(' ').append(help).append('\n');
        sb.append("# TYPE ").append(name).append(" gauge\n");
        sb.append(name).append(' ').append(String.format(Locale.ROOT, "%.3f", value)).append('\n');
    }

    private static String esc(String s) {
        if (s == null) return "";
        StringBuilder sb = new StringBuilder(s.length() + 8);
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            switch (c) {
                case '"' -> sb.append("\\\"");
                case '\\' -> sb.append("\\\\");
                case '\n' -> sb.append("\\n");
                case '\r' -> sb.append("\\r");
                case '\t' -> sb.append("\\t");
                default -> {
                    if (c < 0x20) sb.append(' ');
                    else sb.append(c);
                }
            }
        }
        return sb.toString();
    }
}
