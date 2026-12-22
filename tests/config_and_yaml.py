from pathlib import Path
import re
import subprocess
from tempfile import TemporaryDirectory

# 1. Verify IkarisConfig.java SECTION_ORDER is strictly A-Z (with experimental-unsafe last)
#    and every section has a comment banner heading.
root = Path(__file__).resolve().parents[1]
cfg_src = (root / 'ikaris-server/src/main/java/com/ikaris/core/config/IkarisConfig.java').read_text(encoding='utf-8')
bridge_src = (root / 'ikaris-server/src/main/java/com/ikaris/core/config/IkarisLeafBridge.java').read_text(encoding='utf-8')

m = re.search(r'SECTION_ORDER\s*=\s*List\.of\((.*?)\);', cfg_src, re.S)
assert m, 'SECTION_ORDER not found in IkarisConfig.java'
sections = re.findall(r'"([^"]+)"', m.group(1))
assert sections[-1] == 'experimental-unsafe', f'experimental-unsafe must be last: {sections}'
normal_sections = sections[:-1]
assert normal_sections == sorted(normal_sections), f'Sections are not A-Z: {normal_sections}'
for sec in sections:
    assert f'cfg.setComments("{sec}",' in cfg_src, f'Missing banner comment for section: {sec}'

# 2. Verify docs organization (no stray LOW-END-GUIDE.md at root, docs index exists)
assert not (root / 'LOW-END-GUIDE.md').exists(), 'LOW-END-GUIDE.md should live in docs/'
assert (root / 'docs/LOW-END-GUIDE.md').is_file(), 'docs/LOW-END-GUIDE.md missing'
assert (root / 'docs/README.md').is_file(), 'docs/README.md missing'
assert (root / 'docs/CONFIG-AND-YAML-GUIDE.md').is_file(), 'docs/CONFIG-AND-YAML-GUIDE.md missing'
assert (root / 'docs/MULTITHREADING-AND-PERFORMANCE.md').is_file(), 'docs/MULTITHREADING-AND-PERFORMANCE.md missing'

# 3. Compile & exercise real IkarisLeafBridge discovery, alias mapping, and exclusions.
with TemporaryDirectory() as d:
    p = Path(d)
    for sub in [
        'com/ikaris/core/config', 'com/ikaris/core/concurrent',
        'org/bukkit/configuration/file', 'org/slf4j'
    ]:
        (p / sub).mkdir(parents=True, exist_ok=True)

    (p / 'org/slf4j/Logger.java').write_text('package org.slf4j; public interface Logger { void info(String s,Object...a); void warn(String s,Object...a); }')
    (p / 'org/slf4j/LoggerFactory.java').write_text('package org.slf4j; public final class LoggerFactory { public static Logger getLogger(Class<?> c){ return new Logger(){ public void info(String s,Object...a){} public void warn(String s,Object...a){} }; } }')
    (p / 'org/bukkit/configuration/ConfigurationSection.java').write_text('''
package org.bukkit.configuration;
import java.util.*;
public interface ConfigurationSection {
    Map<String, Object> getValues(boolean deep);
    ConfigurationSection getConfigurationSection(String path);
}
''')
    (p / 'org/bukkit/configuration/file/YamlConfiguration.java').write_text('''
package org.bukkit.configuration.file;
import java.io.*;
import java.util.*;
import org.bukkit.configuration.ConfigurationSection;
public class YamlConfiguration implements ConfigurationSection {
    private final Map<String, Object> data = new TreeMap<>();
    public static YamlConfiguration loadConfiguration(File f) { return new YamlConfiguration(); }
    public Map<String, Object> getValues(boolean deep) { return data; }
    public ConfigurationSection getConfigurationSection(String path) { return null; }
    public boolean contains(String path) { return data.containsKey(path); }
    public Object get(String path) { return data.get(path); }
    public void set(String path, Object val) { data.put(path, val); }
    public void save(File f) throws IOException {}
}
''')
    (p / 'com/ikaris/core/concurrent/IkarisCpuBudgetManager.java').write_text('package com.ikaris.core.concurrent; public final class IkarisCpuBudgetManager { public static int leafPathfindingThreads(){ return 0; } }')
    (p / 'com/ikaris/core/config/IkarisConfig.java').write_text('''
package com.ikaris.core.config;
import org.bukkit.configuration.file.YamlConfiguration;
public final class IkarisConfig {
    public static YamlConfiguration rawConfig(){ return new YamlConfiguration(); }
    public static void load(){}
    public static boolean simdMapRendering(){ return true; }
    public static boolean asyncMobSpawning(){ return true; }
    public static boolean asyncPathfinding(){ return true; }
    public static boolean asyncPlayerSave(){ return true; }
    public static boolean biomeLightCache(){ return true; }
    public static boolean dabEnabled(){ return true; }
    public static boolean experimentalParallelWorldTicking(){ return false; }
    public static boolean experimentalOptimizeNonFlushPackets(){ return false; }
    public static boolean experimentalUnsafeWorldgenRng(){ return false; }
}
''')
    (p / 'com/ikaris/core/config/IkarisLeafBridge.java').write_text(bridge_src, encoding='utf-8')
    (p / 'com/ikaris/core/config/Check.java').write_text('''
package com.ikaris.core.config;
import java.nio.file.*;
import java.util.*;

public class Check {
    static void ok(boolean c, String m) { if (!c) throw new AssertionError(m); }

    public static void main(String[] args) throws Exception {
        Path root = Files.createTempDirectory("ikaris-yaml-test");
        Files.writeString(root.resolve("bukkit.yml"), "settings: {}\\n");
        Files.writeString(root.resolve("commands.yml"), "aliases: {}\\n");
        Files.writeString(root.resolve("help.yml"), "ignore-plugins: []\\n");
        Files.writeString(root.resolve("permissions.yml"), "{}\\n");
        Files.writeString(root.resolve("spigot.yml"), "settings: {}\\n");
        Files.writeString(root.resolve("purpur.yml"), "settings: {}\\n");
        Files.writeString(root.resolve("pufferfish.yml"), "tps-catchup: true\\n");
        Files.createDirectories(root.resolve("config"));
        Files.writeString(root.resolve("config/leaf-global.yml"), "performance: {}\\n");
        Files.writeString(root.resolve("config/paper-global.yml"), "misc: {}\\n");
        Files.writeString(root.resolve("config/custom-server.yml"), "enabled: true\\n");
        Files.writeString(root.resolve("config/ignored.yml.tmp"), "bad: true\\n");
        Files.createDirectories(root.resolve("world"));
        Files.writeString(root.resolve("world/paper-world.yml"), "chunks: {}\\n");
        Files.createDirectories(root.resolve("plugins/Essentials"));
        Files.writeString(root.resolve("plugins/Essentials/config.yml"), "secret: 123\\n");

        Map<String, String> found = IkarisLeafBridge.discoverServerYamls(root);
        ok(found.containsValue("bukkit.yml"), "bukkit discovered");
        ok(found.containsValue("commands.yml"), "commands discovered");
        ok(found.containsValue("help.yml"), "help discovered");
        ok(found.containsValue("permissions.yml"), "permissions discovered");
        ok(found.containsValue("pufferfish.yml"), "pufferfish discovered");
        ok(found.containsValue("purpur.yml"), "purpur discovered");
        ok(found.containsValue("spigot.yml"), "spigot discovered");
        ok(found.containsValue("config/leaf-global.yml"), "leaf-global discovered");
        ok(found.containsValue("config/paper-global.yml"), "paper-global discovered");
        ok(found.containsValue("config/custom-server.yml"), "custom config discovered");
        ok(found.containsValue("world/paper-world.yml"), "per-world paper-world discovered");
        ok(!found.values().stream().anyMatch(v -> v.endsWith(".tmp")), ".tmp excluded");
        ok(!found.values().stream().anyMatch(v -> v.startsWith("plugins/")), "plugins/ excluded");

        List<String> keys = new ArrayList<>(found.keySet());
        List<String> sortedKeys = new ArrayList<>(keys);
        Collections.sort(sortedKeys);
        ok(keys.equals(sortedKeys), "aliases sorted A-Z");
        ok("leaf-global".equals(IkarisLeafBridge.toAlias("config/leaf-global.yml")), "clean config alias");
        ok("world-paper-world".equals(IkarisLeafBridge.toAlias("world/paper-world.yml")), "clean world alias");

        System.out.println("Config and universal YAML bridge passed");
    }
}
''')
    files = [str(f) for f in p.rglob('*.java')]
    subprocess.run(['javac', *files], cwd=p, check=True)
    subprocess.run(['java', '-ea', 'com.ikaris.core.config.Check'], cwd=p, check=True)
