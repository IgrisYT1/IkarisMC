from pathlib import Path
import subprocess
from tempfile import TemporaryDirectory

# Exercises IkarisBrand attribution integrity and upgraded IkarisNmsHooks helpers.
root = Path(__file__).resolve().parents[1]
brand_src = (root / 'ikaris-server/src/main/java/com/ikaris/core/IkarisBrand.java').read_text(encoding='utf-8')
conc = root / 'ikaris-server/src/main/java/com/ikaris/core/concurrent'

with TemporaryDirectory() as d:
    p = Path(d)
    (p / 'com/ikaris/core/config').mkdir(parents=True)
    (p / 'com/ikaris/core/concurrent').mkdir(parents=True)
    (p / 'com/ikaris/core/IkarisBrand.java').write_text(brand_src)
    for name in ['IkarisNmsHooks.java', 'IkarisTickProfiler.java', 'IkarisBurstGuard.java', 'IkarisEntityTimings.java']:
        (p / 'com/ikaris/core/concurrent' / name).write_text((conc / name).read_text(encoding='utf-8'), encoding='utf-8')
    (p / 'com/ikaris/core/config/IkarisConfig.java').write_text('''
package com.ikaris.core.config;
public final class IkarisConfig {
    public static boolean fastMath = true;
    public static boolean goalThrottle = true;
    public static boolean fastMathTrig() { return fastMath; }
    public static boolean goalSelectorThrottling() { return goalThrottle; }
}
''')
    (p / 'Check.java').write_text('''
import com.ikaris.core.IkarisBrand;
import com.ikaris.core.concurrent.IkarisBurstGuard;
import com.ikaris.core.concurrent.IkarisEntityTimings;
import com.ikaris.core.concurrent.IkarisNmsHooks;
import com.ikaris.core.config.IkarisConfig;

public class Check {
    static void ok(boolean c, String m) { if (!c) throw new AssertionError(m); }

    public static void main(String[] args) {
        IkarisBrand.verifyIntegrity();
        ok("IkarisMC".equals(IkarisBrand.SERVER_BRAND), "brand");
        ok("IgrisGaming".equals(IkarisBrand.creator()), "creator");
        ok("Made By IgrisGaming".equals(IkarisBrand.madeBy()), "madeBy");

        // 65,536-entry vanilla-precision trig LUT check (16x tighter tolerance than 4096)
        for (int deg = -720; deg <= 720; deg += 15) {
            double rad = Math.toRadians(deg);
            float fs = IkarisNmsHooks.fastSin(rad);
            float fc = IkarisNmsHooks.fastCos(rad);
            ok(Math.abs(fs - Math.sin(rad)) < 0.0005, "fastSin precision error at " + deg + ": " + Math.abs(fs - Math.sin(rad)));
            ok(Math.abs(fc - Math.cos(rad)) < 0.0005, "fastCos precision error at " + deg + ": " + Math.abs(fc - Math.cos(rad)));
        }

        IkarisConfig.fastMath = false;
        ok(Math.abs(IkarisNmsHooks.fastSin(1.23) - (float) Math.sin(1.23)) < 1e-6, "exact sin when disabled");

        // Adaptive GoalSelector rate curve
        IkarisConfig.goalThrottle = true;
        ok(IkarisNmsHooks.adaptiveGoalSelectorRate(1, 20.0, false) == 2, "healthy crisp rate 2");
        ok(IkarisNmsHooks.adaptiveGoalSelectorRate(1, 35.0, false) == 4, "elevated balanced rate 4");
        ok(IkarisNmsHooks.adaptiveGoalSelectorRate(1, 45.0, false) == 6, "overload smooth rate 6");
        ok(IkarisNmsHooks.adaptiveGoalSelectorRate(1, 20.0, true) == 6, "burst smooth rate 6");
        ok(IkarisNmsHooks.adaptiveGoalSelectorRate(8, 50.0, true) == 8, "preserves higher default rate");
        IkarisConfig.goalThrottle = false;
        ok(IkarisNmsHooks.goalSelectorRate(2) == 2, "preserves default when disabled");

        // Empty-event fast-path helper
        ok(IkarisNmsHooks.shouldSkipEmptyEvent(0), "skip when zero listeners");
        ok(!IkarisNmsHooks.shouldSkipEmptyEvent(1), "never skip when any plugin listens");

        // Direct burst signal does not corrupt delta tracking
        IkarisBurstGuard.reset();
        IkarisNmsHooks.onBurstSignal(IkarisNmsHooks.BurstKind.CHUNK_LOAD);
        ok(IkarisBurstGuard.isBurstActive(), "chunk burst triggered via NMS hook");
        IkarisBurstGuard.reset();

        // Phase/entity receivers respect idle gate
        IkarisEntityTimings.configure("auto");
        IkarisNmsHooks.onWorldPhaseNanos("world", IkarisEntityTimings.Phase.ENTITIES, 5_000_000L);
        ok(!IkarisEntityTimings.hasData(), "ignored when idle");

        System.out.println("Brand and NMS hooks passed");
    }
}
''')
    files = [str(f) for f in p.rglob('*.java')]
    subprocess.run(['javac', *files], cwd=p, check=True)
    subprocess.run(['java', '-ea', 'Check'], cwd=p, check=True)
