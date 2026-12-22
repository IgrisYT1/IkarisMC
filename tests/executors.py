from pathlib import Path
import subprocess
from tempfile import TemporaryDirectory

# Exercises IkarisCpuBudgetManager + IkarisExecutors with stubbed config and logger.
root = Path(__file__).resolve().parents[1]
cpu_src = (root / 'ikaris-server/src/main/java/com/ikaris/core/concurrent/IkarisCpuBudgetManager.java').read_text(encoding='utf-8')
exec_src = (root / 'ikaris-server/src/main/java/com/ikaris/core/concurrent/IkarisExecutors.java').read_text(encoding='utf-8')

with TemporaryDirectory() as d:
    p = Path(d)
    (p / 'com/ikaris/core/config').mkdir(parents=True)
    (p / 'com/ikaris/core/concurrent').mkdir(parents=True)
    (p / 'org/slf4j').mkdir(parents=True)

    (p / 'org/slf4j/Logger.java').write_text('''
package org.slf4j;
public interface Logger {
    void info(String s, Object... args);
    void warn(String s, Object... args);
    void error(String s, Object... args);
    void debug(String s, Object... args);
}
''')
    (p / 'org/slf4j/LoggerFactory.java').write_text('''
package org.slf4j;
public final class LoggerFactory {
    public static Logger getLogger(Class<?> cls) {
        return new Logger() {
            public void info(String s, Object... a) {}
            public void warn(String s, Object... a) {}
            public void error(String s, Object... a) {}
            public void debug(String s, Object... a) {}
        };
    }
}
''')
    (p / 'com/ikaris/core/config/IkarisConfig.java').write_text('''
package com.ikaris.core.config;
public final class IkarisConfig {
    public static boolean asyncPathfinding() { return true; }
    public static int pathfindingThreads() { return 0; }
    public static int workerThreads() { return 0; }
    public static int chunkThreads() { return 0; }
}
''')
    (p / 'com/ikaris/core/concurrent/IkarisCpuBudgetManager.java').write_text(cpu_src)
    (p / 'com/ikaris/core/concurrent/IkarisExecutors.java').write_text(exec_src)
    (p / 'Check.java').write_text('''
import com.ikaris.core.concurrent.IkarisCpuBudgetManager;
import com.ikaris.core.concurrent.IkarisExecutors;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.TimeUnit;

public class Check {
    static void ok(boolean c, String m) { if (!c) throw new AssertionError(m); }

    public static void main(String[] args) throws Exception {
        ok(IkarisCpuBudgetManager.availableProcessors() >= 1, "at least 1 cpu");
        ok(IkarisCpuBudgetManager.computeThreadBudget() >= 1 && IkarisCpuBudgetManager.computeThreadBudget() <= 6, "bounded compute budget");
        ok(IkarisCpuBudgetManager.workerThreads() >= 1, "at least 1 worker");
        ok(IkarisCpuBudgetManager.chunkThreads() >= 1, "at least 1 chunk worker");

        IkarisExecutors.init();
        String res = IkarisExecutors.supplyWorker(() -> "ok").get(5, TimeUnit.SECONDS);
        ok("ok".equals(res), "worker execution");
        String chunkRes = IkarisExecutors.supplyChunk(() -> "chunk-ok").get(5, TimeUnit.SECONDS);
        ok("chunk-ok".equals(chunkRes), "chunk execution");

        // Custom low-end thresholds: pause at 35ms instead of hardcoded 45ms
        for (int i = 0; i < 100; i++) IkarisExecutors.updateTickPressure(36.0, 19.5, 35.0, 27.0);
        ok(IkarisExecutors.isBackgroundThrottled(), "low-end threshold pauses compute at 36ms");
        try {
            IkarisExecutors.runWorker(() -> {}).join();
            throw new AssertionError("expected rejection while throttled");
        } catch (Exception ex) {
            ok(ex.getCause() instanceof RejectedExecutionException || ex instanceof RejectedExecutionException, "rejected with RejectedExecutionException");
        }

        // Needs 6 healthy samples <= 27ms to resume
        for (int w = 0; w < 5; w++) {
            for (int i = 0; i < 100; i++) IkarisExecutors.updateTickPressure(25.0, 20.0, 35.0, 27.0);
            ok(IkarisExecutors.isBackgroundThrottled(), "still paused before 6th healthy window");
        }
        for (int i = 0; i < 100; i++) IkarisExecutors.updateTickPressure(25.0, 20.0, 35.0, 27.0);
        ok(!IkarisExecutors.isBackgroundThrottled(), "resumes after 6 healthy windows");

        // IO semaphore strictly enforces max 64 in-flight tasks
        CountDownLatch gate = new CountDownLatch(1);
        CountDownLatch entered = new CountDownLatch(64);
        List<CompletableFuture<Void>> futures = new ArrayList<>();
        for (int i = 0; i < 64; i++) {
            futures.add(IkarisExecutors.runIo(() -> {
                entered.countDown();
                try { gate.await(5, TimeUnit.SECONDS); } catch (InterruptedException ignored) {}
            }));
        }
        ok(entered.await(5, TimeUnit.SECONDS), "64 IO tasks started");
        CompletableFuture<Void> overflow = IkarisExecutors.runIo(() -> {});
        ok(overflow.isCompletedExceptionally(), "65th IO task explicitly rejected");
        gate.countDown();
        CompletableFuture.allOf(futures.toArray(new CompletableFuture[0])).get(5, TimeUnit.SECONDS);
        ok(IkarisExecutors.ioQueueSize() == 0, "IO active counter returned to 0");
        ok(IkarisExecutors.completedComputeCount() >= 2L, "completed compute counter tracked");
        ok(IkarisExecutors.rejectedComputeCount() >= 1L, "rejected compute counter tracked");
        ok(IkarisExecutors.rejectedIoCount() >= 1L, "rejected IO counter tracked");

        // Shutdown resets pressure state cleanly
        for (int i = 0; i < 100; i++) IkarisExecutors.updateTickPressure(50.0, 15.0);
        ok(IkarisExecutors.isBackgroundThrottled(), "paused under overload");
        IkarisExecutors.shutdown();
        ok(!IkarisExecutors.isBackgroundThrottled(), "shutdown clears throttled flag");

        System.out.println("Executors and CPU budget passed");
    }
}
''')
    files = [str(f) for f in p.rglob('*.java')]
    subprocess.run(['javac', *files], cwd=p, check=True)
    subprocess.run(['java', '-ea', 'Check'], cwd=p, check=True)
