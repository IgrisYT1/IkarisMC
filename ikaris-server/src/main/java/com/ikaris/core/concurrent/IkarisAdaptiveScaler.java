package com.ikaris.core.concurrent;

import com.ikaris.core.config.IkarisConfig;
import org.bukkit.Bukkit;
import org.bukkit.World;
import org.bukkit.entity.SpawnCategory;

import java.util.EnumMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Staged load governor (server thread only).
 *
 * Pressure levels, driven by average MSPT with separate degrade/recover thresholds (hysteresis):
 *   0 healthy   : everything at its configured value
 *   1 elevated  : simulation distance shrinks one step per 5s window (down to the configured floor)
 *   2 high      : view distance also shrinks; natural mob-spawn caps scale toward the floor percentage
 *   3 critical  : mob-spawn caps at the floor percentage
 *
 * Recovery is gradual (one step per 30s of health) so the server never oscillates.
 * Mob-cap scaling only lowers how many NEW natural mobs may spawn; it never removes existing mobs,
 * never touches spawners, and restores the exact original caps (unless an admin or plugin changed a
 * cap in the meantime, in which case that newer value is respected).
 */
public final class IkarisAdaptiveScaler {
    private static final long SAMPLE_INTERVAL_TICKS = 100L; // 5 seconds at 20 TPS
    private static final int HEALTHY_WINDOWS_TO_RECOVER = 6; // 30 seconds
    private static final SpawnCategory[] CAPPED = {
            SpawnCategory.MONSTER, SpawnCategory.ANIMAL, SpawnCategory.WATER_ANIMAL,
            SpawnCategory.WATER_AMBIENT, SpawnCategory.WATER_UNDERGROUND_CREATURE,
            SpawnCategory.AXOLOTL, SpawnCategory.AMBIENT
    };

    /** Per-world record of the caps we replaced and the values we set. */
    private static final class CapState {
        final Map<SpawnCategory, Integer> original = new EnumMap<>(SpawnCategory.class);
        final Map<SpawnCategory, Integer> applied = new EnumMap<>(SpawnCategory.class);
    }

    private static final Map<UUID, CapState> CAP_STATES = new ConcurrentHashMap<>();

    private static long tickCounter;
    private static int healthyWindows;
    private static int level; // 0..3

    private IkarisAdaptiveScaler() {}

    public static int pressureLevel() { return level; }

    public static void tick() {
        if (!IkarisConfig.adaptiveScaleMobCaps()) restoreAllCaps();
        if (!IkarisConfig.adaptiveDistanceEnabled()) {
            healthyWindows = 0;
            level = 0;
            restoreAllCaps();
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
        double degrade = IkarisConfig.adaptiveDegradeMspt();
        double viewDegrade = IkarisConfig.adaptiveViewDegradeMspt();
        double recover = IkarisConfig.adaptiveRecoverMspt();
        double critical = viewDegrade + 8.0D;
        int minSim = IkarisConfig.minSimulationDistance();
        int maxSim = IkarisConfig.maxSimulationDistance();
        int minView = IkarisConfig.minViewDistance();
        int maxView = IkarisConfig.maxViewDistance();

        if (mspt >= degrade || tps < 19.0D) {
            healthyWindows = 0;
            int target = mspt >= critical || tps < 15.0D ? 3 : (mspt >= viewDegrade || tps < 17.5D ? 2 : 1);
            // Escalate one level per window so a single spike cannot slam every setting at once.
            if (target > level) level++;
            else if (target < level) level = Math.max(target, 1);

            for (World world : Bukkit.getWorlds()) {
                int simulation = world.getSimulationDistance();
                if (simulation > minSim) world.setSimulationDistance(Math.max(minSim, simulation - 1));

                // View distance has a larger player-visible impact, so only reduce it at level >= 2.
                if (level >= 2 && world.getViewDistance() > minView) {
                    world.setViewDistance(Math.max(minView, world.getViewDistance() - 1));
                }
            }
            if (level >= 2 && IkarisConfig.adaptiveScaleMobCaps()) scaleCaps(levelPercent(level));
            else restoreAllCaps();
            return;
        }

        if (mspt <= recover && tps >= 19.8D) {
            if (++healthyWindows < HEALTHY_WINDOWS_TO_RECOVER) return;
            healthyWindows = 0;
            if (level > 0) level--;
            for (World world : Bukkit.getWorlds()) {
                int simulation = world.getSimulationDistance();
                if (simulation < maxSim) world.setSimulationDistance(Math.min(maxSim, simulation + 1));
                int view = world.getViewDistance();
                if (view < maxView) world.setViewDistance(Math.min(maxView, view + 1));
            }
            if (level >= 2 && IkarisConfig.adaptiveScaleMobCaps()) scaleCaps(levelPercent(level));
            else restoreAllCaps();
            return;
        }

        // In the middle band, keep the current state and restart the recovery window.
        healthyWindows = 0;
    }

    /**
     * One-time boot clamp used by the low-end profile: worlds configured above the profile's maximum
     * distances (for example server.properties view-distance=16) are brought down to it.
     */
    public static void clampToConfiguredMax() {
        if (!IkarisConfig.adaptiveDistanceEnabled()) return;
        for (World world : Bukkit.getWorlds()) {
            if (world.getViewDistance() > IkarisConfig.maxViewDistance()) {
                world.setViewDistance(IkarisConfig.maxViewDistance());
            }
            if (world.getSimulationDistance() > IkarisConfig.maxSimulationDistance()) {
                world.setSimulationDistance(IkarisConfig.maxSimulationDistance());
            }
        }
    }

    /** Called on shutdown so no scaled cap is ever left behind. */
    public static void shutdown() {
        level = 0;
        healthyWindows = 0;
        restoreAllCaps();
    }

    private static int levelPercent(int lvl) {
        int floor = IkarisConfig.adaptiveMobCapFloorPercent();
        // level 2 = halfway between 100% and the floor, level 3 = floor
        return lvl >= 3 ? floor : (100 + floor) / 2;
    }

    private static void scaleCaps(int percent) {
        for (World world : Bukkit.getWorlds()) {
            CapState state = CAP_STATES.computeIfAbsent(world.getUID(), id -> new CapState());
            for (SpawnCategory category : CAPPED) {
                int current;
                try {
                    current = world.getSpawnLimit(category);
                } catch (RuntimeException ex) {
                    continue; // category unsupported by this build
                }
                if (current <= 0) continue; // already disabled or "use default"

                Integer applied = state.applied.get(category);
                if (applied != null && current != applied) {
                    // Someone else changed the cap while we were scaled: adopt it as the new baseline.
                    state.original.remove(category);
                    state.applied.remove(category);
                }
                int base = state.original.computeIfAbsent(category, c -> world.getSpawnLimit(c));
                int scaled = Math.max(1, (int) Math.round(base * (percent / 100.0D)));
                if (scaled != current) {
                    world.setSpawnLimit(category, scaled);
                }
                state.applied.put(category, scaled);
            }
        }
    }

    private static void restoreAllCaps() {
        if (CAP_STATES.isEmpty()) return;
        for (World world : Bukkit.getWorlds()) {
            CapState state = CAP_STATES.remove(world.getUID());
            if (state == null) continue;
            for (Map.Entry<SpawnCategory, Integer> e : state.original.entrySet()) {
                Integer applied = state.applied.get(e.getKey());
                int current;
                try {
                    current = world.getSpawnLimit(e.getKey());
                } catch (RuntimeException ex) {
                    continue;
                }
                // Only restore if the value is still the one we set; otherwise an admin changed it.
                if (applied != null && current == applied) {
                    world.setSpawnLimit(e.getKey(), e.getValue());
                }
            }
        }
        CAP_STATES.clear();
    }
}
