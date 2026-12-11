package dev.femboyware.module.movement;

import dev.femboyware.module.Category;
import dev.femboyware.module.Module;
import dev.femboyware.setting.EnumSetting;
import dev.femboyware.util.KeyUtil;
import dev.femboyware.util.Mc;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.enchantment.EnchantmentHelper;

/**
 * Riptide without the timing: lets go of a riptide trident the moment it's charged (10 ticks),
 * so you launch. In Auto it charges by itself too, while you hold one in water or rain, so you
 * keep launching with no clicking; in Hold it only lets go for you while you hold right-click.
 * From a friend's Meteor addon, with their permission.
 */
public class AutoRiptideModule extends Module {
	public enum Mode { AUTO, HOLD }

	private static final int CHARGE_TICKS = 10;

	private final EnumSetting<Mode> mode = add(new EnumSetting<>("Mode", "Auto: launches by itself, again and again, while you hold a riptide trident in water or rain. Hold: only while you hold right-click yourself", Mode.AUTO));

	/** Whether Auto is holding right-click down for you. */
	private boolean pressing;

	public AutoRiptideModule() {
		super("Auto Riptide", "Launches you with a riptide trident in water or rain: lets go the moment it's charged, and in Auto charges it for you too", Category.BASIC);
	}

	@Override
	protected void onDisable() {
		letGo();
	}

	@Override
	public void onTick() {
		if (mc.player == null || mc.gameMode == null) return;
		boolean canSpin = Mc.screen() == null && mc.player.isInWaterOrRain();
		// Auto holds right-click for you, which starts the charge as if you'd clicked
		if (mode.is(Mode.AUTO) && canSpin && riptide(mc.player.getMainHandItem())) {
			mc.options.keyUse.setDown(true);
			pressing = true;
		} else {
			letGo();
		}
		if (canSpin && mc.options.keyUse.isDown() && mc.player.isUsingItem() && riptide(mc.player.getUseItem())
			&& mc.player.getTicksUsingItem() >= CHARGE_TICKS) {
			mc.gameMode.releaseUsingItem(mc.player);
		}
	}

	/** Gives right-click back to you, as you're actually holding it. */
	private void letGo() {
		if (!pressing) return;
		pressing = false;
		KeyUtil.sync(mc.options.keyUse);
	}

	private boolean riptide(ItemStack stack) {
		return stack.is(Items.TRIDENT) && EnchantmentHelper.getTridentSpinAttackStrength(stack, mc.player) > 0.0F;
	}
}
