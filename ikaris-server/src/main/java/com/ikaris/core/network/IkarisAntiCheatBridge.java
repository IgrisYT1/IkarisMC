package com.ikaris.core.network;

import com.ikaris.core.IkarisAuditLogger;
import com.ikaris.core.config.IkarisConfig;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.event.Event;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.plugin.Plugin;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.lang.reflect.Method;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Reflection-based AntiCheat listener for GrimAC and Vulcan.
 * Zero compile-time dependency: hooks dynamically at runtime only if GrimAC or Vulcan is installed.
 * Tags suspected players and sends async Discord webhook alerts when VL >= alerts.anticheat-min-vl.
 */
public final class IkarisAntiCheatBridge implements Listener {

    private static final Logger LOGGER = LoggerFactory.getLogger(IkarisAntiCheatBridge.class);
    private static final IkarisAntiCheatBridge LISTENER = new IkarisAntiCheatBridge();
    private static final int MAX_SUSPECTS = 4096;
    private static final Set<String> TAGGED_SUSPECTS = ConcurrentHashMap.newKeySet();
    private static final java.util.Map<String, Method> METHOD_CACHE = new ConcurrentHashMap<>();

    private IkarisAntiCheatBridge() {}

    public static void register(Plugin plugin) {
        if (plugin == null) return;
        Bukkit.getScheduler().runTask(plugin, () -> {
            hookVulcan(plugin);
            hookGrim(plugin);
        });
    }

    public static boolean isSuspect(String playerName) {
        return playerName != null && TAGGED_SUSPECTS.contains(playerName.toLowerCase(java.util.Locale.ROOT));
    }

    public static Set<String> taggedSuspects() {
        return Set.copyOf(TAGGED_SUSPECTS);
    }

    private static Class<?> loadPluginClass(String pluginName, String className) throws ClassNotFoundException {
        Plugin target = Bukkit.getPluginManager().getPlugin(pluginName);
        if (target != null) {
            try {
                return Class.forName(className, false, target.getClass().getClassLoader());
            } catch (ClassNotFoundException ignored) {
                // Fall through to server classloader.
            }
        }
        return Class.forName(className);
    }

    @SuppressWarnings("unchecked")
    private static void hookVulcan(Plugin plugin) {
        try {
            Class<? extends Event> eventClass = (Class<? extends Event>) loadPluginClass("Vulcan", "me.frep.vulcan.api.event.VulcanFlagEvent");
            Bukkit.getPluginManager().registerEvent(eventClass, LISTENER, EventPriority.MONITOR, (l, event) -> {
                if (!IkarisConfig.anticheatDiscordAlerts()) return;
                if (!IkarisConfig.discordWebhookEnabled() && IkarisConfig.anticheatDiscordWebhookUrl().isEmpty()) return;
                try {
                    Object playerObj = invoke(event, "getPlayer");
                    if (!(playerObj instanceof Player p)) return;
                    Object checkObj = invoke(event, "getCheck");
                    String checkName = checkObj != null ? String.valueOf(invoke(checkObj, "getName")) : "Unknown";
                    Object vlObj = invoke(event, "getVl");
                    int vl = (vlObj instanceof Number n) ? n.intValue() : 1;
                    handleFlag("Vulcan", p.getName(), p.getUniqueId(), checkName, vl);
                } catch (Throwable ignored) {}
            }, plugin, true);
            LOGGER.info("Hooked Vulcan AntiCheat flag alerts -> Discord.");
        } catch (ClassNotFoundException ignored) {
        } catch (Throwable t) {
            LOGGER.warn("Could not hook Vulcan AntiCheat: {}", t.getMessage());
        }
    }

    @SuppressWarnings("unchecked")
    private static void hookGrim(Plugin plugin) {
        String[] candidates = {
                "ac.grim.grimac.api.event.events.FlagEvent",
                "ac.grim.grimac.api.events.FlagEvent"
        };
        for (String clsName : candidates) {
            try {
                Class<? extends Event> eventClass = (Class<? extends Event>) loadPluginClass("GrimAC", clsName);
                Bukkit.getPluginManager().registerEvent(eventClass, LISTENER, EventPriority.MONITOR, (l, event) -> {
                    if (!IkarisConfig.anticheatDiscordAlerts()) return;
                    if (!IkarisConfig.discordWebhookEnabled() && IkarisConfig.anticheatDiscordWebhookUrl().isEmpty()) return;
                    try {
                        Object grimUser = invoke(event, "getPlayer");
                        if (grimUser == null) return;
                        String name = String.valueOf(invoke(grimUser, "getName"));
                        Object uuidObj = invoke(grimUser, "getUniqueId");
                        UUID uuid = (uuidObj instanceof UUID u) ? u : null;
                        Object checkObj = invoke(event, "getCheck");
                        String checkName = checkObj != null ? String.valueOf(invoke(checkObj, "getCheckName")) : "Unknown";
                        Object vlObj = invoke(event, "getViolations");
                        int vl = (vlObj instanceof Number n) ? (int) Math.round(n.doubleValue()) : 1;
                        handleFlag("GrimAC", name, uuid, checkName, vl);
                    } catch (Throwable ignored) {}
                }, plugin, true);
                LOGGER.info("Hooked GrimAC flag alerts -> Discord.");
                return;
            } catch (ClassNotFoundException ignored) {
            } catch (Throwable t) {
                LOGGER.warn("Could not hook GrimAC: {}", t.getMessage());
                return;
            }
        }
    }

    private static void handleFlag(String anticheat, String playerName, UUID uuid, String checkName, int vl) {
        if (playerName == null || vl < IkarisConfig.anticheatMinVl()) return;
        if (TAGGED_SUSPECTS.size() >= MAX_SUSPECTS) TAGGED_SUSPECTS.clear();
        String lower = playerName.toLowerCase(java.util.Locale.ROOT);
        TAGGED_SUSPECTS.add(lower);
        IkarisAuditLogger.logGeneral(String.format("[ANTICHEAT] %s flagged by %s (%s | VL %d) -> possible cheater",
                playerName, anticheat, checkName, vl));
        IkarisDiscordAlerts.sendWithFallback(
                IkarisConfig.anticheatDiscordWebhookUrl(),
                "anticheat:" + lower,
                "Possible Cheater Flagged (" + anticheat + ")",
                playerName + " may be cheating! Flagged by " + anticheat + " on check `" + checkName + "` (VL: " + vl + ").",
                0xEF4444
        );
    }

    private static Object invoke(Object target, String methodName) throws Exception {
        Class<?> cls = target.getClass();
        String cacheKey = cls.getName() + "#" + methodName;
        Method m = METHOD_CACHE.get(cacheKey);
        if (m == null) {
            m = cls.getMethod(methodName);
            METHOD_CACHE.putIfAbsent(cacheKey, m);
        }
        return m.invoke(target);
    }
}
