package com.ikaris.core.network;

import com.ikaris.core.concurrent.IkarisExecutors;
import com.ikaris.core.config.IkarisConfig;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Opt-in async Discord webhook alerts for TPS drops, Watchdog stalls, and LagGuard spikes.
 */
public final class IkarisDiscordAlerts {

    private static final Logger LOGGER = LoggerFactory.getLogger(IkarisDiscordAlerts.class);
    private static final Map<String, Long> LAST_SENT = new ConcurrentHashMap<>();
    private static final long COOLDOWN_MS = 60_000L;
    private static final HttpClient CLIENT = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(5))
            .build();

    private IkarisDiscordAlerts() {}

    public static void send(String alertKey, String title, String message, int colorRgb) {
        if (!IkarisConfig.discordWebhookEnabled()) return;
        sendToUrl(IkarisConfig.discordWebhookUrl(), alertKey, title, message, colorRgb);
    }

    /** Sends to the dedicated webhook if set, otherwise to the main webhook when Discord alerts are enabled. */
    public static void sendWithFallback(String dedicatedUrl, String alertKey, String title, String message, int colorRgb) {
        boolean hasDedicated = dedicatedUrl != null && !dedicatedUrl.isBlank();
        if (!hasDedicated && !IkarisConfig.discordWebhookEnabled()) return;
        sendToUrl(hasDedicated ? dedicatedUrl : IkarisConfig.discordWebhookUrl(), alertKey, title, message, colorRgb);
    }

    public static void sendToUrl(String url, String alertKey, String title, String message, int colorRgb) {
        URI uri = parseWebhookUri(url);
        if (uri == null || alertKey == null) return;

        long now = System.currentTimeMillis();
        if (LAST_SENT.size() > 512) LAST_SENT.entrySet().removeIf(e -> (now - e.getValue()) >= COOLDOWN_MS);
        boolean[] allowed = {false};
        LAST_SENT.compute(alertKey, (k, prev) -> {
            if (prev == null || (now - prev) >= COOLDOWN_MS) {
                allowed[0] = true;
                return now;
            }
            return prev;
        });
        if (!allowed[0]) return;

        String payload = buildPayload(title, message, colorRgb);

        IkarisExecutors.runIo(() -> {
            try {
                HttpRequest req = HttpRequest.newBuilder(uri)
                        .timeout(Duration.ofSeconds(10))
                        .header("Content-Type", "application/json")
                        .header("User-Agent", "IkarisMC/" + com.ikaris.core.IkarisBrand.VERSION)
                        .POST(HttpRequest.BodyPublishers.ofString(payload))
                        .build();
                HttpResponse<Void> resp = CLIENT.send(req, HttpResponse.BodyHandlers.discarding());
                if (resp.statusCode() >= 400) {
                    LOGGER.warn("[IkarisMC Alerts] Discord webhook returned HTTP {}", resp.statusCode());
                }
            } catch (Throwable t) {
                LOGGER.warn("[IkarisMC Alerts] Failed to send webhook: {}", t.getMessage());
            }
        }).whenComplete((ignored, failure) -> {
            if (failure != null) LAST_SENT.remove(alertKey, now);
        });
    }

    static URI parseWebhookUri(String url) {
        if (url == null || url.isBlank()) return null;
        try {
            URI uri = URI.create(url.trim());
            if (!"https".equalsIgnoreCase(uri.getScheme()) || uri.getHost() == null || uri.getHost().isBlank()) {
                return null;
            }
            return uri;
        } catch (IllegalArgumentException ex) {
            return null;
        }
    }

    static String buildPayload(String title, String message, int colorRgb) {
        String safeTitle = truncate(title, 256);
        String safeMsg = truncate(message, 4096);
        return "{\"username\":\"IkarisMC Alerts\",\"embeds\":[{\"title\":\""
                + escapeJson(safeTitle)
                + "\",\"description\":\""
                + escapeJson(safeMsg)
                + "\",\"color\":" + (colorRgb & 0xFFFFFF) + "}]}";
    }

    private static String truncate(String s, int max) {
        if (s == null) return "";
        return s.length() <= max ? s : s.substring(0, max - 3) + "...";
    }

    static String escapeJson(String s) {
        if (s == null) return "";
        StringBuilder sb = new StringBuilder(s.length() + 16);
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
