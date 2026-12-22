from pathlib import Path
import re
import subprocess
from tempfile import TemporaryDirectory

# Exercises IkarisPingMonitor deterministically and verifies IkarisPerformanceMonitor's
# healthy-server hotspot filtering and IkarisQolCommands / IkarisServerHooks / IkarisDoctor wiring.
root = Path(__file__).resolve().parents[1]
srv = root / 'ikaris-server/src/main/java/com/ikaris'

perf_src = (srv / 'core/concurrent/IkarisPerformanceMonitor.java').read_text(encoding='utf-8')
hooks_src = (srv / 'core/IkarisServerHooks.java').read_text(encoding='utf-8')
cmd_src = (srv / 'command/IkarisQolCommands.java').read_text(encoding='utf-8')
doc_src = (srv / 'command/IkarisDoctor.java').read_text(encoding='utf-8')

# Verify source-level wiring for healthy hotspots and ping monitor lifecycle
assert 'public static boolean isHotspotCandidate(int score, double avgMs)' in perf_src
assert 'if (!serverHealthy || showAll)' in perf_src
assert 'No lag hotspots detected' in perf_src
assert 'Busiest Chunks (non-lagging)' in perf_src

assert 'IkarisPingMonitor.record(' in hooks_src
assert 'IkarisPingMonitor.remove(id);' in hooks_src
assert 'IkarisPingMonitor.clear();' in hooks_src
# Ensure ping recording runs even when an external TAB plugin is enabled
sched_match = re.search(r'boolean doTab = IkarisConfig\.tabPingIndicator\(\) && !hasExternalTabPlugin\(\);(.*?)if \(doTab\)', hooks_src, re.S)
assert sched_match and 'IkarisPingMonitor.record(' in sched_match.group(1), 'ping recording must run even with external tab plugin'

assert '"ping"' in cmd_src
assert 'sendPingReport(' in cmd_src
assert '"all".equalsIgnoreCase' in cmd_src
assert 'None (healthy)' in cmd_src

assert 'compThreshold > 512' in doc_src
assert 'LOW-PING-GUIDE.md' in doc_src

# Extract threshold constants and method body from IkarisPerformanceMonitor for runtime check
score_m = re.search(r'HOTSPOT_MIN_SCORE\s*=\s*(\d+)', perf_src)
ms_m = re.search(r'HOTSPOT_MIN_MS\s*=\s*([0-9.]+)[dD]?', perf_src)
body_m = re.search(r'public static boolean isHotspotCandidate\(int score, double avgMs\)\s*\{([^}]+)\}', perf_src)
assert score_m and ms_m and body_m, 'failed to extract isHotspotCandidate from IkarisPerformanceMonitor.java'
hotspot_min_score = score_m.group(1)
hotspot_min_ms = ms_m.group(1)
hotspot_body = body_m.group(1)

with TemporaryDirectory() as d:
    p = Path(d)
    net_pkg = p / 'com/ikaris/core/network'
    conc_pkg = p / 'com/ikaris/core/concurrent'
    net_pkg.mkdir(parents=True)
    conc_pkg.mkdir(parents=True)

    for name in ['IkarisMemoryGuard.java', 'IkarisTickProfiler.java']:
        (conc_pkg / name).write_text((srv / 'core/concurrent' / name).read_text(encoding='utf-8'), encoding='utf-8')
    (net_pkg / 'IkarisPingMonitor.java').write_text((srv / 'core/network/IkarisPingMonitor.java').read_text(encoding='utf-8'), encoding='utf-8')

    (conc_pkg / 'MemHelper.java').write_text('''
package com.ikaris.core.concurrent;

public class MemHelper {
    public static void sample(long nowMs, long used, long max, long gcCount, long gcTimeMs) {
        IkarisMemoryGuard.sampleValues(nowMs, used, max, gcCount, gcTimeMs);
    }
}
''', encoding='utf-8')

    (net_pkg / 'Check.java').write_text(f'''
package com.ikaris.core.network;

import com.ikaris.core.concurrent.IkarisMemoryGuard;
import com.ikaris.core.concurrent.IkarisTickProfiler;
import com.ikaris.core.concurrent.MemHelper;
import java.util.UUID;

public class Check {{
    private static final int HOTSPOT_MIN_SCORE = {hotspot_min_score};
    private static final double HOTSPOT_MIN_MS = {hotspot_min_ms}D;

    static boolean isHotspotCandidate(int score, double avgMs) {{{hotspot_body}}}
    static void ok(boolean c, String m) {{ if (!c) throw new AssertionError(m); }}

    public static void main(String[] args) {{
        // 1. Hotspot filter thresholds
        ok(!isHotspotCandidate(0, -1.0), "empty chunk is not a hotspot");
        ok(!isHotspotCandidate(12, 0.12), "normal chunk is not a hotspot");
        ok(!isHotspotCandidate(24, 0.49), "just below both thresholds is not a hotspot");
        ok(isHotspotCandidate(25, -1.0), "score >= 25 is a hotspot");
        ok(isHotspotCandidate(2, 0.50), "avgMs >= 0.50 is a hotspot");

        // 2. IkarisPingMonitor empty & clamping
        IkarisPingMonitor.clear();
        IkarisMemoryGuard.reset();
        IkarisTickProfiler.reset();
        var empty = IkarisPingMonitor.globalSnapshot(10.0);
        ok(empty.players() == 0, "empty players");
        ok(Math.abs(empty.serverInducedMs() - 5.0) < 0.01, "server induced floor is mspt * 0.5");

        UUID p1 = UUID.randomUUID();
        IkarisPingMonitor.record(p1, -15);
        var s0 = IkarisPingMonitor.playerSnapshot(p1);
        ok(s0 != null && s0.currentMs() == 0 && s0.minMs() == 0, "negative ping clamped to 0");

        // 3. Per-player EMA & jitter
        IkarisPingMonitor.clear();
        IkarisPingMonitor.record(p1, 40);
        IkarisPingMonitor.record(p1, 80); // diff=40 -> jitter = 0 + 0.25*40 = 10, avg = 40 + 0.25*40 = 50
        var s1 = IkarisPingMonitor.playerSnapshot(p1);
        ok(s1 != null && s1.samples() == 2, "2 samples");
        ok(s1.minMs() == 40 && s1.maxMs() == 80 && s1.currentMs() == 80, "min/max/current tracked");
        ok(Math.abs(s1.avgMs() - 50.0) < 0.01, "EMA avg = 50");
        ok(Math.abs(s1.jitterMs() - 10.0) < 0.01, "EMA jitter = 10");

        // 4. Global snapshot p95 & disconnect removal
        IkarisPingMonitor.clear();
        int[] samplePings = {{20, 25, 30, 35, 40, 45, 50, 55, 60, 200}};
        UUID[] ids = new UUID[samplePings.length];
        for (int i = 0; i < samplePings.length; i++) {{
            ids[i] = UUID.randomUUID();
            IkarisPingMonitor.record(ids[i], samplePings[i]);
        }}
        var g = IkarisPingMonitor.globalSnapshot(12.0);
        ok(g.players() == 10, "10 players tracked");
        ok(g.minMs() == 20 && g.maxMs() == 200, "global min/max");
        ok(g.p95Ms() == 200, "p95 of 10 sorted values picks top element");
        ok(g.diagnosis().contains("Network / player distance"), "wide spread on smooth server -> network diagnosis");

        IkarisPingMonitor.remove(ids[9]);
        ok(IkarisPingMonitor.playerSnapshot(ids[9]) == null, "removed on quit");
        ok(IkarisPingMonitor.globalSnapshot(12.0).maxMs() == 60, "max updated after quit");

        // 5. Diagnosis branches
        ok(IkarisPingMonitor.diagnose(10.0, 35.0, 5.0, 20, 50).equals("Low & stable"), "low & stable");
        ok(IkarisPingMonitor.diagnose(45.0, 120.0, 20.0, 90, 150).startsWith("Server-side latency"), "server mspt stall");
        ok(IkarisPingMonitor.diagnose(12.0, 160.0, 8.0, 140, 190).startsWith("Host distance / ISP routing"), "host distance");
        ok(IkarisPingMonitor.diagnose(28.0, 80.0, 30.0, 60, 100).startsWith("High network jitter"), "high jitter");

        // Tick jitter diagnosis
        for (int i = 0; i < 40; i++) {{
            IkarisTickProfiler.recordIntervalNanos(i % 2 == 0 ? 10_000_000L : 40_000_000L);
        }}
        IkarisTickProfiler.snapshot(); // refresh cached snapshot
        ok(IkarisPingMonitor.diagnose(25.0, 50.0, 5.0, 30, 70).startsWith("Server tick jitter"), "tick jitter");

        // GC spike diagnosis
        IkarisTickProfiler.reset();
        long mib = 1024L * 1024L;
        MemHelper.sample(1000L, 400L * mib, 1024L * mib, 0L, 0L);
        MemHelper.sample(3000L, 450L * mib, 1024L * mib, 1L, 300L);
        ok(IkarisPingMonitor.diagnose(15.0, 40.0, 5.0, 30, 50).startsWith("Server-side latency"), "GC spike");

        IkarisPingMonitor.clear();
        IkarisMemoryGuard.reset();
        IkarisTickProfiler.reset();
        System.out.println("ping_and_hotspots: OK");
    }}
}}
''', encoding='utf-8')

    sources = [str(f) for f in p.rglob('*.java')]
    subprocess.run(['javac', '-Xlint:deprecation,unchecked', '-d', str(p / 'out'), *sources], check=True)
    subprocess.run(['java', '-cp', str(p / 'out'), 'com.ikaris.core.network.Check'], check=True)
