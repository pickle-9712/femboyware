package dev.femboyware.module.combat;

import dev.femboyware.FemboyWare;
import dev.femboyware.mixin.MinecraftClientAccessor;
import dev.femboyware.module.Category;
import dev.femboyware.module.Module;
import dev.femboyware.setting.BoolSetting;
import dev.femboyware.setting.NumberSetting;
import dev.femboyware.util.InventoryUtil;
import dev.femboyware.util.Mc;
import dev.femboyware.util.Rotation;
import dev.femboyware.util.TargetUtil;
import java.util.function.Predicate;
import net.minecraft.tags.ItemTags;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * Spear and mace together, the way the combo is played: from a few blocks out it lunges at them
 * with your Lunge spear (a jab that throws you forward), or throws a wind charge at your feet when
 * they're close; once you're in the air it has the mace out and smashes them on the way down
 * (Density for big falls, Breach against armour). On the ground in reach it jabs with the spear,
 * and an axe comes out for a raised shield. You still walk; it aims, swaps and hits.
 */
public class SpearMaceBotModule extends Module {
	private static final int PRIORITY = 70;

	private final NumberSetting range = add(new NumberSetting("Range", "How far away a target can be", 10, 4, 24, 0.5));
	private final NumberSetting reach = add(new NumberSetting("Reach", "How close they must be for a hit", 3, 2.5, 4.5, 0.1));
	private final BoolSetting lunge = add(new BoolSetting("Lunge", "Lunge at them with your Lunge spear when they're a few blocks out", true));
	private final NumberSetting lungeMin = add(new NumberSetting("Lunge Min", "Closest they can be for a lunge (closer than this just hits)", 3.5, 2, 8, 0.5));
	private final NumberSetting lungeMax = add(new NumberSetting("Lunge Max", "Furthest they can be for a lunge", 8, 3, 14, 0.5));
	private final NumberSetting lungePitch = add(new NumberSetting("Lunge Lift", "How far above them to aim the lunge, in degrees, so it carries you up for a smash", 12, 0, 40, 1));
	private final BoolSetting wind = add(new BoolSetting("Wind Charge", "When they're close, throw a wind charge at your feet to go up for a big smash", true));
	private final NumberSetting windRange = add(new NumberSetting("Wind Range", "How close they must be for the wind charge", 3.5, 1, 6, 0.5));
	private final NumberSetting minFall = add(new NumberSetting("Min Fall", "Blocks fallen before the mace comes out for a smash", 1.5, 0.5, 10, 0.5));
	private final NumberSetting densityFall = add(new NumberSetting("Density Fall", "From this fall on use a Density mace if you have one (more damage the further you fall); below it a Breach mace for armour", 6, 1, 30, 0.5));
	private final BoolSetting groundJab = add(new BoolSetting("Ground Jab", "Jab with the spear when you're both on the ground and in reach", true));
	private final BoolSetting shieldAxe = add(new BoolSetting("Shield Axe", "Switch to an axe when they hold up a shield towards you", true));
	private final NumberSetting charge = add(new NumberSetting("Charge", "How charged a ground hit must be, 1 is full", 0.9, 0.1, 1, 0.01));
	private final BoolSetting clientLook = add(new BoolSetting("Client Look", "Turn your own camera to them (off: silent, only the server sees it)", false));
	private final NumberSetting turnSpeed = add(new NumberSetting("Turn Speed", "Degrees a tick it turns at most", 60, 5, 180, 5));
	private final BoolSetting teamCheck = add(new BoolSetting("Team Check", "Leave players on your team alone", false));
	private final PopSnipe popSnipe = new PopSnipe(s -> add(s), () -> true);

	private Player target;
	/** Ticks since we last lunged or launched, so it doesn't fire again mid-air. */
	private int sinceMove = 100;
	/** A wind charge was thrown and we're waiting to leave the ground. */
	private boolean windThrown;

	public SpearMaceBotModule() {
		super("Spear Mace Bot", "Lunges with your spear, wind charges up, smashes with the mace on the way down, jabs on the ground and axes shields", Category.ATTACK);
	}

	@Override
	public String getInfo() {
		return target == null ? null : target.getName().getString();
	}

	@Override
	protected void onDisable() {
		target = null;
		windThrown = false;
	}

	@Override
	public void onTick() {
		if (nullCheck() || Mc.screen() != null) return;
		sinceMove++;
		if (popSnipe.tick(mc.player.entityInteractionRange(), teamCheck.get())) return;
		target = TargetUtil.closestPlayer(range.get(), teamCheck.get());
		if (target == null || !target.isAlive()) {
			windThrown = false;
			return;
		}
		Player me = mc.player;
		Vec3 eyes = me.getEyePosition();
		AABB box = target.getBoundingBox();
		double distance = eyes.distanceTo(closest(box, eyes));
		boolean inReach = distance <= dev.femboyware.module.utility.ReachModule.entity(reach.get());
		boolean air = !me.onGround() && !me.isInWater() && !me.onClimbable();

		// In the air: mace out, and smash once we've fallen far enough
		if (air) {
			windThrown = false;
			aim(box.getCenter());
			if (me.getDeltaMovement().y < 0 || me.fallDistance > 0) holdMace();
			if (me.fallDistance >= minFall.get() && inReach && me.getMainHandItem().is(Items.MACE)) hit();
			return;
		}

		// A wind charge was thrown: wait to be thrown up
		if (windThrown) {
			if (sinceMove > 12) windThrown = false;
			return;
		}

		// Raised shield facing us: axe
		if (shieldAxe.get() && target.isBlocking() && TargetUtil.isFacing(target, eyes) && inReach) {
			int axe = InventoryUtil.findHotbar(stack -> stack.is(ItemTags.AXES));
			if (axe >= 0) {
				aim(box.getCenter());
				if (me.getMainHandItem().is(ItemTags.AXES)) {
					if (me.getAttackStrengthScale(0.5f) >= charge.getFloat()) hit();
				} else InventoryUtil.select(axe);
				return;
			}
		}

		// Close: wind charge up for a big smash
		if (wind.get() && distance <= windRange.get() && sinceMove > 10) {
			int charge = InventoryUtil.findHotbar(stack -> stack.is(Items.WIND_CHARGE));
			if (charge >= 0 && InventoryUtil.findHotbar(stack -> stack.is(Items.MACE)) >= 0) {
				if (me.getMainHandItem().is(Items.WIND_CHARGE)) {
					if (!me.getCooldowns().isOnCooldown(me.getMainHandItem())) throwDown();
				} else InventoryUtil.select(charge);
				return;
			}
		}

		// A few blocks out: lunge at them
		if (lunge.get() && distance >= lungeMin.get() && distance <= lungeMax.get() && sinceMove > 10) {
			int spear = InventoryUtil.findHotbar(SpearMaceBotModule::isLungeSpear);
			if (spear >= 0) {
				Rotation at = Rotation.between(eyes, box.getCenter());
				Rotation up = new Rotation(at.yaw(), Mth.clamp(at.pitch() - lungePitch.getFloat(), -90, 90));
				aim(up);
				if (!me.getMainHandItem().is(ItemTags.SPEARS)) {
					InventoryUtil.select(spear);
					return;
				}
				// Wait until the server sees us facing the lunge direction
				if (FemboyWare.getRotations().isFacing(up, 15) && me.getAttackStrengthScale(0.5f) >= 0.9f) {
					((MinecraftClientAccessor) mc).femboyware$leftClick();
					sinceMove = 0;
				}
				return;
			}
		}

		// On the ground in reach: jab with the spear (or whatever you're holding)
		if (inReach && groundJab.get()) {
			aim(box.getCenter());
			int spear = InventoryUtil.findHotbar(stack -> stack.is(ItemTags.SPEARS));
			if (spear >= 0 && !me.getMainHandItem().is(ItemTags.SPEARS)) {
				InventoryUtil.select(spear);
				return;
			}
			if (me.getAttackStrengthScale(0.5f) >= charge.getFloat()) hit();
		}
	}

	private void aim(Vec3 point) {
		aim(Rotation.between(mc.player.getEyePosition(), point));
	}

	private void aim(Rotation rotation) {
		FemboyWare.getRotations().request(rotation, PRIORITY, turnSpeed.getFloat(), clientLook.get());
	}

	/** Hits the target from where the server sees us looking at them. */
	private void hit() {
		FemboyWare.getRotations().sendPacketRotation(Rotation.between(mc.player.getEyePosition(), target.getBoundingBox().getCenter()));
		mc.gameMode.attack(mc.player, target);
		mc.player.swing(InteractionHand.MAIN_HAND);
	}

	/** Straight down at our feet: the wind charge throws us up. */
	private void throwDown() {
		Player me = mc.player;
		float pitch = me.getXRot();
		me.setXRot(90);
		mc.gameMode.useItem(me, InteractionHand.MAIN_HAND);
		me.setXRot(pitch);
		windThrown = true;
		sinceMove = 0;
	}

	/** The best mace for this fall: Density for big falls, Breach for armour, any mace otherwise. */
	private void holdMace() {
		ItemStack held = mc.player.getMainHandItem();
		boolean big = mc.player.fallDistance >= densityFall.get();
		Predicate<ItemStack> best = big
			? stack -> stack.is(Items.MACE) && InventoryUtil.getEnchantmentLevel(stack, Enchantments.DENSITY) > 0
			: BreachSwap::isBreachMace;
		if (best.test(held)) return;
		int slot = InventoryUtil.findHotbar(best);
		if (slot < 0) {
			if (held.is(Items.MACE)) return;
			slot = InventoryUtil.findHotbar(stack -> stack.is(Items.MACE));
		}
		if (slot >= 0) InventoryUtil.select(slot);
	}

	private static boolean isLungeSpear(ItemStack stack) {
		return stack.is(ItemTags.SPEARS) && InventoryUtil.getEnchantmentLevel(stack, Enchantments.LUNGE) > 0;
	}

	private static Vec3 closest(AABB box, Vec3 p) {
		return new Vec3(Math.clamp(p.x, box.minX, box.maxX), Math.clamp(p.y, box.minY, box.maxY), Math.clamp(p.z, box.minZ, box.maxZ));
	}
}
