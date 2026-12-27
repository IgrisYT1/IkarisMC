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
assert 'chunks.prevent-moving-into-unloaded-chunks' in profiles_src, 'IkarisProfiles must prevent moving into unloaded chunks'
assert 'collisions.max-entity-collisions' in profiles_src, 'IkarisProfiles must cap mob farm entity collisions'
assert 'entities.armor-stands.do-collision-entity-lookups' in profiles_src, 'IkarisProfiles must skip decorative armor stand collision lookups'
assert 'Headless Boot Smoke Test' in ci_src, 'CI must include headless boot smoke test'
assert 'tickNonPassenger0' in ci_src and 'tickNonPassenger0' in ps_src, 'both CI and setup-ikaris.ps1 must wrap tickNonPassenger'
assert 'onChunkBatchReceivedByClient0' in ci_src and 'onChunkBatchReceivedByClient0' in ps_src, 'both CI and setup-ikaris.ps1 must wrap PlayerChunkSender#onChunkBatchReceivedByClient'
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
        'core/IkarisBrand.java',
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
        ok(res.fromVersion() == 1 && res.toVersion() == 11, "v1 -> v11");
        ok(Integer.valueOf(11).equals(old.get("config-version")), "config-version stamped to 11");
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
        ok(IkarisChunkPacer.computePacingPercent(false, 5.0, 43.0, 90.0) == 50, "high mspt + high heap reduces to 50%");
        IkarisChunkPacer.update(55.0, true, 10.0, 20.0);
        ok(IkarisChunkPacer.isPacingActive() && IkarisChunkPacer.effectiveSendRate() < 40.0, "live pacing active");
        ok(Math.abs(IkarisChunkPacer.paceBatchSize(20.0F) - 13.0F) < 0.01F, "burst scales batch size to 65%");
        ok(IkarisChunkPacer.paceBatchSize(1.2F) == 1.0F, "batch size floors at 1.0");
        IkarisChunkPacer.setPacingEnabled(false);
        ok(IkarisChunkPacer.paceBatchSize(20.0F) == 20.0F, "bypassed when pacing disabled");
        IkarisChunkPacer.setPacingEnabled(true);
        IkarisChunkPacer.update(55.0, false, 5.0, 15.0);
        ok(IkarisChunkPacer.paceBatchSize(20.0F) == 20.0F, "unchanged when healthy");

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

        // 5. IkarisMetricsServer: Live Web Dashboard, /health, /metrics, /metrics.json, /api/dimension, history, logs, toggle, kick, bundle
        IkarisPingMonitor.clear();
        IkarisPingMonitor.record(UUID.randomUUID(), 42);
        IkarisMetricsServer.clearHistory();
        IkarisMetricsServer.updateCachedWorldStats(19.95, 11.2, 5, 420, 180);
        IkarisMetricsServer.updateCachedDashboardContext("world (1,2)", true, true, 2L, 15L, "world (1,2) TNT: 40 (trimmed 8)",
                java.util.List.of(new IkarisMetricsServer.PlayerEntry("Steve", 42)));
        IkarisMetricsServer.updateCachedFeatureStates(Map.of("lag-shield", true));
        final boolean[] toggled = new boolean[1];
        final boolean[] featToggled = new boolean[1];
        final boolean[] kicked = new boolean[1];
        IkarisMetricsServer.setDimensionToggleHandler((dim, en) -> { toggled[0] = "end".equals(dim) && !en; return true; });
        IkarisMetricsServer.setFeatureToggleHandler((k, en) -> { featToggled[0] = "lag-shield".equals(k) && !en; return true; });
        IkarisMetricsServer.setPlayerKickHandler((n, r) -> { kicked[0] = "Steve".equals(n); return true; });
        IkarisMetricsServer.setLogSupplier(() -> java.util.List.of("[12:00:00] [LAG_SHIELD] test line"));
        IkarisMetricsServer.setRedactedConfigSupplier(() -> "alerts:\\n  discord-webhook-url: https://discord.com/api/webhooks/123/abc\\nnetwork:\\n  metrics-token: \\"secret-token\\"\\n");
        String redacted = IkarisMetricsServer.redactSecrets("discord-webhook-url: \\"https://discord.com/x\\"\\nmetrics-token: \\"my-secret\\"");
        ok(!redacted.contains("discord.com") && !redacted.contains("my-secret") && redacted.contains("<REDACTED>"), "secrets redacted in bundle");
        int freePort;
        try (ServerSocket ss = new ServerSocket(0)) {
            freePort = ss.getLocalPort();
        }
        IkarisMetricsServer.configure(true, "127.0.0.1", freePort, "secret-token");
        try {
            ok(IkarisMetricsServer.isRunning(), "metrics server running");
            HttpClient client = HttpClient.newHttpClient();
            var dash = client.send(HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + freePort + "/")).build(),
                    HttpResponse.BodyHandlers.ofString());
            ok(dash.statusCode() == 200 && dash.body().contains("IkarisMC Live Dashboard") && dash.body().contains("msptChart") && dash.body().contains("logBox"), "dashboard HTML served");

            var unauth = client.send(HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + freePort + "/health")).build(),
                    HttpResponse.BodyHandlers.ofString());
            ok(unauth.statusCode() == 401, "rejects missing Bearer token");

            var unauthDim = client.send(HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + freePort + "/api/dimension?dim=end&enabled=false"))
                    .POST(HttpRequest.BodyPublishers.noBody()).build(),
                    HttpResponse.BodyHandlers.ofString());
            ok(unauthDim.statusCode() == 401, "dimension toggle rejects missing token");

            var toggleRes = client.send(HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + freePort + "/api/dimension?dim=end&enabled=false"))
                    .header("Authorization", "Bearer secret-token")
                    .POST(HttpRequest.BodyPublishers.noBody()).build(),
                    HttpResponse.BodyHandlers.ofString());
            ok(toggleRes.statusCode() == 200 && toggled[0] && toggleRes.body().contains("\\"endEnabled\\":false"), "dimension toggle works live");

            var featRes = client.send(HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + freePort + "/api/toggle?key=lag-shield&enabled=false"))
                    .header("Authorization", "Bearer secret-token")
                    .POST(HttpRequest.BodyPublishers.noBody()).build(),
                    HttpResponse.BodyHandlers.ofString());
            ok(featRes.statusCode() == 200 && featToggled[0], "feature toggle endpoint works");

            var kickRes = client.send(HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + freePort + "/api/kick?name=Steve"))
                    .header("Authorization", "Bearer secret-token")
                    .POST(HttpRequest.BodyPublishers.noBody()).build(),
                    HttpResponse.BodyHandlers.ofString());
            ok(kickRes.statusCode() == 200 && kicked[0], "kick endpoint works");

            var histRes = client.send(HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + freePort + "/api/history"))
                    .header("Authorization", "Bearer secret-token").build(),
                    HttpResponse.BodyHandlers.ofString());
            ok(histRes.statusCode() == 200 && histRes.body().contains("\\"mspt\\":11.20"), "24h history endpoint served");

            var logsRes = client.send(HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + freePort + "/api/logs"))
                    .header("Authorization", "Bearer secret-token").build(),
                    HttpResponse.BodyHandlers.ofString());
            ok(logsRes.statusCode() == 200 && logsRes.body().contains("LAG_SHIELD"), "logs tail endpoint served");

            var bundleRes = client.send(HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + freePort + "/api/bundle"))
                    .header("Authorization", "Bearer secret-token").build(),
                    HttpResponse.BodyHandlers.ofByteArray());
            ok(bundleRes.statusCode() == 200 && bundleRes.body().length > 100 && bundleRes.body()[0] == 'P' && bundleRes.body()[1] == 'K', "diagnostic zip bundle served");

            var prom = client.send(HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + freePort + "/metrics"))
                    .header("Authorization", "Bearer secret-token").build(),
                    HttpResponse.BodyHandlers.ofString());
            ok(prom.statusCode() == 200 && prom.body().contains("ikaris_tps 19.950"), "Prometheus metrics served");
            ok(prom.body().contains("ikaris_ping_avg_ms 42.000"), "ping metric included");
            ok(prom.body().contains("ikaris_lag_shield_alerts 2.000") && prom.body().contains("ikaris_end_enabled 0.000"), "new Prometheus gauges emitted");

            var json = client.send(HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + freePort + "/metrics.json"))
                    .header("Authorization", "Bearer secret-token").build(),
                    HttpResponse.BodyHandlers.ofString());
            ok(json.statusCode() == 200 && json.body().contains("\\"topPlugins\\":["), "JSON metrics served");
            ok(json.body().contains("\\"LaggyPlugin\\""), "top plugin included in JSON");
            ok(json.body().contains("\\"lagShieldAlerts\\":2") && json.body().contains("\\"netherEnabled\\":true") && json.body().contains("\\"endEnabled\\":false"), "dashboard JSON context included");
            ok(json.body().contains("\\"Steve\\""), "player ping list included");
        } finally {
            IkarisMetricsServer.clearHandlers();
            IkarisMetricsServer.clearHistory();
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

# ---- IkarisDimensionManager behavioral test ------------------------------------------------------
dim_src = (srv / 'gameplay/IkarisDimensionManager.java').read_text(encoding='utf-8')
assert 'IkarisDimensionManager.loadFromServerProperties()' in hooks_src, 'must load server.properties dimension toggles on boot'
assert 'IkarisDimensionManager.register(plugin)' in hooks_src, 'must register dimension listener'
assert 'IkarisDimensionManager.handleCommand' in (srv / 'command/IkarisQolCommands.java').read_text(encoding='utf-8')
assert 'ikaris dimension' in ci_src, 'CI smoke test must exercise ikaris dimension'

with TemporaryDirectory() as dd:
    dp = Path(dd)
    for rel in [
        'com/ikaris/gameplay', 'org/bukkit/command', 'org/bukkit/entity',
        'org/bukkit/event/entity', 'org/bukkit/event/player', 'org/bukkit/plugin', 'org/slf4j'
    ]:
        (dp / rel).mkdir(parents=True, exist_ok=True)
    (dp / 'com/ikaris/gameplay/IkarisDimensionManager.java').write_text(dim_src, encoding='utf-8')
    (dp / 'org/slf4j/Logger.java').write_text('package org.slf4j; public interface Logger { void info(String s, Object... a); void warn(String s, Object... a); }')
    (dp / 'org/slf4j/LoggerFactory.java').write_text('package org.slf4j; public final class LoggerFactory { public static Logger getLogger(Class<?> c) { return new Logger() { public void info(String s, Object... a) {} public void warn(String s, Object... a) {} }; } }')
    (dp / 'org/bukkit/ChatColor.java').write_text('package org.bukkit; public enum ChatColor { AQUA, GREEN, RED, GRAY, YELLOW, DARK_GRAY; }')
    (dp / 'org/bukkit/Location.java').write_text('package org.bukkit; public class Location { public World getWorld() { return null; } }')
    (dp / 'org/bukkit/World.java').write_text('package org.bukkit; public interface World { enum Environment { NORMAL, NETHER, THE_END } Environment getEnvironment(); Location getSpawnLocation(); }')
    (dp / 'org/bukkit/entity/Player.java').write_text('package org.bukkit.entity; import java.util.UUID; import org.bukkit.*; public interface Player { UUID getUniqueId(); boolean isOnline(); World getWorld(); void teleport(Location l); void sendMessage(String s); }')
    (dp / 'org/bukkit/command/CommandSender.java').write_text('package org.bukkit.command; public interface CommandSender { void sendMessage(String s); }')
    (dp / 'org/bukkit/plugin/Plugin.java').write_text('package org.bukkit.plugin; public interface Plugin {}')
    (dp / 'org/bukkit/plugin/PluginManager.java').write_text('package org.bukkit.plugin; import org.bukkit.event.Listener; public interface PluginManager { void registerEvents(Listener l, Plugin p); }')
    (dp / 'org/bukkit/Bukkit.java').write_text('package org.bukkit; import java.util.*; import org.bukkit.entity.Player; import org.bukkit.plugin.PluginManager; public final class Bukkit { public static PluginManager getPluginManager() { return null; } public static List<World> getWorlds() { return List.of(); } public static Collection<Player> getOnlinePlayers() { return List.of(); } }')
    (dp / 'org/bukkit/event/Listener.java').write_text('package org.bukkit.event; public interface Listener {}')
    (dp / 'org/bukkit/event/EventPriority.java').write_text('package org.bukkit.event; public enum EventPriority { HIGHEST, MONITOR }')
    (dp / 'org/bukkit/event/EventHandler.java').write_text('package org.bukkit.event; import java.lang.annotation.*; @Retention(RetentionPolicy.RUNTIME) public @interface EventHandler { EventPriority priority() default EventPriority.HIGHEST; boolean ignoreCancelled() default false; }')
    (dp / 'org/bukkit/event/entity/EntityPortalEvent.java').write_text('package org.bukkit.event.entity; import org.bukkit.Location; public class EntityPortalEvent { public Location getTo() { return null; } public void setCancelled(boolean b) {} }')
    (dp / 'org/bukkit/event/player/PlayerPortalEvent.java').write_text('package org.bukkit.event.player; import org.bukkit.Location; import org.bukkit.entity.Player; public class PlayerPortalEvent { public Player getPlayer() { return null; } public Location getTo() { return null; } public void setCancelled(boolean b) {} }')
    (dp / 'org/bukkit/event/player/PlayerQuitEvent.java').write_text('package org.bukkit.event.player; import org.bukkit.entity.Player; public class PlayerQuitEvent { public Player getPlayer() { return null; } }')
    (dp / 'org/bukkit/event/player/PlayerTeleportEvent.java').write_text('package org.bukkit.event.player; import org.bukkit.Location; import org.bukkit.entity.Player; public class PlayerTeleportEvent { public Player getPlayer() { return null; } public Location getFrom() { return null; } public Location getTo() { return null; } public void setCancelled(boolean b) {} }')
    (dp / 'DimCheck.java').write_text('''
import com.ikaris.gameplay.IkarisDimensionManager;
import org.bukkit.World;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
public class DimCheck {
    static void ok(boolean c, String m) { if (!c) throw new AssertionError(m); }
    public static void main(String[] args) throws Exception {
        Path f = Path.of("server.properties");
        Files.writeString(f, "# My Header\\r\\nmotd=Hello\\r\\nserver-port=25565\\r\\n", StandardCharsets.UTF_8);
        IkarisDimensionManager.loadFrom(f);
        String after = Files.readString(f, StandardCharsets.UTF_8);
        ok(after.contains("# My Header\\r\\n"), "preserved comment and CRLF");
        ok(after.contains("allow-nether=true\\r\\n"), "added allow-nether=true");
        ok(after.contains("allow-end=true\\r\\n"), "added allow-end=true");
        ok(IkarisDimensionManager.allowNether() && IkarisDimensionManager.allowEnd(), "defaults enabled");
        ok(!IkarisDimensionManager.isBlocked(World.Environment.NORMAL), "overworld never blocked");

        IkarisDimensionManager.setEnabled(f, World.Environment.THE_END, false);
        ok(!IkarisDimensionManager.allowEnd() && IkarisDimensionManager.isBlocked(World.Environment.THE_END), "end blocked live");
        ok(Files.readString(f).contains("allow-end=false\\r\\n"), "persisted allow-end=false with CRLF");

        IkarisDimensionManager.setEnabled(f, World.Environment.NETHER, false);
        ok(IkarisDimensionManager.isBlocked(World.Environment.NETHER), "nether blocked live");
        IkarisDimensionManager.loadFrom(f);
        ok(!IkarisDimensionManager.allowNether() && !IkarisDimensionManager.allowEnd(), "reloaded false values");

        IkarisDimensionManager.setEnabled(f, World.Environment.NETHER, true);
        ok(!IkarisDimensionManager.isBlocked(World.Environment.NETHER), "nether re-enabled live");
        ok(Files.readString(f).contains("motd=Hello\\r\\n"), "other keys untouched");

        // Two-way sync: server.properties <-> bukkit.yml
        Path b = Path.of("bukkit.yml");
        Files.writeString(f, "motd=Hi\\nallow-nether=true\\nallow-end=false\\n", StandardCharsets.UTF_8);
        Files.writeString(b, "settings:\\n  allow-end: true # keep comment\\n  warn-on-overload: true\\nspawn-limits:\\n  monsters: 70\\n", StandardCharsets.UTF_8);
        Files.setLastModifiedTime(b, java.nio.file.attribute.FileTime.fromMillis(1000L));
        Files.setLastModifiedTime(f, java.nio.file.attribute.FileTime.fromMillis(5000L));
        IkarisDimensionManager.syncFromFiles(f, b);
        ok(!IkarisDimensionManager.allowEnd(), "newer server.properties wins -> end OFF");
        String bAfter = Files.readString(b, StandardCharsets.UTF_8);
        ok(bAfter.contains("  allow-end: false # keep comment"), "bukkit.yml synced & inline comment preserved: " + bAfter);
        ok(bAfter.contains("monsters: 70"), "other bukkit.yml sections preserved");

        // Now edit bukkit.yml more recently -> must sync back to server.properties
        Files.writeString(b, "settings:\\n  allow-end: true # keep comment\\n  warn-on-overload: true\\nspawn-limits:\\n  monsters: 70\\n", StandardCharsets.UTF_8);
        Files.setLastModifiedTime(b, java.nio.file.attribute.FileTime.fromMillis(9000L));
        IkarisDimensionManager.syncFromFiles(f, b);
        ok(IkarisDimensionManager.allowEnd(), "newer bukkit.yml wins -> end ON");
        ok(Files.readString(f, StandardCharsets.UTF_8).contains("allow-end=true"), "server.properties synced from bukkit.yml");

        // In-game / console toggle updates BOTH files atomically
        IkarisDimensionManager.setEnabled(f, b, World.Environment.THE_END, false);
        ok(!IkarisDimensionManager.allowEnd(), "end toggled OFF live");
        ok(Files.readString(f, StandardCharsets.UTF_8).contains("allow-end=false"), "command updated server.properties");
        ok(Files.readString(b, StandardCharsets.UTF_8).contains("allow-end: false"), "command updated bukkit.yml");

        System.out.println("Dimension manager checks passed");
    }
}
''')
    dfiles = [str(x) for x in dp.rglob('*.java')]
    subprocess.run(['javac', *dfiles], cwd=dp, check=True)
    subprocess.run(['java', '-ea', 'DimCheck'], cwd=dp, check=True)

# ---- IkarisArmorStandPoses behavioral & contract test ---------------------------------------------
pose_src = (srv / 'gameplay/IkarisArmorStandPoses.java').read_text(encoding='utf-8')
gp_src = (srv / 'gameplay/IkarisGameplayManager.java').read_text(encoding='utf-8')
assert 'PlayerInteractAtEntityEvent' in gp_src and 'isMarker()' in gp_src, 'must use PlayerInteractAtEntityEvent and skip marker stands'
assert 'IkarisArmorStandPoses.cyclePose' in gp_src, 'must call cyclePose on Sneak + Right-Click'
assert 'gameplay.armor-stand-poses' in cfg_src, 'must expose gameplay.armor-stand-poses config key'
assert 'IkarisArmorStandPoses.POSES' in pose_src or 'public static final Pose[] POSES' in pose_src
with TemporaryDirectory() as ad:
    ap = Path(ad)
    for rel in ['com/ikaris/gameplay', 'com/ikaris/core/config', 'net/md_5/bungee/api/chat', 'org/bukkit/entity', 'org/bukkit/persistence', 'org/bukkit/util']:
        (ap / rel).mkdir(parents=True, exist_ok=True)
    (ap / 'com/ikaris/gameplay/IkarisArmorStandPoses.java').write_text(pose_src, encoding='utf-8')
    (ap / 'com/ikaris/core/config/IkarisConfig.java').write_text('package com.ikaris.core.config; public final class IkarisConfig { public static boolean armorStandArms() { return true; } }')
    (ap / 'net/md_5/bungee/api/ChatMessageType.java').write_text('package net.md_5.bungee.api; public enum ChatMessageType { ACTION_BAR }')
    (ap / 'net/md_5/bungee/api/chat/BaseComponent.java').write_text('package net.md_5.bungee.api.chat; public class BaseComponent {}')
    (ap / 'net/md_5/bungee/api/chat/TextComponent.java').write_text('package net.md_5.bungee.api.chat; public class TextComponent extends BaseComponent { public TextComponent(String s) {} }')
    (ap / 'org/bukkit/ChatColor.java').write_text('package org.bukkit; public enum ChatColor { AQUA, WHITE, GRAY; }')
    (ap / 'org/bukkit/NamespacedKey.java').write_text('package org.bukkit; public class NamespacedKey { public NamespacedKey(String a, String b) {} }')
    (ap / 'org/bukkit/util/EulerAngle.java').write_text('package org.bukkit.util; public class EulerAngle { public final double x,y,z; public EulerAngle(double x,double y,double z){this.x=x;this.y=y;this.z=z;} }')
    (ap / 'org/bukkit/persistence/PersistentDataType.java').write_text('package org.bukkit.persistence; public interface PersistentDataType<T,Z> { PersistentDataType<Integer,Integer> INTEGER = new PersistentDataType<>(){}; }')
    (ap / 'org/bukkit/persistence/PersistentDataContainer.java').write_text('package org.bukkit.persistence; import org.bukkit.NamespacedKey; public interface PersistentDataContainer { <T,Z> Z get(NamespacedKey k, PersistentDataType<T,Z> t); <T,Z> void set(NamespacedKey k, PersistentDataType<T,Z> t, Z v); }')
    (ap / 'org/bukkit/entity/Player.java').write_text('package org.bukkit.entity; import net.md_5.bungee.api.ChatMessageType; import net.md_5.bungee.api.chat.BaseComponent; public interface Player { interface Spigot { void sendMessage(ChatMessageType t, BaseComponent c); } Spigot spigot(); }')
    (ap / 'org/bukkit/entity/ArmorStand.java').write_text('package org.bukkit.entity; import org.bukkit.persistence.PersistentDataContainer; import org.bukkit.util.EulerAngle; public interface ArmorStand { void setArms(boolean a); PersistentDataContainer getPersistentDataContainer(); void setHeadPose(EulerAngle a); void setBodyPose(EulerAngle a); void setLeftArmPose(EulerAngle a); void setRightArmPose(EulerAngle a); void setLeftLegPose(EulerAngle a); void setRightLegPose(EulerAngle a); }')
    (ap / 'PoseCheck.java').write_text('''
import com.ikaris.gameplay.IkarisArmorStandPoses;
import java.util.*;
public class PoseCheck {
    static void ok(boolean c, String m) { if (!c) throw new AssertionError(m); }
    public static void main(String[] args) {
        ok(IkarisArmorStandPoses.POSES.length == 13, "expected 13 Bedrock poses");
        Set<String> names = new HashSet<>();
        for (var p : IkarisArmorStandPoses.POSES) ok(names.add(p.name()), "duplicate pose: " + p.name());
        ok(IkarisArmorStandPoses.nextPoseIndex(0) == 1, "0 -> 1");
        ok(IkarisArmorStandPoses.nextPoseIndex(12) == 0, "12 -> 0 wraparound");
        ok(IkarisArmorStandPoses.nextPoseIndex(-1) == 1, "invalid -> 1");
        System.out.println("Bedrock armor stand poses passed");
    }
}
''')
    afiles = [str(x) for x in ap.rglob('*.java')]
    subprocess.run(['javac', *afiles], cwd=ap, check=True)
    subprocess.run(['java', '-ea', 'PoseCheck'], cwd=ap, check=True)

# ---- IkarisLagShield behavioral & contract test --------------------------------------------------
shield_src = (srv / 'entity/IkarisLagShield.java').read_text(encoding='utf-8')
assert 'lag-guard.runaway-shield-enabled' in cfg_src
assert 'IkarisLagShield.tick()' in hooks_src
assert 'IkarisLagShield.snapshot()' in (srv / 'command/IkarisQolCommands.java').read_text(encoding='utf-8')
with TemporaryDirectory() as sd:
    sp = Path(sd)
    for rel in ['com/ikaris/entity', 'com/ikaris/core/config', 'com/ikaris/core/network', 'org/bukkit/entity', 'org/slf4j']:
        (sp / rel).mkdir(parents=True, exist_ok=True)
    (sp / 'com/ikaris/entity/IkarisLagShield.java').write_text(shield_src, encoding='utf-8')
    (sp / 'com/ikaris/core/IkarisAuditLogger.java').write_text('package com.ikaris.core; public final class IkarisAuditLogger { public static void logCategoryAndGeneral(String f, String c, String m) {} }')
    (sp / 'com/ikaris/core/network/IkarisDiscordAlerts.java').write_text('package com.ikaris.core.network; public final class IkarisDiscordAlerts { public static void send(String t, String h, String d, int c) {} }')
    (sp / 'com/ikaris/core/config/IkarisConfig.java').write_text('package com.ikaris.core.config; public final class IkarisConfig { public static boolean runawayShieldEnabled(){return true;} public static int runawayShieldMaxArrows(){return 120;} public static int runawayShieldMaxItems(){return 250;} public static int runawayShieldMaxTnt(){return 32;} public static int runawayShieldMaxVehicles(){return 48;} }')
    (sp / 'org/slf4j/Logger.java').write_text('package org.slf4j; public interface Logger { void warn(String s); }')
    (sp / 'org/slf4j/LoggerFactory.java').write_text('package org.slf4j; public final class LoggerFactory { public static Logger getLogger(Class<?> c) { return s -> {}; } }')
    (sp / 'org/bukkit/ChatColor.java').write_text('package org.bukkit; public enum ChatColor { RED, YELLOW; }')
    (sp / 'org/bukkit/Material.java').write_text('package org.bukkit; public enum Material { HOPPER, DISPENSER, DROPPER, CHEST, BARREL, FURNACE, SMOKER; }')
    (sp / 'org/bukkit/Location.java').write_text('package org.bukkit; public class Location {}')
    (sp / 'org/bukkit/block').mkdir(parents=True, exist_ok=True)
    (sp / 'org/bukkit/block/BlockState.java').write_text('package org.bukkit.block; import org.bukkit.Material; public interface BlockState { Material getType(); }')
    (sp / 'org/bukkit/Chunk.java').write_text('package org.bukkit; import org.bukkit.block.BlockState; import org.bukkit.entity.Entity; public interface Chunk { int getX(); int getZ(); boolean isEntitiesLoaded(); Entity[] getEntities(); BlockState[] getTileEntities(boolean snap); }')
    (sp / 'org/bukkit/World.java').write_text('package org.bukkit; import java.util.*; import org.bukkit.entity.Player; public interface World { UUID getUID(); String getName(); Chunk[] getLoadedChunks(); List<Player> getPlayers(); }')
    (sp / 'org/bukkit/entity/Entity.java').write_text('package org.bukkit.entity; import java.util.List; import org.bukkit.Location; public interface Entity { boolean isValid(); void remove(); String getCustomName(); List<Entity> getPassengers(); Location getLocation(); double getX(); double getZ(); }')
    (sp / 'org/bukkit/entity/AbstractArrow.java').write_text('package org.bukkit.entity; public interface AbstractArrow extends Entity {}')
    (sp / 'org/bukkit/entity/Item.java').write_text('package org.bukkit.entity; public interface Item extends Entity {}')
    (sp / 'org/bukkit/entity/TNTPrimed.java').write_text('package org.bukkit.entity; public interface TNTPrimed extends Entity {}')
    (sp / 'org/bukkit/entity/Vehicle.java').write_text('package org.bukkit.entity; public interface Vehicle extends Entity {}')
    (sp / 'org/bukkit/entity/Player.java').write_text('package org.bukkit.entity; public interface Player extends Entity { String getName(); boolean isOnline(); boolean isOp(); boolean hasPermission(String p); void sendMessage(String m); }')
    (sp / 'org/bukkit/Bukkit.java').write_text('package org.bukkit; import java.util.*; import org.bukkit.entity.Player; public final class Bukkit { public static Collection<Player> getOnlinePlayers(){return List.of();} public static List<World> getWorlds(){return List.of();} }')
    (sp / 'ShieldCheck.java').write_text('''
import com.ikaris.entity.IkarisLagShield;
public class ShieldCheck {
    static void ok(boolean c, String m) { if (!c) throw new AssertionError(m); }
    public static void main(String[] args) {
        var clean = IkarisLagShield.evaluateChunkCounts(20, 120, 100, 250, 0, 32, 4, 48);
        ok(!clean.hasExcess() && clean.totalToRemove() == 0, "normal chunk untouched");
        var spike = IkarisLagShield.evaluateChunkCounts(150, 120, 300, 250, 40, 32, 50, 48);
        ok(spike.hasExcess(), "runaway chunk detected");
        ok(spike.arrowsToRemove() == 30 && spike.itemsToRemove() == 50 && spike.tntToRemove() == 8 && spike.vehiclesToRemove() == 2, "exact excess counts");
        var disabled = IkarisLagShield.evaluateChunkCounts(500, 0, 0, 0, 0, 0, 0, 0);
        ok(!disabled.hasExcess(), "0 threshold disables category");
        IkarisLagShield.clear();
        for (int i = 1; i <= 7; i++) {
            IkarisLagShield.recordAlert(new IkarisLagShield.AlertSnapshot("world", i, i, "TNT", 40 + i, 8 + i, i * 1000L, "Steve (12m)", "hoppers=4"));
        }
        var snap = IkarisLagShield.snapshot();
        ok(snap.totalAlerts() == 7, "7 total alerts counted");
        ok(snap.recentAlerts().size() == 5, "recent alerts capped at 5");
        ok(snap.lastAlert().contains("(7,7)") && snap.lastAlert().contains("Steve (12m)") && snap.lastAlert().contains("hoppers=4"), "attribution included in lastAlert");
        IkarisLagShield.clear();
        System.out.println("Lag shield checks passed");
    }
}
''')
    sfiles = [str(x) for x in sp.rglob('*.java')]
    subprocess.run(['javac', *sfiles], cwd=sp, check=True)
    subprocess.run(['java', '-ea', 'ShieldCheck'], cwd=sp, check=True)

# ---- IkarisVanillaPlus behavioral & contract test ------------------------------------------------
vp_src = (srv / 'gameplay/IkarisVanillaPlus.java').read_text(encoding='utf-8')
for key in ['gameplay.right-click-harvest', 'gameplay.sit-on-stairs', 'gameplay.lock-item-frames',
            'gameplay.leash-villagers', 'gameplay.sleep-percentage', 'gameplay.death-graves',
            'gameplay.grave-compass', 'gameplay.grave-expire-minutes', 'gameplay.tree-timber',
            'gameplay.fast-leaf-decay', 'gameplay.xp-bottling', 'gameplay.ender-chest-command',
            'gameplay.disabled-worlds']:
    assert key in cfg_src, f'Missing Vanilla+ config key: {key}'
for tok in ['EntityDismountEvent', 'GRAVE_OWNER_KEY', 'GRAVE_CREATED_KEY', 'SEAT_KEY', 'Material.STICK', 'Material.LEAD', 'TIMBER_ACTIVE']:
    assert tok in vp_src, f'Missing Vanilla+ contract token: {tok}'
assert 'IkarisVanillaPlus.register(plugin)' in hooks_src
assert 'IkarisVanillaPlus.clear()' in hooks_src
with TemporaryDirectory() as vd:
    vp = Path(vd)
    # Compile & run real IkarisVanillaPlus helper methods directly using minimal stubs
    for rel in [
        'com/ikaris/gameplay', 'com/ikaris/core/config', 'net/md_5/bungee/api/chat',
        'org/bukkit/block/data/type', 'org/bukkit/command', 'org/bukkit/entity', 'org/bukkit/event/block',
        'org/bukkit/event/entity', 'org/bukkit/event/player', 'org/bukkit/inventory/meta',
        'org/bukkit/persistence', 'org/bukkit/plugin', 'org/bukkit/scheduler'
    ]:
        (vp / rel).mkdir(parents=True, exist_ok=True)
    (vp / 'com/ikaris/gameplay/IkarisVanillaPlus.java').write_text(vp_src, encoding='utf-8')
    (vp / 'com/ikaris/core/IkarisServerHooks.java').write_text('package com.ikaris.core; import org.bukkit.plugin.Plugin; public final class IkarisServerHooks { public static Plugin internalPlugin(){return null;} }')
    (vp / 'com/ikaris/core/config/IkarisConfig.java').write_text('package com.ikaris.core.config; import java.util.List; public final class IkarisConfig { public static boolean deathGraves(){return false;} public static boolean rightClickHarvest(){return true;} public static boolean sitOnStairs(){return false;} public static boolean lockItemFrames(){return false;} public static boolean leashVillagers(){return false;} public static int sleepPercentage(){return 50;} public static boolean graveCompass(){return false;} public static int graveExpireMinutes(){return 0;} public static boolean treeTimber(){return false;} public static boolean fastLeafDecay(){return false;} public static boolean xpBottling(){return false;} public static boolean enderChestCommand(){return false;} public static List<String> vanillaPlusDisabledWorlds(){return List.of();} }')
    (vp / 'net/md_5/bungee/api/ChatMessageType.java').write_text('package net.md_5.bungee.api; public enum ChatMessageType { ACTION_BAR }')
    (vp / 'net/md_5/bungee/api/chat/BaseComponent.java').write_text('package net.md_5.bungee.api.chat; public class BaseComponent {}')
    (vp / 'net/md_5/bungee/api/chat/TextComponent.java').write_text('package net.md_5.bungee.api.chat; public class TextComponent extends BaseComponent { public TextComponent(String s){} }')
    (vp / 'org/bukkit/ChatColor.java').write_text('package org.bukkit; public enum ChatColor { RED, YELLOW, GREEN, AQUA, GRAY }')
    (vp / 'org/bukkit/GameMode.java').write_text('package org.bukkit; public enum GameMode { CREATIVE, SURVIVAL }')
    (vp / 'org/bukkit/Material.java').write_text('package org.bukkit; public enum Material { AIR, STONE, OAK_LOG, CRIMSON_STEM, CHEST, STICK, LEAD, COMPASS, ENCHANTING_TABLE, GLASS_BOTTLE, EXPERIENCE_BOTTLE, WHEAT, WHEAT_SEEDS, CARROTS, CARROT, POTATOES, POTATO, BEETROOTS, BEETROOT_SEEDS, NETHER_WART }')
    (vp / 'org/bukkit/NamespacedKey.java').write_text('package org.bukkit; public class NamespacedKey { public NamespacedKey(String a, String b){} }')
    (vp / 'org/bukkit/Location.java').write_text('package org.bukkit; public class Location { public Location(World w, double x, double y, double z){} public World getWorld(){return null;} public double getX(){return 0;} public double getY(){return 0;} public double getZ(){return 0;} public int getBlockX(){return 0;} public int getBlockY(){return 0;} public int getBlockZ(){return 0;} }')
    (vp / 'org/bukkit/World.java').write_text('package org.bukkit; import java.util.*; import java.util.function.Consumer; import org.bukkit.block.Block; import org.bukkit.entity.*; import org.bukkit.inventory.ItemStack; public interface World { enum Environment { NORMAL } String getName(); Environment getEnvironment(); List<Player> getPlayers(); <T extends Entity> T spawn(Location l, Class<T> c, Consumer<? super T> f); Block getBlockAt(int x, int y, int z); int getMinHeight(); int getMaxHeight(); void setTime(long t); void setStorm(boolean s); void setThundering(boolean t); void dropItemNaturally(Location l, ItemStack i); }')
    (vp / 'org/bukkit/command/CommandSender.java').write_text('package org.bukkit.command; public interface CommandSender { void sendMessage(String m); }')
    (vp / 'org/bukkit/block/BlockFace.java').write_text('package org.bukkit.block; public enum BlockFace { UP }')
    (vp / 'org/bukkit/block/BlockState.java').write_text('package org.bukkit.block; public interface BlockState { boolean update(boolean f, boolean p); }')
    (vp / 'org/bukkit/block/Chest.java').write_text('package org.bukkit.block; import org.bukkit.inventory.Inventory; import org.bukkit.persistence.PersistentDataContainer; public interface Chest extends BlockState { Inventory getBlockInventory(); PersistentDataContainer getPersistentDataContainer(); }')
    (vp / 'org/bukkit/block/data/BlockData.java').write_text('package org.bukkit.block.data; public interface BlockData {}')
    (vp / 'org/bukkit/block/data/Ageable.java').write_text('package org.bukkit.block.data; public interface Ageable extends BlockData { int getAge(); int getMaximumAge(); void setAge(int a); }')
    (vp / 'org/bukkit/block/data/Bisected.java').write_text('package org.bukkit.block.data; public interface Bisected extends BlockData { enum Half { TOP, BOTTOM } Half getHalf(); }')
    (vp / 'org/bukkit/block/data/type/Leaves.java').write_text('package org.bukkit.block.data.type; import org.bukkit.block.data.BlockData; public interface Leaves extends BlockData { boolean isPersistent(); int getDistance(); }')
    (vp / 'org/bukkit/block/data/type/Slab.java').write_text('package org.bukkit.block.data.type; import org.bukkit.block.data.BlockData; public interface Slab extends BlockData { enum Type { TOP, BOTTOM, DOUBLE } Type getType(); }')
    (vp / 'org/bukkit/block/data/type/Stairs.java').write_text('package org.bukkit.block.data.type; import org.bukkit.block.data.Bisected; public interface Stairs extends Bisected {}')
    (vp / 'org/bukkit/block/Block.java').write_text('package org.bukkit.block; import java.util.Collection; import org.bukkit.*; import org.bukkit.block.data.BlockData; import org.bukkit.inventory.ItemStack; public interface Block { Material getType(); void setType(Material m, boolean p); BlockState getState(); BlockData getBlockData(); void setBlockData(BlockData d, boolean p); Collection<ItemStack> getDrops(ItemStack t); boolean breakNaturally(); boolean breakNaturally(ItemStack t); Block getRelative(BlockFace f); Block getRelative(int dx, int dy, int dz); Location getLocation(); World getWorld(); int getX(); int getY(); int getZ(); boolean isPassable(); }')
    (vp / 'org/bukkit/persistence/PersistentDataType.java').write_text('package org.bukkit.persistence; public interface PersistentDataType<T,Z> { PersistentDataType<Byte,Byte> BYTE = new PersistentDataType<>(){}; PersistentDataType<Long,Long> LONG = new PersistentDataType<>(){}; PersistentDataType<String,String> STRING = new PersistentDataType<>(){}; }')
    (vp / 'org/bukkit/persistence/PersistentDataContainer.java').write_text('package org.bukkit.persistence; import org.bukkit.NamespacedKey; public interface PersistentDataContainer { <T,Z> boolean has(NamespacedKey k, PersistentDataType<T,Z> t); <T,Z> Z get(NamespacedKey k, PersistentDataType<T,Z> t); <T,Z> void set(NamespacedKey k, PersistentDataType<T,Z> t, Z v); }')
    (vp / 'org/bukkit/entity/Entity.java').write_text('package org.bukkit.entity; import org.bukkit.*; import org.bukkit.persistence.PersistentDataContainer; public interface Entity { java.util.UUID getUniqueId(); Location getLocation(); boolean isValid(); void remove(); boolean isInsideVehicle(); boolean addPassenger(Entity e); PersistentDataContainer getPersistentDataContainer(); }')
    (vp / 'org/bukkit/entity/ArmorStand.java').write_text('package org.bukkit.entity; public interface ArmorStand extends Entity { void setVisible(boolean v); void setGravity(boolean g); void setMarker(boolean m); void setSmall(boolean s); void setSilent(boolean s); }')
    (vp / 'org/bukkit/entity/ItemFrame.java').write_text('package org.bukkit.entity; public interface ItemFrame extends Entity { boolean isFixed(); void setFixed(boolean f); }')
    (vp / 'org/bukkit/entity/Villager.java').write_text('package org.bukkit.entity; public interface Villager extends Entity { boolean isLeashed(); boolean setLeashHolder(Entity e); }')
    (vp / 'org/bukkit/inventory/EquipmentSlot.java').write_text('package org.bukkit.inventory; public enum EquipmentSlot { HAND }')
    (vp / 'org/bukkit/inventory/meta/ItemMeta.java').write_text('package org.bukkit.inventory.meta; public interface ItemMeta { void setDisplayName(String s); }')
    (vp / 'org/bukkit/inventory/ItemStack.java').write_text('package org.bukkit.inventory; import org.bukkit.Material; import org.bukkit.inventory.meta.ItemMeta; public class ItemStack { public ItemStack(Material m, int a){} public Material getType(){return null;} public int getAmount(){return 0;} public void setAmount(int a){} public ItemMeta getItemMeta(){return null;} public void setItemMeta(ItemMeta m){} }')
    (vp / 'org/bukkit/inventory/Inventory.java').write_text('package org.bukkit.inventory; import java.util.HashMap; public interface Inventory { HashMap<Integer,ItemStack> addItem(ItemStack... i); }')
    (vp / 'org/bukkit/inventory/PlayerInventory.java').write_text('package org.bukkit.inventory; public interface PlayerInventory extends Inventory { ItemStack getItemInMainHand(); }')
    (vp / 'org/bukkit/entity/Player.java').write_text('package org.bukkit.entity; import net.md_5.bungee.api.ChatMessageType; import net.md_5.bungee.api.chat.BaseComponent; import org.bukkit.*; import org.bukkit.command.CommandSender; import org.bukkit.inventory.*; public interface Player extends Entity, CommandSender { interface Spigot { void sendMessage(ChatMessageType t, BaseComponent c); } boolean isOnline(); boolean isSleeping(); boolean isSneaking(); boolean isOp(); boolean hasPermission(String p); GameMode getGameMode(); PlayerInventory getInventory(); Inventory getEnderChest(); void openInventory(Inventory i); int getLevel(); float getExp(); void giveExp(int x); void setCompassTarget(Location l); World getWorld(); Spigot spigot(); }')
    (vp / 'org/bukkit/event/Listener.java').write_text('package org.bukkit.event; public interface Listener {}')
    (vp / 'org/bukkit/event/EventPriority.java').write_text('package org.bukkit.event; public enum EventPriority { HIGH, MONITOR }')
    (vp / 'org/bukkit/event/EventHandler.java').write_text('package org.bukkit.event; import java.lang.annotation.*; @Retention(RetentionPolicy.RUNTIME) public @interface EventHandler { EventPriority priority() default EventPriority.HIGH; boolean ignoreCancelled() default false; }')
    (vp / 'org/bukkit/event/Event.java').write_text('package org.bukkit.event; public abstract class Event {}')
    (vp / 'org/bukkit/event/block/Action.java').write_text('package org.bukkit.event.block; public enum Action { RIGHT_CLICK_BLOCK }')
    (vp / 'org/bukkit/event/block/BlockBreakEvent.java').write_text('package org.bukkit.event.block; import org.bukkit.block.Block; import org.bukkit.entity.Player; import org.bukkit.event.Event; public class BlockBreakEvent extends Event { public BlockBreakEvent(Block b, Player p){} public Block getBlock(){return null;} public Player getPlayer(){return null;} public boolean isCancelled(){return false;} public void setCancelled(boolean b){} }')
    (vp / 'org/bukkit/event/entity/EntityDismountEvent.java').write_text('package org.bukkit.event.entity; import org.bukkit.entity.Entity; public class EntityDismountEvent { public Entity getEntity(){return null;} public Entity getDismounted(){return null;} }')
    (vp / 'org/bukkit/event/entity/PlayerDeathEvent.java').write_text('package org.bukkit.event.entity; import java.util.*; import org.bukkit.entity.Player; import org.bukkit.inventory.ItemStack; public class PlayerDeathEvent { public Player getEntity(){return null;} public List<ItemStack> getDrops(){return List.of();} }')
    (vp / 'org/bukkit/event/player/PlayerBedEnterEvent.java').write_text('package org.bukkit.event.player; import org.bukkit.entity.Player; public class PlayerBedEnterEvent { public enum BedEnterResult { OK } public Player getPlayer(){return null;} public BedEnterResult getBedEnterResult(){return BedEnterResult.OK;} }')
    (vp / 'org/bukkit/event/player/PlayerInteractEntityEvent.java').write_text('package org.bukkit.event.player; import org.bukkit.entity.*; import org.bukkit.inventory.EquipmentSlot; public class PlayerInteractEntityEvent { public EquipmentSlot getHand(){return null;} public Player getPlayer(){return null;} public Entity getRightClicked(){return null;} public void setCancelled(boolean b){} }')
    (vp / 'org/bukkit/event/player/PlayerInteractEvent.java').write_text('package org.bukkit.event.player; import org.bukkit.block.Block; import org.bukkit.entity.Player; import org.bukkit.event.block.Action; import org.bukkit.inventory.EquipmentSlot; public class PlayerInteractEvent { public Action getAction(){return null;} public EquipmentSlot getHand(){return null;} public Block getClickedBlock(){return null;} public Player getPlayer(){return null;} public void setCancelled(boolean b){} }')
    (vp / 'org/bukkit/event/player/PlayerQuitEvent.java').write_text('package org.bukkit.event.player; import org.bukkit.entity.Player; public class PlayerQuitEvent { public Player getPlayer(){return null;} }')
    (vp / 'org/bukkit/event/player/PlayerRespawnEvent.java').write_text('package org.bukkit.event.player; import org.bukkit.entity.Player; public class PlayerRespawnEvent { public Player getPlayer(){return null;} }')
    (vp / 'org/bukkit/plugin/Plugin.java').write_text('package org.bukkit.plugin; public interface Plugin { boolean isEnabled(); }')
    (vp / 'org/bukkit/plugin/PluginManager.java').write_text('package org.bukkit.plugin; import org.bukkit.event.*; public interface PluginManager { void registerEvents(Listener l, Plugin p); void callEvent(Event e); }')
    (vp / 'org/bukkit/scheduler/BukkitScheduler.java').write_text('package org.bukkit.scheduler; import org.bukkit.plugin.Plugin; public interface BukkitScheduler { void runTaskLater(Plugin p, Runnable r, long d); }')
    (vp / 'org/bukkit/Bukkit.java').write_text('package org.bukkit; import org.bukkit.plugin.PluginManager; import org.bukkit.scheduler.BukkitScheduler; public final class Bukkit { public static World getWorld(String s){return null;} public static PluginManager getPluginManager(){return null;} public static BukkitScheduler getScheduler(){return null;} }')
    (vp / 'VpRealCheck.java').write_text('''
import com.ikaris.gameplay.IkarisVanillaPlus;
import org.bukkit.Material;
import java.util.List;
public class VpRealCheck {
    static void ok(boolean c, String m) { if (!c) throw new AssertionError(m); }
    public static void main(String[] args) {
        ok(IkarisVanillaPlus.shouldSkipNight(1, 2, 50), "1/2 >= 50%");
        ok(!IkarisVanillaPlus.shouldSkipNight(1, 3, 50), "1/3 < 50%");
        ok(!IkarisVanillaPlus.shouldSkipNight(1, 2, 0), "0% disables sleep skip");
        ok(!IkarisVanillaPlus.shouldSkipNight(0, 2, 50), "0 sleeping never skips");
        ok(IkarisVanillaPlus.isHarvestableCrop(Material.WHEAT), "wheat harvestable");
        ok(IkarisVanillaPlus.isHarvestableCrop(Material.NETHER_WART), "nether wart harvestable");
        ok(!IkarisVanillaPlus.isHarvestableCrop(Material.STONE), "stone not harvestable");
        ok(IkarisVanillaPlus.seedFor(Material.WHEAT) == Material.WHEAT_SEEDS, "wheat replants seeds");
        ok(IkarisVanillaPlus.seedFor(Material.CARROTS) == Material.CARROT, "carrots replants carrot");
        ok(IkarisVanillaPlus.seedFor(Material.POTATOES) == Material.POTATO, "potatoes replants potato");
        ok(IkarisVanillaPlus.seedFor(Material.BEETROOTS) == Material.BEETROOT_SEEDS, "beetroots replants seeds");
        ok(IkarisVanillaPlus.seedFor(Material.NETHER_WART) == Material.NETHER_WART, "wart replants wart");
        ok(IkarisVanillaPlus.isWorldDisabled("World_PvP", List.of("world_pvp")), "case-insensitive world disable");
        ok(!IkarisVanillaPlus.isWorldDisabled("world", List.of("world_pvp")), "normal world enabled");
        ok(!IkarisVanillaPlus.isGraveExpired(1000L, 9999999L, 0), "0 expire minutes never expires");
        ok(IkarisVanillaPlus.isGraveExpired(1000L, 62_000L, 1), "1 min expiry works");
        ok(IkarisVanillaPlus.isLogMaterial(Material.OAK_LOG) && IkarisVanillaPlus.isLogMaterial(Material.CRIMSON_STEM), "detects logs & stems");
        ok(!IkarisVanillaPlus.isLogMaterial(Material.STONE), "stone is not a log");
        ok(IkarisVanillaPlus.totalXpFor(0, 0f) == 0 && IkarisVanillaPlus.totalXpFor(10, 0f) == 160, "XP formula matches vanilla");
        System.out.println("Vanilla+ checks passed");
    }
}
''')
    vfiles = [str(x) for x in vp.rglob('*.java')]
    subprocess.run(['javac', *vfiles], cwd=vp, check=True)
    subprocess.run(['java', '-ea', 'VpRealCheck'], cwd=vp, check=True)



