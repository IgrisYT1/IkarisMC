from pathlib import Path
import subprocess
from tempfile import TemporaryDirectory

# Exercises IkarisEntityTimings and IkarisEntityBudget thoroughly.
root = Path(__file__).resolve().parents[1]
conc = root / 'ikaris-server/src/main/java/com/ikaris/core/concurrent'

with TemporaryDirectory() as d:
    p = Path(d)
    pkg = p / 'com/ikaris/core/concurrent'
    pkg.mkdir(parents=True)
    for name in ['IkarisEntityTimings.java', 'IkarisEntityBudget.java']:
        (pkg / name).write_text((conc / name).read_text(encoding='utf-8'), encoding='utf-8')

    (pkg / 'Check.java').write_text('''
package com.ikaris.core.concurrent;

public class Check {
    static void ok(boolean c, String m) { if (!c) throw new AssertionError(m); }

    public static void main(String[] args) throws Exception {
        // 1. IkarisEntityTimings: phases, top entity types, EMA, expiry, table rebuild
        IkarisEntityTimings.configure("auto");
        ok(!IkarisEntityTimings.active(), "idle by default");
        IkarisEntityTimings.requestSampling(2000L);
        ok(IkarisEntityTimings.active(), "sampling active after request");

        long now = System.currentTimeMillis();
        for (int i = 0; i < 40; i++) {
            IkarisEntityTimings.recordPhaseNanos("world", IkarisEntityTimings.Phase.ENTITIES, 8_000_000L, now);
            IkarisEntityTimings.recordPhaseNanos("world", IkarisEntityTimings.Phase.BLOCK_ENTITIES, 2_000_000L, now);
        }
        var phases = IkarisEntityTimings.phases("world");
        ok(phases.size() == 2, "two phases recorded");
        ok(phases.get(0).phase() == IkarisEntityTimings.Phase.ENTITIES, "entities ranked highest");
        ok(Math.abs(phases.get(0).avgMs() - 8.0) < 0.05, "entities avg ~8ms");

        // Record > 70% capacity of entity types to trigger lock-free rebuild
        for (int i = 0; i < 120; i++) {
            IkarisEntityTimings.recordEntityTypeNanos("world", "TYPE_" + i, (i + 1) * 100_000L, now);
        }
        for (int i = 0; i < 30; i++) {
            IkarisEntityTimings.recordEntityTypeNanos("world", "VILLAGER", 6_000_000L, now);
        }
        var topTypes = IkarisEntityTimings.topEntityTypes("world", 3);
        ok(topTypes.size() == 3, "top limit respected");
        ok(topTypes.get(0).avgMs() >= topTypes.get(1).avgMs(), "sorted descending");

        // Stale world cleanup & off mode
        IkarisEntityTimings.recordPhaseNanos("stale_world", IkarisEntityTimings.Phase.MISC, 500_000L, now - 120_000L);
        Thread.sleep(2100L);
        IkarisEntityTimings.tick();
        ok(!IkarisEntityTimings.active(), "sampling window ended");
        ok(IkarisEntityTimings.phases("stale_world").isEmpty(), "stale world reclaimed");

        IkarisEntityTimings.configure("off");
        ok(!IkarisEntityTimings.hasData() && !IkarisEntityTimings.active(), "off clears and disables");
        IkarisEntityTimings.requestSampling(2000L);
        ok(!IkarisEntityTimings.active(), "off ignores requests");

        // 2. IkarisEntityBudget: smooth taper, safe floors, hysteresis recovery
        IkarisEntityBudget.reset();
        ok(Math.abs(IkarisEntityBudget.effectiveMobRange(48.0) - 48.0) < 0.01, "full mob range when healthy");
        ok(Math.abs(IkarisEntityBudget.effectiveVillagerRange(24.0) - 24.0) < 0.01, "full villager range when healthy");

        // Sustained overload lowers scale gradually down to MIN_SCALE (0.72)
        for (int i = 0; i < 10; i++) IkarisEntityBudget.update(48.0, 12.0, false);
        ok(IkarisEntityBudget.rangeScalePercent() == 72, "tapers to 72% floor under overload");
        // Floors keep close mobs (24m) and villagers (16m) safe
        ok(IkarisEntityBudget.effectiveMobRange(30.0) >= 24.0, "mob floor 24m respected");
        ok(IkarisEntityBudget.effectiveVillagerRange(20.0) >= 16.0, "villager floor 16m respected");
        ok(IkarisEntityBudget.effectiveMobRange(16.0) == 16.0, "configured below floor preserved");

        // Hysteresis recovery requires 3 healthy windows per step up
        int before = IkarisEntityBudget.rangeScalePercent();
        IkarisEntityBudget.update(22.0, 2.0, false);
        IkarisEntityBudget.update(22.0, 2.0, false);
        ok(IkarisEntityBudget.rangeScalePercent() == before, "does not jump after 2 healthy windows");
        IkarisEntityBudget.update(22.0, 2.0, false);
        ok(IkarisEntityBudget.rangeScalePercent() > before, "steps up after 3rd healthy window");

        System.out.println("Special NMS engines passed");
    }
}
''')
    files = [str(f) for f in p.rglob('*.java')]
    subprocess.run(['javac', *files], cwd=p, check=True)
    subprocess.run(['java', '-ea', 'com.ikaris.core.concurrent.Check'], cwd=p, check=True)
