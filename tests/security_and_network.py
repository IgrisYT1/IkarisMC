from pathlib import Path
import subprocess
from tempfile import TemporaryDirectory

# Exercises real helper logic in IkarisDiscordAlerts, IkarisSecurityMonitor, and IkarisNetworkManager.
root = Path(__file__).resolve().parents[1]
discord_src = (root / 'ikaris-server/src/main/java/com/ikaris/core/network/IkarisDiscordAlerts.java').read_text(encoding='utf-8')
security_src = (root / 'ikaris-server/src/main/java/com/ikaris/core/network/IkarisSecurityMonitor.java').read_text(encoding='utf-8')
net_src = (root / 'ikaris-server/src/main/java/com/ikaris/core/network/IkarisNetworkManager.java').read_text(encoding='utf-8')
lan_src = (root / 'ikaris-server/src/main/java/com/ikaris/core/network/IkarisLanBroadcaster.java').read_text(encoding='utf-8')
brand_src = (root / 'ikaris-server/src/main/java/com/ikaris/core/IkarisBrand.java').read_text(encoding='utf-8')

with TemporaryDirectory() as d:
    p = Path(d)
    for sub in [
        'com/ikaris/core/network', 'com/ikaris/core/concurrent', 'com/ikaris/core/config',
        'org/bukkit/block', 'org/bukkit/event/block', 'org/bukkit/event/entity', 'org/bukkit/event/player',
        'org/bukkit/command', 'org/bukkit/entity', 'org/bukkit/plugin', 'org/slf4j'
    ]:
        (p / sub).mkdir(parents=True, exist_ok=True)

    # Minimal stubs so the real network/security classes compile and run cleanly
    (p / 'org/slf4j/Logger.java').write_text('package org.slf4j; public interface Logger { void debug(String s,Object...a); void info(String s,Object...a); void warn(String s,Object...a); void error(String s,Object...a); }')
    (p / 'org/slf4j/LoggerFactory.java').write_text('package org.slf4j; public final class LoggerFactory { public static Logger getLogger(Class<?> c){ return new Logger(){ public void debug(String s,Object...a){} public void info(String s,Object...a){} public void warn(String s,Object...a){} public void error(String s,Object...a){} }; } }')
    (p / 'com/ikaris/core/IkarisBrand.java').write_text(brand_src)
    (p / 'com/ikaris/core/IkarisAuditLogger.java').write_text('package com.ikaris.core; public final class IkarisAuditLogger { public static void logGeneral(String s){} }')
    (p / 'com/ikaris/core/IkarisServerHooks.java').write_text('package com.ikaris.core; import org.bukkit.plugin.Plugin; public final class IkarisServerHooks { public static Plugin internalPlugin(){ return null; } }')
    (p / 'com/ikaris/core/concurrent/IkarisExecutors.java').write_text('package com.ikaris.core.concurrent; import java.util.concurrent.*; public final class IkarisExecutors { public static CompletableFuture<Void> runIo(Runnable r){ return CompletableFuture.completedFuture(null); } public static ScheduledExecutorService scheduledPool(){ return null; } }')
    (p / 'com/ikaris/core/config/IkarisConfig.java').write_text('''
package com.ikaris.core.config;
public final class IkarisConfig {
    public static boolean discordWebhookEnabled(){ return false; }
    public static String discordWebhookUrl(){ return ""; }
    public static boolean autoUpnp(){ return false; }
    public static boolean lanBroadcast(){ return false; }
    public static boolean connectionThrottlePerIp(){ return true; }
    public static int maxConnectionsPerIpPerSec(){ return 1; }
    public static boolean altAccountDiscordAlerts(){ return false; }
    public static String altAccountDiscordWebhookUrl(){ return ""; }
    public static boolean griefWarningDiscordAlerts(){ return false; }
    public static String griefWarningDiscordWebhookUrl(){ return ""; }
    public static int griefWarningMaxPlaytimeMinutes(){ return 30; }
}
''')
    (p / 'com/ikaris/core/network/IkarisAntiCheatBridge.java').write_text('package com.ikaris.core.network; public final class IkarisAntiCheatBridge { public static boolean isSuspect(String n){ return false; } }')
    (p / 'org/bukkit/BanList.java').write_text('package org.bukkit; public interface BanList<T> { enum Type { NAME, IP } boolean isBanned(String s); }')
    (p / 'org/bukkit/Bukkit.java').write_text('package org.bukkit; import org.bukkit.plugin.*; public final class Bukkit { public static boolean isPrimaryThread(){ return true; } public static int getPort(){ return 25565; } public static String getMotd(){ return "IkarisMC Test"; } public static BanList<String> getBanList(BanList.Type t){ return null; } public static PluginManager getPluginManager(){ return null; } public static BukkitScheduler getScheduler(){ return null; } }')
    (p / 'org/bukkit/plugin/Plugin.java').write_text('package org.bukkit.plugin; public interface Plugin { boolean isEnabled(); }')
    (p / 'org/bukkit/plugin/PluginManager.java').write_text('package org.bukkit.plugin; import org.bukkit.event.Listener; public interface PluginManager { void registerEvents(Listener l, Plugin p); }')
    (p / 'org/bukkit/plugin/BukkitScheduler.java').write_text('package org.bukkit.plugin; public interface BukkitScheduler { void runTask(Plugin p, Runnable r); }')
    (p / 'org/bukkit/ChatColor.java').write_text('package org.bukkit; public enum ChatColor { RED, GREEN, YELLOW, AQUA }')
    (p / 'org/bukkit/Location.java').write_text('package org.bukkit; public class Location { public World getWorld(){ return null; } public int getBlockX(){ return 0; } public int getBlockY(){ return 0; } public int getBlockZ(){ return 0; } public double distanceSquared(Location l){ return 0; } }')
    (p / 'org/bukkit/World.java').write_text('package org.bukkit; import java.util.*; import org.bukkit.entity.Player; public interface World { String getName(); List<Player> getPlayers(); }')
    (p / 'org/bukkit/Material.java').write_text('package org.bukkit; public enum Material { TNT, LAVA_BUCKET }')
    (p / 'org/bukkit/Statistic.java').write_text('package org.bukkit; public enum Statistic { PLAY_ONE_MINUTE }')
    (p / 'org/bukkit/command/CommandSender.java').write_text('package org.bukkit.command; public interface CommandSender { void sendMessage(String m); }')
    (p / 'org/bukkit/entity/EntityType.java').write_text('package org.bukkit.entity; public enum EntityType { WITHER }')
    (p / 'org/bukkit/entity/Player.java').write_text('package org.bukkit.entity; import java.net.InetSocketAddress; import java.util.UUID; import org.bukkit.*; import org.bukkit.command.CommandSender; public interface Player extends CommandSender { boolean isOnline(); boolean isOp(); boolean hasPermission(String p); int getStatistic(Statistic s); UUID getUniqueId(); String getName(); InetSocketAddress getAddress(); Location getLocation(); }')
    (p / 'org/bukkit/event/Listener.java').write_text('package org.bukkit.event; public interface Listener {}')
    (p / 'org/bukkit/event/EventPriority.java').write_text('package org.bukkit.event; public enum EventPriority { LOWEST, LOW, NORMAL, HIGH, HIGHEST, MONITOR }')
    (p / 'org/bukkit/event/EventHandler.java').write_text('package org.bukkit.event; import java.lang.annotation.*; @Retention(RetentionPolicy.RUNTIME) public @interface EventHandler { EventPriority priority() default EventPriority.NORMAL; boolean ignoreCancelled() default false; }')
    (p / 'org/bukkit/event/player/AsyncPlayerPreLoginEvent.java').write_text('package org.bukkit.event.player; import java.net.InetAddress; public class AsyncPlayerPreLoginEvent { public enum Result { ALLOWED, KICK_OTHER } public InetAddress getAddress(){ return null; } public void disallow(Result r, String m){} }')
    (p / 'org/bukkit/event/player/PlayerJoinEvent.java').write_text('package org.bukkit.event.player; import org.bukkit.entity.Player; public class PlayerJoinEvent { public Player getPlayer(){ return null; } }')
    (p / 'org/bukkit/event/player/PlayerQuitEvent.java').write_text('package org.bukkit.event.player; import org.bukkit.entity.Player; public class PlayerQuitEvent { public Player getPlayer(){ return null; } }')
    (p / 'org/bukkit/event/player/PlayerBucketEmptyEvent.java').write_text('package org.bukkit.event.player; import org.bukkit.*; import org.bukkit.block.Block; import org.bukkit.entity.Player; public class PlayerBucketEmptyEvent { public Material getBucket(){ return null; } public Player getPlayer(){ return null; } public Block getBlock(){ return null; } }')
    (p / 'org/bukkit/block/Block.java').write_text('package org.bukkit.block; import org.bukkit.*; public interface Block { Material getType(); Location getLocation(); }')
    (p / 'org/bukkit/event/block/BlockPlaceEvent.java').write_text('package org.bukkit.event.block; import org.bukkit.block.Block; import org.bukkit.entity.Player; public class BlockPlaceEvent { public Player getPlayer(){ return null; } public Block getBlockPlaced(){ return null; } }')
    (p / 'org/bukkit/event/entity/CreatureSpawnEvent.java').write_text('package org.bukkit.event.entity; import org.bukkit.Location; import org.bukkit.entity.EntityType; public class CreatureSpawnEvent { public enum SpawnReason { BUILD_WITHER } public EntityType getEntityType(){ return null; } public SpawnReason getSpawnReason(){ return null; } public Location getLocation(){ return null; } }')

    (p / 'com/ikaris/core/network/IkarisDiscordAlerts.java').write_text(discord_src)
    (p / 'com/ikaris/core/network/IkarisSecurityMonitor.java').write_text(security_src)
    (p / 'com/ikaris/core/network/IkarisNetworkManager.java').write_text(net_src)
    (p / 'com/ikaris/core/network/IkarisLanBroadcaster.java').write_text(lan_src)

    (p / 'com/ikaris/core/network/Check.java').write_text('''
package com.ikaris.core.network;
import java.net.InetAddress;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

public class Check {
    static void ok(boolean c, String m) { if (!c) throw new AssertionError(m); }

    public static void main(String[] args) throws Exception {
        // 1. Discord webhook URI validation
        ok(IkarisDiscordAlerts.parseWebhookUri("http://insecure.example/hook") == null, "reject http");
        ok(IkarisDiscordAlerts.parseWebhookUri("https://") == null, "reject empty host");
        ok(IkarisDiscordAlerts.parseWebhookUri("not a url") == null, "reject malformed url");
        ok(IkarisDiscordAlerts.parseWebhookUri("https://discord.com/api/webhooks/1/abc") != null, "accept https webhook");

        // 2. Discord payload escaping and length caps
        String longTitle = "T".repeat(400);
        String longMsg = "M".repeat(5000);
        String payload = IkarisDiscordAlerts.buildPayload(longTitle, longMsg, 0xFF0000);
        ok(payload.contains("\\"title\\":\\"" + "T".repeat(253) + "...\\""), "title truncated to 256");
        ok(payload.contains("M".repeat(4093) + "..."), "description truncated to 4096");
        String escaped = IkarisDiscordAlerts.escapeJson("a\\"b\\\\c\\nd\\te");
        ok(escaped.equals("a\\\\\\"b\\\\\\\\c\\\\nd\\\\te"), "escapeJson mismatch: " + escaped);

        // 3. Security monitor JSON serialization with IPv6 and special chars (no trailing comma bugs)
        Map<String, Set<String>> sample = new LinkedHashMap<>();
        sample.put("2001:db8::1", Set.of("Alice", "Bob"));
        sample.put("192.0.2.1", Set.of("Quote\\"Name"));
        String json = IkarisSecurityMonitor.serializeMapOfSets(sample);
        ok(json.contains("\\"2001:db8::1\\""), "IPv6 key preserved");
        ok(json.contains("Quote\\\\\\"Name"), "quote escaped in value");
        ok(!json.contains(",\\n}"), "no trailing comma");
        ok(IkarisSecurityMonitor.serializeMapOfSets(Map.of()).equals("{\\n}\\n"), "empty map valid JSON");

        // 4. SSDP LOCATION header regex (handles spaces AND tabs)
        ok("http://192.168.1.1:5000/desc.xml".equals(
                IkarisNetworkManager.extractLocationHeader("HTTP/1.1 200 OK\\r\\nLOCATION:\\thttp://192.168.1.1:5000/desc.xml\\r\\n")),
                "SSDP tab whitespace");
        ok("http://192.168.1.1:5000/desc.xml".equals(
                IkarisNetworkManager.extractLocationHeader("location:   http://192.168.1.1:5000/desc.xml\\r\\n")),
                "SSDP lowercase and multi-space");

        // 5. Rate limiter: loopback bypass, window expiry, and saturation protection without wiping
        Map<InetAddress, long[]> win = new ConcurrentHashMap<>();
        InetAddress loop = InetAddress.getByName("127.0.0.1");
        InetAddress ip1 = InetAddress.getByName("198.51.100.1");
        ok(!IkarisNetworkManager.isRateLimited(win, loop, 1, 1000L), "loopback allowed 1");
        ok(!IkarisNetworkManager.isRateLimited(win, loop, 1, 1000L), "loopback allowed 2");
        ok(!IkarisNetworkManager.isRateLimited(win, ip1, 1, 1000L), "first connection allowed");
        ok(IkarisNetworkManager.isRateLimited(win, ip1, 1, 1100L), "second within 1s throttled");
        ok(!IkarisNetworkManager.isRateLimited(win, ip1, 1, 2100L), "allowed after 1s window");

        // Saturate with 4096 distinct active IPs in same second: new burst IP must be throttled, NOT wipe table
        win.clear();
        for (int i = 0; i < 4096; i++) {
            InetAddress attacker = InetAddress.getByAddress(new byte[]{10, 0, (byte)(i >> 8), (byte)(i & 0xFF)});
            IkarisNetworkManager.isRateLimited(win, attacker, 1, 5000L);
        }
        InetAddress burst = InetAddress.getByName("203.0.113.99");
        ok(IkarisNetworkManager.isRateLimited(win, burst, 1, 5100L), "burst IP throttled when table saturated");
        ok(win.size() == 4096, "existing active IP windows NOT wiped");
        // Once old entries expire, new IP succeeds and stale entries are pruned
        ok(!IkarisNetworkManager.isRateLimited(win, burst, 1, 6200L), "allowed once old windows expire");
        ok(win.size() == 1, "expired entries pruned cleanly");

        // 6. Local hosting: LAN broadcast packet format & sanitization
        ok("[MOTD]My Server[/MOTD][AD]25565[/AD]".equals(IkarisLanBroadcaster.formatPacket("My Server", 25565)), "LAN packet format");
        ok("[MOTD]Clean[/MOTD][AD]25566[/AD]".equals(IkarisLanBroadcaster.formatPacket("[MOTD]Clean[/MOTD]\\n", 25566)), "LAN strips tags and newlines");
        ok("[MOTD]IkarisMC Server[/MOTD][AD]25565[/AD]".equals(IkarisLanBroadcaster.formatPacket("  ", 25565)), "LAN fallback MOTD");

        // 7. CGNAT / private WAN IP detection
        ok(IkarisNetworkManager.isCgnatOrPrivateIp("100.64.12.34"), "RFC 6598 CGNAT detected");
        ok(IkarisNetworkManager.isCgnatOrPrivateIp("100.127.255.1"), "RFC 6598 top bound");
        ok(!IkarisNetworkManager.isCgnatOrPrivateIp("100.128.0.1"), "public 100.128 not CGNAT");
        ok(IkarisNetworkManager.isCgnatOrPrivateIp("192.168.1.1"), "private 192.168 detected");
        ok(IkarisNetworkManager.isCgnatOrPrivateIp("10.0.0.1"), "private 10.x detected");
        ok(IkarisNetworkManager.isCgnatOrPrivateIp("172.20.5.5"), "private 172.16-31 detected");
        ok(!IkarisNetworkManager.isCgnatOrPrivateIp("49.36.120.44"), "public IP not CGNAT");

        // 8. UPnP IGDv2 controlURL preference
        String igdXml = "<service><serviceType>urn:schemas-upnp-org:service:WANIPConnection:1</serviceType><controlURL>/ctl1</controlURL></service>"
                + "<service><serviceType>urn:schemas-upnp-org:service:WANIPConnection:2</serviceType><controlURL>/ctl2</controlURL></service>";
        String[] parsed = IkarisNetworkManager.parseControlUrl("http://192.168.1.1:5000/desc.xml", igdXml);
        ok(parsed != null && parsed[0].equals("http://192.168.1.1:5000/ctl2") && parsed[1].endsWith(":2"), "prefers IGDv2 WANIPConnection:2");

        System.out.println("Security and network passed");
    }
}
''')
    files = [str(f) for f in p.rglob('*.java')]
    subprocess.run(['javac', *files], cwd=p, check=True)
    subprocess.run(['java', '-ea', 'com.ikaris.core.network.Check'], cwd=p, check=True)
