package dev.femboyware.util;

import dev.femboyware.FemboyWare;
import dev.femboyware.module.combat.AutoCrystalModule;
import dev.femboyware.util.InventoryUtil.SwitchMode;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Predicate;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientboundBlockDestructionPacket;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.boss.enderdragon.EndCrystal;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.BaseEntityBlock;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

/**
 * Keeps the blocks around you in while somebody digs at them, for Surround and Self Trap.
 *
 * <p>Once a block has been dug, an instant rebreak takes it out again the moment it's back, with no
 * warning. So while a block is under attack:
 * <ul>
 *   <li>it's placed again every server tick without waiting to hear that it's gone, which fills the gap
 *   in the same tick it opens,</li>
 *   <li>the cells round it are filled too, so there's nowhere left for a crystal to stand that the gap
 *   would let through: only the gap itself, where the dropped block is in a crystal's way,</li>
 *   <li>crystals put there ready to go are set off while the block is still in and they do little.</li>
 * </ul>
 */
public final class ShellGuard {
	private static final Minecraft mc = Minecraft.getInstance();
	/** How long a block counts as under attack after the last dig or break. */
	private static final long ALERT = 6000;
	/** A server tick, a little short so none is missed. */
	private static final long TICK = 45;
	/** How far you can hit by hand. */
	private static final double REACH = 3;
	/** What a crystal may do to you when it's set off early. */
	private static final float SAFE_DAMAGE = 5;
	/** What it would have to do with the block gone to be worth setting off. */
	private static final float DANGER = 6;

	/** Blocks dug or broken by somebody else, to when. */
	private final Map<BlockPos, Long> attacked = new ConcurrentHashMap<>();
	private final Map<BlockPos, Long> sent = new HashMap<>();
	private final Map<Integer, Long> hit = new HashMap<>();

	public void clear() {
		attacked.clear();
		sent.clear();
		hit.clear();
	}

	/** Somebody's cracks showing on a block. Called on the netty thread. */
	public void onPacket(Packet<?> packet) {
		if (!(packet instanceof ClientboundBlockDestructionPacket dig) || mc.player == null || dig.getId() == mc.player.getId()) return;
		if (dig.getProgress() >= 0 && dig.getProgress() <= 9) attacked.put(dig.getPos().immutable(), System.currentTimeMillis());
	}

	/** One of your blocks was there and now isn't. */
	public void onBroken(BlockPos pos) {
		attacked.put(pos.immutable(), System.currentTimeMillis());
	}

	public boolean underAttack(BlockPos pos) {
		Long time = attacked.get(pos);
		return time != null && System.currentTimeMillis() - time < ALERT;
	}

	/** The cells to fill round the blocks of {@code shell} that are under attack. */
	public Set<BlockPos> cover(Set<BlockPos> shell) {
		Set<BlockPos> cover = new LinkedHashSet<>();
		for (BlockPos pos : shell) {
			if (!underAttack(pos)) continue;
			for (Direction direction : Direction.values()) {
				BlockPos side = pos.relative(direction);
				if (direction == Direction.DOWN || shell.contains(side) || mc.player.getBoundingBox().intersects(new AABB(side))) continue;
				if (mc.level.getBlockState(side).canBeReplaced()) cover.add(side);
			}
		}
		return cover;
	}

	/** Every tick, for the blocks of {@code shell}: puts the ones under attack back before hearing they're gone. */
	public void hold(Set<BlockPos> shell, Predicate<ItemStack> item, SwitchMode switchMode, boolean rotate, boolean strict) {
		long now = System.currentTimeMillis();
		attacked.values().removeIf(time -> now - time > ALERT);
		hit.values().removeIf(time -> now - time > 1000);
		// Switching to the blocks would stop you eating
		if (mc.player.isUsingItem() && mc.player.getUsedItemHand() == InteractionHand.MAIN_HAND) return;
		for (BlockPos pos : shell) {
			if (!underAttack(pos) || now - sent.getOrDefault(pos, 0L) < TICK) continue;
			// Seen gone: the module itself places those
			if (mc.level.getBlockState(pos).canBeReplaced()) continue;
			BlockHitResult click = BlockUtil.getPlacement(pos, strict);
			if (click == null || opens(click.getBlockPos())) continue;
			sent.put(pos, now);
			PlaceUtil.interact(click, item, switchMode, rotate);
		}
	}

	/** Right clicking one of these opens it instead of placing. */
	private static boolean opens(BlockPos pos) {
		return mc.level.getBlockState(pos).getBlock() instanceof BaseEntityBlock;
	}

	/** Sets off crystals waiting for one of your blocks to go, while it's still there to take the blast. */
	public void clearCrystals(Set<BlockPos> shell) {
		BlockPos open = null;
		for (BlockPos pos : shell) if (underAttack(pos)) open = pos;
		if (open == null) return;
		Vec3 eyes = mc.player.getEyePosition();
		for (Entity entity : mc.level.getEntities(null, mc.player.getBoundingBox().inflate(3.5))) {
			if (!(entity instanceof EndCrystal crystal) || !crystal.isAlive() || hit.containsKey(crystal.getId())) continue;
			if (eyes.distanceTo(BlockUtil.closestPoint(crystal.getBoundingBox(), eyes)) > REACH) continue;
			if (FemboyWare.getModules().get(AutoCrystalModule.class).placedAt(crystal.blockPosition())) continue;
			if (damage(crystal.position(), null) > SAFE_DAMAGE || damage(crystal.position(), open) < DANGER) continue;
			attack(crystal);
		}
	}

	/** Takes out a crystal standing where a block of yours goes, unless it would kill you with no totem in hand. */
	public void clearGap(BlockPos pos) {
		for (Entity entity : mc.level.getEntities(null, new AABB(pos))) {
			if (!(entity instanceof EndCrystal crystal) || !crystal.isAlive() || hit.containsKey(crystal.getId())) continue;
			boolean totem = mc.player.getOffhandItem().is(Items.TOTEM_OF_UNDYING) || mc.player.getMainHandItem().is(Items.TOTEM_OF_UNDYING);
			if (!totem && damage(crystal.position(), null) >= mc.player.getHealth() + mc.player.getAbsorptionAmount() - 0.5f) continue;
			attack(crystal);
		}
	}

	private static float damage(Vec3 crystal, BlockPos open) {
		return DamageCalculator.explosionDamage(mc.player, mc.player.getBoundingBox(), crystal, DamageCalculator.CRYSTAL_POWER, false, false, null, open);
	}

	private void attack(EndCrystal crystal) {
		hit.put(crystal.getId(), System.currentTimeMillis());
		mc.gameMode.attack(mc.player, crystal);
		mc.player.swing(InteractionHand.MAIN_HAND);
	}
}
