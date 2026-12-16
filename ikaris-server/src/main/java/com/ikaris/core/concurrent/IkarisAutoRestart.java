package com.ikaris.core.concurrent;

import com.ikaris.core.config.IkarisConfig;
import com.ikaris.core.network.IkarisDiscordAlerts;
import org.bukkit.Bukkit;
import org.bukkit.ChatColor;
import org.bukkit.World;
import org.bukkit.boss.BarColor;
import org.bukkit.boss.BarStyle;
import org.bukkit.boss.BossBar;
import org.bukkit.entity.Player;
import org.bukkit.plugin.Plugin;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Scheduled auto-restart manager with a 30-minute BossBar & chat countdown,
 * safe world/player save, and Discord notification.
 */
public final class IkarisAutoRestart {

    private static final Logger LOGGER = LoggerFactory.getLogger(IkarisAutoRestart.class);
    private static final int COUNTDOWN_SECONDS = 1800;
    private static final long BOOT_MS = System.currentTimeMillis();
    private static final Set<Integer> ANNOUNCED_MARKS = ConcurrentHashMap.newKeySet();
    private static final AtomicBoolean SHUTTING_DOWN = new AtomicBoolean(false);
    private static volatile BossBar restartBar;
    private static volatile Plugin ownerPlugin;

    private IkarisAutoRestart() {}

    public static void start(Plugin plugin) {
        ownerPlugin = plugin;
        IkarisExecutors.scheduledPool().scheduleAtFixedRate(IkarisAutoRestart::tick, 5, 1, TimeUnit.SECONDS);
    }

    private static void tick() {
        int hours = IkarisConfig.autoRestartHours();
        if (hours <= 0 || SHUTTING_DOWN.get()) {
            clearBar();
            return;
        }

        long targetMs = BOOT_MS + (hours * 3_600_000L);
        long remainingSec = Math.max(0L, (targetMs - System.currentTimeMillis()) / 1000L);

        if (remainingSec > COUNTDOWN_SECONDS) {
            clearBar();
            return;
        }

        if (remainingSec <= 0L) {
            if (SHUTTING_DOWN.compareAndSet(false, true)) {
                executeRestart();
            }
            return;
        }

        int sec = (int) remainingSec;
        if (sec == 1800 || sec == 900 || sec == 600 || sec == 300 || sec == 60 || sec == 30 || sec == 10 || sec == 5 || sec <= 3) {
            if (ANNOUNCED_MARKS.add(sec) && ownerPlugin != null && ownerPlugin.isEnabled()) {
                String msg = ChatColor.GOLD + "[IkarisMC] " + ChatColor.YELLOW
                        + "Scheduled server restart in " + ChatColor.RED + formatDuration(sec) + ChatColor.YELLOW + ".";
                Bukkit.getScheduler().runTask(ownerPlugin, () -> Bukkit.broadcastMessage(msg));
            }
        }

        updateBossBar(sec);
    }

    private static void updateBossBar(int sec) {
        if (ownerPlugin == null) return;
        Bukkit.getScheduler().runTask(ownerPlugin, () -> {
            BossBar bar = restartBar;
            if (bar == null) {
                bar = Bukkit.createBossBar("Server restarting soon", BarColor.YELLOW, BarStyle.SOLID);
                restartBar = bar;
            }
            bar.setTitle(ChatColor.YELLOW + "Server restarting in " + ChatColor.RED + formatDuration(sec));
            bar.setColor(sec <= 300 ? BarColor.RED : BarColor.YELLOW);
            bar.setProgress(Math.max(0.0, Math.min(1.0, sec / (double) COUNTDOWN_SECONDS)));
            for (Player p : Bukkit.getOnlinePlayers()) {
                if (!bar.getPlayers().contains(p)) {
                    bar.addPlayer(p);
                }
            }
        });
    }

    private static void executeRestart() {
        clearBar();
        LOGGER.info("[IkarisMC] Scheduled auto-restart triggered. Saving worlds and shutting down...");
        IkarisDiscordAlerts.send("auto-restart", "Scheduled Server Restart",
                "Server is saving worlds and restarting now.", 0x3B82F6);
        if (ownerPlugin == null) {
            Bukkit.shutdown();
            return;
        }
        Bukkit.getScheduler().runTask(ownerPlugin, () -> {
            try {
                Bukkit.savePlayers();
                for (World w : Bukkit.getWorlds()) {
                    w.save();
                }
            } catch (Throwable t) {
                LOGGER.warn("Error saving during scheduled restart: {}", t.getMessage());
            }
            Bukkit.shutdown();
        });
    }

    public static void clearBar() {
        BossBar bar = restartBar;
        if (bar != null) {
            restartBar = null;
            try {
                if (ownerPlugin != null) {
                    Bukkit.getScheduler().runTask(ownerPlugin, bar::removeAll);
                } else {
                    bar.removeAll();
                }
            } catch (Throwable ignored) {}
        }
    }

    private static String formatDuration(int totalSeconds) {
        int m = totalSeconds / 60;
        int s = totalSeconds % 60;
        if (m > 0 && s > 0) return m + "m " + s + "s";
        if (m > 0) return m + "m";
        return s + "s";
    }
}
