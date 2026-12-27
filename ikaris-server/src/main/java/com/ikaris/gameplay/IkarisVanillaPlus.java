package com.ikaris.gameplay;

import com.ikaris.core.IkarisServerHooks;
import com.ikaris.core.config.IkarisConfig;
import net.md_5.bungee.api.ChatMessageType;
import net.md_5.bungee.api.chat.TextComponent;
import org.bukkit.Bukkit;
import org.bukkit.ChatColor;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.block.Chest;
import org.bukkit.block.data.Ageable;
import org.bukkit.block.data.Bisected;
import org.bukkit.block.data.BlockData;
import org.bukkit.block.data.type.Leaves;
import org.bukkit.block.data.type.Slab;
import org.bukkit.block.data.type.Stairs;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.ArmorStand;
import org.bukkit.entity.Entity;
import org.bukkit.entity.ItemFrame;
import org.bukkit.entity.Player;
import org.bukkit.entity.Villager;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.entity.EntityDismountEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.player.PlayerBedEnterEvent;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerRespawnEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataContainer;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.Plugin;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Zero-plugin "Vanilla+" SMP QoL suite (all individually toggleable under gameplay.* in ikaris/ikaris.yml):
 *   - Right-click harvest &amp; auto-replant mature crops (no item duplication)
 *   - Sit on right-side-up stairs &amp; bottom slabs (plus /ikaris sit)
 *   - Lock / unlock item frames (Sneak + Right-Click with a Stick)
 *   - Leash villagers (Right-Click with a Lead)
 *   - Player-count / percentage sleep skip
 *   - Safe owner-protected death graves (expiry + optional tracking compass + /ikaris grave back)
 *   - Tree timber (Sneak + Axe break, claim-safe BlockBreakEvent check per log, max 64 logs)
 *   - Fast leaf decay (natural non-persistent leaves only, bounded queue)
 *   - XP bottling (Sneak + Right-Click Enchanting Table with a Glass Bottle -> 11 XP bottle)
 *   - Ender Chest shortcut (/ikaris ec) — lives under /ikaris so zero EssentialsX conflict
 *   - Per-world disable list (gameplay.disabled-worlds)
 *
 * Every interaction runs at HIGH with ignoreCancelled=true so claim/protection plugins stay respected.
 */
public final class IkarisVanillaPlus implements Listener {

    private static final NamespacedKey SEAT_KEY = new NamespacedKey("ikaris", "seat");
    private static final NamespacedKey GRAVE_OWNER_KEY = new NamespacedKey("ikaris", "grave_owner");
    private static final NamespacedKey GRAVE_CREATED_KEY = new NamespacedKey("ikaris", "grave_created");
    private static final int XP_BOTTLE_COST = 11;
    private static final int MAX_TIMBER_LOGS = 64;
    private static final int MAX_FAST_LEAVES = 24;

    private static final Set<Material> HARVEST_CROPS = Set.of(
            Material.WHEAT, Material.CARROTS, Material.POTATOES, Material.BEETROOTS, Material.NETHER_WART
    );

    public record GraveRef(String worldName, int x, int y, int z, long createdMs) {}

    private static final IkarisVanillaPlus LISTENER = new IkarisVanillaPlus();
    private static final Map<UUID, ArmorStand> ACTIVE_SEATS = new ConcurrentHashMap<>();
    private static final Map<UUID, GraveRef> LAST_GRAVE = new ConcurrentHashMap<>();
    private static final Set<String> TIMBER_ACTIVE = ConcurrentHashMap.newKeySet();
    private static volatile boolean registered = false;

    private IkarisVanillaPlus() {}

    public static void register(Plugin plugin) {
        if (registered || plugin == null) return;
        registered = true;
        Bukkit.getPluginManager().registerEvents(LISTENER, plugin);
    }

    /** Removes all active temporary seat entities cleanly on server shutdown. */
    public static void clear() {
        for (ArmorStand seat : ACTIVE_SEATS.values()) {
            if (seat != null && seat.isValid()) seat.remove();
        }
        ACTIVE_SEATS.clear();
        TIMBER_ACTIVE.clear();
    }

    /** Pure deterministic helper for percentage sleep checks. */
    public static boolean shouldSkipNight(int sleepingCount, int totalPlayers, int requiredPercent) {
        if (requiredPercent <= 0 || requiredPercent > 100 || totalPlayers <= 0 || sleepingCount <= 0) {
            return false;
        }
        return (sleepingCount * 100) >= (totalPlayers * requiredPercent);
    }

    /** Pure helper: returns true for materials allowed in right-click harvest. */
    public static boolean isHarvestableCrop(Material type) {
        return type != null && HARVEST_CROPS.contains(type);
    }

    /** Pure helper: seed/item consumed to replant a harvested crop without duplicating items. */
    public static Material seedFor(Material crop) {
        if (crop == null) return null;
        return switch (crop) {
            case WHEAT -> Material.WHEAT_SEEDS;
            case BEETROOTS -> Material.BEETROOT_SEEDS;
            case CARROTS -> Material.CARROT;
            case POTATOES -> Material.POTATO;
            case NETHER_WART -> Material.NETHER_WART;
            default -> null;
        };
    }

    /** Pure helper: returns true when a world name is listed in gameplay.disabled-worlds. */
    public static boolean isWorldDisabled(String worldName, List<String> disabledWorlds) {
        if (worldName == null || disabledWorlds == null || disabledWorlds.isEmpty()) return false;
        String lower = worldName.toLowerCase(Locale.ROOT);
        for (String w : disabledWorlds) {
            if (w != null && w.trim().toLowerCase(Locale.ROOT).equals(lower)) return true;
        }
        return false;
    }

    /** Pure helper: checks whether a grave has expired based on configured expire minutes (0 = never). */
    public static boolean isGraveExpired(long createdMs, long nowMs, int expireMinutes) {
        if (expireMinutes <= 0 || createdMs <= 0L) return false;
        return (nowMs - createdMs) >= (expireMinutes * 60_000L);
    }

    /** Pure helper: computes whether a material name represents a natural tree log or stem. */
    public static boolean isLogMaterial(Material mat) {
        if (mat == null) return false;
        String n = mat.name();
        return n.endsWith("_LOG") || n.endsWith("_STEM");
    }

    /** Pure helper: calculates approximate total XP points for a level + bar progress. */
    public static int totalXpFor(int level, float progress) {
        int base;
        if (level <= 16) base = level * level + 6 * level;
        else if (level <= 31) base = (int) (2.5 * level * level - 40.5 * level + 360);
        else base = (int) (4.5 * level * level - 162.5 * level + 2220);
        int toNext = level >= 30 ? 112 + (level - 30) * 9 : (level >= 15 ? 37 + (level - 15) * 5 : 7 + level * 2);
        return Math.max(0, base + Math.round(Math.max(0.0F, Math.min(1.0F, progress)) * toNext));
    }

    private static boolean enabledInWorld(World world) {
        return world != null && !isWorldDisabled(world.getName(), IkarisConfig.vanillaPlusDisabledWorlds());
    }

    /** /ikaris grave back — read-only coordinates reminder for the player's latest grave. */
    public static void handleGraveCommand(CommandSender sender) {
        if (!(sender instanceof Player player)) {
            sender.sendMessage(ChatColor.YELLOW + "Run /ikaris grave back as a player.");
            return;
        }
        GraveRef ref = LAST_GRAVE.get(player.getUniqueId());
        if (ref == null) {
            player.sendMessage(ChatColor.GRAY + "No recent death grave recorded.");
            return;
        }
        player.sendMessage(ChatColor.AQUA + "Latest grave: " + ChatColor.YELLOW
                + ref.worldName() + " (" + ref.x() + ", " + ref.y() + ", " + ref.z() + ")");
        World w = Bukkit.getWorld(ref.worldName());
        if (w != null && player.getWorld().equals(w)) {
            player.setCompassTarget(new Location(w, ref.x() + 0.5, ref.y(), ref.z() + 0.5));
        }
    }

    /** /ikaris sit — safe player sit command under /ikaris namespace (no GSit/Essentials conflict). */
    public static void handleSitCommand(CommandSender sender) {
        if (!IkarisConfig.sitOnStairs()) {
            sender.sendMessage(ChatColor.YELLOW + "Sit is disabled (set gameplay.sit-on-stairs: true).");
            return;
        }
        if (!(sender instanceof Player player)) return;
        if (!enabledInWorld(player.getWorld())) {
            player.sendMessage(ChatColor.RED + "Vanilla+ features are disabled in this world.");
            return;
        }
        if (player.isInsideVehicle()) {
            removeSeat(player.getUniqueId());
            return;
        }
        Location loc = player.getLocation();
        Block below = loc.getWorld().getBlockAt(loc.getBlockX(), loc.getBlockY() - 1, loc.getBlockZ());
        if (below.isPassable()) {
            player.sendMessage(ChatColor.YELLOW + "Stand on a solid block to sit.");
            return;
        }
        sitPlayerAt(player, loc.getWorld(), loc.getX(), loc.getY() - 0.15, loc.getZ());
    }

    /** /ikaris ec — safe Ender Chest shortcut under /ikaris namespace (no EssentialsX /ec conflict). */
    public static void handleEnderChestCommand(CommandSender sender) {
        if (!IkarisConfig.enderChestCommand()) {
            sender.sendMessage(ChatColor.YELLOW + "Ender Chest shortcut is disabled (set gameplay.ender-chest-command: true).");
            return;
        }
        if (!(sender instanceof Player player)) return;
        if (!enabledInWorld(player.getWorld())) {
            player.sendMessage(ChatColor.RED + "Vanilla+ features are disabled in this world.");
            return;
        }
        player.openInventory(player.getEnderChest());
    }

    // ---- 1. Right-click harvest & replant + 2. Sit on stairs/slabs + 6. Grave open protection + 7. XP bottling ----
    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onBlockInteract(PlayerInteractEvent e) {
        if (e.getAction() != Action.RIGHT_CLICK_BLOCK || e.getHand() != EquipmentSlot.HAND) return;
        Block block = e.getClickedBlock();
        if (block == null) return;
        Player player = e.getPlayer();
        if (!enabledInWorld(block.getWorld())) return;

        // Protect death graves from non-owners opening them (unless expired).
        if (IkarisConfig.deathGraves() && block.getType() == Material.CHEST && !canAccessGrave(player, block)) {
            e.setCancelled(true);
            sendActionBar(player, ChatColor.RED + "This grave belongs to another player.");
            return;
        }

        // XP bottling: Sneak + Right-Click Enchanting Table with a Glass Bottle (11 XP -> Bottle o' Enchanting).
        if (IkarisConfig.xpBottling()
                && player.isSneaking()
                && block.getType() == Material.ENCHANTING_TABLE) {
            ItemStack hand = player.getInventory().getItemInMainHand();
            if (hand.getType() == Material.GLASS_BOTTLE) {
                int xp = totalXpFor(player.getLevel(), player.getExp());
                if (xp < XP_BOTTLE_COST && player.getGameMode() != GameMode.CREATIVE) {
                    sendActionBar(player, ChatColor.RED + "Need at least " + XP_BOTTLE_COST + " XP to bottle.");
                    e.setCancelled(true);
                    return;
                }
                if (player.getGameMode() != GameMode.CREATIVE) {
                    player.giveExp(-XP_BOTTLE_COST);
                    hand.setAmount(Math.max(0, hand.getAmount() - 1));
                }
                ItemStack bottle = new ItemStack(Material.EXPERIENCE_BOTTLE, 1);
                Map<Integer, ItemStack> left = player.getInventory().addItem(bottle);
                if (left != null && !left.isEmpty()) {
                    block.getWorld().dropItemNaturally(player.getLocation(), bottle);
                }
                sendActionBar(player, ChatColor.GREEN + "Bottled " + XP_BOTTLE_COST + " XP!");
                e.setCancelled(true);
                return;
            }
        }

        // Right-click mature crop harvest & replant (deducts 1 seed/crop to prevent duplication).
        if (IkarisConfig.rightClickHarvest() && isHarvestableCrop(block.getType())) {
            BlockData data = block.getBlockData();
            if (data instanceof Ageable age && age.getAge() >= age.getMaximumAge()) {
                ItemStack hand = player.getInventory().getItemInMainHand();
                if (hand.getType() == Material.AIR || hand.getType().name().endsWith("_HOE")) {
                    World world = block.getWorld();
                    Location dropLoc = block.getLocation();
                    Material seedMat = seedFor(block.getType());
                    boolean consumedSeed = false;
                    for (ItemStack drop : block.getDrops(hand)) {
                        if (drop == null || drop.getAmount() <= 0) continue;
                        if (!consumedSeed && drop.getType() == seedMat) {
                            consumedSeed = true;
                            if (drop.getAmount() <= 1) continue;
                            drop.setAmount(drop.getAmount() - 1);
                        }
                        world.dropItemNaturally(dropLoc, drop);
                    }
                    age.setAge(0);
                    block.setBlockData(age, true);
                    e.setCancelled(true);
                    return;
                }
            }
        }

        // Sit on right-side-up stairs or bottom slabs (empty main hand, not sneaking, clear headroom).
        if (IkarisConfig.sitOnStairs()
                && !player.isSneaking()
                && !player.isInsideVehicle()
                && player.getInventory().getItemInMainHand().getType() == Material.AIR
                && isSittable(block)) {
            Block above = block.getRelative(BlockFace.UP);
            if (above.isPassable()) {
                sitPlayerAt(player, block.getWorld(), block.getX() + 0.5, block.getY() + 0.3, block.getZ() + 0.5);
                e.setCancelled(true);
            }
        }
    }

    private static boolean isSittable(Block block) {
        BlockData data = block.getBlockData();
        if (data instanceof Stairs stairs) return stairs.getHalf() == Bisected.Half.BOTTOM;
        if (data instanceof Slab slab) return slab.getType() == Slab.Type.BOTTOM;
        return false;
    }

    private static void sitPlayerAt(Player player, World world, double x, double y, double z) {
        removeSeat(player.getUniqueId());
        Location seatLoc = new Location(world, x, y, z);
        ArmorStand seat = world.spawn(seatLoc, ArmorStand.class, as -> {
            as.setVisible(false);
            as.setGravity(false);
            as.setMarker(true);
            as.setSmall(true);
            as.setSilent(true);
            as.getPersistentDataContainer().set(SEAT_KEY, PersistentDataType.BYTE, (byte) 1);
        });
        ACTIVE_SEATS.put(player.getUniqueId(), seat);
        seat.addPassenger(player);
    }

    private static void removeSeat(UUID playerId) {
        ArmorStand seat = ACTIVE_SEATS.remove(playerId);
        if (seat != null && seat.isValid()) seat.remove();
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onDismount(EntityDismountEvent e) {
        Entity dismounted = e.getDismounted();
        if (dismounted instanceof ArmorStand seat
                && seat.getPersistentDataContainer().has(SEAT_KEY, PersistentDataType.BYTE)) {
            if (e.getEntity() instanceof Player p) ACTIVE_SEATS.remove(p.getUniqueId());
            if (seat.isValid()) seat.remove();
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onQuit(PlayerQuitEvent e) {
        removeSeat(e.getPlayer().getUniqueId());
    }

    // ---- 3. Lock item frames (Stick) + 4. Leash villagers (Lead) ----
    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onEntityInteract(PlayerInteractEntityEvent e) {
        if (e.getHand() != EquipmentSlot.HAND) return;
        Player player = e.getPlayer();
        if (!enabledInWorld(player.getWorld())) return;
        Material held = player.getInventory().getItemInMainHand().getType();

        if (IkarisConfig.lockItemFrames()
                && e.getRightClicked() instanceof ItemFrame frame
                && player.isSneaking()
                && held == Material.STICK) {
            boolean nextLocked = !frame.isFixed();
            frame.setFixed(nextLocked);
            sendActionBar(player, nextLocked
                    ? ChatColor.YELLOW + "Item Frame: LOCKED"
                    : ChatColor.GREEN + "Item Frame: UNLOCKED");
            e.setCancelled(true);
            return;
        }

        if (IkarisConfig.leashVillagers()
                && e.getRightClicked() instanceof Villager villager
                && held == Material.LEAD
                && !villager.isLeashed()) {
            if (villager.setLeashHolder(player)) {
                if (player.getGameMode() != GameMode.CREATIVE) {
                    ItemStack lead = player.getInventory().getItemInMainHand();
                    lead.setAmount(Math.max(0, lead.getAmount() - 1));
                }
                e.setCancelled(true);
            }
        }
    }

    // ---- 5. Player-count / percentage sleep skip ----
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onBedEnter(PlayerBedEnterEvent e) {
        int pct = IkarisConfig.sleepPercentage();
        if (pct <= 0 || pct >= 100) return;
        if (e.getBedEnterResult() != PlayerBedEnterEvent.BedEnterResult.OK) return;
        Plugin plugin = IkarisServerHooks.internalPlugin();
        if (plugin == null || !plugin.isEnabled()) return;
        World world = e.getPlayer().getWorld();
        if (!enabledInWorld(world) || world.getEnvironment() != World.Environment.NORMAL) return;

        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            List<Player> players = world.getPlayers();
            if (players.isEmpty()) return;
            int sleeping = 0;
            for (Player p : players) {
                if (p != null && p.isOnline() && p.isSleeping()) sleeping++;
            }
            if (shouldSkipNight(sleeping, players.size(), pct)) {
                world.setTime(0L);
                world.setStorm(false);
                world.setThundering(false);
                for (Player p : players) {
                    if (p != null && p.isOnline()) {
                        p.sendMessage(ChatColor.YELLOW + "Enough players slept (" + sleeping + "/" + players.size() + ") — morning!");
                    }
                }
            }
        }, 20L);
    }

    // ---- 6. Safe death graves + tracking compass ----
    @EventHandler(priority = EventPriority.HIGH)
    public void onPlayerDeath(PlayerDeathEvent e) {
        Player player = e.getEntity();
        removeSeat(player.getUniqueId());
        if (!IkarisConfig.deathGraves()) return;
        Location loc = player.getLocation();
        World world = loc.getWorld();
        if (!enabledInWorld(world) || loc.getBlockY() <= world.getMinHeight()) return;
        List<ItemStack> drops = e.getDrops();
        if (drops == null || drops.isEmpty()) return;

        Block target = findSafeGraveSpot(world, loc.getBlockX(), loc.getBlockY(), loc.getBlockZ());
        if (target == null) return;

        long now = System.currentTimeMillis();
        target.setType(Material.CHEST, false);
        if (!(target.getState() instanceof Chest chest)) return;

        PersistentDataContainer pdc = chest.getPersistentDataContainer();
        pdc.set(GRAVE_OWNER_KEY, PersistentDataType.STRING, player.getUniqueId().toString());
        pdc.set(GRAVE_CREATED_KEY, PersistentDataType.LONG, now);
        chest.update(true, false);

        Inventory inv = chest.getBlockInventory();
        List<ItemStack> overflow = new ArrayList<>();
        for (ItemStack item : drops) {
            if (item == null || item.getAmount() <= 0) continue;
            Map<Integer, ItemStack> left = inv.addItem(item);
            if (left != null && !left.isEmpty()) overflow.addAll(left.values());
        }
        drops.clear();
        drops.addAll(overflow);

        LAST_GRAVE.put(player.getUniqueId(), new GraveRef(world.getName(), target.getX(), target.getY(), target.getZ(), now));
        player.sendMessage(ChatColor.AQUA + "Your items are safe in a grave chest at "
                + ChatColor.YELLOW + target.getX() + ", " + target.getY() + ", " + target.getZ()
                + ChatColor.GRAY + (overflow.isEmpty() ? " (/ikaris grave back)" : " (" + overflow.size() + " overflow stack(s) dropped)."));
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onRespawn(PlayerRespawnEvent e) {
        if (!IkarisConfig.deathGraves() || !IkarisConfig.graveCompass()) return;
        Player player = e.getPlayer();
        GraveRef ref = LAST_GRAVE.get(player.getUniqueId());
        if (ref == null) return;
        World w = Bukkit.getWorld(ref.worldName());
        if (w == null) return;
        ItemStack compass = new ItemStack(Material.COMPASS, 1);
        ItemMeta meta = compass.getItemMeta();
        if (meta != null) {
            meta.setDisplayName(ChatColor.AQUA + "Grave Compass (" + ref.x() + ", " + ref.y() + ", " + ref.z() + ")");
            compass.setItemMeta(meta);
        }
        player.setCompassTarget(new Location(w, ref.x() + 0.5, ref.y(), ref.z() + 0.5));
        player.getInventory().addItem(compass);
    }

    // ---- 6b. Grave protection + 8. Tree Timber (claim-safe) + 9. Fast Leaf Decay ----
    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onBlockBreak(BlockBreakEvent e) {
        Block block = e.getBlock();
        Player player = e.getPlayer();
        if (!enabledInWorld(block.getWorld())) return;

        if (IkarisConfig.deathGraves() && block.getType() == Material.CHEST && !canAccessGrave(player, block)) {
            e.setCancelled(true);
            sendActionBar(player, ChatColor.RED + "You cannot break another player's grave.");
            return;
        }

        Material mat = block.getType();
        if (!isLogMaterial(mat)) return;

        String key = blockKey(block);
        if (TIMBER_ACTIVE.contains(key)) return;

        if (IkarisConfig.fastLeafDecay()) {
            scheduleFastLeafDecay(block);
        }

        if (IkarisConfig.treeTimber() && player.isSneaking() && player.getGameMode() == GameMode.SURVIVAL) {
            ItemStack tool = player.getInventory().getItemInMainHand();
            if (tool.getType().name().endsWith("_AXE")) {
                fellConnectedLogsClaimSafe(player, block, mat, tool);
            }
        }
    }

    private static void fellConnectedLogsClaimSafe(Player player, Block origin, Material logType, ItemStack tool) {
        List<Block> logs = new ArrayList<>();
        Set<String> visited = new HashSet<>();
        ArrayDeque<Block> q = new ArrayDeque<>();
        visited.add(blockKey(origin));
        q.add(origin);

        while (!q.isEmpty() && logs.size() < MAX_TIMBER_LOGS) {
            Block cur = q.poll();
            for (int dy = 0; dy <= 1; dy++) {
                for (int dx = -1; dx <= 1; dx++) {
                    for (int dz = -1; dz <= 1; dz++) {
                        if (dx == 0 && dy == 0 && dz == 0) continue;
                        Block next = cur.getRelative(dx, dy, dz);
                        if (next.getType() != logType) continue;
                        String nk = blockKey(next);
                        if (visited.add(nk)) {
                            logs.add(next);
                            q.add(next);
                        }
                    }
                }
            }
        }
        if (logs.isEmpty()) return;

        for (Block log : logs) {
            String lk = blockKey(log);
            TIMBER_ACTIVE.add(lk);
            try {
                // Fire standard BlockBreakEvent so WorldGuard/GriefPrevention/Towny/CoreProtect stay respected.
                BlockBreakEvent check = new BlockBreakEvent(log, player);
                Bukkit.getPluginManager().callEvent(check);
                if (!check.isCancelled()) {
                    log.breakNaturally(tool);
                }
            } finally {
                TIMBER_ACTIVE.remove(lk);
            }
        }
    }

    private static void scheduleFastLeafDecay(Block origin) {
        Plugin plugin = IkarisServerHooks.internalPlugin();
        if (plugin == null || !plugin.isEnabled()) return;
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            int decayed = 0;
            for (int dy = -1; dy <= 3 && decayed < MAX_FAST_LEAVES; dy++) {
                for (int dx = -2; dx <= 2 && decayed < MAX_FAST_LEAVES; dx++) {
                    for (int dz = -2; dz <= 2 && decayed < MAX_FAST_LEAVES; dz++) {
                        Block b = origin.getRelative(dx, dy, dz);
                        BlockData data = b.getBlockData();
                        if (data instanceof Leaves leaves && !leaves.isPersistent() && leaves.getDistance() >= 6) {
                            b.breakNaturally();
                            decayed++;
                        }
                    }
                }
            }
        }, 12L);
    }

    private static String blockKey(Block b) {
        return b.getWorld().getName() + ":" + b.getX() + "," + b.getY() + "," + b.getZ();
    }

    private static Block findSafeGraveSpot(World world, int x, int y, int z) {
        int minY = world.getMinHeight() + 1;
        int startY = Math.max(minY, Math.min(world.getMaxHeight() - 2, y));
        for (int dy = 0; dy <= 5; dy++) {
            Block b = world.getBlockAt(x, startY + dy, z);
            if (b.getType() == Material.AIR || b.isPassable()) return b;
        }
        return null;
    }

    private static boolean canAccessGrave(Player player, Block block) {
        if (player.isOp() || player.hasPermission("ikaris.admin")) return true;
        if (!(block.getState() instanceof Chest chest)) return true;
        PersistentDataContainer pdc = chest.getPersistentDataContainer();
        String owner = pdc.get(GRAVE_OWNER_KEY, PersistentDataType.STRING);
        if (owner == null || owner.equals(player.getUniqueId().toString())) return true;
        Long created = pdc.get(GRAVE_CREATED_KEY, PersistentDataType.LONG);
        return created != null && isGraveExpired(created, System.currentTimeMillis(), IkarisConfig.graveExpireMinutes());
    }

    private static void sendActionBar(Player player, String message) {
        player.spigot().sendMessage(ChatMessageType.ACTION_BAR, new TextComponent(message));
    }
}
