package com.ikaris.core.concurrent;

import org.bukkit.Bukkit;
import org.bukkit.plugin.Plugin;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Opt-in, zero-invasive plugin-lag attribution profiler.
 *
 * Uses two completely plugin-safe strategies (never wraps event buses or breaks GrimAC/Vulcan):
 *   1. Main-thread stack sampling when enabled (or briefly during MSPT &gt; 55 ms spikes if opted in):
 *      attributes sampled stack frames to loaded plugins by main-class package prefix.
 *   2. Optional read-only Spark bridge via isolated reflection if Spark is available at runtime.
 */
public final class IkarisPluginProfiler {

    public record PluginHit(String plugin, long samples, double percent, String topFrame) {}
    public record Snapshot(boolean active, long totalSamples, List<PluginHit> topPlugins, String sparkHint) {}

    private static final Map<String, AtomicLong> PLUGIN_COUNTS = new ConcurrentHashMap<>();
    private static final Map<String, String> PLUGIN_TOP_FRAME = new ConcurrentHashMap<>();
    private static final Map<String, String> PACKAGE_TO_PLUGIN = new ConcurrentHashMap<>();
    private static final AtomicLong TOTAL_SAMPLES = new AtomicLong(0L);
    private static final AtomicInteger PLUGIN_COUNT_CACHE = new AtomicInteger(0);

    private static volatile boolean enabled = false;
    private static volatile long autoSampleUntilMs = 0L;
    private static volatile Thread mainThread;
    private static volatile long nextSampleAtMs = 0L;
    private static volatile long nextPrefixRefreshAtMs = 0L;

    private IkarisPluginProfiler() {}

    public static void captureMainThread(Thread thread) {
        if (thread != null) mainThread = thread;
    }

    public static void setEnabled(boolean value) {
        enabled = value;
        if (value) refreshPluginPrefixes();
    }

    public static boolean isEnabled() {
        return enabled;
    }

    public static boolean isSampling() {
        return enabled || System.currentTimeMillis() < autoSampleUntilMs;
    }

    /** Temporarily activates sampling during a severe MSPT spike (only when configured opt-in). */
    public static void requestSpikeBurst(long durationMs) {
        if (durationMs <= 0L) return;
        long until = System.currentTimeMillis() + Math.min(durationMs, 30_000L);
        if (until > autoSampleUntilMs) autoSampleUntilMs = until;
        refreshPluginPrefixes();
    }

    /** Rebuilds the package-prefix -> plugin-name lookup map from Bukkit's loaded plugins. */
    public static void refreshPluginPrefixes() {
        try {
            Plugin[] plugins = Bukkit.getPluginManager().getPlugins();
            PACKAGE_TO_PLUGIN.clear();
            for (Plugin pl : plugins) {
                if (pl == null || !pl.isEnabled()) continue;
                String mainCls = pl.getDescription() != null ? pl.getDescription().getMain() : null;
                String prefix = packagePrefix(mainCls);
                if (!prefix.isEmpty()) {
                    PACKAGE_TO_PLUGIN.put(prefix, pl.getName());
                }
            }
            PLUGIN_COUNT_CACHE.set(plugins.length);
            nextPrefixRefreshAtMs = System.currentTimeMillis() + 10_000L;
        } catch (Throwable ignored) {
        }
    }

    /** Extracts a 2-to-3 segment package prefix (e.g. {@code net.essentialsx}) for fast attribution. */
    public static String packagePrefix(String mainClassName) {
        if (mainClassName == null || mainClassName.isBlank()) return "";
        int lastDot = mainClassName.lastIndexOf('.');
        if (lastDot <= 0) return "";
        String pkg = mainClassName.substring(0, lastDot);
        String[] parts = pkg.split("\\.");
        if (parts.length <= 3) return pkg + ".";
        return parts[0] + "." + parts[1] + "." + parts[2] + ".";
    }

    /** Matches a stack trace to a plugin name using known package prefixes (pure &amp; unit-testable). */
    public static String attributeStack(StackTraceElement[] stack, Map<String, String> prefixMap) {
        if (stack == null || prefixMap == null || prefixMap.isEmpty()) return null;
        for (StackTraceElement frame : stack) {
            if (frame == null) continue;
            String cls = frame.getClassName();
            if (cls == null) continue;
            for (Map.Entry<String, String> e : prefixMap.entrySet()) {
                if (cls.startsWith(e.getKey())) {
                    return e.getValue();
                }
            }
        }
        return null;
    }

    static String topFrameFor(StackTraceElement[] stack, Map<String, String> prefixMap, String pluginName) {
        if (stack == null || pluginName == null) return "";
        for (StackTraceElement frame : stack) {
            if (frame == null) continue;
            String cls = frame.getClassName();
            if (cls == null) continue;
            for (Map.Entry<String, String> e : prefixMap.entrySet()) {
                if (pluginName.equals(e.getValue()) && cls.startsWith(e.getKey())) {
                    String shortCls = cls.contains(".") ? cls.substring(cls.lastIndexOf('.') + 1) : cls;
                    return shortCls + "." + frame.getMethodName();
                }
            }
        }
        return "";
    }

    /** Called periodically from the scheduler/watchdog background thread — never blocks the main tick. */
    public static void sampleIfDue(long nowMs) {
        if (!isSampling() || nowMs < nextSampleAtMs) return;
        nextSampleAtMs = nowMs + 200L;
        if (PACKAGE_TO_PLUGIN.isEmpty() && nowMs >= nextPrefixRefreshAtMs) {
            refreshPluginPrefixes();
        }
        Thread mt = mainThread;
        if (mt == null || PACKAGE_TO_PLUGIN.isEmpty()) return;
        try {
            StackTraceElement[] stack = mt.getStackTrace();
            recordSample(stack, PACKAGE_TO_PLUGIN);
        } catch (Throwable ignored) {
        }
    }

    public static void recordSample(StackTraceElement[] stack, Map<String, String> prefixMap) {
        String plugin = attributeStack(stack, prefixMap);
        if (plugin == null) {
            TOTAL_SAMPLES.incrementAndGet();
            return;
        }
        TOTAL_SAMPLES.incrementAndGet();
        PLUGIN_COUNTS.computeIfAbsent(plugin, k -> new AtomicLong(0L)).incrementAndGet();
        String frame = topFrameFor(stack, prefixMap, plugin);
        if (!frame.isEmpty()) {
            PLUGIN_TOP_FRAME.put(plugin, frame);
        }
    }

    public static Snapshot snapshot(int limit) {
        long total = TOTAL_SAMPLES.get();
        List<PluginHit> hits = new ArrayList<>();
        if (total > 0L) {
            for (Map.Entry<String, AtomicLong> e : PLUGIN_COUNTS.entrySet()) {
                long c = e.getValue().get();
                if (c <= 0L) continue;
                double pct = (c * 100.0D) / total;
                hits.add(new PluginHit(e.getKey(), c, pct, PLUGIN_TOP_FRAME.getOrDefault(e.getKey(), "")));
            }
            hits.sort(Comparator.comparingLong(PluginHit::samples).reversed());
            if (limit > 0 && hits.size() > limit) {
                hits = new ArrayList<>(hits.subList(0, limit));
            }
        }
        return new Snapshot(isSampling(), total, hits, readSparkHint());
    }

    /** Read-only isolated reflection check for Spark (bundled with Leaf or installed as plugin). */
    public static String readSparkHint() {
        try {
            Class<?> provider = Class.forName("me.lucko.spark.api.SparkProvider");
            Method get = provider.getMethod("get");
            Object spark = get.invoke(null);
            if (spark == null) return "";
            Method msptMethod = spark.getClass().getMethod("mspt");
            Object mspt = msptMethod.invoke(spark);
            return mspt != null ? "spark=active" : "spark=detected";
        } catch (Throwable ignored) {
            return "";
        }
    }

    public static int cachedPluginCount() {
        return PLUGIN_COUNT_CACHE.get();
    }

    public static void reset() {
        PLUGIN_COUNTS.clear();
        PLUGIN_TOP_FRAME.clear();
        TOTAL_SAMPLES.set(0L);
        autoSampleUntilMs = 0L;
        nextSampleAtMs = 0L;
    }

    public static void shutdown() {
        enabled = false;
        autoSampleUntilMs = 0L;
        mainThread = null;
        PACKAGE_TO_PLUGIN.clear();
        reset();
    }
}
