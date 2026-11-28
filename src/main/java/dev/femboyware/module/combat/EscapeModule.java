package dev.femboyware.module.combat;

import dev.femboyware.FemboyWare;
import dev.femboyware.module.Category;
import dev.femboyware.module.Module;
import dev.femboyware.module.movement.NoFallModule;
import dev.femboyware.setting.BoolSetting;
import dev.femboyware.setting.NumberSetting;
import dev.femboyware.util.ChatUtil;
import dev.femboyware.util.InventoryUtil;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.Vec3;

/**
 * Gets you out of a fight you're about to lose: when your totems run low (or your health does)
 * while you're taking damage, it flies you straight up, holds you there a moment, and turns
 * No Fall on for the way down.
 */
public class EscapeModule extends Module {
	/**
	 * Vanilla kicks you for flying after 80 ticks off the ground without falling (going up counts),
	 * so the climb and the float together stay under this.
	 */
	private static final int MAX_AIR_TICKS = 75;

	private final NumberSetting minTotems = add(new NumberSetting("Min Totems", "Escape when you have fewer totems than this", 2, 0, 10, 1));
	private final NumberSetting health = add(new NumberSetting("Health", "Also escape at or below this much health, in hearts (0 = off)", 0, 0, 10, 0.5));
	private final BoolSetting onlyWhenHurt = add(new BoolSetting("Only When Hurt", "Only while you're taking damage, so it doesn't go off while you're building", true));
	private final NumberSetting height = add(new NumberSetting("Height", "How many blocks to fly up", 50, 5, 100, 1));
	private final NumberSetting speed = add(new NumberSetting("Speed", "Blocks per tick to fly up", 2, 0.5, 4, 0.1));
	private final NumberSetting floatSeconds = add(new NumberSetting("Float", "Seconds to hang in the air up there (cut short so the climb and float stay under the server's flying kick)", 1.5, 0, 3.5, 0.5));
	private final BoolSetting noFall = add(new BoolSetting("No Fall", "Turn No Fall on until you land again", true));
	private final NumberSetting cooldown = add(new NumberSetting("Cooldown", "Seconds before it can escape again", 5, 0, 30, 0.5));

	private long lastEscape;
	private long lastHurt;
	/** Y to fly up to, or NaN when not climbing. */
	private double climbTo = Double.NaN;
	private int airTicks;
	private int floatTicks;
	/** No Fall was turned on by us and goes back off once we land. */
	private boolean ownNoFall;

	public EscapeModule() {
		super("Escape", "Flies you up out of danger when your totems run low", Category.RAGE);
	}

	@Override
	protected void onDisable() {
		climbTo = Double.NaN;
		floatTicks = 0;
		releaseNoFall();
	}

	@Override
	public void onTick() {
		if (nullCheck()) return;
		long now = System.currentTimeMillis();
		if (mc.player.hurtTime > 0) lastHurt = now;

		if (!Double.isNaN(climbTo)) {
			climb();
		} else if (floatTicks > 0) {
			floatTicks--;
			airTicks++;
			Vec3 v = mc.player.getDeltaMovement();
			mc.player.setDeltaMovement(v.x * 0.5, 0, v.z * 0.5);
			mc.player.fallDistance = 0;
		}
		if (ownNoFall && Double.isNaN(climbTo) && floatTicks == 0 && mc.player.onGround()) releaseNoFall();

		if (!Double.isNaN(climbTo) || floatTicks > 0) return;
		if (!mc.player.isAlive() || now - lastEscape < cooldown.get() * 1000) return;
		if (onlyWhenHurt.get() && now - lastHurt > 2000) return;
		int totems = InventoryUtil.count(stack -> stack.is(Items.TOTEM_OF_UNDYING));
		boolean lowTotems = totems < minTotems.getInt();
		boolean lowHealth = health.get() > 0 && mc.player.getHealth() + mc.player.getAbsorptionAmount() <= health.get() * 2;
		if (!lowTotems && !lowHealth) return;

		// No room to go anywhere: don't waste the cooldown
		if (!mc.level.noCollision(mc.player, mc.player.getBoundingBox().move(0, 1, 0))) return;
		start();
		lastEscape = now;
		ChatUtil.info("Escape: flying up (" + totems + (totems == 1 ? " totem" : " totems") + " left)");
	}

	private void start() {
		climbTo = Math.min(mc.player.getY() + height.getInt(), mc.level.getMaxY() - 2);
		airTicks = 0;
		if (noFall.get()) {
			NoFallModule module = FemboyWare.getModules().get(NoFallModule.class);
			if (!module.isEnabled()) {
				module.setEnabled(true);
				ownNoFall = true;
			}
		}
	}

	/** One tick of flying up; ends at the height, at a ceiling, or before the flying kick. */
	private void climb() {
		double left = climbTo - mc.player.getY();
		boolean ceiling = airTicks > 0 && mc.player.verticalCollision;
		if (left <= 0.05 || ceiling || airTicks >= MAX_AIR_TICKS) {
			climbTo = Double.NaN;
			floatTicks = Math.min((int) Math.round(floatSeconds.get() * 20), Math.max(0, MAX_AIR_TICKS - airTicks));
			mc.player.setDeltaMovement(0, 0, 0);
			return;
		}
		airTicks++;
		Vec3 v = mc.player.getDeltaMovement();
		mc.player.setDeltaMovement(v.x * 0.5, Math.min(speed.get(), left), v.z * 0.5);
		mc.player.fallDistance = 0;
	}

	private void releaseNoFall() {
		if (!ownNoFall) return;
		ownNoFall = false;
		NoFallModule module = FemboyWare.getModules().get(NoFallModule.class);
		if (module.isEnabled()) module.setEnabled(false);
	}
}
