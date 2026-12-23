package com.ikaris.gameplay;

import com.ikaris.core.config.IkarisConfig;
import org.bukkit.Bukkit;
import org.bukkit.ChatColor;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Statistic;
import org.bukkit.Tag;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.block.CreatureSpawner;
import org.bukkit.block.data.Bisected;
import org.bukkit.block.data.type.Door;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.entity.ArmorStand;
import org.bukkit.entity.Creeper;
import org.bukkit.entity.EnderPearl;
import org.bukkit.entity.Enderman;
import org.bukkit.GameMode;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.Fireball;
import org.bukkit.entity.ItemFrame;
import org.bukkit.entity.Player;
import org.bukkit.entity.Villager;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockExplodeEvent;
import org.bukkit.event.block.SignChangeEvent;
import org.bukkit.event.entity.CreatureSpawnEvent;
import org.bukkit.event.entity.EntityChangeBlockEvent;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityExplodeEvent;
import org.bukkit.event.entity.EntityPlaceEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.inventory.PrepareAnvilEvent;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.MerchantRecipe;
import org.bukkit.inventory.meta.BlockStateMeta;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.inventory.meta.SkullMeta;
import org.bukkit.plugin.Plugin;

/**
 * Config-driven vanilla-safe gameplay tweaks configured in ikaris/ikaris.yml.
 */
public final class IkarisGameplayManager implements Listener {

    private IkarisGameplayManager() {}

    public static void register(Plugin plugin) {
        Bukkit.getPluginManager().registerEvents(new IkarisGameplayManager(), plugin);
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onBlockBreak(BlockBreakEvent e) {
        if (!IkarisConfig.silkTouchSpawners()) return;
        if (e.getBlock().getType() != Material.SPAWNER) return;
        if (e.getPlayer().getGameMode() == GameMode.CREATIVE) return; // creative breaking must not duplicate spawners
        ItemStack hand = e.getPlayer().getInventory().getItemInMainHand();
        if (!hand.containsEnchantment(Enchantment.SILK_TOUCH)) return;
        if (!(e.getBlock().getState() instanceof CreatureSpawner spawner)) return;

        e.setDropItems(false);
        e.setExpToDrop(0);
        ItemStack drop = new ItemStack(Material.SPAWNER, 1);
        if (drop.getItemMeta() instanceof BlockStateMeta meta && meta.getBlockState() instanceof CreatureSpawner dropSpawner) {
            if (spawner.getSpawnedType() != null) {
                dropSpawner.setSpawnedType(spawner.getSpawnedType());
            }
            meta.setBlockState(dropSpawner);
            drop.setItemMeta(meta);
        }
        e.getBlock().getWorld().dropItemNaturally(e.getBlock().getLocation(), drop);
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onInteract(PlayerInteractEvent e) {
        if (e.getClickedBlock() == null) return;
        if (IkarisConfig.disableCropTrampling()
                && e.getAction() == Action.PHYSICAL
                && e.getClickedBlock().getType() == Material.FARMLAND) {
            e.setCancelled(true);
            return;
        }
        if (e.getAction() == Action.RIGHT_CLICK_BLOCK
                && Tag.BEDS.isTagged(e.getClickedBlock().getType())) {
            World.Environment env = e.getClickedBlock().getWorld().getEnvironment();
            if (IkarisConfig.disableBedExplosion()
                    && (env == World.Environment.NETHER || env == World.Environment.THE_END)) {
                e.setCancelled(true);
                return;
            }
            if (IkarisConfig.bedClickResetsPhantoms() && env == World.Environment.NORMAL) {
                e.getPlayer().setStatistic(Statistic.TIME_SINCE_REST, 0);
            }
            return;
        }
    }

    /**
     * Runs at MONITOR so the paired door is only toggled when no protection/claim plugin
     * cancelled the click (otherwise the paired door would bypass land claims).
     */
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onDoorClick(PlayerInteractEvent e) {
        if (!IkarisConfig.doubleDoorSync()
                || e.getAction() != Action.RIGHT_CLICK_BLOCK
                || e.getHand() != EquipmentSlot.HAND
                || e.getPlayer().isSneaking()
                || e.useInteractedBlock() == org.bukkit.event.Event.Result.DENY
                || e.getClickedBlock() == null) {
            return;
        }
        Block clicked = e.getClickedBlock();
        if (Tag.WOODEN_DOORS.isTagged(clicked.getType()) && clicked.getBlockData() instanceof Door door) {
            syncPairedDoor(clicked, door);
        }
    }

    private static void syncPairedDoor(Block clicked, Door clickedDoor) {
        BlockFace facing = clickedDoor.getFacing();
        BlockFace[] perp = switch (facing) {
            case NORTH, SOUTH -> new BlockFace[]{BlockFace.EAST, BlockFace.WEST};
            case EAST, WEST -> new BlockFace[]{BlockFace.NORTH, BlockFace.SOUTH};
            default -> new BlockFace[0];
        };
        boolean targetOpen = !clickedDoor.isOpen();
        for (BlockFace side : perp) {
            int nx = clicked.getX() + side.getModX();
            int nz = clicked.getZ() + side.getModZ();
            if (!clicked.getWorld().isChunkLoaded(nx >> 4, nz >> 4)) continue;
            Block neighbor = clicked.getRelative(side);
            if (neighbor.getType() != clicked.getType()) continue;
            if (!(neighbor.getBlockData() instanceof Door other)) continue;
            if (other.getFacing() == facing
                    && other.getHalf() == clickedDoor.getHalf()
                    && other.getHinge() != clickedDoor.getHinge()) {
                other.setOpen(targetOpen);
                neighbor.setBlockData(other, false);
                Block otherHalf = neighbor.getRelative(
                        other.getHalf() == Bisected.Half.TOP ? BlockFace.DOWN : BlockFace.UP);
                if (otherHalf.getType() == neighbor.getType()
                        && otherHalf.getBlockData() instanceof Door halfDoor) {
                    halfDoor.setOpen(targetOpen);
                    otherHalf.setBlockData(halfDoor, false);
                }
                break;
            }
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onPhantomSpawn(CreatureSpawnEvent e) {
        if (!IkarisConfig.disablePhantoms()) return;
        if (e.getEntityType() == EntityType.PHANTOM && e.getSpawnReason() == CreatureSpawnEvent.SpawnReason.NATURAL) {
            e.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onPrepareAnvil(PrepareAnvilEvent e) {
        if (IkarisConfig.removeAnvilRepairCap()) {
            e.getView().setMaximumRepairCost(Integer.MAX_VALUE);
        }
        if (IkarisConfig.anvilColorCodes()) {
            ItemStack result = e.getResult();
            String renameText = e.getView().getRenameText();
            if (result != null && renameText != null && renameText.indexOf('&') >= 0) {
                ItemMeta meta = result.getItemMeta();
                if (meta != null) {
                    meta.setDisplayName(ChatColor.translateAlternateColorCodes('&', renameText));
                    result.setItemMeta(meta);
                    e.setResult(result);
                }
            }
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onPearlDamage(EntityDamageByEntityEvent e) {
        if (IkarisConfig.enderPearlDamage()) return;
        if (e.getEntity() instanceof Player && e.getDamager() instanceof EnderPearl) {
            e.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onEntityExplode(EntityExplodeEvent e) {
        if (IkarisConfig.disableExplosionBlockDamage()
                || (IkarisConfig.disableCreeperGrief() && e.getEntity() instanceof Creeper)
                || (IkarisConfig.disableGhastGrief() && e.getEntity() instanceof Fireball)) {
            e.blockList().clear();
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onBlockExplode(BlockExplodeEvent e) {
        if (IkarisConfig.disableExplosionBlockDamage()) {
            e.blockList().clear();
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onEndermanGrief(EntityChangeBlockEvent e) {
        if (IkarisConfig.disableEndermanGrief() && e.getEntity() instanceof Enderman) {
            e.setCancelled(true);
            return;
        }
        // Mobs (and falling entities) trampling farmland also arrive here, not only players.
        if (IkarisConfig.disableCropTrampling()
                && e.getBlock().getType() == Material.FARMLAND
                && e.getTo() == Material.DIRT) {
            e.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onSignChange(SignChangeEvent e) {
        if (!IkarisConfig.coloredSigns()) return;
        for (int i = 0; i < 4; i++) {
            String line = e.getLine(i);
            if (line != null && line.indexOf('&') >= 0) {
                e.setLine(i, ChatColor.translateAlternateColorCodes('&', line));
            }
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onEntityInteract(PlayerInteractEntityEvent e) {
        if (IkarisConfig.invisibleItemFrames()
                && e.getRightClicked() instanceof ItemFrame frame
                && e.getPlayer().isSneaking()
                && e.getPlayer().getInventory().getItemInMainHand().getType() == Material.SHEARS) {
            frame.setVisible(!frame.isVisible());
            e.setCancelled(true);
            return;
        }
        if (e.getHand() == EquipmentSlot.HAND) {
            onVillagerInteract(e);
        }
    }

    public void onVillagerInteract(PlayerInteractEntityEvent e) {
        if (!IkarisConfig.fastVillagerRestock()) return;
        if (e.getRightClicked() instanceof Villager v) {
            for (MerchantRecipe r : v.getRecipes()) {
                r.setUses(0);
            }
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onArmorStandSpawn(EntityPlaceEvent e) {
        if (IkarisConfig.armorStandArms() && e.getEntity() instanceof ArmorStand stand) {
            stand.setArms(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onArmorStandPose(org.bukkit.event.player.PlayerInteractAtEntityEvent e) {
        if (!IkarisConfig.armorStandPoses()) return;
        if (e.getHand() != EquipmentSlot.HAND || !e.getPlayer().isSneaking()) return;
        if (!(e.getRightClicked() instanceof ArmorStand stand) || stand.isMarker()) return;
        IkarisArmorStandPoses.cyclePose(stand, e.getPlayer());
        e.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onPlayerDeath(PlayerDeathEvent e) {
        Player p = e.getEntity();
        if (IkarisConfig.deathCoordsMessage()) {
            Location loc = p.getLocation();
            World world = loc.getWorld();
            String dim = world == null ? "unknown" : switch (world.getEnvironment()) {
                case NORMAL -> "Overworld";
                case NETHER -> "Nether";
                case THE_END -> "The End";
                default -> world.getName();
            };
            p.sendMessage(ChatColor.GRAY + "Death coordinates: "
                    + ChatColor.AQUA + loc.getBlockX() + ", " + loc.getBlockY() + ", " + loc.getBlockZ()
                    + ChatColor.GRAY + " in " + ChatColor.YELLOW + dim);
        }
        if (IkarisConfig.playerHeadDrops()) {
            Player killer = p.getKiller();
            if (killer != null && !killer.equals(p)) {
                ItemStack head = new ItemStack(Material.PLAYER_HEAD, 1);
                if (head.getItemMeta() instanceof SkullMeta meta) {
                    meta.setOwningPlayer(p);
                    meta.setDisplayName(ChatColor.YELLOW + p.getName() + "'s Head");
                    head.setItemMeta(meta);
                }
                e.getDrops().add(head);
            }
        }
    }
}
