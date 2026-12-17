package dev.femboyware.module.combat;

import dev.femboyware.setting.BoolSetting;
import dev.femboyware.setting.NumberSetting;
import dev.femboyware.setting.Setting;
import dev.femboyware.util.InventoryUtil;
import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.enchantment.Enchantments;

import java.util.function.BooleanSupplier;
import java.util.function.Function;

/**
 * Breach swap, for any module that attacks: swaps to a Breach mace in the hotbar for the attack
 * packet and straight back, so hits on armoured targets ignore part of their armour while you keep
 * holding your weapon. The Breach Swap module and the auras each carry one.
 */
public class BreachSwap {
	private static final Minecraft mc = Minecraft.getInstance();

	private final BooleanSupplier on;
	private final NumberSetting minArmor;
	private final BoolSetting swapBack;
	private int previousSlot = -1;

	/** As settings of their own on a module page; {@code toggle} adds a "Breach Swap" switch (off by default) in front. */
	public BreachSwap(Function<Setting<?>, Setting<?>> add, BooleanSupplier page, boolean toggle) {
		BoolSetting enabled = toggle ? (BoolSetting) add.apply(new BoolSetting("Breach Swap",
			"Hit armoured targets with a Breach mace from your hotbar for the attack, then swap straight back to your weapon", false).visibleWhen(page)) : null;
		on = enabled == null ? () -> true : enabled::get;
		BooleanSupplier visible = enabled == null ? page : () -> page.getAsBoolean() && enabled.get();
		minArmor = (NumberSetting) add.apply(new NumberSetting(toggle ? "Breach Min Armor" : "Min Armor",
			"Only swap when the target has at least this many armor points", 8, 0, 30, 1).visibleWhen(visible));
		swapBack = (BoolSetting) add.apply(new BoolSetting(toggle ? "Breach Swap Back" : "Swap Back",
			"Switch back to the previous slot after the hit", true).visibleWhen(visible));
	}

	public void onPreAttack(Entity target) {
		previousSlot = -1;
		if (!on.getAsBoolean() || mc.player == null || ShieldBreakerModule.axeHit(target)) return;
		if (!(target instanceof LivingEntity living) || living.getArmorValue() < minArmor.getInt()) return;
		if (isBreachMace(mc.player.getMainHandItem())) return;
		int slot = InventoryUtil.findHotbar(BreachSwap::isBreachMace);
		if (slot < 0) return;
		previousSlot = mc.player.getInventory().getSelectedSlot();
		InventoryUtil.select(slot);
	}

	public void onPostAttack(Entity target) {
		if (previousSlot >= 0 && swapBack.get() && mc.player != null) InventoryUtil.select(previousSlot);
		previousSlot = -1;
	}

	public static boolean isBreachMace(ItemStack stack) {
		return stack.is(Items.MACE) && InventoryUtil.getEnchantmentLevel(stack, Enchantments.BREACH) > 0;
	}
}
