package com.ikaris.gameplay;

import org.bukkit.Bukkit;
import org.bukkit.ChatColor;
import org.bukkit.World;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityPortalEvent;
import org.bukkit.event.player.PlayerPortalEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerTeleportEvent;
import org.bukkit.plugin.Plugin;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Unified Nether & The End toggle backed directly by server.properties (allow-nether, allow-end).
 *
 * Minecraft 26.3 removed allow-nether from server.properties and Paper/Leaf keeps allow-end
 * hidden inside bukkit.yml. IkarisDimensionManager reads and maintains both keys cleanly inside
 * server.properties (preserving comments and key order) and enforces them live via portal and
 * cross-dimension teleport events with zero restart required.
 */
public final class IkarisDimensionManager implements Listener {

    private static final Logger LOGGER = LoggerFactory.getLogger(IkarisDimensionManager.class);
    public static final String KEY_NETHER = "allow-nether";
    public static final String KEY_END = "allow-end";
    private static final Path DEFAULT_PROPS = Path.of("server.properties");
    private static final Path DEFAULT_BUKKIT = Path.of("bukkit.yml");
    private static final long MESSAGE_COOLDOWN_MS = 2500L;

    private static final IkarisDimensionManager LISTENER = new IkarisDimensionManager();
    private static final Map<UUID, Long> LAST_NOTIFY_MS = new ConcurrentHashMap<>();

    private static volatile boolean allowNether = true;
    private static volatile boolean allowEnd = true;
    private static volatile boolean registered = false;

    private IkarisDimensionManager() {}

    public static void register(Plugin plugin) {
        if (registered || plugin == null) return;
        registered = true;
        Bukkit.getPluginManager().registerEvents(LISTENER, plugin);
    }

    public static boolean allowNether() { return allowNether; }
    public static boolean allowEnd() { return allowEnd; }

    public static void clear() {
        LAST_NOTIFY_MS.clear();
    }

    /** Loads and two-way syncs allow-nether and allow-end across server.properties and bukkit.yml. */
    public static void loadFromServerProperties() {
        syncFromFiles(DEFAULT_PROPS, DEFAULT_BUKKIT);
    }

    /** Path-parameterized loader (properties only) kept for tests and simple callers. */
    public static synchronized void loadFrom(Path propsFile) {
        syncFromFiles(propsFile, null);
    }

    /**
     * Two-way conflict-free sync between {@code server.properties} ({@code allow-nether},
     * {@code allow-end}) and {@code bukkit.yml} ({@code settings.allow-end}).
     * If both files exist and disagree on {@code allow-end}, the most recently modified file wins.
     */
    public static synchronized void syncFromFiles(Path propsFile, Path bukkitFile) {
        boolean propsExists = propsFile != null && Files.exists(propsFile);
        boolean bukkitExists = bukkitFile != null && Files.exists(bukkitFile);
        if (!propsExists && !bukkitExists) return;

        try {
            String propsRaw = propsExists ? Files.readString(propsFile, StandardCharsets.UTF_8) : "";
            String propsEol = propsRaw.contains("\r\n") ? "\r\n" : "\n";
            List<String> propsLines = propsRaw.isEmpty() ? new ArrayList<>() : splitLines(propsRaw);
            String propsNether = propsExists ? findProperty(propsLines, KEY_NETHER) : null;
            String propsEnd = propsExists ? findProperty(propsLines, KEY_END) : null;

            String bukkitRaw = bukkitExists ? Files.readString(bukkitFile, StandardCharsets.UTF_8) : "";
            String bukkitEol = bukkitRaw.contains("\r\n") ? "\r\n" : "\n";
            List<String> bukkitLines = bukkitRaw.isEmpty() ? new ArrayList<>() : splitLines(bukkitRaw);
            String bukkitEnd = bukkitExists ? findBukkitSetting(bukkitLines, KEY_END) : null;

            boolean propsChanged = false;
            boolean bukkitChanged = false;

            // 1. Nether (lives in server.properties)
            if (propsExists && propsNether == null) {
                propsNether = "true";
                propsLines.add(KEY_NETHER + "=true");
                propsChanged = true;
            }
            if (propsNether != null) {
                allowNether = parseEnabled(propsNether);
            }

            // 2. The End (two-way synced between server.properties allow-end and bukkit.yml settings.allow-end)
            boolean resolvedEnd = true;
            if (propsEnd != null && bukkitEnd != null) {
                boolean pVal = parseEnabled(propsEnd);
                boolean bVal = parseEnabled(bukkitEnd);
                if (pVal == bVal) {
                    resolvedEnd = pVal;
                } else {
                    long propsTime = safeMtimeMillis(propsFile);
                    long bukkitTime = safeMtimeMillis(bukkitFile);
                    if (bukkitTime > propsTime) {
                        resolvedEnd = bVal;
                        setProperty(propsLines, KEY_END, Boolean.toString(resolvedEnd));
                        propsChanged = true;
                        LOGGER.info("Synced {}={} from {} -> {}", KEY_END, resolvedEnd, bukkitFile.getFileName(), propsFile.getFileName());
                    } else {
                        resolvedEnd = pVal;
                        setBukkitSetting(bukkitLines, KEY_END, Boolean.toString(resolvedEnd));
                        bukkitChanged = true;
                        LOGGER.info("Synced settings.{}: {} from {} -> {}", KEY_END, resolvedEnd, propsFile.getFileName(), bukkitFile.getFileName());
                    }
                }
            } else if (propsEnd != null) {
                resolvedEnd = parseEnabled(propsEnd);
                if (bukkitExists) {
                    setBukkitSetting(bukkitLines, KEY_END, Boolean.toString(resolvedEnd));
                    bukkitChanged = true;
                }
            } else if (bukkitEnd != null) {
                resolvedEnd = parseEnabled(bukkitEnd);
                if (propsExists) {
                    setProperty(propsLines, KEY_END, Boolean.toString(resolvedEnd));
                    propsChanged = true;
                }
            } else {
                resolvedEnd = true;
                if (propsExists) {
                    propsLines.add(KEY_END + "=true");
                    propsChanged = true;
                }
                if (bukkitExists) {
                    setBukkitSetting(bukkitLines, KEY_END, "true");
                    bukkitChanged = true;
                }
            }
            allowEnd = resolvedEnd;

            if (propsChanged) {
                writeAtomically(propsFile, joinLines(propsLines, propsEol, propsRaw.endsWith("\n") || propsRaw.endsWith("\r\n")));
            }
            if (bukkitChanged) {
                writeAtomically(bukkitFile, joinLines(bukkitLines, bukkitEol, bukkitRaw.endsWith("\n") || bukkitRaw.endsWith("\r\n")));
            }
            if (propsChanged || bukkitChanged) {
                LOGGER.info("Dimension toggles synced ({}={}, {}={})", KEY_NETHER, allowNether, KEY_END, allowEnd);
            }
        } catch (IOException ex) {
            LOGGER.warn("Could not sync dimension toggles: {}", ex.getMessage());
        }
    }

    /** Sets allow-nether or allow-end live and persists directly to server.properties (+ bukkit.yml for End). */
    public static boolean setEnabled(World.Environment env, boolean enabled) {
        return setEnabled(DEFAULT_PROPS, DEFAULT_BUKKIT, env, enabled);
    }

    /** Path-parameterized setter (properties only) kept for tests and simple callers. */
    public static synchronized boolean setEnabled(Path propsFile, World.Environment env, boolean enabled) {
        return setEnabled(propsFile, null, env, enabled);
    }

    /** Path-parameterized setter syncing server.properties and (for THE_END) bukkit.yml atomically. */
    public static synchronized boolean setEnabled(Path propsFile, Path bukkitFile, World.Environment env, boolean enabled) {
        String key = switch (env) {
            case NETHER -> KEY_NETHER;
            case THE_END -> KEY_END;
            default -> throw new IllegalArgumentException("Only NETHER and THE_END can be toggled.");
        };
        if (env == World.Environment.NETHER) allowNether = enabled;
        else allowEnd = enabled;

        boolean ok = true;
        if (propsFile != null) {
            try {
                String raw = Files.exists(propsFile) ? Files.readString(propsFile, StandardCharsets.UTF_8) : "";
                String eol = raw.contains("\r\n") ? "\r\n" : "\n";
                List<String> lines = raw.isEmpty() ? new ArrayList<>() : splitLines(raw);
                setProperty(lines, key, Boolean.toString(enabled));
                writeAtomically(propsFile, joinLines(lines, eol, true));
            } catch (IOException ex) {
                LOGGER.warn("Could not persist {}={} to {}: {}", key, enabled, propsFile, ex.getMessage());
                ok = false;
            }
        }
        if (env == World.Environment.THE_END && bukkitFile != null && Files.exists(bukkitFile)) {
            try {
                String raw = Files.readString(bukkitFile, StandardCharsets.UTF_8);
                String eol = raw.contains("\r\n") ? "\r\n" : "\n";
                List<String> lines = raw.isEmpty() ? new ArrayList<>() : splitLines(raw);
                setBukkitSetting(lines, KEY_END, Boolean.toString(enabled));
                writeAtomically(bukkitFile, joinLines(lines, eol, raw.endsWith("\n") || raw.endsWith("\r\n") || raw.isEmpty()));
            } catch (IOException ex) {
                LOGGER.warn("Could not persist settings.{}: {} to {}: {}", KEY_END, enabled, bukkitFile, ex.getMessage());
                ok = false;
            }
        }
        return ok;
    }

    public static boolean isBlocked(World.Environment env) {
        if (env == World.Environment.NETHER) return !allowNether;
        if (env == World.Environment.THE_END) return !allowEnd;
        return false;
    }

    /** Moves all players currently inside the target dimension to the primary Overworld spawn. */
    public static int evacuateDimension(World.Environment env) {
        World overworld = findWorld(World.Environment.NORMAL);
        if (overworld == null) return 0;
        String label = displayName(env);
        int moved = 0;
        for (Player p : Bukkit.getOnlinePlayers()) {
            if (p != null && p.isOnline() && p.getWorld() != null && p.getWorld().getEnvironment() == env) {
                p.teleport(overworld.getSpawnLocation());
                p.sendMessage(ChatColor.YELLOW + label + " was disabled — you were moved safely to spawn.");
                moved++;
            }
        }
        return moved;
    }

    public static int countPlayersIn(World.Environment env) {
        int count = 0;
        for (Player p : Bukkit.getOnlinePlayers()) {
            if (p != null && p.isOnline() && p.getWorld() != null && p.getWorld().getEnvironment() == env) {
                count++;
            }
        }
        return count;
    }

    public static boolean isWorldLoaded(World.Environment env) {
        return findWorld(env) != null;
    }

    public static void handleCommand(CommandSender sender, String[] args) {
        if (args.length < 2 || "status".equalsIgnoreCase(args[1])) {
            sendStatus(sender);
            return;
        }
        String dimArg = args[1].toLowerCase(Locale.ROOT);
        World.Environment env = switch (dimArg) {
            case "nether" -> World.Environment.NETHER;
            case "end", "the_end", "the-end" -> World.Environment.THE_END;
            default -> null;
        };
        if (env == null) {
            sender.sendMessage(ChatColor.YELLOW + "Usage: /ikaris dimension [status | nether <on|off|evacuate> | end <on|off|evacuate>]");
            return;
        }
        String label = displayName(env);
        if (args.length < 3) {
            boolean enabled = env == World.Environment.NETHER ? allowNether : allowEnd;
            sender.sendMessage(ChatColor.AQUA + label + ": " + (enabled ? ChatColor.GREEN + "ON" : ChatColor.RED + "OFF")
                    + ChatColor.GRAY + " (server.properties: " + (env == World.Environment.NETHER ? KEY_NETHER : KEY_END) + "=" + enabled + ")");
            return;
        }
        String action = args[2].toLowerCase(Locale.ROOT);
        if ("evacuate".equals(action)) {
            int moved = evacuateDimension(env);
            sender.sendMessage(ChatColor.GREEN + "Moved " + moved + " player(s) from " + label + " to spawn.");
            return;
        }
        Boolean next = switch (action) {
            case "on", "true", "enable", "enabled" -> Boolean.TRUE;
            case "off", "false", "disable", "disabled" -> Boolean.FALSE;
            default -> null;
        };
        if (next == null) {
            sender.sendMessage(ChatColor.YELLOW + "Usage: /ikaris dimension " + dimArg + " <on|off|evacuate>");
            return;
        }
        boolean saved = setEnabled(env, next);
        String key = env == World.Environment.NETHER ? KEY_NETHER : KEY_END;
        String where = env == World.Environment.THE_END
                ? "server.properties + bukkit.yml: " + key + "=" + next
                : "server.properties: " + key + "=" + next;
        sender.sendMessage((next ? ChatColor.GREEN : ChatColor.RED) + label + " is now " + (next ? "ON" : "OFF")
                + ChatColor.GRAY + (saved ? " (synced to " + where + ")." : " (active live, failed writing config file)."));
        if (!next) {
            int inside = countPlayersIn(env);
            if (inside > 0) {
                sender.sendMessage(ChatColor.YELLOW + "" + inside + " player(s) are still inside " + label
                        + ". Run /ikaris dimension " + (env == World.Environment.NETHER ? "nether" : "end") + " evacuate to move them to spawn.");
            }
        } else if (env == World.Environment.THE_END && !isWorldLoaded(World.Environment.THE_END)) {
            sender.sendMessage(ChatColor.YELLOW + "Note: The End world is not loaded right now — restart once to load it (server.properties and bukkit.yml are already set to true).");
        }
    }

    private static void sendStatus(CommandSender sender) {
        sender.sendMessage(ChatColor.AQUA + "=== IkarisMC Dimensions (server.properties <-> bukkit.yml) ===");
        sender.sendMessage(ChatColor.GRAY + "Nether (server.properties " + KEY_NETHER + "): "
                + (allowNether ? ChatColor.GREEN + "ON" : ChatColor.RED + "OFF")
                + ChatColor.GRAY + " | Loaded: " + (isWorldLoaded(World.Environment.NETHER) ? "yes" : "no")
                + " | Players: " + countPlayersIn(World.Environment.NETHER));
        sender.sendMessage(ChatColor.GRAY + "The End (server.properties + bukkit.yml " + KEY_END + "): "
                + (allowEnd ? ChatColor.GREEN + "ON" : ChatColor.RED + "OFF")
                + ChatColor.GRAY + " | Loaded: " + (isWorldLoaded(World.Environment.THE_END) ? "yes" : "no")
                + " | Players: " + countPlayersIn(World.Environment.THE_END));
        sender.sendMessage(ChatColor.DARK_GRAY + "Toggle live: /ikaris dimension <nether|end> <on|off|evacuate>");
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onPlayerPortal(PlayerPortalEvent event) {
        if (event.getTo() == null || event.getTo().getWorld() == null) return;
        World.Environment dest = event.getTo().getWorld().getEnvironment();
        if (isBlocked(dest)) {
            event.setCancelled(true);
            notifyBlocked(event.getPlayer(), dest);
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onEntityPortal(EntityPortalEvent event) {
        if (event.getTo() == null || event.getTo().getWorld() == null) return;
        if (isBlocked(event.getTo().getWorld().getEnvironment())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onPlayerTeleport(PlayerTeleportEvent event) {
        if (event.getTo() == null || event.getTo().getWorld() == null) return;
        World.Environment dest = event.getTo().getWorld().getEnvironment();
        World.Environment from = event.getFrom() != null && event.getFrom().getWorld() != null
                ? event.getFrom().getWorld().getEnvironment()
                : null;
        // Allow players already inside a disabled dimension to move around or leave freely.
        if (dest != from && isBlocked(dest)) {
            event.setCancelled(true);
            notifyBlocked(event.getPlayer(), dest);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onQuit(PlayerQuitEvent event) {
        LAST_NOTIFY_MS.remove(event.getPlayer().getUniqueId());
    }

    private static void notifyBlocked(Player player, World.Environment env) {
        if (player == null) return;
        long now = System.currentTimeMillis();
        Long last = LAST_NOTIFY_MS.get(player.getUniqueId());
        if (last != null && (now - last) < MESSAGE_COOLDOWN_MS) return;
        LAST_NOTIFY_MS.put(player.getUniqueId(), now);
        player.sendMessage(ChatColor.RED + displayName(env) + " is currently disabled on this server.");
    }

    private static World findWorld(World.Environment env) {
        for (World w : Bukkit.getWorlds()) {
            if (w != null && w.getEnvironment() == env) return w;
        }
        return null;
    }

    private static String displayName(World.Environment env) {
        return switch (env) {
            case NETHER -> "The Nether";
            case THE_END -> "The End";
            default -> "Overworld";
        };
    }

    private static boolean parseEnabled(String value) {
        return !"false".equalsIgnoreCase(value == null ? "" : value.trim());
    }

    private static List<String> splitLines(String raw) {
        String normalized = raw.replace("\r\n", "\n");
        if (normalized.endsWith("\n")) normalized = normalized.substring(0, normalized.length() - 1);
        List<String> out = new ArrayList<>();
        if (normalized.isEmpty()) return out;
        int start = 0;
        int idx;
        while ((idx = normalized.indexOf('\n', start)) >= 0) {
            out.add(normalized.substring(start, idx));
            start = idx + 1;
        }
        out.add(normalized.substring(start));
        return out;
    }

    private static String joinLines(List<String> lines, String eol, boolean trailingNewline) {
        if (lines.isEmpty()) return "";
        return String.join(eol, lines) + (trailingNewline ? eol : "");
    }

    private static String findProperty(List<String> lines, String key) {
        for (String line : lines) {
            String trimmed = line.trim();
            if (trimmed.isEmpty() || trimmed.startsWith("#") || trimmed.startsWith("!")) continue;
            int eq = trimmed.indexOf('=');
            if (eq > 0 && trimmed.substring(0, eq).trim().equals(key)) {
                return trimmed.substring(eq + 1).trim();
            }
        }
        return null;
    }

    private static void setProperty(List<String> lines, String key, String value) {
        for (int i = 0; i < lines.size(); i++) {
            String trimmed = lines.get(i).trim();
            if (trimmed.isEmpty() || trimmed.startsWith("#") || trimmed.startsWith("!")) continue;
            int eq = trimmed.indexOf('=');
            if (eq > 0 && trimmed.substring(0, eq).trim().equals(key)) {
                lines.set(i, key + "=" + value);
                return;
            }
        }
        lines.add(key + "=" + value);
    }

    private static String findBukkitSetting(List<String> lines, String key) {
        boolean inSettings = false;
        for (String line : lines) {
            if (line.trim().isEmpty() || line.trim().startsWith("#")) continue;
            int indent = leadingSpaces(line);
            if (indent == 0) {
                inSettings = line.trim().equals("settings:") || line.trim().startsWith("settings: ");
                continue;
            }
            if (!inSettings) continue;
            String trimmed = line.trim();
            int colon = trimmed.indexOf(':');
            if (colon > 0 && trimmed.substring(0, colon).trim().equals(key)) {
                String val = trimmed.substring(colon + 1);
                int comment = val.indexOf('#');
                if (comment >= 0) val = val.substring(0, comment);
                return val.trim();
            }
        }
        return null;
    }

    private static void setBukkitSetting(List<String> lines, String key, String value) {
        int settingsLine = -1;
        String childIndent = "  ";
        boolean inSettings = false;
        for (int i = 0; i < lines.size(); i++) {
            String line = lines.get(i);
            String trimmed = line.trim();
            if (trimmed.isEmpty() || trimmed.startsWith("#")) continue;
            int indent = leadingSpaces(line);
            if (indent == 0) {
                if (trimmed.equals("settings:") || trimmed.startsWith("settings: ")) {
                    settingsLine = i;
                    inSettings = true;
                } else {
                    inSettings = false;
                }
                continue;
            }
            if (!inSettings) continue;
            childIndent = line.substring(0, indent);
            int colon = trimmed.indexOf(':');
            if (colon > 0 && trimmed.substring(0, colon).trim().equals(key)) {
                int rawColon = line.indexOf(':');
                String after = line.substring(rawColon + 1);
                int comment = after.indexOf('#');
                String suffix = comment >= 0 ? " " + after.substring(comment).trim() : "";
                lines.set(i, line.substring(0, rawColon + 1) + " " + value + suffix);
                return;
            }
        }
        if (settingsLine >= 0) {
            lines.add(settingsLine + 1, childIndent + key + ": " + value);
        } else {
            lines.add("settings:");
            lines.add("  " + key + ": " + value);
        }
    }

    private static int leadingSpaces(String s) {
        int i = 0;
        while (i < s.length() && (s.charAt(i) == ' ' || s.charAt(i) == '\t')) i++;
        return i;
    }

    private static long safeMtimeMillis(Path file) {
        try {
            return Files.getLastModifiedTime(file).toMillis();
        } catch (IOException ex) {
            return 0L;
        }
    }

    private static void writeAtomically(Path target, String content) throws IOException {
        Path tmp = target.resolveSibling(target.getFileName() + ".tmp");
        Files.writeString(tmp, content, StandardCharsets.UTF_8);
        try {
            Files.move(tmp, target, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (IOException ex) {
            Files.move(tmp, target, StandardCopyOption.REPLACE_EXISTING);
        }
    }
}
