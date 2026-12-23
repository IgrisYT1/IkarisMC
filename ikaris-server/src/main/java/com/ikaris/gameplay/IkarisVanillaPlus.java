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
import org.bukkit.block.data.type.Slab;
import org.bukkit.block.data.type.Stairs;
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
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataContainer;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.Plugin;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Zero-plugin "Vanilla+" SMP QoL suite (all individually toggleable under gameplay.* in ikaris/ikaris.yml):
 *   - Right-click harvest &amp; auto-replant mature crops (wheat, carrots, potatoes, beetroots, nether wart)
 *   - Sit on right-side-up stairs &amp; bottom slabs (auto-cleans seat on dismount/quit/death/shutdown)
 *   - Lock / unlock item frames (Sneak + Right-Click with a Stick)
 *   - Leash villagers (Right-Click with a Lead)
 *   - Player-count / percentage sleep skip
 *   - Safe owner-protected death graves (chest at death spot, overflow stays as drops)
 *
 * Every interaction runs at HIGH with ignoreCancelled=true so claim/protection plugins stay respected.
 */
public final class IkarisVanillaPlus implements Listener {

    private static final NamespacedKey SEAT_KEY = new NamespacedKey("ikaris", "seat");
    private static final NamespacedKey GRAVE_OWNER_KEY = new NamespacedKey("ikaris", "grave_owner");
    private static final Set<Material> HARVEST_CROPS = Set.of(
            Material.WHEAT, Material.CARROTS, Material.POTATOES, Material.BEETROOTS, Material.NETHER_WART
    );

    private static final IkarisVanillaPlus LISTENER = new IkarisVanillaPlus();
    private static final Map<UUID, ArmorStand> ACTIVE_SEATS = new ConcurrentHashMap<>();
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
    }

    /** Pure deterministic helper for percentage sleep checks (used at runtime and in unit tests). */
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

    // ---- 1. Right-click harvest & replant + 2. Sit on stairs/slabs + 6. Grave open protection ----
    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onBlockInteract(PlayerInteractEvent e) {
        if (e.getAction() != Action.RIGHT_CLICK_BLOCK || e.getHand() != EquipmentSlot.HAND) return;
        Block block = e.getClickedBlock();
        if (block == null) return;
        Player player = e.getPlayer();

        // Protect death graves from non-owners opening them.
        if (IkarisConfig.deathGraves() && block.getType() == Material.CHEST && !canAccessGrave(player, block)) {
            e.setCancelled(true);
            sendActionBar(player, ChatColor.RED + "This grave belongs to another player.");
            return;
        }

        // Right-click mature crop harvest & replant.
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
                sitPlayer(player, block);
                e.setCancelled(true);
            }
        }
    }

    private static boolean isSittable(Block block) {
        BlockData data = block.getBlockData();
        if (data instanceof Stairs stairs) {
            return stairs.getHalf() == Bisected.Half.BOTTOM;
        }
        if (data instanceof Slab slab) {
            return slab.getType() == Slab.Type.BOTTOM;
        }
        return false;
    }

    private static void sitPlayer(Player player, Block block) {
        removeSeat(player.getUniqueId());
        World world = block.getWorld();
        Location seatLoc = new Location(world, block.getX() + 0.5, block.getY() + 0.3, block.getZ() + 0.5);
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
        if (seat != null && seat.isValid()) {
            seat.remove();
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onDismount(EntityDismountEvent e) {
        Entity dismounted = e.getDismounted();
        if (dismounted instanceof ArmorStand seat
                && seat.getPersistentDataContainer().has(SEAT_KEY, PersistentDataType.BYTE)) {
            if (e.getEntity() instanceof Player p) {
                ACTIVE_SEATS.remove(p.getUniqueId());
            }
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
        if (world == null || world.getEnvironment() != World.Environment.NORMAL) return;

        // Check one second later so vanilla finishes placing the player in bed.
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

    // ---- 6. Safe death graves ----
    @EventHandler(priority = EventPriority.HIGH)
    public void onPlayerDeath(PlayerDeathEvent e) {
        Player player = e.getEntity();
        removeSeat(player.getUniqueId());
        if (!IkarisConfig.deathGraves()) return;
        List<ItemStack> drops = e.getDrops();
        if (drops == null || drops.isEmpty()) return;
        Location loc = player.getLocation();
        World world = loc.getWorld();
        if (world == null || loc.getBlockY() <= world.getMinHeight()) return;

        Block target = findSafeGraveSpot(world, loc.getBlockX(), loc.getBlockY(), loc.getBlockZ());
        if (target == null) return;

        target.setType(Material.CHEST, false);
        if (!(target.getState() instanceof Chest chest)) return;

        chest.getPersistentDataContainer().set(GRAVE_OWNER_KEY, PersistentDataType.STRING, player.getUniqueId().toString());
        chest.update(true, false);

        Inventory inv = chest.getBlockInventory();
        List<ItemStack> overflow = new ArrayList<>();
        for (ItemStack item : drops) {
            if (item == null || item.getAmount() <= 0) continue;
            Map<Integer, ItemStack> left = inv.addItem(item);
            if (left != null && !left.isEmpty()) {
                overflow.addAll(left.values());
            }
        }
        drops.clear();
        drops.addAll(overflow);

        player.sendMessage(ChatColor.AQUA + "Your items are safe in a grave chest at "
                + ChatColor.YELLOW + target.getX() + ", " + target.getY() + ", " + target.getZ()
                + ChatColor.GRAY + (overflow.isEmpty() ? "." : " (" + overflow.size() + " overflow stack(s) dropped)."));
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onGraveBreak(BlockBreakEvent e) {
        if (!IkarisConfig.deathGraves()) return;
        Block block = e.getBlock();
        if (block.getType() != Material.CHEST) return;
        if (!canAccessGrave(e.getPlayer(), block)) {
            e.setCancelled(true);
            sendActionBar(e.getPlayer(), ChatColor.RED + "You cannot break another player's grave.");
        }
    }

    private static Block findSafeGraveSpot(World world, int x, int y, int z) {
        int minY = world.getMinHeight() + 1;
        int startY = Math.max(minY, Math.min(world.getMaxHeight() - 2, y));
        for (int dy = 0; dy <= 5; dy++) {
            Block b = world.getBlockAt(x, startY + dy, z);
            if (b.getType() == Material.AIR || b.isPassable()) {
                return b;
            }
        }
        return null;
    }

    private static boolean canAccessGrave(Player player, Block block) {
        if (player.isOp() || player.hasPermission("ikaris.admin")) return true;
        if (!(block.getState() instanceof Chest chest)) return true;
        PersistentDataContainer pdc = chest.getPersistentDataContainer();
        String owner = pdc.get(GRAVE_OWNER_KEY, PersistentDataType.STRING);
        return owner == null || owner.equals(player.getUniqueId().toString());
    }

    private static void sendActionBar(Player player, String message) {
        player.spigot().sendMessage(ChatMessageType.ACTION_BAR, new TextComponent(message));
    }
}
