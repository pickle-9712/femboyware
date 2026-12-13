package dev.femboyware.arch;

import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.component.DataComponents;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.ExperienceOrb;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.arrow.AbstractArrow;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.AttackRange;
import net.minecraft.world.item.component.PiercingWeapon;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

/**
 * Arch client's AttackUtils (FamilyFunction, used with permission), as written. Its hooks into Arch's
 * Speed module and attack listeners aren't here (femboyware has neither), and the rotation lock is
 * femboyware's rotation manager's job.
 */
public final class AttackUtils {
	private AttackUtils() {
	}

	public static boolean attack(Minecraft client, Entity target) {
		LocalPlayer player = client.player;
		if (player != null && client.level != null && client.gameMode != null && !player.isSpectator() && target != null && target != player && target.isAlive() && target.level() == client.level && !(target instanceof ItemEntity) && !(target instanceof ExperienceOrb)) {
			if (target instanceof AbstractArrow arrow) {
				if (!arrow.isAttackable()) {
					return false;
				}
			}
			if (!TickActions.mayAttack(target.getId())) {
				return false;
			} else if (player.getMainHandItem().has(DataComponents.PIERCING_WEAPON)) {
				return piercingAttack(client);
			} else {
				beforeInteraction(client);
				lockRotation();
				client.gameMode.attack(player, target);
				swingAttack(client);
				return true;
			}
		} else {
			return false;
		}
	}

	public static void swingAttack(Minecraft client) {
		LocalPlayer player = client.player;
		if (player != null) {
			ArchCompat.swingAttack(player);
			sendPunch(client);
		}
	}

	public static void sendPunch(Minecraft client) {
		ArchCompat.sendPunch(client);
	}

	public static void beforeInteraction(Minecraft client) {
	}

	public static void lockRotation() {
	}

	public static boolean piercingAttack(Minecraft client) {
		if (client.player != null && client.level != null && client.gameMode != null && !client.player.isSpectator()) {
			if (!TickActions.mayAttack(-1)) {
				return false;
			} else {
				ItemStack stack = client.player.getMainHandItem();
				PiercingWeapon piercing = stack.get(DataComponents.PIERCING_WEAPON);
				if (piercing == null) {
					return false;
				} else {
					ArchCompat.piercingAttack(client.gameMode, stack, piercing);
					swingAttack(client);
					return true;
				}
			}
		} else {
			return false;
		}
	}

	public static boolean isInRange(Player player, EntityHitResult hit) {
		AttackRange range = player.getMainHandItem().get(DataComponents.ATTACK_RANGE);
		return range != null ? range.isInRange(player, hit.getLocation()) : player.isWithinEntityInteractionRange(hit.getEntity(), 0.0);
	}

	public static Vec3 aimPoint(Player target, Vec3 eyes, boolean head, double inset) {
		AABB hitbox = target.getBoundingBox();
		return !head && !hitbox.contains(eyes) ? RotationUtils.nearestPoint(eyes, hitbox.deflate(hitbox.getXsize() * inset, hitbox.getYsize() * inset, hitbox.getZsize() * inset)) : target.getEyePosition();
	}
}
