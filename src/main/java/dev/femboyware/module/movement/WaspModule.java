package dev.femboyware.module.movement;

import dev.femboyware.module.Category;
import dev.femboyware.module.Module;
import dev.femboyware.setting.BoolSetting;
import dev.femboyware.setting.NumberSetting;
import dev.femboyware.util.TargetUtil;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;

/** Flies around the nearest player in a circle, sped up with the timer, and never lets go of them. */
public class WaspModule extends Module {
	private final NumberSetting range = add(new NumberSetting("Range", "How far away a target can be picked", 64, 8, 256, 1));
	private final NumberSetting radius = add(new NumberSetting("Radius", "Orbit distance from the target in blocks", 2.5, 0.5, 10, 0.1));
	private final NumberSetting height = add(new NumberSetting("Height", "Blocks above the target's feet to orbit at", 1, -3, 10, 0.1));
	private final NumberSetting orbitSpeed = add(new NumberSetting("Orbit Speed", "Degrees circled per tick", 18, 1, 90, 1));
	private final NumberSetting flySpeed = add(new NumberSetting("Fly Speed", "Max flight speed in blocks per tick", 1, 0.1, 5, 0.05));
	private final NumberSetting timer = add(new NumberSetting("Timer", "Tick rate multiplier while orbiting (1 = off)", 1.2, 1, 5, 0.01));
	private final BoolSetting bob = add(new BoolSetting("Bob", "Bob up and down while circling", true));
	private final BoolSetting stickToTarget = add(new BoolSetting("Stick To Target", "Keep the same player until they leave range", true));

	private Player target;
	private double angle;
	private int ticks;

	public WaspModule() {
		super("Wasp", "Flies around a player and stays all over them", Category.RAGE);
	}

	@Override
	public String getInfo() {
		return target == null ? "" : target.getName().getString();
	}

	@Override
	protected void onEnable() {
		target = null;
		ticks = 0;
		if (!nullCheck()) angle = Math.toRadians(mc.player.getYRot());
	}

	@Override
	protected void onDisable() {
		target = null;
	}

	/** Tick rate multiplier read by {@link dev.femboyware.util.TickRate}; 1 when idle. */
	public float timerSpeed() {
		return isEnabled() && target != null ? timer.getFloat() : 1f;
	}

	@Override
	public void onTick() {
		ticks++;
		if (target == null || !stickToTarget.get() || !TargetUtil.isValid(target) || mc.player.distanceToSqr(target) > range.get() * range.get()) {
			target = TargetUtil.closestPlayer(range.get());
		}
		if (target == null) return;

		angle += Math.toRadians(orbitSpeed.get());
		double y = target.getY() + height.get() + (bob.get() ? Math.sin(ticks * 0.3) * 0.5 : 0);
		Vec3 goal = new Vec3(target.getX() + Math.cos(angle) * radius.get(), y, target.getZ() + Math.sin(angle) * radius.get());
		Vec3 delta = goal.subtract(mc.player.position());
		double max = flySpeed.get();
		if (delta.length() > max) delta = delta.normalize().scale(max);
		mc.player.setDeltaMovement(delta);
	}
}
