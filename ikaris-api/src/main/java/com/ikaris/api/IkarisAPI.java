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
        return provider != null ? provider.version() : "1.1.3";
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
        return provider != null ? provider.topHotspots(world, limit) : List.of();
    }
}
