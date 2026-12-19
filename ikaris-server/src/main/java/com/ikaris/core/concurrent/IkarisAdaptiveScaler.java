package com.ikaris.core.concurrent;

import com.ikaris.core.config.IkarisConfig;
import org.bukkit.Bukkit;
import org.bukkit.World;

/**
 * Balanced adaptive distance controller. It reduces simulation distance before
 * view distance, uses separate degrade/recovery thresholds, and restores settings
 * gradually to avoid oscillation during bursty workloads.
 */
public final class IkarisAdaptiveScaler {
    private static final long SAMPLE_INTERVAL_TICKS = 100L; // 5 seconds at 20 TPS
    private static final int HEALTHY_WINDOWS_TO_RECOVER = 6; // 30 seconds
    private static final double DEGRADE_MSPT = 40.0D;
    private static final double VIEW_DEGRADE_MSPT = 47.0D;
    private static final double RECOVER_MSPT = 30.0D;

    private static long tickCounter;
    private static int healthyWindows;

    private IkarisAdaptiveScaler() {}

    public static void tick() {
        if (!IkarisConfig.adaptiveDistanceEnabled()) {
            healthyWindows = 0;
            return;
        }
        if (Bukkit.getOnlinePlayers().isEmpty()) {
            healthyWindows = 0;
            return;
        }
        if (++tickCounter % SAMPLE_INTERVAL_TICKS != 0L) return;

        double mspt = Bukkit.getAverageTickTime();
        double[] tpsValues = Bukkit.getTPS();
        double tps = tpsValues.length == 0 ? 20.0D : Math.min(20.0D, tpsValues[0]);
        int minSim = IkarisConfig.minSimulationDistance();
        int maxSim = IkarisConfig.maxSimulationDistance();
        int minView = IkarisConfig.minViewDistance();
        int maxView = IkarisConfig.maxViewDistance();

        if (mspt >= DEGRADE_MSPT || tps < 19.0D) {
            healthyWindows = 0;
            for (World world : Bukkit.getWorlds()) {
                int simulation = world.getSimulationDistance();
                if (simulation > minSim) world.setSimulationDistance(Math.max(minSim, simulation - 1));

                // View distance has a larger player-visible impact, so only reduce
                // it when the server is under clearly sustained/severe pressure.
                if (mspt >= VIEW_DEGRADE_MSPT && world.getViewDistance() > minView) {
                    world.setViewDistance(Math.max(minView, world.getViewDistance() - 1));
                }
            }
            return;
        }

        if (mspt <= RECOVER_MSPT && tps >= 19.8D) {
            if (++healthyWindows < HEALTHY_WINDOWS_TO_RECOVER) return;
            healthyWindows = 0;
            for (World world : Bukkit.getWorlds()) {
                int simulation = world.getSimulationDistance();
                if (simulation < maxSim) world.setSimulationDistance(Math.min(maxSim, simulation + 1));
                int view = world.getViewDistance();
                if (view < maxView) world.setViewDistance(Math.min(maxView, view + 1));
            }
            return;
        }

        // In the middle band, keep the current distances and restart the recovery
        // window. This hysteresis prevents rapid toggling around one threshold.
        healthyWindows = 0;
    }
}
