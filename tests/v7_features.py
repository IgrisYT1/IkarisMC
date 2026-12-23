from pathlib import Path
import re
import subprocess
from tempfile import TemporaryDirectory

# Exercises all v7 additions:
# 1. IkarisConfigMigrator (v1 -> v7 key renames, override preservation, version bump)
# 2. IkarisChunkPacer (anti-bufferbloat profile defaults & burst/jitter/MSPT pacing curve)
# 3. IkarisPluginProfiler (package-prefix extraction, stack attribution, topFrame, Spark isolation)
# 4. IkarisHostTuner (JVM flags, server.properties, Paper chunk limits, Chunky cmds, TCP BBR)
# 5. IkarisMetricsServer (Bearer auth, live HTTP /metrics Prometheus, /metrics.json, /health)
# 6. CI & setup-ikaris.ps1 hook wiring, ServerLevel tickNonPassenger0 wrapper sanity,
#    and plugin compatibility safety contracts (all experimental-unsafe.* false, isolated anticheat).

root = Path(__file__).resolve().parents[1]
srv = root / 'ikaris-server/src/main/java/com/ikaris'

# ---- Source-level & CI contract checks ----------------------------------------------------------
cfg_src = (srv / 'core/config/IkarisConfig.java').read_text(encoding='utf-8')
hooks_src = (srv / 'core/IkarisServerHooks.java').read_text(encoding='utf-8')
ac_src = (srv / 'core/network/IkarisAntiCheatBridge.java').read_text(encoding='utf-8')
patch0005 = (root / 'patches/0005-serverlevel-chunk-timings.patch').read_text(encoding='utf-8')
ci_src = (root / '.github/workflows/build-ikaris.yml').read_text(encoding='utf-8')
ps_src = (root / 'setup-ikaris.ps1').read_text(encoding='utf-8')
profiles_src = (srv / 'core/config/IkarisProfiles.java').read_text(encoding='utf-8')

# Plugin compatibility safety contracts
for key in [
    'experimental-unsafe.optimize-non-flush-packet-sending", false',
    'experimental-unsafe.parallel-world-ticking", false',
    'experimental-unsafe.unsafe-worldgen-rng", false',
    'lag-guard.hopper-throttle", false',
    'lag-guard.redstone-throttle", false',
    'network.auto-upnp", false',
    'network.lan-broadcast", false',
    'network.metrics-enabled", false',
    'performance.plugin-lag-attribution", false',
]:
    assert key in cfg_src, f'Missing safe default: {key}'

assert 'getClassLoader()' in ac_src, 'AntiCheat bridge must isolate plugin classloaders'
assert 'EXTERNAL_TAB_PLUGINS' in hooks_src, 'TAB plugin auto-disable must stay intact'
assert 'IkarisNmsHooks.onWorldPhaseNanos' in patch0005, 'patch 0005 must feed RANDOM_TICKS phase'
assert 'getMinBlockX() >> 4' in patch0005 and 'getMinBlockZ() >> 4' in patch0005, 'patch 0005 must use public ChunkPos methods'
assert 'chunk-loading-basic.player-max-chunk-send-rate' in profiles_src
assert 'chunk-loading-advanced.player-max-concurrent-chunk-loads' in profiles_src
assert 'chunk-loading-advanced.player-max-concurrent-chunk-generates' in profiles_src
assert 'VANILLA_ITEM_MERGE_RADIUS = 0.5' in profiles_src, 'IkarisProfiles must keep vanilla 0.5 item merge radius'
assert 'm.put(d + "merge-radius.item", VANILLA_ITEM_MERGE_RADIUS)' in profiles_src
assert 'm.put(d + "merge-radius.exp"' not in profiles_src, 'IkarisProfiles must not override vanilla exp merge radius'
assert 'migrateLegacyMergeRadius' in profiles_src, 'IkarisProfiles must safely migrate legacy aggressive merge-radius values'
assert 'Headless Boot Smoke Test' in ci_src, 'CI must include headless boot smoke test'
assert 'tickNonPassenger0' in ci_src and 'tickNonPassenger0' in ps_src, 'both CI and setup-ikaris.ps1 must wrap tickNonPassenger'
assert (root / 'docs/PLUGIN-COMPATIBILITY.md').is_file(), 'docs/PLUGIN-COMPATIBILITY.md missing'
assert (root / 'docs/LOCAL-HOSTING-GUIDE.md').is_file(), 'docs/LOCAL-HOSTING-GUIDE.md missing'

# Verify every patch file has accurate unified diff hunk counts (prevents git apply --check failures)
for pf in sorted((root / 'patches').glob('*.patch')):
    ptxt = pf.read_text(encoding='utf-8')
    for hm in re.finditer(r'^@@ -(\d+),(\d+) \+(\d+),(\d+) @@\n(.*?)(?=^@@ |\Z)', ptxt, re.M | re.S):
        old_n, new_n = int(hm.group(2)), int(hm.group(4))
        body = hm.group(5).splitlines()
        actual_old = sum(1 for l in body if l.startswith(' ') or l.startswith('-'))
        actual_new = sum(1 for l in body if l.startswith(' ') or l.startswith('+'))
        assert actual_old == old_n and actual_new == new_n, (
            f'Hunk count mismatch in {pf.name}: header -{old_n},+{new_n} vs actual -{actual_old},+{actual_new}')

# Verify CI ServerLevel#tickNonPassenger wrapper regex against realistic Leaf/Paper code
sample_sl = """
public class ServerLevel {
    public void tickNonPassenger(final Entity entity) {
        entity.tick();
    }
}
"""
pat = re.compile(r'([ \t]*)(public\s+void\s+tickNonPassenger\s*\(\s*(?:final\s+)?Entity\s+(\w+)\s*\)\s*\{)')
m = pat.search(sample_sl)
assert m and m.group(3) == 'entity', 'ServerLevel tickNonPassenger regex failed to match'
indent, sig, ent = m.group(1), m.group(2), m.group(3)
wrapped = (
    f"{indent}{sig}\n"
    f"{indent}    if (!com.ikaris.core.concurrent.IkarisEntityTimings.active()) {{\n"
    f"{indent}        this.tickNonPassenger0({ent});\n"
    f"{indent}        return;\n"
    f"{indent}    }}\n"
    f"{indent}    final long ikarisEntStart = System.nanoTime();\n"
    f"{indent}    try {{\n"
    f"{indent}        this.tickNonPassenger0({ent});\n"
    f"{indent}    }} finally {{\n"
    f"{indent}        com.ikaris.core.concurrent.IkarisNmsHooks.onEntityTypeTickNanos("
    f"this.getWorld().getName(), {ent}.getBukkitEntity().getType().name(), System.nanoTime() - ikarisEntStart);\n"
    f"{indent}    }}\n"
    f"{indent}}}\n\n"
    f"{indent}private void tickNonPassenger0(final Entity {ent}) {{"
)
transformed = sample_sl[:m.start()] + wrapped + sample_sl[m.end():]
assert transformed.count('{') == transformed.count('}'), 'Unbalanced braces in ServerLevel wrapper!'
assert 'this.tickNonPassenger0(entity);' in transformed
assert 'entity.getBukkitEntity().getType().name()' in transformed

# ---- Runtime unit tests -------------------------------------------------------------------------
with TemporaryDirectory() as d:
    p = Path(d)
    for sub in [
        'com/ikaris/core/config',
        'com/ikaris/core/concurrent',
        'com/ikaris/core/network',
        'com/ikaris/command',
        'org/bukkit/configuration/file',
        'org/bukkit/plugin',
        'org/bukkit/command',
        'org/bukkit',
        'org/slf4j',
    ]:
        (p / sub).mkdir(parents=True, exist_ok=True)

    # Minimal stubs
    (p / 'org/slf4j/Logger.java').write_text('package org.slf4j; public interface Logger { void info(String s,Object...a); void warn(String s,Object...a); }')
    (p / 'org/slf4j/LoggerFactory.java').write_text('package org.slf4j; public final class LoggerFactory { public static Logger getLogger(Class<?> c){ return new Logger(){ public void info(String s,Object...a){} public void warn(String s,Object...a){} }; } }')
    (p / 'org/bukkit/ChatColor.java').write_text('package org.bukkit; public enum ChatColor { RED, GREEN, YELLOW, AQUA, GOLD, GRAY, DARK_GRAY; }')
    (p / 'org/bukkit/command/CommandSender.java').write_text('package org.bukkit.command; public interface CommandSender { void sendMessage(String m); }')
    (p / 'org/bukkit/plugin/PluginDescriptionFile.java').write_text('package org.bukkit.plugin; public class PluginDescriptionFile { public String getMain(){ return ""; } }')
    (p / 'org/bukkit/plugin/Plugin.java').write_text('package org.bukkit.plugin; public interface Plugin { boolean isEnabled(); String getName(); PluginDescriptionFile getDescription(); }')
    (p / 'org/bukkit/plugin/PluginManager.java').write_text('package org.bukkit.plugin; public interface PluginManager { Plugin[] getPlugins(); }')
    (p / 'org/bukkit/Bukkit.java').write_text('package org.bukkit; import org.bukkit.plugin.*; public final class Bukkit { public static PluginManager getPluginManager(){ return () -> new Plugin[0]; } public static double getAverageTickTime(){ return 10.0; } }')
    (p / 'org/bukkit/configuration/file/YamlConfiguration.java').write_text('''
package org.bukkit.configuration.file;
import java.io.*;
import java.util.*;
public class YamlConfiguration {
    private final Map<String, Object> data = new TreeMap<>();
    public static YamlConfiguration loadConfiguration(File f) { return new YamlConfiguration(); }
    public boolean contains(String path) { return data.containsKey(path); }
    public Object get(String path) { return data.get(path); }
    public void set(String path, Object val) { if (val == null) data.remove(path); else data.put(path, val); }
    public void save(File f) throws IOException {}
}
''')
    (p / 'com/ikaris/core/concurrent/IkarisCpuBudgetManager.java').write_text('package com.ikaris.core.concurrent; public final class IkarisCpuBudgetManager { public static int availableProcessors(){ return 4; } }')
    (p / 'com/ikaris/core/config/IkarisConfig.java').write_text('package com.ikaris.core.config; public final class IkarisConfig { public static String performanceProfile(){ return "balanced"; } }')
    (p / 'com/ikaris/core/config/IkarisProfiles.java').write_text('''
package com.ikaris.core.config;
public final class IkarisProfiles {
    public enum Tier { LOW_END("low-end"), BALANCED("balanced"), HIGH_END("high-end"); private final String id; Tier(String id){ this.id=id; } public String id(){ return id; } }
    public static Tier resolve(String s){ return Tier.BALANCED; }
}
''')

    # Copy real production Java files
    for rel in [
        'core/config/IkarisConfigMigrator.java',
        'core/concurrent/IkarisBurstGuard.java',
        'core/concurrent/IkarisMemoryGuard.java',
        'core/concurrent/IkarisTickProfiler.java',
        'core/concurrent/IkarisTickBudget.java',
        'core/concurrent/IkarisEntityBudget.java',
        'core/concurrent/IkarisPluginProfiler.java',
        'core/network/IkarisPingMonitor.java',
        'core/network/IkarisChunkPacer.java',
        'core/network/IkarisMetricsServer.java',
        'command/IkarisHostTuner.java',
    ]:
        (p / 'com/ikaris' / rel).write_text((srv / rel).read_text(encoding='utf-8'), encoding='utf-8')

    (p / 'com/ikaris/CheckV7.java').write_text('''
package com.ikaris;

import com.ikaris.command.IkarisHostTuner;
import com.ikaris.core.concurrent.IkarisPluginProfiler;
import com.ikaris.core.config.IkarisConfigMigrator;
import com.ikaris.core.config.IkarisProfiles;
import com.ikaris.core.network.IkarisChunkPacer;
import com.ikaris.core.network.IkarisMetricsServer;
import com.ikaris.core.network.IkarisPingMonitor;
import org.bukkit.configuration.file.YamlConfiguration;

import java.net.ServerSocket;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.Map;
import java.util.Properties;
import java.util.UUID;

public class CheckV7 {
    static void ok(boolean c, String m) { if (!c) throw new AssertionError(m); }

    public static void main(String[] args) throws Exception {
        // 1. IkarisConfigMigrator: legacy v1 keys renamed & custom values preserved
        YamlConfiguration old = new YamlConfiguration();
        old.set("gameplay.tab-ping-indicator", false);
        old.set("security.plugin-show-whitelist", false);
        old.set("performance.adaptive-distance.degrade-threshold", 36.5);
        old.set("lag-guard.mob-cleanup", false);
        old.set("custom.keep-me", "yes");
        var res = IkarisConfigMigrator.migrate(old, IkarisConfigMigrator.CURRENT_VERSION);
        ok(res.migrated(), "migration ran");
        ok(res.fromVersion() == 1 && res.toVersion() == 8, "v1 -> v8");
        ok(Integer.valueOf(8).equals(old.get("config-version")), "config-version stamped to 8");
        ok(Boolean.FALSE.equals(old.get("display.tab-ping-indicator")), "tab-ping-indicator migrated");
        ok(!old.contains("gameplay.tab-ping-indicator"), "old tab-ping-indicator removed");
        ok(Boolean.FALSE.equals(old.get("security.cmd-whitelist-enabled")), "cmd-whitelist migrated");
        ok(Double.valueOf(36.5).equals(old.get("performance.adaptive-distance.degrade-mspt")), "degrade-mspt migrated");
        ok(Boolean.FALSE.equals(old.get("lag-guard.mob-cap-cleanup")), "mob-cap-cleanup migrated");
        ok("yes".equals(old.get("custom.keep-me")), "custom values preserved");
        ok(Boolean.FALSE.equals(old.get("network.lan-broadcast")), "lan-broadcast default false");
        ok(Boolean.FALSE.equals(old.get("network.metrics-enabled")), "metrics default false");
        ok(Boolean.FALSE.equals(old.get("performance.plugin-lag-attribution")), "profiler default false");
        // Re-running migration is idempotent
        var res2 = IkarisConfigMigrator.migrate(old, IkarisConfigMigrator.CURRENT_VERSION);
        ok(!res2.migrated(), "idempotent second migration");

        // 2. IkarisChunkPacer: tier limits & pacing curve
        var low = IkarisChunkPacer.profileFor(IkarisProfiles.Tier.LOW_END);
        var bal = IkarisChunkPacer.profileFor(IkarisProfiles.Tier.BALANCED);
        var high = IkarisChunkPacer.profileFor(IkarisProfiles.Tier.HIGH_END);
        ok(low.maxChunkSendRate() < bal.maxChunkSendRate() && bal.maxChunkSendRate() < high.maxChunkSendRate(), "send rate rises by tier");
        ok(IkarisChunkPacer.computePacingPercent(false, 5.0, 15.0) == 100, "healthy = 100%");
        ok(IkarisChunkPacer.computePacingPercent(true, 5.0, 15.0) == 65, "burst reduces to 65%");
        ok(IkarisChunkPacer.computePacingPercent(false, 40.0, 15.0) == 55, "high jitter reduces to 55%");
        ok(IkarisChunkPacer.computePacingPercent(false, 5.0, 48.0) == 60, "high mspt reduces to 60%");
        IkarisChunkPacer.update(55.0, true, 10.0, 20.0);
        ok(IkarisChunkPacer.isPacingActive() && IkarisChunkPacer.effectiveSendRate() < 40.0, "live pacing active");

        // 3. IkarisPluginProfiler: prefix extraction & stack attribution
        IkarisPluginProfiler.reset();
        ok("net.essentialsx.".equals(IkarisPluginProfiler.packagePrefix("net.essentialsx.Essentials")), "2-part prefix");
        ok("com.example.laggy.".equals(IkarisPluginProfiler.packagePrefix("com.example.laggy.core.Main")), "3-part prefix");
        Map<String, String> map = Map.of("com.example.laggy.", "LaggyPlugin");
        StackTraceElement[] stack = {
            new StackTraceElement("java.util.HashMap", "get", "HashMap.java", 1),
            new StackTraceElement("com.example.laggy.TickTask", "run", "TickTask.java", 42)
        };
        IkarisPluginProfiler.recordSample(stack, map);
        IkarisPluginProfiler.recordSample(new StackTraceElement[]{ new StackTraceElement("net.minecraft.Server", "tick", "Server.java", 1) }, map);
        var ps = IkarisPluginProfiler.snapshot(5);
        ok(ps.totalSamples() == 2, "2 total samples");
        ok(ps.topPlugins().size() == 1, "1 plugin hit");
        ok("LaggyPlugin".equals(ps.topPlugins().get(0).plugin()), "attributed to LaggyPlugin");
        ok(Math.abs(ps.topPlugins().get(0).percent() - 50.0) < 0.1, "50% share");
        ok("TickTask.run".equals(ps.topPlugins().get(0).topFrame()), "top frame captured");

        // 4. IkarisHostTuner: Linux + Windows recommendations
        Properties props = new Properties();
        props.setProperty("network-compression-threshold", "0");
        var linux = IkarisHostTuner.compute("Linux", 2, 2048, IkarisProfiles.Tier.LOW_END, props);
        ok(linux.jvmFlags().contains("-XX:+UseCompactObjectHeaders"), "Java 25 compact headers flag");
        ok(linux.serverProps().contains("network-compression-threshold=256"), "fixes 0 compression threshold");
        ok(linux.chunkyCommands().contains("/chunky radius 2500"), "low-end chunky radius");
        ok(linux.sysctlBlock().contains("tcp_congestion_control=bbr"), "Linux BBR sysctl");
        var win = IkarisHostTuner.compute("Windows 11", 8, 16384, IkarisProfiles.Tier.HIGH_END, new Properties());
        ok(win.jvmFlags().contains("G1HeapRegionSize=16M"), "large heap G1 region");
        ok(!win.sysctlBlock().startsWith("sudo "), "no sudo on Windows");

        // 5. IkarisMetricsServer: HTTP /health, /metrics, /metrics.json + Bearer auth
        IkarisPingMonitor.clear();
        IkarisPingMonitor.record(UUID.randomUUID(), 42);
        IkarisMetricsServer.updateCachedWorldStats(19.95, 11.2, 5, 420, 180);
        int freePort;
        try (ServerSocket ss = new ServerSocket(0)) {
            freePort = ss.getLocalPort();
        }
        IkarisMetricsServer.configure(true, "127.0.0.1", freePort, "secret-token");
        try {
            ok(IkarisMetricsServer.isRunning(), "metrics server running");
            HttpClient client = HttpClient.newHttpClient();
            var unauth = client.send(HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + freePort + "/health")).build(),
                    HttpResponse.BodyHandlers.ofString());
            ok(unauth.statusCode() == 401, "rejects missing Bearer token");

            var prom = client.send(HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + freePort + "/metrics"))
                    .header("Authorization", "Bearer secret-token").build(),
                    HttpResponse.BodyHandlers.ofString());
            ok(prom.statusCode() == 200 && prom.body().contains("ikaris_tps 19.950"), "Prometheus metrics served");
            ok(prom.body().contains("ikaris_ping_avg_ms 42.000"), "ping metric included");

            var json = client.send(HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + freePort + "/metrics.json"))
                    .header("Authorization", "Bearer secret-token").build(),
                    HttpResponse.BodyHandlers.ofString());
            ok(json.statusCode() == 200 && json.body().contains("\\"topPlugins\\":["), "JSON metrics served");
            ok(json.body().contains("\\"LaggyPlugin\\""), "top plugin included in JSON");
        } finally {
            IkarisMetricsServer.stop();
        }
        ok(!IkarisMetricsServer.isRunning(), "metrics server stopped cleanly");

        IkarisPluginProfiler.shutdown();
        IkarisChunkPacer.reset();
        IkarisPingMonitor.clear();
        System.out.println("v7 features passed");
    }
}
''', encoding='utf-8')

    sources = [str(f) for f in p.rglob('*.java')]
    subprocess.run(['javac', '-Xlint:deprecation,unchecked', '-d', str(p / 'out'), *sources], check=True)
    subprocess.run(['java', '-ea', '-cp', str(p / 'out'), 'com.ikaris.CheckV7'], check=True)
