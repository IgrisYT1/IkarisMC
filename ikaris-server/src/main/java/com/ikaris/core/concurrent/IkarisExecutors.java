package com.ikaris.core.concurrent;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.Semaphore;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Supplier;

/**
 * Bounded compute and I/O executors for IKARISMC.
 * Worker and chunk pools share a single CPU budget; when only one compute thread
 * is available both logical lanes share that executor. Bukkit/world mutations must
 * remain on the server thread unless an upstream API explicitly documents safety.
 */
public final class IkarisExecutors {
    private static final Logger LOGGER = LoggerFactory.getLogger(IkarisExecutors.class);
    private static final int MAX_IO_IN_FLIGHT = 64;
    private static final int WORK_QUEUE_CAPACITY = 512;
    private static final int CHUNK_QUEUE_CAPACITY = 256;
    private static final Semaphore IO_PERMITS = new Semaphore(MAX_IO_IN_FLIGHT);
    private static final AtomicInteger IO_ACTIVE = new AtomicInteger();
    private static final AtomicLong LAST_IO_REJECTION_LOG = new AtomicLong();

    private static volatile ThreadPoolExecutor workerPool;
    private static volatile ThreadPoolExecutor chunkPool;
    private static volatile ExecutorService ioPool;
    private static volatile ScheduledExecutorService scheduledPool;
    private static volatile int configuredWorkerCount;
    private static volatile int configuredChunkWorkerCount;
    private static volatile int detectedCpuCount;
    private static volatile boolean backgroundThrottled;
    private static int pressureSampleTicks;
    private static int healthyPressureSamples;

    private IkarisExecutors() {}

    public static synchronized void init() {
        if (workerPool != null && !workerPool.isShutdown()) return;

        detectedCpuCount = IkarisCpuBudgetManager.availableProcessors();
        configuredWorkerCount = IkarisCpuBudgetManager.workerThreads();
        configuredChunkWorkerCount = IkarisCpuBudgetManager.chunkThreads();

        workerPool = fixedPool(configuredWorkerCount, "ikaris-worker-", WORK_QUEUE_CAPACITY,
                Thread.NORM_PRIORITY - 1);
        if (IkarisCpuBudgetManager.computeThreadBudget() == 1) {
            chunkPool = workerPool;
            configuredChunkWorkerCount = 1;
        } else {
            chunkPool = fixedPool(configuredChunkWorkerCount, "ikaris-chunk-", CHUNK_QUEUE_CAPACITY,
                    Thread.MIN_PRIORITY);
        }

        // I/O may block; virtual threads are safe here because admission is bounded.
        ThreadFactory ioFactory = Thread.ofVirtual().name("ikaris-io-", 1).factory();
        ioPool = Executors.newThreadPerTaskExecutor(ioFactory);
        scheduledPool = Executors.newSingleThreadScheduledExecutor(r -> {
            Thread thread = new Thread(r, "ikaris-sched-1");
            thread.setDaemon(true);
            thread.setPriority(Thread.MIN_PRIORITY);
            return thread;
        });

        LOGGER.info("IKARISMC CPU budget: {} effective CPUs; {} worker + {} chunk threads; {} Leaf pathfinding threads; bounded queues (worker={}, chunk={})",
                detectedCpuCount, configuredWorkerCount, configuredChunkWorkerCount,
                IkarisCpuBudgetManager.leafPathfindingThreads(), WORK_QUEUE_CAPACITY, CHUNK_QUEUE_CAPACITY);
    }

    private static ThreadPoolExecutor fixedPool(int threads, String prefix, int queueCapacity, int priority) {
        AtomicInteger sequence = new AtomicInteger(1);
        ThreadFactory factory = task -> {
            Thread thread = new Thread(task, prefix + sequence.getAndIncrement());
            thread.setDaemon(true);
            thread.setPriority(Math.max(Thread.MIN_PRIORITY, Math.min(Thread.MAX_PRIORITY, priority)));
            thread.setUncaughtExceptionHandler((t, error) -> LOGGER.error("Uncaught error on {}", t.getName(), error));
            return thread;
        };
        ThreadPoolExecutor pool = new ThreadPoolExecutor(
                Math.max(1, threads), Math.max(1, threads), 30L, TimeUnit.SECONDS,
                new ArrayBlockingQueue<>(queueCapacity), factory, new ThreadPoolExecutor.AbortPolicy());
        pool.allowCoreThreadTimeOut(true);
        return pool;
    }

    public static ExecutorService workerPool() { init(); return workerPool; }
    public static ExecutorService chunkPool() { init(); return chunkPool; }
    /** Ikaris pathfinding submissions share the worker budget; Leaf owns its own pathfinding executor. */
    public static ExecutorService pathfindingPool() { return workerPool(); }
    public static ExecutorService ioPool() { init(); return ioPool; }
    public static ScheduledExecutorService scheduledPool() { init(); return scheduledPool; }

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
        if (backgroundThrottled) return rejectedByPressure();
        return submit(pathfindingPool(), () -> { task.run(); return null; });
    }

    public static <T> CompletableFuture<T> supplyPathfinding(Supplier<T> task) {
        if (backgroundThrottled) return CompletableFuture.failedFuture(
                new RejectedExecutionException("IKARISMC compute work paused during tick overload"));
        return submit(pathfindingPool(), task);
    }

    public static int workerCount() { init(); return configuredWorkerCount; }
    public static int chunkWorkerCount() { init(); return configuredChunkWorkerCount; }
    public static int effectiveCpuCount() { init(); return detectedCpuCount; }
    public static int computeQueueSize() {
        init();
        return workerPool.getQueue().size() + (chunkPool == workerPool ? 0 : chunkPool.getQueue().size());
    }

    public static int activeWorkerTasks() {
        ThreadPoolExecutor pool = workerPool;
        return pool == null ? 0 : pool.getActiveCount() + pool.getQueue().size();
    }

    public static int activeChunkTasks() {
        ThreadPoolExecutor pool = chunkPool;
        return pool == null ? 0 : pool.getActiveCount() + pool.getQueue().size();
    }

    public static int ioQueueSize() { return IO_ACTIVE.get(); }

    public static <T> CompletableFuture<T> supplyWorker(Supplier<T> task) {
        if (backgroundThrottled) return CompletableFuture.failedFuture(
                new RejectedExecutionException("IKARISMC compute work paused during tick overload"));
        return submit(workerPool(), task);
    }

    public static CompletableFuture<Void> runWorker(Runnable task) {
        if (backgroundThrottled) return rejectedByPressure();
        return submit(workerPool(), () -> { task.run(); return null; });
    }

    public static <T> CompletableFuture<T> supplyChunk(Supplier<T> task) {
        if (backgroundThrottled) return CompletableFuture.failedFuture(
                new RejectedExecutionException("IKARISMC compute work paused during tick overload"));
        return submit(chunkPool(), task);
    }

    public static CompletableFuture<Void> runChunk(Runnable task) {
        if (backgroundThrottled) return rejectedByPressure();
        return submit(chunkPool(), () -> { task.run(); return null; });
    }

    private static CompletableFuture<Void> rejectedByPressure() {
        return CompletableFuture.failedFuture(
                new RejectedExecutionException("IKARISMC optional compute work paused during tick overload"));
    }

    /**
     * Hysteretic admission control for optional IKARISMC background work.
     * Called each server tick and sampled every 100 ticks (about five seconds at 20 TPS);
     * it never interrupts already-running tasks.
     */
    public static void updateTickPressure(double mspt, double tps) {
        if (++pressureSampleTicks < 100) return;
        pressureSampleTicks = 0;
        if (mspt >= 45.0D || tps < 18.5D) {
            healthyPressureSamples = 0;
            if (!backgroundThrottled) {
                backgroundThrottled = true;
                LOGGER.warn("IKARISMC optional compute tasks paused (MSPT={} / TPS={}); gameplay and upstream server ticking are unaffected.",
                        String.format(java.util.Locale.ROOT, "%.1f", mspt),
                        String.format(java.util.Locale.ROOT, "%.2f", tps));
            }
            return;
        }
        if (mspt <= 32.0D && tps >= 19.5D) {
            if (backgroundThrottled && ++healthyPressureSamples >= 6) {
                healthyPressureSamples = 0;
                backgroundThrottled = false;
                LOGGER.info("IKARISMC optional compute tasks resumed after sustained tick recovery.");
            }
        } else {
            healthyPressureSamples = 0;
        }
    }

    public static boolean isBackgroundThrottled() { return backgroundThrottled; }


    /** Submit bounded background I/O. Rejection is explicit and never reported as success. */
    public static CompletableFuture<Void> runIo(Runnable task) {
        init();
        if (!IO_PERMITS.tryAcquire()) {
            logIoRejection();
            return CompletableFuture.failedFuture(new RejectedExecutionException(
                    "IKARISMC I/O capacity reached (" + MAX_IO_IN_FLIGHT + " in-flight tasks)"));
        }
        IO_ACTIVE.incrementAndGet();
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
                    IO_PERMITS.release();
                }
            });
        } catch (RejectedExecutionException rejected) {
            IO_ACTIVE.decrementAndGet();
            IO_PERMITS.release();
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
            LOGGER.warn("IKARISMC background I/O is saturated; submissions are rejected. Callers must handle failures and retry critical work.");
        }
    }

    public static synchronized void shutdown() {
        await(scheduledPool); scheduledPool = null;
        await(workerPool);
        if (chunkPool != workerPool) await(chunkPool);
        workerPool = null;
        chunkPool = null;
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
