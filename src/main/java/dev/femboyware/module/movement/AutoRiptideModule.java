package dev.femboyware.module.movement;

import dev.femboyware.module.Category;
import dev.femboyware.module.Module;
import dev.femboyware.util.Mc;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.enchantment.EnchantmentHelper;

/**
 * While you hold a riptide trident and hold right-click yourself, lets go for you at the right moment.
 * Ported as close to 1:1 as possible from a friend's Meteor addon, with their permission.
 */
public class AutoRiptideModule extends Module {
	private static final int CHARGE_TICKS = 10;

	public AutoRiptideModule() {
		super("Auto Riptide", "While you hold a trident and hold right-click yourself, releases it for you at the right moment for riptide", Category.BASIC);
	}

	@Override
	public void onTick() {
		if (mc.player != null && mc.gameMode != null && Mc.screen() == null && mc.options.keyUse.isDown() && holdingTrident()
			&& mc.player.isUsingItem() && mc.player.getTicksUsingItem() >= CHARGE_TICKS && mc.player.isInWaterOrRain()) {
			mc.gameMode.releaseUsingItem(mc.player);
		}
	}

	private boolean holdingTrident() {
		ItemStack stack = mc.player.getMainHandItem();
		return stack.is(Items.TRIDENT) && EnchantmentHelper.getTridentSpinAttackStrength(stack, mc.player) > 0.0F;
	}
}
