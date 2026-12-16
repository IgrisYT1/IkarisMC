package com.ikaris.core.concurrent;

import com.ikaris.core.config.IkarisConfig;
import org.bukkit.Bukkit;
import org.bukkit.World;

/**
 * Dynamically scales per-world simulation-distance and view-distance to keep MSPT stable
 * under heavy player/farm spikes, and restores them smoothly once MSPT recovers.
 */
public final class IkarisAdaptiveScaler {

    private static long tickCounter = 0L;
    private static int healthyStreaks = 0;

    private IkarisAdaptiveScaler() {}

    public static void tick() {
        if (!IkarisConfig.adaptiveDistanceEnabled()) return;
        if (Bukkit.getOnlinePlayers().isEmpty()) return;
        if (++tickCounter % 100L != 0L) return; // every 5 seconds

        double mspt = Bukkit.getAverageTickTime();
        int minSim = IkarisConfig.minSimulationDistance();
        int maxSim = IkarisConfig.maxSimulationDistance();
        int minView = IkarisConfig.minViewDistance();
        int maxView = IkarisConfig.maxViewDistance();

        if (mspt > 38.0) {
            healthyStreaks = 0;
            for (World w : Bukkit.getWorlds()) {
                int sim = w.getSimulationDistance();
                if (sim > minSim) {
                    w.setSimulationDistance(sim - 1);
                }
                if (mspt > 44.0) {
                    int view = w.getViewDistance();
                    if (view > minView) {
                        w.setViewDistance(view - 1);
                    }
                }
            }
        } else if (mspt < 26.0) {
            if (++healthyStreaks >= 3) {
                healthyStreaks = 0;
                for (World w : Bukkit.getWorlds()) {
                    int sim = w.getSimulationDistance();
                    if (sim < maxSim) {
                        w.setSimulationDistance(sim + 1);
                    }
                    int view = w.getViewDistance();
                    if (view < maxView) {
                        w.setViewDistance(view + 1);
                    }
                }
            }
        } else {
            healthyStreaks = 0;
        }
    }
}
