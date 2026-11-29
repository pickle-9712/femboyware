package dev.femboyware.module.movement;

import dev.femboyware.module.Category;
import dev.femboyware.module.Module;
import dev.femboyware.setting.BoolSetting;
import dev.femboyware.setting.NumberSetting;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.Vec3;

/**
 * Wind Burst 5000: land a mace hit after a fall and you get fired straight up, way past anything
 * the real enchantment does. Holds your upward speed every tick until you've climbed Height blocks.
 * Vanilla and Paper rubberband moves faster than about 10 blocks a tick, so Speed stays under that
 * by default. Turn on No Fall unless you want to find out what a 5000 block drop feels like.
 */
public class WindBurstModule extends Module {
	private final NumberSetting height = add(new NumberSetting("Height", "Blocks to launch up", 5000, 10, 10000, 10));
	private final NumberSetting speed = add(new NumberSetting("Speed", "Blocks a tick going up (servers rubberband above about 10)", 9, 1, 50, 0.5));
	private final NumberSetting minFall = add(new NumberSetting("Min Fall", "Blocks you must have fallen for the hit to count (0 = every mace hit)", 1.5, 0, 20, 0.5));
	private final BoolSetting stopOnSneak = add(new BoolSetting("Stop On Sneak", "Sneak to cut the launch short", true));

	/** Whether the hit we're about to make is a mace hit after a fall, read before the attack. */
	private boolean smashing;
	private double climbed;

	public WindBurstModule() {
		super("Wind Burst", "Mace hit after a fall launches you insanely high", Category.RAGE);
	}

	@Override
	public String getInfo() {
		return climbed > 0 ? (int) climbed + "/" + height.getInt() : null;
	}

	@Override
	protected void onDisable() {
		climbed = 0;
	}

	@Override
	public void onPreAttack(Entity target) {
		if (nullCheck()) return;
		smashing = target instanceof LivingEntity && mc.player.getMainHandItem().is(Items.MACE)
			&& mc.player.fallDistance >= minFall.get();
	}

	@Override
	public void onPostAttack(Entity target) {
		if (nullCheck() || !smashing) return;
		smashing = false;
		// Start (or restart) the launch: a smash on the way back down sends you up again
		climbed = 0.001;
	}

	@Override
	public void onTick() {
		if (nullCheck() || climbed <= 0) return;
		if ((stopOnSneak.get() && mc.player.isShiftKeyDown()) || climbed >= height.get()) {
			climbed = 0;
			return;
		}
		double step = Math.min(speed.get(), height.get() - climbed);
		Vec3 motion = mc.player.getDeltaMovement();
		mc.player.setDeltaMovement(motion.x, step, motion.z);
		climbed += step;
	}
}
