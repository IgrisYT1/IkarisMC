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
    public record BudgetSnapshot(int effectiveCpus, int leafPathThreads, int computeBudget, int workers, int chunkWorkers) {}

    private static final AtomicInteger CACHED_CPUS = new AtomicInteger();

    private IkarisCpuBudgetManager() {}

    public static int availableProcessors() {
        int cached = CACHED_CPUS.get();
        if (cached > 0) return cached;

        int detected = Math.max(1, Runtime.getRuntime().availableProcessors());
        detected = Math.min(detected, readCpuSetCount(Path.of("/sys/fs/cgroup/cpuset.cpus.effective")));
        detected = Math.min(detected, readCpuSetCount(Path.of("/sys/fs/cgroup/cpuset/cpuset.cpus")));
        detected = Math.min(detected, readV2Quota(Path.of("/sys/fs/cgroup/cpu.max")));
        detected = Math.min(detected, readNestedV2Quota());
        detected = Math.min(detected, readV1Quota(
                Path.of("/sys/fs/cgroup/cpu/cpu.cfs_quota_us"),
                Path.of("/sys/fs/cgroup/cpu/cpu.cfs_period_us")));
        detected = Math.max(1, detected);
        CACHED_CPUS.compareAndSet(0, detected);
        return CACHED_CPUS.get();
    }

    public static BudgetSnapshot snapshot() {
        int cpus = availableProcessors();
        int path = leafPathfindingThreads();
        int budget = computeThreadBudget();
        int workers = workerThreads();
        int chunks = chunkThreads();
        return new BudgetSnapshot(cpus, path, budget, workers, chunks);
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
        if (budget == 1) return 1;
        int reqWorker = IkarisConfig.workerThreads();
        int reqChunk = IkarisConfig.chunkThreads();
        int maximum = budget - 1; // Keep at least one chunk lane when spare capacity exists.
        if (reqWorker > 0) {
            return Math.max(1, Math.min(reqWorker, maximum));
        }
        if (reqChunk > 0) {
            // Respect explicit chunk-thread override when worker-threads is auto (0).
            int reservedChunk = Math.max(1, Math.min(reqChunk, budget - 1));
            return Math.max(1, budget - reservedChunk);
        }
        int automatic = Math.max(1, (budget * 2 + 2) / 3);
        return Math.max(1, Math.min(automatic, maximum));
    }

    public static int chunkThreads() {
        int budget = computeThreadBudget();
        if (budget == 1) return 1; // Worker and chunk lanes share one executor.
        int worker = workerThreads();
        int remaining = Math.max(1, budget - worker);
        int requested = IkarisConfig.chunkThreads();
        return Math.max(1, Math.min(requested > 0 ? requested : remaining, remaining));
    }

    /** Detects container CPU quotas mounted under a nested cgroup v2 path (Docker/Pterodactyl/K8s). */
    private static int readNestedV2Quota() {
        Path proc = Path.of("/proc/self/cgroup");
        try {
            if (!Files.isRegularFile(proc)) return Integer.MAX_VALUE;
            int min = Integer.MAX_VALUE;
            for (String line : Files.readAllLines(proc)) {
                if (!line.startsWith("0::")) continue;
                String rel = line.substring(3).trim();
                if (rel.isEmpty() || "/".equals(rel)) continue;
                Path dir = Path.of("/sys/fs/cgroup" + rel);
                while (dir != null && dir.startsWith("/sys/fs/cgroup") && !dir.equals(Path.of("/sys/fs/cgroup"))) {
                    min = Math.min(min, readV2Quota(dir.resolve("cpu.max")));
                    min = Math.min(min, readCpuSetCount(dir.resolve("cpuset.cpus.effective")));
                    dir = dir.getParent();
                }
            }
            return min;
        } catch (IOException | RuntimeException ignored) {
            return Integer.MAX_VALUE;
        }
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
