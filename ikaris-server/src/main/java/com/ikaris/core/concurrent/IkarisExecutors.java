package com.ikaris.core.concurrent;

import com.ikaris.core.config.IkarisConfig;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ForkJoinPool;
import java.util.concurrent.ForkJoinWorkerThread;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Supplier;

/**
 * Bounded, low-priority background execution for IKARISMC.
 * Bukkit/world mutations must remain on the server thread; callers may only submit
 * immutable snapshots or operations explicitly documented as thread-safe.
 */
public final class IkarisExecutors {
    private static final Logger LOGGER = LoggerFactory.getLogger(IkarisExecutors.class);
    private static final int MAX_IO_IN_FLIGHT = 64;
    private static final int PATH_QUEUE_CAPACITY = 128;
    private static final AtomicInteger IO_ACTIVE = new AtomicInteger();
    private static final AtomicLong LAST_IO_REJECTION_LOG = new AtomicLong();

    private static volatile ForkJoinPool workerPool;
    private static volatile ForkJoinPool chunkPool;
    private static volatile ExecutorService ioPool;
    private static volatile ScheduledExecutorService scheduledPool;
    private static volatile ExecutorService pathfindingPool;
    private static volatile int configuredWorkerCount;
    private static volatile int configuredChunkWorkerCount;

    private IkarisExecutors() {}

    public static synchronized void init() {
        if (workerPool != null && !workerPool.isShutdown()) return;

        int cores = Math.max(1, Runtime.getRuntime().availableProcessors());
        // Leave at least one logical CPU available for the main server thread.
        int autoWorkers = cores == 1 ? 1 : Math.min(4, cores - 1);
        int workers = IkarisConfig.workerThreads() > 0
                ? Math.min(IkarisConfig.workerThreads(), Math.max(1, cores - 1))
                : autoWorkers;
        int autoChunks = cores >= 8 ? 2 : 1;
        int chunkWorkers = IkarisConfig.chunkThreads() > 0
                ? Math.min(IkarisConfig.chunkThreads(), Math.max(1, cores - 1))
                : autoChunks;
        int pathThreads = IkarisConfig.pathfindingThreads() > 0
                ? Math.min(IkarisConfig.pathfindingThreads(), Math.max(1, cores - 1))
                : (cores >= 8 ? 2 : 1);

        configuredWorkerCount = workers;
        configuredChunkWorkerCount = chunkWorkers;

        AtomicInteger workerSequence = new AtomicInteger(1);
        workerPool = new ForkJoinPool(workers, pool -> newWorker(pool, "ikaris-worker-" + workerSequence.getAndIncrement(), Thread.NORM_PRIORITY - 1), null, true);

        AtomicInteger chunkSequence = new AtomicInteger(1);
        chunkPool = new ForkJoinPool(chunkWorkers, pool -> newWorker(pool, "ikaris-chunk-" + chunkSequence.getAndIncrement(), Thread.MIN_PRIORITY), null, true);

        // Virtual threads are suitable for blocking file/network I/O. A semaphore
        // below bounds concurrency so overload cannot create an unlimited task storm.
        ThreadFactory ioFactory = Thread.ofVirtual().name("ikaris-io-", 1).factory();
        ioPool = Executors.newThreadPerTaskExecutor(ioFactory);

        scheduledPool = Executors.newSingleThreadScheduledExecutor(r -> {
            Thread thread = new Thread(r, "ikaris-sched-1");
            thread.setDaemon(true);
            thread.setPriority(Thread.MIN_PRIORITY);
            return thread;
        });

        AtomicInteger pathSequence = new AtomicInteger(1);
        ThreadPoolExecutor pathExecutor = new ThreadPoolExecutor(
                pathThreads, pathThreads, 30L, TimeUnit.SECONDS,
                new ArrayBlockingQueue<>(PATH_QUEUE_CAPACITY),
                r -> {
                    Thread thread = new Thread(r, "ikaris-path-" + pathSequence.getAndIncrement());
                    thread.setDaemon(true);
                    thread.setPriority(Math.max(Thread.MIN_PRIORITY, Thread.NORM_PRIORITY - 1));
                    return thread;
                },
                new ThreadPoolExecutor.AbortPolicy()
        );
        pathExecutor.allowCoreThreadTimeOut(true);
        pathfindingPool = pathExecutor;

        LOGGER.info("IKARISMC executor budget: {} worker, {} chunk, {} pathfinding threads ({} logical CPUs)",
                workers, chunkWorkers, pathThreads, cores);
    }

    private static ForkJoinWorkerThread newWorker(ForkJoinPool pool, String name, int priority) {
        ForkJoinWorkerThread thread = ForkJoinPool.defaultForkJoinWorkerThreadFactory.newThread(pool);
        thread.setName(name);
        thread.setDaemon(true);
        thread.setPriority(Math.max(Thread.MIN_PRIORITY, Math.min(Thread.MAX_PRIORITY, priority)));
        return thread;
    }

    public static ExecutorService workerPool() { init(); return workerPool; }
    public static ExecutorService chunkPool() { init(); return chunkPool; }
    public static ExecutorService ioPool() { init(); return ioPool; }
    public static ScheduledExecutorService scheduledPool() { init(); return scheduledPool; }
    public static ExecutorService pathfindingPool() { init(); return pathfindingPool; }

    private static <T> CompletableFuture<T> submit(Executor executor, Supplier<T> task) {
        CompletableFuture<T> future = new CompletableFuture<>();
        try {
            executor.execute(() -> {
                try {
                    future.complete(task.get());
                } catch (Throwable throwable) {
                    future.completeExceptionally(throwable);
                }
            });
        } catch (RejectedExecutionException rejected) {
            future.completeExceptionally(rejected);
        }
        return future;
    }

    public static CompletableFuture<Void> runPathfinding(Runnable task) {
        return submit(pathfindingPool(), () -> { task.run(); return null; });
    }

    public static <T> CompletableFuture<T> supplyPathfinding(Supplier<T> task) {
        return submit(pathfindingPool(), task);
    }

    public static int workerCount() { init(); return configuredWorkerCount; }
    public static int chunkWorkerCount() { init(); return configuredChunkWorkerCount; }

    public static int activeWorkerTasks() {
        ForkJoinPool pool = workerPool;
        return pool == null ? 0 : pool.getRunningThreadCount() + pool.getQueuedSubmissionCount();
    }

    public static int activeChunkTasks() {
        ForkJoinPool pool = chunkPool;
        return pool == null ? 0 : pool.getRunningThreadCount() + pool.getQueuedSubmissionCount();
    }

    /** Number of accepted I/O tasks currently running or waiting to start. */
    public static int ioQueueSize() { return IO_ACTIVE.get(); }

    public static <T> CompletableFuture<T> supplyWorker(Supplier<T> task) {
        return submit(workerPool(), task);
    }

    public static CompletableFuture<Void> runWorker(Runnable task) {
        return submit(workerPool(), () -> { task.run(); return null; });
    }

    public static <T> CompletableFuture<T> supplyChunk(Supplier<T> task) {
        return submit(chunkPool(), task);
    }

    public static CompletableFuture<Void> runChunk(Runnable task) {
        return submit(chunkPool(), () -> { task.run(); return null; });
    }

    /**
     * Submit bounded background I/O. Saturation is reported as a failed future;
     * it is never represented as successful completion when the task was skipped.
     */
    public static CompletableFuture<Void> runIo(Runnable task) {
        init();
        if (IO_ACTIVE.incrementAndGet() > MAX_IO_IN_FLIGHT) {
            IO_ACTIVE.decrementAndGet();
            logIoRejection();
            return CompletableFuture.failedFuture(new RejectedExecutionException(
                    "IKARISMC I/O capacity reached (" + MAX_IO_IN_FLIGHT + " in-flight tasks)"));
        }

        CompletableFuture<Void> future = new CompletableFuture<>();
        try {
            ioPool.execute(() -> {
                try {
                    task.run();
                    future.complete(null);
                } catch (Throwable throwable) {
                    future.completeExceptionally(throwable);
                } finally {
                    IO_ACTIVE.decrementAndGet();
                }
            });
        } catch (RejectedExecutionException rejected) {
            IO_ACTIVE.decrementAndGet();
            future.completeExceptionally(rejected);
            logIoRejection();
        }
        return future;
    }

    private static void logIoRejection() {
        long now = System.nanoTime();
        long previous = LAST_IO_REJECTION_LOG.get();
        if (now - previous > TimeUnit.SECONDS.toNanos(30)
                && LAST_IO_REJECTION_LOG.compareAndSet(previous, now)) {
            LOGGER.warn("IKARISMC background I/O is saturated; new optional I/O work is being rejected. Check disk/network latency.");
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
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            pool.shutdownNow();
        }
    }
}
