package com.ikaris.core.concurrent;

import com.ikaris.core.config.IkarisConfig;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ForkJoinPool;
import java.util.concurrent.ForkJoinWorkerThread;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.Semaphore;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Supplier;

/**
 * Low-CPU-stress distributed thread pools for IkarisMC (Paperweight fork):
 * - workerPool (ikaris-worker-*): capped, cache-friendly pool for tick-time snapshots
 * - chunkPool  (ikaris-chunk-*): lowest-priority pool for chunk bursts
 * - ioPool     (ikaris-io-*): bounded platform-thread pool with 30s idle timeout (0% idle CPU)
 * - scheduledPool (ikaris-sched-*): single-thread lightweight timer pool
 */
public final class IkarisExecutors {
    private static final Logger LOGGER = LoggerFactory.getLogger(IkarisExecutors.class);

    private static volatile ForkJoinPool workerPool;
    private static volatile ForkJoinPool chunkPool;
    private static volatile ExecutorService ioPool;
    private static volatile ScheduledExecutorService scheduledPool;
    private static volatile ExecutorService pathfindingPool;
    private static volatile int configuredWorkerCount;
    private static volatile int configuredChunkWorkerCount;
    private static final Semaphore IO_PERMITS = new Semaphore(64);
    private static final AtomicInteger IO_ACTIVE = new AtomicInteger(0);

    private IkarisExecutors() {}

    public static synchronized void init() {
        if (workerPool != null && !workerPool.isShutdown()) return;

        int cores = Runtime.getRuntime().availableProcessors();
        int cfgWorkers = IkarisConfig.workerThreads();
        int workers = (cfgWorkers > 0)
                ? Math.min(cfgWorkers, Math.max(2, cores))
                : Math.max(2, Math.min(6, Math.max(2, cores / 2)));
        int cfgChunks = IkarisConfig.chunkThreads();
        int chunkWorkers = (cfgChunks > 0)
                ? Math.min(cfgChunks, Math.max(2, cores))
                : Math.max(2, Math.min(4, workers));

        configuredWorkerCount = workers;
        configuredChunkWorkerCount = chunkWorkers;

        AtomicInteger wSeq = new AtomicInteger(1);
        workerPool = new ForkJoinPool(workers, pool -> {
            ForkJoinWorkerThread t = ForkJoinPool.defaultForkJoinWorkerThreadFactory.newThread(pool);
            t.setName("ikaris-worker-" + wSeq.getAndIncrement());
            t.setDaemon(true);
            t.setPriority(Math.max(Thread.MIN_PRIORITY, Thread.NORM_PRIORITY - 1));
            return t;
        }, null, true);

        AtomicInteger cSeq = new AtomicInteger(1);
        chunkPool = new ForkJoinPool(chunkWorkers, pool -> {
            ForkJoinWorkerThread t = ForkJoinPool.defaultForkJoinWorkerThreadFactory.newThread(pool);
            t.setName("ikaris-chunk-" + cSeq.getAndIncrement());
            t.setDaemon(true);
            t.setPriority(Thread.MIN_PRIORITY);
            return t;
        }, null, true);

        ThreadFactory ioFactory = Thread.ofVirtual().name("ikaris-io-", 1).factory();
        ioPool = Executors.newThreadPerTaskExecutor(ioFactory);

        scheduledPool = Executors.newSingleThreadScheduledExecutor(r -> {
            Thread t = new Thread(r, "ikaris-sched-1");
            t.setDaemon(true);
            t.setPriority(Thread.MIN_PRIORITY);
            return t;
        });

        AtomicInteger pSeq = new AtomicInteger(1);
        int cfgPath = IkarisConfig.pathfindingThreads();
        int pathThreads = (cfgPath > 0)
                ? Math.min(cfgPath, Math.max(1, cores))
                : Math.max(1, Math.min(4, cores / 3));
        ThreadPoolExecutor pathExec = new ThreadPoolExecutor(
                pathThreads,
                pathThreads,
                30L,
                TimeUnit.SECONDS,
                new LinkedBlockingQueue<>(256),
                r -> {
                    Thread t = new Thread(r, "ikaris-path-" + pSeq.getAndIncrement());
                    t.setDaemon(true);
                    t.setPriority(Math.max(Thread.MIN_PRIORITY, Thread.NORM_PRIORITY - 1));
                    return t;
                },
                new ThreadPoolExecutor.CallerRunsPolicy()
        );
        pathExec.allowCoreThreadTimeOut(true);
        pathfindingPool = pathExec;
    }

    public static ExecutorService workerPool() { init(); return workerPool; }
    public static ExecutorService chunkPool() { init(); return chunkPool; }
    public static ExecutorService ioPool() { init(); return ioPool; }
    public static ScheduledExecutorService scheduledPool() { init(); return scheduledPool; }
    public static ExecutorService pathfindingPool() { init(); return pathfindingPool; }

    public static CompletableFuture<Void> runPathfinding(Runnable task) {
        return CompletableFuture.runAsync(task, pathfindingPool());
    }

    public static <T> CompletableFuture<T> supplyPathfinding(Supplier<T> task) {
        return CompletableFuture.supplyAsync(task, pathfindingPool());
    }

    public static int workerCount() { init(); return configuredWorkerCount; }
    public static int chunkWorkerCount() { init(); return configuredChunkWorkerCount; }

    public static int activeWorkerTasks() {
        return workerPool == null ? 0 : workerPool.getRunningThreadCount() + workerPool.getQueuedSubmissionCount();
    }

    public static int activeChunkTasks() {
        return chunkPool == null ? 0 : chunkPool.getRunningThreadCount() + chunkPool.getQueuedSubmissionCount();
    }

    public static int ioQueueSize() {
        return IO_ACTIVE.get();
    }

    public static <T> CompletableFuture<T> supplyWorker(Supplier<T> task) {
        return CompletableFuture.supplyAsync(task, workerPool());
    }

    public static CompletableFuture<Void> runWorker(Runnable task) {
        return CompletableFuture.runAsync(task, workerPool());
    }

    public static <T> CompletableFuture<T> supplyChunk(Supplier<T> task) {
        return CompletableFuture.supplyAsync(task, chunkPool());
    }

    public static CompletableFuture<Void> runChunk(Runnable task) {
        return CompletableFuture.runAsync(task, chunkPool());
    }

    public static CompletableFuture<Void> runIo(Runnable task) {
        try {
            if (!IO_PERMITS.tryAcquire()) {
                return CompletableFuture.completedFuture(null);
            }
            IO_ACTIVE.incrementAndGet();
            return CompletableFuture.runAsync(() -> {
                try {
                    task.run();
                } finally {
                    IO_ACTIVE.decrementAndGet();
                    IO_PERMITS.release();
                }
            }, ioPool());
        } catch (RejectedExecutionException ex) {
            IO_ACTIVE.decrementAndGet();
            IO_PERMITS.release();
            return CompletableFuture.failedFuture(ex);
        }
    }

    public static synchronized void shutdown() {
        await(scheduledPool); scheduledPool = null;
        await(workerPool); workerPool = null;
        await(chunkPool); chunkPool = null;
        await(pathfindingPool); pathfindingPool = null;
        await(ioPool); ioPool = null;
    }

    private static void await(ExecutorService pool) {
        if (pool == null) return;
        pool.shutdown();
        try {
            if (!pool.awaitTermination(5, TimeUnit.SECONDS)) pool.shutdownNow();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            pool.shutdownNow();
        }
    }
}
