package dev.femboyware.module.combat;

import dev.femboyware.module.Category;
import dev.femboyware.module.Module;
import net.minecraft.world.entity.Entity;

/**
 * Swaps to a Breach mace for the attack packet and straight back, so hits against armoured
 * targets ignore part of their armor while you keep holding your weapon. Aura and NoClip Aura
 * have the same thing built in as a setting.
 */
public class BreachSwapModule extends Module {
	private final BreachSwap breach = new BreachSwap(s -> add(s), () -> true, false);

	public BreachSwapModule() {
		super("Breach Swap", "Hits with a Breach mace while holding another weapon", Category.ATTACK);
	}

	@Override
	public void onPreAttack(Entity target) {
		breach.onPreAttack(target);
	}

	@Override
	public void onPostAttack(Entity target) {
		breach.onPostAttack(target);
	}
}
