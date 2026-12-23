from pathlib import Path
import subprocess
from tempfile import TemporaryDirectory

# Exercises the 4 IkarisMC signature engines with deterministic inputs and clocks:
# IkarisTickProfiler, IkarisTickBudget, IkarisMemoryGuard, IkarisBurstGuard.
root = Path(__file__).resolve().parents[1]
base = root / 'ikaris-server/src/main/java/com/ikaris/core/concurrent'

with TemporaryDirectory() as d:
    p = Path(d)
    pkg = p / 'com/ikaris/core/concurrent'
    pkg.mkdir(parents=True)
    for name in [
        'IkarisTickProfiler.java',
        'IkarisTickBudget.java',
        'IkarisMemoryGuard.java',
        'IkarisBurstGuard.java',
    ]:
        (pkg / name).write_text((base / name).read_text(encoding='utf-8'), encoding='utf-8')

    (pkg / 'Check.java').write_text('''
package com.ikaris.core.concurrent;

public class Check {
    static void ok(boolean c, String m) { if (!c) throw new AssertionError(m); }

    public static void main(String[] args) {
        // 1. IkarisTickProfiler: steady 20ms ticks + outlier spikes + ring wraparound
        IkarisTickProfiler.reset();
        ok(IkarisTickProfiler.snapshot().samples() == 0, "empty profiler");
        for (int i = 0; i < 100; i++) IkarisTickProfiler.recordIntervalNanos(20_000_000L);
        IkarisTickProfiler.Snapshot steady = IkarisTickProfiler.snapshot();
        ok(steady.samples() == 100, "100 samples recorded");
        ok(Math.abs(steady.p50Ms() - 20.0) < 0.01, "p50 = 20ms");
        ok(Math.abs(steady.p95Ms() - 20.0) < 0.01, "p95 = 20ms");
        ok(steady.jitterMs() < 0.01, "zero jitter on steady ticks");
        ok(steady.smoothnessScore() == 100, "100/100 smoothness on steady 20ms");
        ok(steady.sparkline().length() == 20, "sparkline length 20");
        ok(steady.spikesOver50Ms() == 0 && steady.hitchesOver100Ms() == 0, "no spikes");

        // Inject 4 spikes (>50ms) and 2 hitches (>100ms)
        IkarisTickProfiler.recordIntervalNanos(60_000_000L);
        IkarisTickProfiler.recordIntervalNanos(65_000_000L);
        IkarisTickProfiler.recordIntervalNanos(110_000_000L);
        IkarisTickProfiler.recordIntervalNanos(140_000_000L);
        IkarisTickProfiler.Snapshot spiky = IkarisTickProfiler.snapshot();
        ok(spiky.spikesOver50Ms() == 4, "4 spikes >50ms");
        ok(spiky.hitchesOver100Ms() == 2, "2 hitches >100ms");
        ok(spiky.maxMs() >= 139.9, "max captures 140ms hitch");
        ok(spiky.p99Ms() >= 109.9, "p99 captures hitch");
        ok(spiky.smoothnessScore() < steady.smoothnessScore(), "smoothness drops on spikes");

        // Ring buffer wraps cleanly beyond 1200 ticks
        for (int i = 0; i < 1500; i++) IkarisTickProfiler.recordIntervalNanos(15_000_000L);
        IkarisTickProfiler.Snapshot wrapped = IkarisTickProfiler.snapshot();
        ok(wrapped.samples() == IkarisTickProfiler.WINDOW_TICKS, "capped at 1200 samples");
        ok(wrapped.spikesOver50Ms() == 0, "old spikes evicted after wrap");
        ok(wrapped.smoothnessScore() == 100, "recovered to 100 smoothness");

        // Reject implausible gap >30s
        IkarisTickProfiler.reset();
        IkarisTickProfiler.recordTickNanos(1_000_000_000L);
        IkarisTickProfiler.recordTickNanos(60_000_000_000L); // 59s suspend gap
        ok(IkarisTickProfiler.snapshot().samples() == 0, "ignores suspend gap >30s");

        // 2. IkarisTickBudget: non-overlapping phase offsets and dynamic budget curve
        IkarisTickBudget.reset();
        int[] phases = {
            IkarisTickBudget.PHASE_TIMINGS,
            IkarisTickBudget.PHASE_MEMORY,
            IkarisTickBudget.PHASE_BURST,
            IkarisTickBudget.PHASE_PERF_HOUSEKEEPING
        };
        for (int i = 0; i < phases.length; i++) {
            for (int j = i + 1; j < phases.length; j++) {
                ok((phases[i] % 20) != (phases[j] % 20), "phases must not collide mod 20");
            }
        }
        ok(Math.abs(IkarisTickBudget.computeScale(20.0, 1.0, false, false) - 1.0) < 0.001, "full budget when healthy");
        ok(IkarisTickBudget.computeScale(45.0, 5.0, false, false) < 0.6, "tapers under elevated p95");
        ok(IkarisTickBudget.computeScale(55.0, 20.0, false, false) <= 0.25, "minimum budget under severe overload");
        ok(IkarisTickBudget.computeScale(20.0, 1.0, true, false) <= 0.35, "tapers during burst");
        ok(IkarisTickBudget.computeScale(20.0, 1.0, false, true) <= 0.40, "tapers during memory pressure");
        ok(IkarisTickBudget.scaledBudget(250, 25) >= 25, "respects minimum budget floor");

        // 3. IkarisMemoryGuard: alloc rate, GC spike, and leak suspect detection
        IkarisMemoryGuard.reset();
        long gib = 1024L * 1024L * 1024L;
        long mib = 1024L * 1024L;
        IkarisMemoryGuard.sampleValues(1000L, 400L * mib, gib, 0L, 0L);
        IkarisMemoryGuard.sampleValues(3000L, 500L * mib, gib, 0L, 0L); // +100MB in 2s = 50 MB/s
        IkarisMemoryGuard.Snapshot m1 = IkarisMemoryGuard.snapshot();
        ok(m1.status() == IkarisMemoryGuard.Status.HEALTHY, "healthy heap");
        ok(Math.abs(m1.allocRateMbPerSec() - 50.0) < 0.5, "alloc rate 50 MB/s");

        // GC spike (400ms in 2s = 20% GC time)
        IkarisMemoryGuard.sampleValues(5000L, 450L * mib, gib, 1L, 400L);
        ok(IkarisMemoryGuard.snapshot().status() == IkarisMemoryGuard.Status.GC_PRESSURE, "flags GC pressure");
        ok(IkarisMemoryGuard.hadRecentGcSpike(), "detects recent GC spike");
        ok(IkarisMemoryGuard.isPressureHigh(), "pressureHigh true on GC pressure");

        // Sustained rising post-GC baseline -> leak suspect
        IkarisMemoryGuard.reset();
        long baseHeap = 700L * mib;
        for (int i = 0; i < 8; i++) {
            IkarisMemoryGuard.sampleValues(1000L + i * 2000L, baseHeap + i * 16L * mib, gib, i + 1L, i * 20L);
        }
        IkarisMemoryGuard.Snapshot leak = IkarisMemoryGuard.snapshot();
        ok(leak.status() == IkarisMemoryGuard.Status.LEAK_SUSPECT, "detects leak suspect, got " + leak.status());
        ok(IkarisMemoryGuard.isPressureHigh(), "pressureHigh true on leak suspect");

        // 4. IkarisBurstGuard: join, teleport, and chunk-load burst windows
        IkarisBurstGuard.reset();
        ok(!IkarisBurstGuard.isBurstActiveAt(1000L), "idle initially");
        IkarisBurstGuard.recordJoin(1000L);
        IkarisBurstGuard.recordJoin(1100L);
        ok(!IkarisBurstGuard.isBurstActiveAt(1100L), "2 joins not yet burst");
        IkarisBurstGuard.recordJoin(1200L);
        ok(IkarisBurstGuard.isBurstActiveAt(1500L), "3 joins within 1s triggers burst");
        ok(IkarisBurstGuard.totalBurstsDetected() == 1L, "burst counted once");
        ok(!IkarisBurstGuard.isBurstActiveAt(4500L), "burst expires after 3s cooldown");

        IkarisBurstGuard.sampleChunks(500, 5000L);
        IkarisBurstGuard.sampleChunks(580, 6000L); // +80 chunks
        ok(IkarisBurstGuard.isBurstActiveAt(6500L), "chunk delta >=64 triggers burst");
        ok(IkarisBurstGuard.lastReason().contains("Chunk"), "chunk reason recorded");

        // 5. Real CPU MSPT batch recording (Paper/Leaf 5s getTickTimes() window)
        IkarisTickProfiler.reset();
        long[] idleBatch = new long[100];
        for (int i = 0; i < 80; i++) idleBatch[i] = (2_000_000L + (i % 3) * 1_000_000L); // 2-4 ms CPU work
        // remaining 20 slots are 0L (warm-up / unfilled) and must be skipped
        IkarisTickProfiler.recordBatchNanos(idleBatch);
        IkarisTickProfiler.updateLiveAvgMspt(3.0);
        IkarisTickProfiler.Snapshot idle = IkarisTickProfiler.snapshot();
        ok(idle.samples() == 80, "skips 0L warm-up slots in batch, got " + idle.samples());
        ok(idle.p95Ms() < 10.0, "idle batch p95 < 10ms, got " + idle.p95Ms());
        ok(idle.spikesOver50Ms() == 0, "idle batch has 0 spikes");
        ok(idle.smoothnessScore() >= 95, "idle batch smoothness >= 95, got " + idle.smoothnessScore());
        ok(Math.abs(IkarisTickProfiler.liveAvgMspt() - 3.0) < 0.001, "liveAvgMspt tracks 3.0ms");
        ok(Math.abs(IkarisTickBudget.computeScale(Math.max(idle.p95Ms(), IkarisTickProfiler.liveAvgMspt()), idle.jitterMs(), false, false) - 1.0) < 0.001,
                "tick budget stays 100% on healthy idle server");

        // Regression: IkarisTickProfiler.reset() clears liveAvgMspt too
        IkarisTickProfiler.reset();
        ok(IkarisTickProfiler.liveAvgMspt() == 0.0, "reset clears liveAvgMspt");

        System.out.println("Signature engines passed");
    }
}
''')
    files = [str(f) for f in p.rglob('*.java')]
    subprocess.run(['javac', *files], cwd=p, check=True)
    subprocess.run(['java', '-ea', 'com.ikaris.core.concurrent.Check'], cwd=p, check=True)

hooks_src = (root / 'ikaris-server/src/main/java/com/ikaris/core/IkarisServerHooks.java').read_text(encoding='utf-8')
assert 'recordBatchNanos(Bukkit.getTickTimes())' in hooks_src, 'IkarisServerHooks must feed real CPU tick times via recordBatchNanos'
assert 'updateLiveAvgMspt(Bukkit.getAverageTickTime())' in hooks_src, 'IkarisServerHooks must feed live avg MSPT'
assert 'IkarisTickProfiler.recordTick()' not in hooks_src, 'IkarisServerHooks must not measure wall-clock tick-start intervals via recordTick()'
print('IkarisServerHooks MSPT wiring check passed')

