package dev.femboyware.util;

import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.tags.FluidTags;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.level.block.state.BlockState;

/**
 * How fast the server digs a block with any item you carry. The game's own sum only works for what's in
 * your hand: since 1.21 Efficiency is an attribute the server hands out on its next tick after a switch,
 * so a tool held for just one packet digs without it.
 */
public final class MineSpeed {
	private static final Minecraft mc = Minecraft.getInstance();

	private MineSpeed() {
	}

	/**
	 * Share of the block broken per server tick.
	 *
	 * @param settled whether the item has been in hand for a server tick, so its Efficiency counts
	 */
	public static float perTick(BlockPos pos, ItemStack stack, boolean settled) {
		BlockState state = mc.level.getBlockState(pos);
		float hardness = state.getDestroySpeed(mc.level, pos);
		if (hardness < 0 || state.isAir()) return 0;
		if (hardness == 0) return 1;
		float speed = stack.getDestroySpeed(state);
		if (speed > 1 && settled) {
			int efficiency = InventoryUtil.getEnchantmentLevel(stack, Enchantments.EFFICIENCY);
			if (efficiency > 0) speed += efficiency * efficiency + 1;
		}
		int haste = Math.max(amplifier(mc.player.getEffect(MobEffects.HASTE)), amplifier(mc.player.getEffect(MobEffects.CONDUIT_POWER)));
		if (haste >= 0) speed *= 1 + (haste + 1) * 0.2f;
		MobEffectInstance fatigue = mc.player.getEffect(MobEffects.MINING_FATIGUE);
		if (fatigue != null) {
			speed *= switch (fatigue.getAmplifier()) {
				case 0 -> 0.3f;
				case 1 -> 0.09f;
				case 2 -> 0.0027f;
				default -> 0.00081f;
			};
		}
		speed *= (float) mc.player.getAttributeValue(Attributes.BLOCK_BREAK_SPEED);
		if (mc.player.isEyeInFluid(FluidTags.WATER)) speed *= (float) mc.player.getAttributeValue(Attributes.SUBMERGED_MINING_SPEED);
		if (!mc.player.onGround()) speed /= 5;
		boolean drops = !state.requiresCorrectToolForDrops() || stack.isCorrectToolForDrops(state);
		return speed / hardness / (drops ? 30 : 100);
	}

	/** Speed Mine's pretend Haste has no icon, and the server knows nothing of it. */
	private static int amplifier(MobEffectInstance effect) {
		return effect == null || !effect.showIcon() ? -1 : effect.getAmplifier();
	}

	/** Whether there's a pickaxe in the hotbar at all. */
	public static boolean hasPickaxe() {
		return InventoryUtil.findHotbar(stack -> stack.is(ItemTags.PICKAXES)) != -1;
	}

	/** The hotbar slot that digs {@code pos} fastest, or -1 if nothing can. */
	public static int bestSlot(BlockPos pos) {
		Inventory inventory = mc.player.getInventory();
		int best = -1;
		float fastest = 0;
		for (int slot = 0; slot < Inventory.SELECTION_SIZE; slot++) {
			float speed = perTick(pos, inventory.getItem(slot), true);
			// A tie goes to what's already in hand, which needs no switch
			if (speed > fastest || speed == fastest && speed > 0 && slot == inventory.getSelectedSlot()) {
				fastest = speed;
				best = slot;
			}
		}
		return best;
	}
}
