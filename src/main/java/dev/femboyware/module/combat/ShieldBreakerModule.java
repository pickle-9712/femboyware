package dev.femboyware.module.combat;

import dev.femboyware.module.Category;
import dev.femboyware.module.Module;
import dev.femboyware.setting.BoolSetting;
import dev.femboyware.util.InventoryUtil;
import dev.femboyware.util.TargetUtil;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;

/**
 * Hits on a raised shield go out with your best axe, which disables the shield, and your slot
 * comes straight back afterwards.
 */
public class ShieldBreakerModule extends Module {
	private final BoolSetting swapBack = add(new BoolSetting("Swap Back", "Switch back to your weapon after the hit", true));

	private int previousSlot = -1;
	/** Aura is making an axe hit on a shield right now. */
	private static boolean auraBreaking;

	public ShieldBreakerModule() {
		super("Shield Breaker", "Axe hit swap: hits on a raised shield go out with your best axe, then your slot returns", Category.ATTACK);
	}

	@Override
	public void onPreAttack(Entity target) {
		previousSlot = -1;
		if (!raisedAtUs(target)) return;
		if (mc.player.getMainHandItem().is(ItemTags.AXES)) return;
		int slot = bestAxe();
		if (slot < 0) return;
		previousSlot = mc.player.getInventory().getSelectedSlot();
		InventoryUtil.select(slot);
	}

	@Override
	public void onPostAttack(Entity target) {
		if (previousSlot >= 0 && swapBack.get()) InventoryUtil.select(previousSlot);
		previousSlot = -1;
	}

	/** Their shield is up and facing you, so a hit on it would be blocked. */
	public static boolean raisedAtUs(Entity target) {
		var mc = net.minecraft.client.Minecraft.getInstance();
		return target instanceof Player player && mc.player != null && player.isBlocking() && TargetUtil.isFacing(player, mc.player.getEyePosition());
	}

	/** Aura's Shield Breaker marks its axe hit, so the mace modules leave the slot alone. */
	public static void setAuraBreaking(boolean breaking) {
		auraBreaking = breaking;
	}

	/**
	 * This hit on {@code target} goes out with an axe at their shield (Aura's Shield Breaker, or this
	 * module), so Mace Kill and Breach Swap must not swap to a mace for it.
	 */
	public static boolean axeHit(Entity target) {
		if (auraBreaking) return true;
		ShieldBreakerModule module = dev.femboyware.FemboyWare.getModules().get(ShieldBreakerModule.class);
		return module.isEnabled() && raisedAtUs(target) && bestAxe() >= 0;
	}

	/** The hotbar slot of your best axe, or -1. */
	public static int bestAxe() {
		var mc = net.minecraft.client.Minecraft.getInstance();
		int best = -1;
		float bestSpeed = -1;
		for (int i = 0; i < 9; i++) {
			ItemStack stack = mc.player.getInventory().getItem(i);
			if (!stack.is(ItemTags.AXES)) continue;
			// Any axe disables a shield; the better one also hits harder
			float speed = stack.getDestroySpeed(net.minecraft.world.level.block.Blocks.OAK_LOG.defaultBlockState());
			if (speed > bestSpeed) {
				bestSpeed = speed;
				best = i;
			}
		}
		return best;
	}
}
