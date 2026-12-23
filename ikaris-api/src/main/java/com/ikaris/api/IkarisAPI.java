package com.ikaris.api;

import org.bukkit.World;

import java.util.List;

/**
 * Public API entry point for plugins running on IkarisMC.
 */
public final class IkarisAPI {

    public interface Provider {
        String version();
        String brand();
        String creator();
        double peakMspt();
        String lastHotspot();
        int totalTrackedMobs();
        int throttledMobCount();
        boolean saveSmoothingActive();
        List<HotspotSnapshot> topHotspots(World world, int limit);
        default double msptP95() { return 0.0D; }
        default double msptP99() { return 0.0D; }
        default double msptJitter() { return 0.0D; }
        default int smoothnessScore() { return 100; }
        default double gcTimePercent() { return 0.0D; }
        default double heapUsedPercent() { return 0.0D; }
        default int spikeCount60s() { return 0; }
        default boolean burstSmoothingActive() { return false; }
        default String memoryStatus() { return "Healthy"; }
    }

    private static volatile Provider provider;

    private IkarisAPI() {}

    public static void setProvider(Provider impl) {
        provider = impl;
    }

    public static boolean isAvailable() {
        return provider != null;
    }

    public static String getVersion() {
        return provider != null ? provider.version() : "1.2.3";
    }

    public static String getBrand() {
        return provider != null ? provider.brand() : "IkarisMC";
    }

    public static String getCreator() {
        return provider != null ? provider.creator() : "IgrisGaming";
    }

    public static double getPeakMspt() {
        return provider != null ? provider.peakMspt() : 0.0D;
    }

    public static String getLastHotspot() {
        return provider != null ? provider.lastHotspot() : "None";
    }

    public static int getTotalTrackedMobs() {
        return provider != null ? provider.totalTrackedMobs() : 0;
    }

    public static int getThrottledMobCount() {
        return provider != null ? provider.throttledMobCount() : 0;
    }

    public static boolean isSaveSmoothingActive() {
        return provider != null && provider.saveSmoothingActive();
    }

    public static List<HotspotSnapshot> getTopHotspots(World world, int limit) {
        if (limit <= 0) return List.of();
        Provider p = provider;
        return p != null ? p.topHotspots(world, limit) : List.of();
    }

    public static double getMsptP95() {
        Provider p = provider;
        return p != null ? p.msptP95() : 0.0D;
    }

    public static double getMsptP99() {
        Provider p = provider;
        return p != null ? p.msptP99() : 0.0D;
    }

    public static double getMsptJitter() {
        Provider p = provider;
        return p != null ? p.msptJitter() : 0.0D;
    }

    public static int getSmoothnessScore() {
        Provider p = provider;
        return p != null ? p.smoothnessScore() : 100;
    }

    public static double getGcTimePercent() {
        Provider p = provider;
        return p != null ? p.gcTimePercent() : 0.0D;
    }

    public static double getHeapUsedPercent() {
        Provider p = provider;
        return p != null ? p.heapUsedPercent() : 0.0D;
    }

    public static int getSpikeCount60s() {
        Provider p = provider;
        return p != null ? p.spikeCount60s() : 0;
    }

    public static boolean isBurstSmoothingActive() {
        Provider p = provider;
        return p != null && p.burstSmoothingActive();
    }

    public static String getMemoryStatus() {
        Provider p = provider;
        return p != null ? p.memoryStatus() : "Healthy";
    }
}
