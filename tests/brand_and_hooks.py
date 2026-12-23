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

# Verify IkarisIdentity banner alignment, crashReportDetails, and NMS injection contracts
id_src = (root / 'ikaris-server/src/main/java/com/ikaris/core/IkarisIdentity.java').read_text(encoding='utf-8')
ci_src = (root / '.github/workflows/build-ikaris.yml').read_text(encoding='utf-8')
ps_src = (root / 'setup-ikaris.ps1').read_text(encoding='utf-8')
gui_src = (root / 'ikaris-server/src/main/java/com/ikaris/core/gui/IkarisGuiTheme.java').read_text(encoding='utf-8')
qol_src = (root / 'ikaris-server/src/main/java/com/ikaris/command/IkarisQolCommands.java').read_text(encoding='utf-8')
hooks_src = (root / 'ikaris-server/src/main/java/com/ikaris/core/IkarisServerHooks.java').read_text(encoding='utf-8')

assert 'IkarisIdentity::crashReportDetails' in ci_src and 'IkarisIdentity::crashReportDetails' in ps_src, 'both CI and PS1 must inject SystemReport hook'
assert 'IkarisIdentity.DEFAULT_MOTD' in ci_src and 'IkarisIdentity.DEFAULT_MOTD' in ps_src, 'both CI and PS1 must inject default MOTD'
assert 'IkarisIdentity.f3Brand()' in ci_src and 'IkarisIdentity.f3Brand()' in ps_src, 'both CI and PS1 must route F3 brand via IkarisIdentity'
assert 'ikaris about' in ci_src, 'CI smoke test must exercise ikaris about'
assert 'updateTelemetryPills' in gui_src and 'timer.stop()' in gui_src, 'GUI must render live telemetry pills and stop timer on close'
assert 'IkarisIdentity.sendAboutCard' in qol_src, '/ikaris about must invoke IkarisIdentity.sendAboutCard'
assert 'IkarisIdentity.printShutdownBanner()' in hooks_src, 'onServerShutdown must print shutdown card'

# Quick standalone behavioral test of IkarisIdentity formatting helpers
with TemporaryDirectory() as d2:
    p2 = Path(d2)
    (p2 / 'com/ikaris/core/concurrent').mkdir(parents=True)
    (p2 / 'com/ikaris/core/config').mkdir(parents=True)
    (p2 / 'com/ikaris/core/network').mkdir(parents=True)
    (p2 / 'org/bukkit/command').mkdir(parents=True)
    (p2 / 'org/slf4j').mkdir(parents=True)
    (p2 / 'com/ikaris/core/IkarisBrand.java').write_text(brand_src, encoding='utf-8')
    (p2 / 'com/ikaris/core/IkarisIdentity.java').write_text(id_src, encoding='utf-8')
    (p2 / 'org/slf4j/Logger.java').write_text('package org.slf4j; public interface Logger { void info(String s); }')
    (p2 / 'org/slf4j/LoggerFactory.java').write_text('package org.slf4j; public final class LoggerFactory { public static Logger getLogger(Class<?> c) { return s -> {}; } }')
    (p2 / 'org/bukkit/ChatColor.java').write_text('package org.bukkit; public enum ChatColor { DARK_GRAY, AQUA, BOLD, GOLD, GRAY, WHITE, GREEN; }')
    (p2 / 'org/bukkit/command/CommandSender.java').write_text('package org.bukkit.command; public interface CommandSender { void sendMessage(String s); }')
    (p2 / 'org/bukkit/Bukkit.java').write_text('package org.bukkit; public final class Bukkit { public static double[] getTPS() { return new double[]{20.0}; } public static double getAverageTickTime() { return 2.5; } }')
    (p2 / 'com/ikaris/core/IkarisServerHooks.java').write_text('package com.ikaris.core; public final class IkarisServerHooks { public static long uptimeMs() { return 3723000L; } }')
    (p2 / 'com/ikaris/core/concurrent/IkarisBurstGuard.java').write_text('package com.ikaris.core.concurrent; public final class IkarisBurstGuard { public static boolean isBurstActive() { return false; } public static long totalBurstsDetected() { return 2L; } }')
    (p2 / 'com/ikaris/core/concurrent/IkarisCpuBudgetManager.java').write_text('package com.ikaris.core.concurrent; public final class IkarisCpuBudgetManager { public static int availableProcessors() { return 8; } }')
    (p2 / 'com/ikaris/core/concurrent/IkarisExecutors.java').write_text('package com.ikaris.core.concurrent; public final class IkarisExecutors { public static int effectiveCpuCount() { return 8; } }')
    (p2 / 'com/ikaris/core/concurrent/IkarisMemoryGuard.java').write_text('package com.ikaris.core.concurrent; public final class IkarisMemoryGuard { public record Status(String label) {} public record Snapshot(Status status, double usedPercent) {} public static Snapshot snapshot() { return new Snapshot(new Status("Healthy"), 15.0); } }')
    (p2 / 'com/ikaris/core/concurrent/IkarisPerformanceMonitor.java').write_text('package com.ikaris.core.concurrent; public final class IkarisPerformanceMonitor { public static double peakMspt() { return 12.4; } }')
    (p2 / 'com/ikaris/core/concurrent/IkarisTickBudget.java').write_text('package com.ikaris.core.concurrent; public final class IkarisTickBudget { public static int scalePercent() { return 100; } }')
    (p2 / 'com/ikaris/core/concurrent/IkarisTickProfiler.java').write_text('package com.ikaris.core.concurrent; public final class IkarisTickProfiler { public record Snapshot(int smoothnessScore, double p95Ms, double jitterMs, int spikesOver50Ms) {} public static Snapshot cached() { return new Snapshot(99, 3.2, 0.4, 0); } public static Snapshot snapshot() { return cached(); } }')
    (p2 / 'com/ikaris/core/config/IkarisConfig.java').write_text('package com.ikaris.core.config; public final class IkarisConfig { public static String performanceProfile() { return "balanced"; } }')
    (p2 / 'com/ikaris/core/config/IkarisProfiles.java').write_text('package com.ikaris.core.config; public final class IkarisProfiles { public enum Tier { BALANCED("balanced"); final String id; Tier(String s) { id = s; } public String id() { return id; } } public static Tier resolve(String s) { return Tier.BALANCED; } }')
    (p2 / 'com/ikaris/core/network/IkarisChunkPacer.java').write_text('package com.ikaris.core.network; public final class IkarisChunkPacer { public static int pacingPercent() { return 100; } }')
    (p2 / 'com/ikaris/core/network/IkarisLanBroadcaster.java').write_text('package com.ikaris.core.network; public final class IkarisLanBroadcaster { public static boolean isActive() { return false; } }')
    (p2 / 'com/ikaris/core/network/IkarisMetricsServer.java').write_text('package com.ikaris.core.network; public final class IkarisMetricsServer { public static boolean isRunning() { return false; } }')
    (p2 / 'com/ikaris/core/network/IkarisNetworkManager.java').write_text('package com.ikaris.core.network; public final class IkarisNetworkManager { public static boolean isContainerOrPanelHost() { return false; } }')
    (p2 / 'IdCheck.java').write_text('''
import com.ikaris.core.IkarisIdentity;
import java.util.List;
public class IdCheck {
    static void ok(boolean c, String m) { if (!c) throw new AssertionError(m); }
    public static void main(String[] args) {
        ok("IkarisMC".equals(IkarisIdentity.f3Brand()), "f3Brand");
        ok(IkarisIdentity.DEFAULT_MOTD.contains("IkarisMC"), "default MOTD");
        List<String> plain = IkarisIdentity.formatStartupBanner(false, "Windows 10", "Java 25", 8, 4096, "balanced", "Local / Dedicated");
        ok(plain.size() >= 10, "banner has lines");
        int width = plain.get(0).length();
        ok(width == 64, "exact 64-col border, got " + width);
        for (String line : plain) {
            ok(!line.contains("\\u001B"), "no ANSI in plain mode");
            ok(line.length() == width, "aligned row width: " + line.length() + " != " + width + " -> " + line);
        }
        String joined = String.join("\\n", plain);
        ok(joined.contains("IkarisMC v1.2.0"), "banner version");
        ok(joined.contains("Made By IgrisGaming"), "banner creator");
        ok(joined.contains("Local / Dedicated"), "banner host mode");

        List<String> ansi = IkarisIdentity.formatStartupBanner(true, "Linux", "Java 25", 4, 4096, "balanced", "VPS / Panel");
        ok(ansi.get(0).contains("\\u001B"), "ANSI codes present in ansi mode");

        List<String> shut = IkarisIdentity.formatShutdownBanner(false, 3723000L, 99, 0, 2L, 12.4);
        for (String line : shut) ok(line.length() == 64, "aligned shutdown row: " + line.length());
        ok(String.join("\\n", shut).contains("1h 2m 3s"), "uptime formatting");

        String crash = IkarisIdentity.crashReportDetails();
        ok(crash.contains("IkarisMC 1.2.0") && crash.contains("Made By IgrisGaming") && crash.contains("Smoothness: 99/100"),
                "crash details: " + crash);
        System.out.println("IkarisIdentity checks passed");
    }
}
''')
    files2 = [str(f) for f in p2.rglob('*.java')]
    subprocess.run(['javac', *files2], cwd=p2, check=True)
    subprocess.run(['java', '-ea', 'IdCheck'], cwd=p2, check=True)

