package com.ikaris.core.network;

import com.ikaris.core.IkarisBrand;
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

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentLinkedDeque;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Supplier;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/**
 * Optional, off-by-default IkarisMC Live Web Dashboard, Prometheus &amp; JSON metrics endpoint
 * powered by JDK's built-in {@link HttpServer} (zero extra dependencies, defaults to {@code 127.0.0.1:9100}).
 *
 * Endpoints:
 *   - {@code /} or {@code /dashboard} — self-contained dark-mode live web dashboard (zero CDNs)
 *   - {@code /metrics}                — Prometheus text format
 *   - {@code /metrics.json}           — live JSON snapshot (feeds dashboard &amp; external tools)
 *   - {@code /health}                 — health check
 *   - {@code /api/history}            — 24-hour 1-minute bucket history JSON
 *   - {@code /api/logs}               — read-only bounded recent audit/event log lines
 *   - {@code /api/bundle}             — downloadable redacted diagnostic zip bundle
 *   - {@code POST /api/dimension?dim=nether|end&amp;enabled=true|false} — token-protected toggle
 *   - {@code POST /api/toggle?key=<id>&amp;enabled=true|false}          — token-protected feature toggle
 *   - {@code POST /api/kick?name=<player>}                              — token-protected player kick
 *
 * Reads ONLY cached thread-safe snapshots — never touches Bukkit worlds or entities from HTTP threads.
 */
public final class IkarisMetricsServer {

    private static final Logger LOGGER = LoggerFactory.getLogger(IkarisMetricsServer.class);
    private static final int MAX_HISTORY_POINTS = 1_440; // 24 hours at 1-minute buckets
    private static final long HISTORY_BUCKET_MS = 60_000L;

    private static volatile HttpServer server;
    private static volatile ExecutorService executor;
    private static volatile String activeBind = "";
    private static volatile int activePort = 0;
    private static volatile String authToken = "";

    public record PlayerEntry(String name, int pingMs) {}

    public record HistoryPoint(long tsMs, double tps, double mspt, int smoothness, int players, int heapPct) {}

    @FunctionalInterface
    public interface DimensionToggleHandler {
        boolean toggle(String dim, boolean enabled);
    }

    @FunctionalInterface
    public interface FeatureToggleHandler {
        boolean toggle(String key, boolean enabled);
    }

    @FunctionalInterface
    public interface PlayerKickHandler {
        boolean kick(String name, String reason);
    }

    private static volatile DimensionToggleHandler dimensionHandler;
    private static volatile FeatureToggleHandler featureToggleHandler;
    private static volatile PlayerKickHandler playerKickHandler;
    private static volatile Supplier<List<String>> logSupplier;
    private static volatile Supplier<String> redactedConfigSupplier;
    private static volatile Supplier<String> reportTextSupplier;

    private static final ConcurrentLinkedDeque<HistoryPoint> HISTORY = new ConcurrentLinkedDeque<>();
    private static final AtomicInteger HISTORY_SIZE = new AtomicInteger();
    private static volatile long lastBucketTs = -1L;

    // Cached server-thread gauges updated once per second from IkarisServerHooks.
    private static volatile double cachedTps = 20.0D;
    private static volatile double cachedMspt = 0.0D;
    private static volatile int cachedPlayers = 0;
    private static volatile int cachedChunks = 0;
    private static volatile int cachedEntities = 0;
    private static volatile String cachedHotspot = "None (healthy)";
    private static volatile boolean cachedNetherEnabled = true;
    private static volatile boolean cachedEndEnabled = true;
    private static volatile long cachedShieldAlerts = 0L;
    private static volatile long cachedShieldTrimmed = 0L;
    private static volatile String cachedShieldLastAlert = "None";
    private static volatile List<PlayerEntry> cachedPlayerList = List.of();
    private static volatile Map<String, Boolean> cachedFeatureStates = Map.of();

    private IkarisMetricsServer() {}

    public static void setDimensionToggleHandler(DimensionToggleHandler handler) { dimensionHandler = handler; }
    public static void setFeatureToggleHandler(FeatureToggleHandler handler) { featureToggleHandler = handler; }
    public static void setPlayerKickHandler(PlayerKickHandler handler) { playerKickHandler = handler; }
    public static void setLogSupplier(Supplier<List<String>> supplier) { logSupplier = supplier; }
    public static void setRedactedConfigSupplier(Supplier<String> supplier) { redactedConfigSupplier = supplier; }
    public static void setReportTextSupplier(Supplier<String> supplier) { reportTextSupplier = supplier; }

    public static void updateCachedFeatureStates(Map<String, Boolean> states) {
        cachedFeatureStates = (states == null || states.isEmpty()) ? Map.of() : new LinkedHashMap<>(states);
    }

    public static void updateCachedWorldStats(double tps, double mspt, int players, int chunks, int entities) {
        cachedTps = Math.max(0.0D, Math.min(20.0D, tps));
        cachedMspt = Math.max(0.0D, mspt);
        cachedPlayers = Math.max(0, players);
        cachedChunks = Math.max(0, chunks);
        cachedEntities = Math.max(0, entities);
        recordHistoryIfDue(System.currentTimeMillis());
    }

    public static void recordHistoryIfDue(long nowMs) {
        long bucket = nowMs / HISTORY_BUCKET_MS;
        if (bucket == lastBucketTs) return;
        lastBucketTs = bucket;
        IkarisTickProfiler.Snapshot tick = IkarisTickProfiler.cached();
        IkarisMemoryGuard.Snapshot mem = IkarisMemoryGuard.snapshot();
        HISTORY.addLast(new HistoryPoint(
                bucket * HISTORY_BUCKET_MS,
                cachedTps,
                cachedMspt,
                tick.smoothnessScore(),
                cachedPlayers,
                (int) Math.round(mem.usedPercent())
        ));
        if (HISTORY_SIZE.incrementAndGet() > MAX_HISTORY_POINTS) {
            if (HISTORY.pollFirst() != null) HISTORY_SIZE.decrementAndGet();
        }
    }

    public static void clearHistory() {
        HISTORY.clear();
        HISTORY_SIZE.set(0);
        lastBucketTs = -1L;
    }

    public static void clearHandlers() {
        dimensionHandler = null;
        featureToggleHandler = null;
        playerKickHandler = null;
        logSupplier = null;
        redactedConfigSupplier = null;
        reportTextSupplier = null;
    }

    public static List<HistoryPoint> historySnapshot() {
        return List.copyOf(HISTORY);
    }

    public static void updateCachedDashboardContext(
            String hotspot, boolean netherEnabled, boolean endEnabled,
            long shieldAlerts, long shieldTrimmed, String shieldLastAlert,
            List<PlayerEntry> playerList) {
        cachedHotspot = (hotspot == null || hotspot.isBlank()) ? "None (healthy)" : hotspot;
        cachedNetherEnabled = netherEnabled;
        cachedEndEnabled = endEnabled;
        cachedShieldAlerts = Math.max(0L, shieldAlerts);
        cachedShieldTrimmed = Math.max(0L, shieldTrimmed);
        cachedShieldLastAlert = (shieldLastAlert == null || shieldLastAlert.isBlank()) ? "None" : shieldLastAlert;
        cachedPlayerList = playerList == null ? List.of() : List.copyOf(playerList);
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
            // Serve the HTML shell without requiring a header so browsers can prompt for the token.
            http.createContext("/", ex -> handleRoot(ex));
            http.createContext("/dashboard", ex -> handleHtml(ex));
            http.createContext("/metrics", ex -> handle(ex, "text/plain; version=0.0.4; charset=utf-8", renderPrometheus()));
            http.createContext("/metrics.json", ex -> handle(ex, "application/json; charset=utf-8", renderJson()));
            http.createContext("/health", ex -> handle(ex, "application/json; charset=utf-8", "{\"status\":\"ok\"}\n"));
            http.createContext("/api/history", ex -> handle(ex, "application/json; charset=utf-8", renderHistoryJson()));
            http.createContext("/api/logs", ex -> handle(ex, "application/json; charset=utf-8", renderLogsJson()));
            http.createContext("/api/bundle", ex -> handleBundle(ex));
            http.createContext("/api/dimension", ex -> handleDimensionToggle(ex));
            http.createContext("/api/toggle", ex -> handleFeatureToggle(ex));
            http.createContext("/api/kick", ex -> handlePlayerKick(ex));
            http.start();
            server = http;
            executor = exec;
            activeBind = safeBind;
            activePort = safePort;
            LOGGER.info("IkarisMC Live Dashboard & metrics listening on http://{}:{}/ (and /metrics, /metrics.json)", safeBind, safePort);
        } catch (IOException ex) {
            exec.shutdownNow();
            LOGGER.warn("Could not start IkarisMC metrics/dashboard server on {}:{}: {}", safeBind, safePort, ex.getMessage());
        }
    }

    public static synchronized void stop() {
        if (server != null) {
            try { server.stop(0); } catch (Throwable ignored) {}
            server = null;
        }
        if (executor != null) {
            try { executor.shutdownNow(); } catch (Throwable ignored) {}
            executor = null;
        }
        activeBind = "";
        activePort = 0;
    }

    public static boolean isRunning() { return server != null; }
    public static int port() { return activePort; }
    public static String activeBind() { return activeBind; }

    private static void handleRoot(HttpExchange ex) throws IOException {
        String path = ex.getRequestURI().getPath();
        if (!"/".equals(path) && !"/index.html".equals(path)) {
            sendBytes(ex, 404, "application/json; charset=utf-8", "{\"error\":\"not_found\"}\n");
            return;
        }
        handleHtml(ex);
    }

    private static void handleHtml(HttpExchange ex) throws IOException {
        try {
            byte[] bytes = renderDashboardHtml().getBytes(StandardCharsets.UTF_8);
            ex.getResponseHeaders().set("Cache-Control", "no-store");
            ex.getResponseHeaders().set("X-Frame-Options", "DENY");
            ex.getResponseHeaders().set("X-Content-Type-Options", "nosniff");
            ex.getResponseHeaders().set("Content-Type", "text/html; charset=utf-8");
            ex.sendResponseHeaders(200, bytes.length);
            try (OutputStream os = ex.getResponseBody()) {
                os.write(bytes);
            }
        } finally {
            ex.close();
        }
    }

    private static void handleBundle(HttpExchange ex) throws IOException {
        try {
            if (!isAuthorized(ex.getRequestHeaders().getFirst("Authorization"))) {
                sendBytes(ex, 401, "application/json; charset=utf-8", "{\"error\":\"unauthorized\"}\n");
                return;
            }
            byte[] zipBytes = buildDiagnosticBundle();
            ex.getResponseHeaders().set("Content-Type", "application/zip");
            ex.getResponseHeaders().set("Content-Disposition", "attachment; filename=\"ikaris-diagnostics.zip\"");
            ex.getResponseHeaders().set("Cache-Control", "no-store");
            ex.getResponseHeaders().set("X-Content-Type-Options", "nosniff");
            ex.sendResponseHeaders(200, zipBytes.length);
            try (OutputStream os = ex.getResponseBody()) {
                os.write(zipBytes);
            }
        } finally {
            ex.close();
        }
    }

    public static byte[] buildDiagnosticBundle() throws IOException {
        ByteArrayOutputStream baos = new ByteArrayOutputStream(8192);
        try (ZipOutputStream zos = new ZipOutputStream(baos)) {
            writeZipText(zos, "metrics.json", renderJson());
            writeZipText(zos, "history.json", renderHistoryJson());
            writeZipText(zos, "prometheus.txt", renderPrometheus());
            Supplier<List<String>> ls = logSupplier;
            List<String> lines = ls == null ? List.of() : ls.get();
            writeZipText(zos, "recent_logs.txt", String.join("\n", lines) + "\n");
            Supplier<String> rs = reportTextSupplier;
            if (rs != null) writeZipText(zos, "report.txt", String.valueOf(rs.get()));
            Supplier<String> cs = redactedConfigSupplier;
            if (cs != null) writeZipText(zos, "ikaris-redacted.yml", redactSecrets(cs.get()));
        }
        return baos.toByteArray();
    }

    /** Redacts webhook URLs and bearer tokens before exporting configs in diagnostic bundles. */
    public static String redactSecrets(String rawYaml) {
        if (rawYaml == null || rawYaml.isEmpty()) return "";
        String out = rawYaml.replaceAll("(?im)(webhook-url\\s*:\\s*)(\"[^\"]*\"|'[^']*'|\\S+)", "$1\"<REDACTED>\"");
        out = out.replaceAll("(?im)(metrics-token\\s*:\\s*)(\"[^\"]*\"|'[^']*'|\\S+)", "$1\"<REDACTED>\"");
        return out;
    }

    private static void writeZipText(ZipOutputStream zos, String name, String content) throws IOException {
        zos.putNextEntry(new ZipEntry(name));
        zos.write(content.getBytes(StandardCharsets.UTF_8));
        zos.closeEntry();
    }

    private static boolean checkMutatingRequest(HttpExchange ex) throws IOException {
        if (!"POST".equalsIgnoreCase(ex.getRequestMethod())) {
            sendBytes(ex, 405, "application/json; charset=utf-8", "{\"error\":\"method_not_allowed\"}\n");
            return false;
        }
        if (!isAuthorized(ex.getRequestHeaders().getFirst("Authorization"))) {
            sendBytes(ex, 401, "application/json; charset=utf-8", "{\"error\":\"unauthorized\"}\n");
            return false;
        }
        String origin = ex.getRequestHeaders().getFirst("Origin");
        String host = ex.getRequestHeaders().getFirst("Host");
        if (origin != null && host != null && !originMatchesHost(origin, host)) {
            sendBytes(ex, 403, "application/json; charset=utf-8", "{\"error\":\"forbidden_origin\"}\n");
            return false;
        }
        return true;
    }

    private static void handleDimensionToggle(HttpExchange ex) throws IOException {
        try {
            if (!checkMutatingRequest(ex)) return;
            Map<String, String> params = parseQuery(ex.getRequestURI().getRawQuery());
            String dim = params.getOrDefault("dim", "").toLowerCase(Locale.ROOT);
            String enabledRaw = params.getOrDefault("enabled", "");
            if ((!"nether".equals(dim) && !"end".equals(dim))
                    || (!"true".equalsIgnoreCase(enabledRaw) && !"false".equalsIgnoreCase(enabledRaw))) {
                sendBytes(ex, 400, "application/json; charset=utf-8", "{\"error\":\"invalid_params\"}\n");
                return;
            }
            boolean enabled = Boolean.parseBoolean(enabledRaw);
            DimensionToggleHandler handler = dimensionHandler;
            if (handler == null) {
                sendBytes(ex, 503, "application/json; charset=utf-8", "{\"error\":\"dimension_handler_unavailable\"}\n");
                return;
            }
            boolean ok = handler.toggle(dim, enabled);
            if ("nether".equals(dim)) cachedNetherEnabled = enabled;
            else cachedEndEnabled = enabled;
            String resp = String.format(Locale.ROOT,
                    "{\"ok\":%s,\"dim\":\"%s\",\"enabled\":%s,\"netherEnabled\":%s,\"endEnabled\":%s}\n",
                    ok, dim, enabled, cachedNetherEnabled, cachedEndEnabled);
            sendBytes(ex, ok ? 200 : 500, "application/json; charset=utf-8", resp);
        } finally {
            ex.close();
        }
    }

    private static void handleFeatureToggle(HttpExchange ex) throws IOException {
        try {
            if (!checkMutatingRequest(ex)) return;
            Map<String, String> params = parseQuery(ex.getRequestURI().getRawQuery());
            String key = params.getOrDefault("key", "").toLowerCase(Locale.ROOT);
            String enabledRaw = params.getOrDefault("enabled", "");
            if (key.isEmpty() || (!"true".equalsIgnoreCase(enabledRaw) && !"false".equalsIgnoreCase(enabledRaw))) {
                sendBytes(ex, 400, "application/json; charset=utf-8", "{\"error\":\"invalid_params\"}\n");
                return;
            }
            FeatureToggleHandler handler = featureToggleHandler;
            if (handler == null) {
                sendBytes(ex, 503, "application/json; charset=utf-8", "{\"error\":\"toggle_handler_unavailable\"}\n");
                return;
            }
            boolean enabled = Boolean.parseBoolean(enabledRaw);
            boolean ok = handler.toggle(key, enabled);
            if (ok) {
                Map<String, Boolean> copy = new LinkedHashMap<>(cachedFeatureStates);
                copy.put(key, enabled);
                cachedFeatureStates = copy;
            }
            sendBytes(ex, ok ? 200 : 400, "application/json; charset=utf-8",
                    String.format(Locale.ROOT, "{\"ok\":%s,\"key\":\"%s\",\"enabled\":%s}\n", ok, esc(key), enabled));
        } finally {
            ex.close();
        }
    }

    private static void handlePlayerKick(HttpExchange ex) throws IOException {
        try {
            if (!checkMutatingRequest(ex)) return;
            Map<String, String> params = parseQuery(ex.getRequestURI().getRawQuery());
            String name = params.getOrDefault("name", "").trim();
            if (name.isEmpty() || name.length() > 32) {
                sendBytes(ex, 400, "application/json; charset=utf-8", "{\"error\":\"invalid_name\"}\n");
                return;
            }
            String reason = params.getOrDefault("reason", "Kicked by administrator from IkarisMC dashboard").trim();
            PlayerKickHandler handler = playerKickHandler;
            if (handler == null) {
                sendBytes(ex, 503, "application/json; charset=utf-8", "{\"error\":\"kick_handler_unavailable\"}\n");
                return;
            }
            boolean ok = handler.kick(name, reason);
            sendBytes(ex, ok ? 200 : 404, "application/json; charset=utf-8",
                    String.format(Locale.ROOT, "{\"ok\":%s,\"name\":\"%s\"}\n", ok, esc(name)));
        } finally {
            ex.close();
        }
    }

    private static void handle(HttpExchange ex, String contentType, String body) throws IOException {
        try {
            if (!isAuthorized(ex.getRequestHeaders().getFirst("Authorization"))) {
                sendBytes(ex, 401, "application/json; charset=utf-8", "{\"error\":\"unauthorized\"}\n");
                return;
            }
            sendBytes(ex, 200, contentType, body);
        } finally {
            ex.close();
        }
    }

    private static void sendBytes(HttpExchange ex, int status, String contentType, String body) throws IOException {
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        ex.getResponseHeaders().set("Content-Type", contentType);
        ex.getResponseHeaders().set("Cache-Control", "no-store");
        ex.sendResponseHeaders(status, bytes.length);
        try (OutputStream os = ex.getResponseBody()) {
            os.write(bytes);
        }
    }

    private static boolean originMatchesHost(String origin, String host) {
        String stripped = origin.replaceFirst("^https?://", "");
        int slash = stripped.indexOf('/');
        if (slash >= 0) stripped = stripped.substring(0, slash);
        return stripped.equalsIgnoreCase(host);
    }

    private static Map<String, String> parseQuery(String rawQuery) {
        Map<String, String> out = new HashMap<>();
        if (rawQuery == null || rawQuery.isEmpty()) return out;
        for (String pair : rawQuery.split("&")) {
            int eq = pair.indexOf('=');
            if (eq > 0) {
                String k = URLDecoder.decode(pair.substring(0, eq), StandardCharsets.UTF_8);
                String v = URLDecoder.decode(pair.substring(eq + 1), StandardCharsets.UTF_8);
                out.put(k, v);
            }
        }
        return out;
    }

    static boolean isAuthorized(String header) {
        String token = authToken;
        if (token == null || token.isEmpty()) return true;
        if (header == null) return false;
        byte[] expected = ("Bearer " + token).getBytes(StandardCharsets.UTF_8);
        byte[] actual = header.getBytes(StandardCharsets.UTF_8);
        return MessageDigest.isEqual(expected, actual);
    }

    public static String renderHistoryJson() {
        StringBuilder sb = new StringBuilder("[");
        int i = 0;
        for (HistoryPoint hp : HISTORY) {
            if (i++ > 0) sb.append(',');
            sb.append(String.format(Locale.ROOT,
                    "{\"ts\":%d,\"tps\":%.2f,\"mspt\":%.2f,\"smoothness\":%d,\"players\":%d,\"heapPct\":%d}",
                    hp.tsMs(), hp.tps(), hp.mspt(), hp.smoothness(), hp.players(), hp.heapPct()));
        }
        return sb.append("]\n").toString();
    }

    public static String renderLogsJson() {
        Supplier<List<String>> ls = logSupplier;
        List<String> lines = ls == null ? List.of() : ls.get();
        StringBuilder sb = new StringBuilder("{\"lines\":[");
        for (int i = 0; i < lines.size(); i++) {
            if (i > 0) sb.append(',');
            sb.append('"').append(esc(lines.get(i))).append('"');
        }
        return sb.append("]}\n").toString();
    }

    public static String renderPrometheus() {
        IkarisTickProfiler.Snapshot tick = IkarisTickProfiler.cached();
        IkarisMemoryGuard.Snapshot mem = IkarisMemoryGuard.snapshot();
        IkarisPingMonitor.GlobalPingSnapshot ping = IkarisPingMonitor.globalSnapshot(cachedMspt);
        StringBuilder sb = new StringBuilder(1408);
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
        gauge(sb, "ikaris_lag_shield_alerts", "Total runaway-chunk shield alerts", cachedShieldAlerts);
        gauge(sb, "ikaris_lag_shield_trimmed", "Total excess entities trimmed by lag shield", cachedShieldTrimmed);
        gauge(sb, "ikaris_nether_enabled", "1 when Nether is enabled", cachedNetherEnabled ? 1 : 0);
        gauge(sb, "ikaris_end_enabled", "1 when The End is enabled", cachedEndEnabled ? 1 : 0);
        gauge(sb, "ikaris_history_points", "Stored 1-minute history buckets (max 1440)", HISTORY_SIZE.get());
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
        StringBuilder playerJson = new StringBuilder("[");
        List<PlayerEntry> plist = cachedPlayerList;
        for (int i = 0; i < plist.size(); i++) {
            PlayerEntry pe = plist.get(i);
            if (i > 0) playerJson.append(',');
            playerJson.append(String.format(Locale.ROOT,
                    "{\"name\":\"%s\",\"ping\":%d}", esc(pe.name()), pe.pingMs()));
        }
        playerJson.append(']');
        StringBuilder featJson = new StringBuilder("{");
        int fi = 0;
        for (Map.Entry<String, Boolean> fe : cachedFeatureStates.entrySet()) {
            if (fi++ > 0) featJson.append(',');
            featJson.append('"').append(esc(fe.getKey())).append("\":").append(Boolean.TRUE.equals(fe.getValue()));
        }
        featJson.append('}');
        return String.format(Locale.ROOT,
                "{\"version\":\"%s\",\"tps\":%.2f,\"mspt\":%.2f,\"p95Ms\":%.2f,\"p99Ms\":%.2f,\"jitterMs\":%.2f,"
                        + "\"smoothness\":%d,\"spikes60s\":%d,\"tickBudgetPct\":%d,\"entityRangePct\":%d,"
                        + "\"burstActive\":%s,\"chunkPacingPct\":%d,\"heapUsedMb\":%d,\"heapMaxMb\":%d,"
                        + "\"gcPct\":%.1f,\"memoryStatus\":\"%s\",\"players\":%d,\"chunks\":%d,\"entities\":%d,"
                        + "\"pingAvgMs\":%.1f,\"pingP95Ms\":%d,\"pingJitterMs\":%.1f,\"diagnosis\":\"%s\","
                        + "\"hotspot\":\"%s\",\"netherEnabled\":%s,\"endEnabled\":%s,"
                        + "\"lagShieldAlerts\":%d,\"lagShieldTrimmed\":%d,\"lagShieldLast\":\"%s\","
                        + "\"historyPoints\":%d,\"features\":%s,"
                        + "\"tokenRequired\":%s,\"playerList\":%s,\"topPlugins\":%s}\n",
                esc(IkarisBrand.VERSION), cachedTps, cachedMspt, tick.p95Ms(), tick.p99Ms(), tick.jitterMs(),
                tick.smoothnessScore(), tick.spikesOver50Ms(), IkarisTickBudget.scalePercent(),
                IkarisEntityBudget.rangeScalePercent(), IkarisBurstGuard.isBurstActive(),
                IkarisChunkPacer.pacingPercent(), mem.usedMb(), mem.maxMb(), mem.gcTimePercent(),
                esc(mem.status().label()), cachedPlayers, cachedChunks, cachedEntities,
                ping.avgMs(), ping.p95Ms(), ping.avgJitterMs(), esc(ping.diagnosis()),
                esc(cachedHotspot), cachedNetherEnabled, cachedEndEnabled,
                cachedShieldAlerts, cachedShieldTrimmed, esc(cachedShieldLastAlert),
                HISTORY_SIZE.get(), featJson,
                !authToken.isEmpty(), playerJson, topPlugins);
    }

    /** Self-contained obsidian-cyan single-page dark dashboard (no external CDNs or assets). */
    public static String renderDashboardHtml() {
        return "<!DOCTYPE html><html lang=\"en\"><head><meta charset=\"utf-8\">"
                + "<meta name=\"viewport\" content=\"width=device-width,initial-scale=1\">"
                + "<title>IkarisMC Live Dashboard</title>"
                + "<style>"
                + ":root{--bg:#0d1018;--panel:#151a27;--panel2:#1b2233;--line:#263047;--text:#e6edf7;--muted:#90a0ba;--cyan:#2dd4bf;--good:#34d399;--warn:#fbbf24;--bad:#f87171}"
                + "*{box-sizing:border-box}body{margin:0;background:var(--bg);color:var(--text);font:14px/1.45 -apple-system,BlinkMacSystemFont,'Segoe UI',Roboto,sans-serif;padding:18px}"
                + ".wrap{max-width:1160px;margin:0 auto}.top{display:flex;justify-content:space-between;align-items:center;gap:12px;background:var(--panel);border:1px solid var(--line);border-top:2px solid var(--cyan);border-radius:12px;padding:14px 18px;margin-bottom:14px;flex-wrap:wrap}"
                + ".brand{display:flex;align-items:baseline;gap:10px}.brand h1{margin:0;font-size:20px;letter-spacing:.3px}.tag{color:var(--cyan);font-size:12px;font-weight:600}.sub{color:var(--muted);font-size:12px}"
                + ".dot{display:inline-block;width:9px;height:9px;border-radius:50%;background:var(--good);margin-right:6px}.dot.off{background:var(--bad)}"
                + ".grid{display:grid;grid-template-columns:repeat(auto-fit,minmax(160px,1fr));gap:12px;margin-bottom:14px}"
                + ".card{background:var(--panel);border:1px solid var(--line);border-radius:12px;padding:14px;margin-bottom:14px}.grid .card,.two .card{margin-bottom:0}"
                + ".k{color:var(--muted);font-size:11px;text-transform:uppercase;letter-spacing:.7px}.v{font-size:26px;font-weight:700;margin-top:4px}.h{color:var(--muted);font-size:12px;margin-top:2px}"
                + ".two{display:grid;grid-template-columns:1.35fr 1fr;gap:12px;margin-bottom:14px}@media(max-width:860px){.two{grid-template-columns:1fr}}"
                + "svg.chart{width:100%;height:120px;display:block;margin-top:8px;background:var(--panel2);border-radius:8px;border:1px solid var(--line)}"
                + ".bar{height:12px;background:var(--panel2);border-radius:99px;overflow:hidden;border:1px solid var(--line);margin-top:10px}.fill{height:100%;background:linear-gradient(90deg,var(--cyan),var(--good));transition:width .35s}"
                + ".row{display:flex;justify-content:space-between;align-items:center;padding:7px 0;border-bottom:1px solid rgba(255,255,255,.06)}.row:last-child{border-bottom:0}"
                + ".btn{border:1px solid var(--line);background:var(--panel2);color:var(--text);padding:6px 12px;border-radius:8px;font-weight:600;font-size:12px;cursor:pointer}.btn.on{border-color:var(--good);color:var(--good)}.btn.off{border-color:var(--bad);color:var(--bad)}.btn.active{border-color:var(--cyan);color:var(--cyan)}"
                + ".pill{display:inline-block;padding:2px 8px;border-radius:99px;font-size:11px;font-weight:700;background:var(--panel2);border:1px solid var(--line)}"
                + ".toggles{display:flex;flex-wrap:wrap;gap:8px;margin-top:10px}"
                + ".alert{background:rgba(248,113,113,.1);border:1px solid rgba(248,113,113,.45);color:#fecaca;border-radius:10px;padding:10px 14px;margin-bottom:14px;display:none}"
                + "#authBar{background:var(--panel);border:1px solid var(--warn);border-radius:10px;padding:12px;margin-bottom:14px;display:none;gap:8px;align-items:center;flex-wrap:wrap}"
                + "#authBar input{background:var(--panel2);border:1px solid var(--line);color:var(--text);padding:7px 10px;border-radius:8px;min-width:220px}"
                + "table{width:100%;border-collapse:collapse;font-size:13px}td,th{padding:6px 4px;text-align:left;border-bottom:1px solid rgba(255,255,255,.06)}th{color:var(--muted);font-size:11px;text-transform:uppercase}"
                + "pre.logs{background:var(--panel2);border:1px solid var(--line);border-radius:8px;padding:10px;margin:8px 0 0;max-height:220px;overflow:auto;font:12px/1.4 ui-monospace,SFMono-Regular,Consolas,monospace;color:#cbd5e1;white-space:pre-wrap}"
                + "</style></head><body><div class=\"wrap\">"
                + "<div class=\"top\"><div><div class=\"brand\"><h1>IkarisMC</h1><span class=\"tag\" id=\"ver\">v" + esc(IkarisBrand.VERSION) + "</span></div>"
                + "<div class=\"sub\">Live Server Dashboard &bull; Made By IgrisGaming</div></div>"
                + "<div style=\"display:flex;align-items:center;gap:10px;flex-wrap:wrap\"><button class=\"btn active\" onclick=\"dlBundle()\">Download Diagnostics</button>"
                + "<div class=\"sub\"><span class=\"dot\" id=\"liveDot\"></span><span id=\"liveTxt\">Connecting...</span></div></div></div>"
                + "<div id=\"authBar\"><span>Bearer Token Required:</span><input id=\"tok\" type=\"password\" placeholder=\"network.metrics-token\"><button class=\"btn on\" onclick=\"saveToken()\">Unlock</button></div>"
                + "<div class=\"alert\" id=\"alertBox\"></div>"
                + "<div class=\"grid\">"
                + "<div class=\"card\"><div class=\"k\">TPS (1m)</div><div class=\"v\" id=\"tps\">--</div><div class=\"h\" id=\"burst\">Idle</div></div>"
                + "<div class=\"card\"><div class=\"k\">MSPT</div><div class=\"v\" id=\"mspt\">--</div><div class=\"h\" id=\"msptSub\">p95 -- / jitter --</div></div>"
                + "<div class=\"card\"><div class=\"k\">Smoothness</div><div class=\"v\" id=\"smooth\">--</div><div class=\"h\" id=\"spikes\">0 spikes (60s)</div></div>"
                + "<div class=\"card\"><div class=\"k\">Ping (avg / p95)</div><div class=\"v\" id=\"ping\">--</div><div class=\"h\" id=\"pacing\">Chunk pacing 100%</div></div>"
                + "<div class=\"card\"><div class=\"k\">Players</div><div class=\"v\" id=\"players\">0</div><div class=\"h\" id=\"worldCounts\">0 chunks &bull; 0 entities</div></div>"
                + "<div class=\"card\"><div class=\"k\">Lag Shield</div><div class=\"v\" id=\"shield\">0</div><div class=\"h\" id=\"shieldSub\">0 trimmed</div></div>"
                + "</div>"
                + "<div class=\"two\">"
                + "<div class=\"card\"><div class=\"row\" style=\"padding:0;border:0\"><div class=\"k\">History (<span id=\"modeLbl\">Live 2m</span>)</div>"
                + "<div style=\"display:flex;gap:6px;align-items:center\"><button class=\"btn active\" id=\"btnLive\" onclick=\"setMode('live')\">Live</button><button class=\"btn\" id=\"btn24h\" onclick=\"setMode('24h')\">24h</button></div></div>"
                + "<div class=\"h\" style=\"margin-top:4px\"><span style=\"color:var(--cyan)\">&#9644; MSPT</span> &nbsp;<span style=\"color:var(--good)\">&#9644; TPS</span> &nbsp;<span style=\"color:#a78bfa\">&#9644; Smooth</span></div>"
                + "<svg class=\"chart\" id=\"msptChart\" viewBox=\"0 0 600 120\" preserveAspectRatio=\"none\"></svg>"
                + "<div class=\"k\" style=\"margin-top:14px\">Heap / Memory</div><div class=\"row\"><span id=\"heapTxt\">-- / -- MB</span><span class=\"pill\" id=\"memBadge\">--</span></div>"
                + "<div class=\"bar\"><div class=\"fill\" id=\"heapBar\" style=\"width:0%\"></div></div></div>"
                + "<div class=\"card\"><div class=\"k\">Dimension Controls (server.properties &harr; bukkit.yml)</div>"
                + "<div class=\"row\"><div><b>The Nether</b><div class=\"h\">allow-nether</div></div><button class=\"btn on\" id=\"btnNether\" onclick=\"toggleDim('nether')\">ON</button></div>"
                + "<div class=\"row\"><div><b>The End</b><div class=\"h\">allow-end</div></div><button class=\"btn on\" id=\"btnEnd\" onclick=\"toggleDim('end')\">ON</button></div>"
                + "<div class=\"k\" style=\"margin-top:12px\">Diagnostics</div>"
                + "<div class=\"row\"><span>Hotspot</span><span class=\"h\" id=\"hotspot\">None (healthy)</span></div>"
                + "<div class=\"row\"><span>Ping Status</span><span class=\"h\" id=\"diag\">--</span></div>"
                + "<div class=\"row\"><span>Top Plugin</span><span class=\"h\" id=\"topPlug\">Idle</span></div>"
                + "<div class=\"k\" style=\"margin-top:12px\">Live Feature Toggles</div><div class=\"toggles\" id=\"featToggles\"></div></div></div>"
                + "<div class=\"two\">"
                + "<div class=\"card\"><div class=\"k\">Online Players &amp; Ping</div><table><thead><tr><th>Player</th><th>Ping</th><th style=\"text-align:right\">Action</th></tr></thead><tbody id=\"plist\"><tr><td colspan=\"3\" class=\"h\">No players online</td></tr></tbody></table></div>"
                + "<div class=\"card\"><div class=\"row\" style=\"padding:0;border:0\"><div class=\"k\">Recent Audit / Event Log (read-only)</div><button class=\"btn\" onclick=\"pollLogs()\">Refresh</button></div><pre class=\"logs\" id=\"logBox\">Waiting for logs...</pre></div>"
                + "</div></div>"
                + "<script>"
                + "let hist=[],tHist=[],sHist=[],h24=[],mode='live',curN=true,curE=true,featMap={};"
                + "function hdr(){const t=sessionStorage.getItem('ik_tok');return t?{'Authorization':'Bearer '+t}:{};}"
                + "function saveToken(){const v=document.getElementById('tok').value.trim();if(v)sessionStorage.setItem('ik_tok',v);document.getElementById('authBar').style.display='none';poll();pollLogs();}"
                + "function esc(s){return String(s).replace(/[&<>\"']/g,c=>({'&':'&amp;','<':'&lt;','>':'&gt;','\"':'&quot;',\"'\":'&#39;'}[c]));}"
                + "function line(arr,max,col,w,h,op){if(!arr.length)return '';const pts=arr.map((v,i)=>`${(i/Math.max(1,arr.length-1))*w},${h-Math.min(1,Math.max(0,v/max))*(h-14)-6}`).join(' ');return `<polyline fill=\"none\" stroke=\"${col}\" stroke-opacity=\"${op}\" stroke-width=\"2\" points=\"${pts}\"/>`;}"
                + "function draw(){const svg=document.getElementById('msptChart');const mA=mode==='24h'?h24.map(x=>x.mspt):hist;const tA=mode==='24h'?h24.map(x=>x.tps):tHist;const sA=mode==='24h'?h24.map(x=>x.smoothness):sHist;if(!mA.length)return;const max=Math.max(50,...mA);const w=600,h=120;const y50=h-Math.min(1,50/max)*(h-14)-6;svg.innerHTML=`<line x1=\"0\" y1=\"${y50}\" x2=\"${w}\" y2=\"${y50}\" stroke=\"#f87171\" stroke-dasharray=\"5,5\" stroke-opacity=\".45\"/>${line(sA,100,'#a78bfa',w,h,.55)}${line(tA,20,'#34d399',w,h,.75)}${line(mA,max,'#2dd4bf',w,h,1)}`;}"
                + "async function setMode(m){mode=m;document.getElementById('btnLive').className='btn '+(m==='live'?'active':'');document.getElementById('btn24h').className='btn '+(m==='24h'?'active':'');document.getElementById('modeLbl').textContent=m==='24h'?'24h / 1m buckets':'Live 2m';if(m==='24h'){const r=await fetch('/api/history',{headers:hdr()});if(r.ok)h24=await r.json();}draw();}"
                + "function setBtn(id,on){const b=document.getElementById(id);b.textContent=on?'ON':'OFF';b.className='btn '+(on?'on':'off');}"
                + "function renderFeatures(f){featMap=f||{};const box=document.getElementById('featToggles');const ks=Object.keys(featMap);if(!ks.length){box.innerHTML='<span class=\"h\">No live toggles</span>';return;}box.innerHTML=ks.map(k=>`<button class=\"btn ${featMap[k]?'on':'off'}\" onclick=\"toggleFeat('${esc(k)}')\">${esc(k)}: ${featMap[k]?'ON':'OFF'}</button>`).join('');}"
                + "async function toggleFeat(k){const next=!featMap[k];const r=await fetch(`/api/toggle?key=${encodeURIComponent(k)}&enabled=${next}`,{method:'POST',headers:hdr()});if(r.status===401){document.getElementById('authBar').style.display='flex';return;}if(r.ok){featMap[k]=next;renderFeatures(featMap);}}"
                + "async function toggleDim(d){const next=d==='nether'?!curN:!curE;const r=await fetch(`/api/dimension?dim=${d}&enabled=${next}`,{method:'POST',headers:hdr()});if(r.status===401){document.getElementById('authBar').style.display='flex';return;}if(r.ok){const j=await r.json();curN=j.netherEnabled;curE=j.endEnabled;setBtn('btnNether',curN);setBtn('btnEnd',curE);}}"
                + "async function kickPl(n){if(!confirm('Kick '+n+'?'))return;const r=await fetch(`/api/kick?name=${encodeURIComponent(n)}`,{method:'POST',headers:hdr()});if(r.status===401){document.getElementById('authBar').style.display='flex';return;}poll();}"
                + "async function dlBundle(){const r=await fetch('/api/bundle',{headers:hdr()});if(r.status===401){document.getElementById('authBar').style.display='flex';return;}if(!r.ok)return;const b=await r.blob();const a=document.createElement('a');a.href=URL.createObjectURL(b);a.download='ikaris-diagnostics.zip';a.click();URL.revokeObjectURL(a.href);}"
                + "async function pollLogs(){try{const r=await fetch('/api/logs',{headers:hdr()});if(!r.ok)return;const j=await r.json();const el=document.getElementById('logBox');el.textContent=(j.lines&&j.lines.length)?j.lines.join('\\n'):'No recent audit events yet.';el.scrollTop=el.scrollHeight;}catch(e){}}"
                + "async function poll(){try{const r=await fetch('/metrics.json',{headers:hdr()});if(r.status===401){document.getElementById('authBar').style.display='flex';document.getElementById('liveDot').className='dot off';document.getElementById('liveTxt').textContent='Token required';return;}if(!r.ok)throw new Error(r.status);const d=await r.json();"
                + "document.getElementById('liveDot').className='dot';document.getElementById('liveTxt').textContent='Live • '+new Date().toLocaleTimeString();"
                + "document.getElementById('ver').textContent='v'+d.version;"
                + "document.getElementById('tps').textContent=d.tps.toFixed(2);document.getElementById('tps').style.color=d.tps>=19?'var(--good)':d.tps>=16?'var(--warn)':'var(--bad)';"
                + "document.getElementById('burst').textContent=d.burstActive?'Burst smoothing active':'Healthy / idle';"
                + "document.getElementById('mspt').textContent=d.mspt.toFixed(1)+'ms';document.getElementById('msptSub').textContent=`p95 ${d.p95Ms.toFixed(1)}ms • jitter ${d.jitterMs.toFixed(1)}ms`;"
                + "document.getElementById('smooth').textContent=d.smoothness+'/100';document.getElementById('spikes').textContent=d.spikes60s+' spikes (60s)';"
                + "document.getElementById('ping').textContent=d.players?`${Math.round(d.pingAvgMs)}/${d.pingP95Ms}ms`:'--';document.getElementById('pacing').textContent=`Chunk pacing ${d.chunkPacingPct}%`;"
                + "document.getElementById('players').textContent=d.players;document.getElementById('worldCounts').textContent=`${d.chunks} chunks • ${d.entities} entities`;"
                + "document.getElementById('shield').textContent=d.lagShieldAlerts;document.getElementById('shieldSub').textContent=d.lagShieldTrimmed+' trimmed';"
                + "const pct=d.heapMaxMb>0?Math.min(100,Math.round(d.heapUsedMb*100/d.heapMaxMb)):0;document.getElementById('heapTxt').textContent=`${d.heapUsedMb} / ${d.heapMaxMb} MB (${pct}%) • GC ${d.gcPct.toFixed(1)}%`;document.getElementById('heapBar').style.width=pct+'%';document.getElementById('memBadge').textContent=d.memoryStatus;"
                + "curN=d.netherEnabled;curE=d.endEnabled;setBtn('btnNether',curN);setBtn('btnEnd',curE);renderFeatures(d.features);"
                + "document.getElementById('hotspot').textContent=d.hotspot;document.getElementById('diag').textContent=d.diagnosis;"
                + "document.getElementById('topPlug').textContent=(d.topPlugins&&d.topPlugins.length)?`${d.topPlugins[0].plugin} (${d.topPlugins[0].percent}%)`:'Idle';"
                + "const ab=document.getElementById('alertBox');if(d.lagShieldLast&&d.lagShieldLast!=='None'){ab.style.display='block';ab.textContent='Lag Shield Alert: '+d.lagShieldLast;}else{ab.style.display='none';}"
                + "const tb=document.getElementById('plist');if(d.playerList&&d.playerList.length){tb.innerHTML=d.playerList.map(p=>`<tr><td>${esc(p.name)}</td><td style=\"color:${p.ping<90?'var(--good)':p.ping<180?'var(--warn)':'var(--bad)'}\">${p.ping} ms</td><td style=\"text-align:right\"><button class=\"btn off\" onclick=\"kickPl('${esc(p.name)}')\">Kick</button></td></tr>`).join('');}else{tb.innerHTML='<tr><td colspan=\"3\" class=\"h\">No players online</td></tr>';}"
                + "hist.push(d.mspt);tHist.push(d.tps);sHist.push(d.smoothness);if(hist.length>60){hist.shift();tHist.shift();sHist.shift();}draw();"
                + "}catch(e){document.getElementById('liveDot').className='dot off';document.getElementById('liveTxt').textContent='Offline';}}"
                + "poll();pollLogs();setInterval(poll,2000);setInterval(pollLogs,6000);</script></body></html>";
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
