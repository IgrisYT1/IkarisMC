package com.ikaris.core.concurrent;

import com.ikaris.core.config.IkarisConfig;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Resolves a conservative CPU budget that respects Linux container limits.
 * The main server thread is always reserved before allocating IKARISMC workers.
 */
public final class IkarisCpuBudgetManager {
    private static final AtomicInteger CACHED_CPUS = new AtomicInteger();

    private IkarisCpuBudgetManager() {}

    public static int availableProcessors() {
        int cached = CACHED_CPUS.get();
        if (cached > 0) return cached;

        int detected = Math.max(1, Runtime.getRuntime().availableProcessors());
        detected = Math.min(detected, readCpuSetCount(Path.of("/sys/fs/cgroup/cpuset.cpus.effective")));
        detected = Math.min(detected, readCpuSetCount(Path.of("/sys/fs/cgroup/cpuset/cpuset.cpus")));
        detected = Math.min(detected, readV2Quota(Path.of("/sys/fs/cgroup/cpu.max")));
        detected = Math.min(detected, readV1Quota(
                Path.of("/sys/fs/cgroup/cpu/cpu.cfs_quota_us"),
                Path.of("/sys/fs/cgroup/cpu/cpu.cfs_period_us")));
        detected = Math.max(1, detected);
        CACHED_CPUS.compareAndSet(0, detected);
        return CACHED_CPUS.get();
    }

    /** Number of threads reserved for Leaf's independent async pathfinding pool. */
    public static int leafPathfindingThreads() {
        int cpus = availableProcessors();
        // Keep one CPU lane for the primary tick thread and at least one for
        // IKARISMC's bounded compute pool. On <=2 vCPUs there is no spare lane.
        if (!IkarisConfig.asyncPathfinding() || cpus <= 2) return 0;
        int automatic = Math.max(1, Math.min(2, cpus / 4));
        int requested = IkarisConfig.pathfindingThreads() > 0
                ? IkarisConfig.pathfindingThreads() : automatic;
        return Math.max(1, Math.min(requested, cpus - 2));
    }

    /** Total IKARISMC compute threads after reserving the main and Leaf path threads. */
    public static int computeThreadBudget() {
        int cpus = availableProcessors();
        int pathThreads = leafPathfindingThreads();
        return Math.max(1, Math.min(6, cpus - 1 - pathThreads));
    }

    public static int workerThreads() {
        int budget = computeThreadBudget();
        int requested = IkarisConfig.workerThreads();
        int automatic = Math.max(1, (budget * 2 + 2) / 3);
        int maximum = budget > 1 ? budget - 1 : 1; // Keep a chunk lane when there is spare capacity.
        return Math.max(1, Math.min(requested > 0 ? requested : automatic, maximum));
    }

    public static int chunkThreads() {
        int budget = computeThreadBudget();
        if (budget == 1) return 1; // Worker and chunk lanes share one executor.
        int worker = workerThreads();
        int requested = IkarisConfig.chunkThreads();
        int automatic = Math.max(1, budget - worker);
        return Math.max(1, Math.min(requested > 0 ? requested : automatic, budget - worker));
    }

    private static int readCpuSetCount(Path file) {
        try {
            if (!Files.isRegularFile(file)) return Integer.MAX_VALUE;
            String value = Files.readString(file).trim();
            if (value.isEmpty()) return Integer.MAX_VALUE;
            int count = 0;
            for (String part : value.split(",")) {
                String[] range = part.trim().split("-");
                if (range.length == 1) count++;
                else if (range.length == 2) count += Math.max(0, Integer.parseInt(range[1]) - Integer.parseInt(range[0]) + 1);
            }
            return count > 0 ? count : Integer.MAX_VALUE;
        } catch (IOException | NumberFormatException ignored) {
            return Integer.MAX_VALUE;
        }
    }

    private static int readV2Quota(Path file) {
        try {
            if (!Files.isRegularFile(file)) return Integer.MAX_VALUE;
            String[] values = Files.readString(file).trim().split("\\s+");
            if (values.length < 2 || "max".equals(values[0])) return Integer.MAX_VALUE;
            long quota = Long.parseLong(values[0]);
            long period = Long.parseLong(values[1]);
            if (quota <= 0 || period <= 0) return Integer.MAX_VALUE;
            return (int) Math.max(1L, quota / period); // Floor fractional quotas conservatively.
        } catch (IOException | NumberFormatException ignored) {
            return Integer.MAX_VALUE;
        }
    }

    private static int readV1Quota(Path quotaFile, Path periodFile) {
        try {
            if (!Files.isRegularFile(quotaFile) || !Files.isRegularFile(periodFile)) return Integer.MAX_VALUE;
            long quota = Long.parseLong(Files.readString(quotaFile).trim());
            long period = Long.parseLong(Files.readString(periodFile).trim());
            if (quota <= 0 || period <= 0) return Integer.MAX_VALUE;
            return (int) Math.max(1L, quota / period);
        } catch (IOException | NumberFormatException ignored) {
            return Integer.MAX_VALUE;
        }
    }
}
