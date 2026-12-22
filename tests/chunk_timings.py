from pathlib import Path
import subprocess
from tempfile import TemporaryDirectory

# Compile the real IkarisChunkTimings (it has no server dependencies) and exercise its contract.
root = Path(__file__).resolve().parents[1]
src = (root / 'ikaris-server/src/main/java/com/ikaris/core/concurrent/IkarisChunkTimings.java').read_text(encoding='utf-8')
src = '\n'.join(l for l in src.splitlines() if not l.startswith('package '))
with TemporaryDirectory() as d:
    p = Path(d)
    (p / 'IkarisChunkTimings.java').write_text(src + '''
class Check {
  static void ok(boolean c, String m){ if(!c) throw new AssertionError(m); }
  public static void main(String[] a) throws Exception {
    IkarisChunkTimings.configure("auto");
    ok(!IkarisChunkTimings.active(), "idle by default");
    IkarisChunkTimings.requestSampling(1500);
    ok(IkarisChunkTimings.active(), "sampling after request");
    for (int i = 0; i < 50; i++) IkarisChunkTimings.recordNanos("w", 1, 2, 2_000_000L);
    ok(Math.abs(IkarisChunkTimings.avgMs("w", 1, 2) - 2.0) < 0.001, "steady average");
    for (int i = 0; i < 100; i++) IkarisChunkTimings.recordNanos("w", 1, 2, 10_000_000L);
    ok(IkarisChunkTimings.avgMs("w", 1, 2) > 9.0, "recent samples dominate");
    ok(IkarisChunkTimings.avgMs("w", 9, 9) < 0, "unknown chunk");
    // fill beyond the 70% load limit with live chunks: must not hang or throw
    for (int x = 0; x < 200; x++) for (int z = 0; z < 40; z++) IkarisChunkTimings.recordNanos("big", x, z, 1000L + x);
    ok(IkarisChunkTimings.top("big", 5).size() == 5, "top limit");
    ok(IkarisChunkTimings.top("w", 1).get(0).x() == 1, "top world filter");
    ok(IkarisChunkTimings.top("w", 1).get(0).z() == 2, "top coordinates");
    Thread.sleep(1700);
    IkarisChunkTimings.tick();
    ok(!IkarisChunkTimings.active(), "sampling window ends");
    IkarisChunkTimings.configure("on");
    ok(IkarisChunkTimings.active(), "always-on mode");
    IkarisChunkTimings.configure("off");
    ok(!IkarisChunkTimings.active() && !IkarisChunkTimings.hasData(), "off clears and disables");
    IkarisChunkTimings.requestSampling(1000);
    ok(!IkarisChunkTimings.active(), "off ignores requests");
    IkarisChunkTimings.configure("auto");
    IkarisChunkTimings.requestSampling(2000);
    IkarisChunkTimings.recordNanos(null, 0, 0, 1000L);
    ok(IkarisChunkTimings.avgMs(null, 0, 0) < 0, "null world safe");
    IkarisChunkTimings.recordNanos("old", 0, 0, 500_000L, System.currentTimeMillis() - 120_000L);
    ok(IkarisChunkTimings.hasData(), "old world inserted");
    IkarisChunkTimings.tick();
    // Window still active, now force expire and verify stale table reclaimed
    Thread.sleep(2100);
    IkarisChunkTimings.tick();
    ok(!IkarisChunkTimings.hasData(), "stale world table reclaimed");
    System.out.println("Chunk timings passed");
  }
}
''')
    subprocess.run(['javac', 'IkarisChunkTimings.java'], cwd=p, check=True)
    subprocess.run(['java', '-ea', 'Check'], cwd=p, check=True)
