package com.ikaris.gameplay;

import com.ikaris.core.config.IkarisConfig;
import net.md_5.bungee.api.ChatMessageType;
import net.md_5.bungee.api.chat.TextComponent;
import org.bukkit.ChatColor;
import org.bukkit.NamespacedKey;
import org.bukkit.entity.ArmorStand;
import org.bukkit.entity.Player;
import org.bukkit.persistence.PersistentDataContainer;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.util.EulerAngle;

/**
 * Bedrock-style posable armor stands (13 official pose presets).
 *
 * Sneak + Right-Click an armor stand (with main hand) to cycle through all 13 Bedrock Edition
 * poses: Default, None, Solemn, Athena, Brandish, Honor, Entertain, Salute, Hero, Riposte,
 * Zombie, Can-Can A, Can-Can B. The active pose index is saved in the stand's
 * PersistentDataContainer so poses persist across restarts and chunk unloads.
 */
public final class IkarisArmorStandPoses {

    public record Pose(
            String name,
            EulerAngle head,
            EulerAngle body,
            EulerAngle leftArm,
            EulerAngle rightArm,
            EulerAngle leftLeg,
            EulerAngle rightLeg
    ) {}

    private static final NamespacedKey POSE_KEY = new NamespacedKey("ikaris", "armor_stand_pose");

    private static EulerAngle deg(double x, double y, double z) {
        return new EulerAngle(Math.toRadians(x), Math.toRadians(y), Math.toRadians(z));
    }

    /** Exact 13 Bedrock Edition armor stand poses in official cycle order (0..12). */
    public static final Pose[] POSES = {
        new Pose("Default",   deg(0, 0, 0),      deg(0, 0, 0),    deg(-10, 0, -10),   deg(-15, 0, 10),     deg(-1, 0, -1),    deg(1, 0, 1)),
        new Pose("None",      deg(0, 0, 0),      deg(0, 0, 0),    deg(0, 0, 0),       deg(0, 0, 0),        deg(0, 0, 0),      deg(0, 0, 0)),
        new Pose("Solemn",    deg(15, 0, 0),     deg(0, 0, 2),    deg(-30, 15, 15),   deg(-60, -20, -10),  deg(-1, 0, -1),    deg(1, 0, 1)),
        new Pose("Athena",    deg(-5, 18, 0),    deg(0, 0, 2),    deg(10, 0, -5),     deg(-60, 20, -10),   deg(-3, -3, -3),   deg(3, 3, 3)),
        new Pose("Brandish",  deg(-15, 0, 0),    deg(0, 0, -2),   deg(20, 0, -10),    deg(-110, 50, 0),    deg(5, -3, -3),    deg(-5, 3, 3)),
        new Pose("Honor",     deg(-15, 0, 0),    deg(0, 0, 0),    deg(-110, 35, 0),   deg(-110, -35, 0),   deg(5, -3, -3),    deg(-5, 3, 3)),
        new Pose("Entertain", deg(-15, 0, 0),    deg(0, 0, 0),    deg(-110, -35, 0),  deg(-110, 35, 0),    deg(5, -3, -3),    deg(-5, 3, 3)),
        new Pose("Salute",    deg(0, 0, 0),      deg(0, 0, 0),    deg(10, 0, -5),     deg(-70, -40, 0),    deg(-1, 0, -1),    deg(1, 0, 1)),
        new Pose("Hero",      deg(-4, 67, 0),    deg(0, 8, 0),    deg(16, 32, -8),    deg(-99, 63, 0),     deg(0, -75, -8),   deg(4, 63, 8)),
        new Pose("Riposte",   deg(16, 20, 0),    deg(0, 0, 0),    deg(4, 8, 237),     deg(246, 0, 89),     deg(-14, -18, -16), deg(8, 20, 4)),
        new Pose("Zombie",    deg(-10, 0, -5),   deg(0, 0, 0),    deg(-105, 0, 0),    deg(-100, 0, 0),     deg(7, 0, 0),      deg(-46, 0, 0)),
        new Pose("Can-Can A", deg(-5, 18, 0),    deg(0, 22, 0),   deg(8, 0, -114),    deg(0, 84, 111),     deg(-111, 55, 0),  deg(0, 23, -13)),
        new Pose("Can-Can B", deg(-10, -20, 0),  deg(0, -18, 0),  deg(0, 0, -112),    deg(8, 90, 111),     deg(0, 0, 13),     deg(-119, -42, 0))
    };

    private IkarisArmorStandPoses() {}

    /** Pure wraparound helper used at runtime and by unit tests. */
    public static int nextPoseIndex(int current) {
        if (current < 0 || current >= POSES.length) return 1;
        return (current + 1) % POSES.length;
    }

    /** Cycles an armor stand to its next Bedrock pose, persists the index, and notifies the player. */
    public static Pose cyclePose(ArmorStand stand, Player player) {
        if (stand == null) return null;
        if (IkarisConfig.armorStandArms()) {
            stand.setArms(true);
        }
        PersistentDataContainer pdc = stand.getPersistentDataContainer();
        Integer stored = pdc.get(POSE_KEY, PersistentDataType.INTEGER);
        int next = nextPoseIndex(stored == null ? 0 : stored);
        pdc.set(POSE_KEY, PersistentDataType.INTEGER, next);
        Pose pose = applyPose(stand, next);
        if (player != null && pose != null) {
            player.spigot().sendMessage(ChatMessageType.ACTION_BAR,
                    new TextComponent(ChatColor.AQUA + "Pose: " + ChatColor.WHITE + pose.name()
                            + ChatColor.GRAY + " (" + (next + 1) + "/" + POSES.length + ")"));
        }
        return pose;
    }

    /** Applies the pose at {@code index} (modulo {@link #POSES}.length). */
    public static Pose applyPose(ArmorStand stand, int index) {
        if (stand == null) return null;
        int safe = ((index % POSES.length) + POSES.length) % POSES.length;
        Pose pose = POSES[safe];
        stand.setHeadPose(pose.head());
        stand.setBodyPose(pose.body());
        stand.setLeftArmPose(pose.leftArm());
        stand.setRightArmPose(pose.rightArm());
        stand.setLeftLegPose(pose.leftLeg());
        stand.setRightLegPose(pose.rightLeg());
        return pose;
    }
}
