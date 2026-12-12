package dev.femboyware.module.combat;

import dev.femboyware.module.Category;
import dev.femboyware.module.Module;
import dev.femboyware.setting.BoolSetting;
import dev.femboyware.setting.EnumSetting;
import dev.femboyware.setting.NumberSetting;
import dev.femboyware.util.InventoryUtil;
import dev.femboyware.util.KeyUtil;
import dev.femboyware.util.MaceDamage;
import dev.femboyware.util.Mc;
import dev.femboyware.util.FreeLook;
import dev.femboyware.util.MouseTurner;
import dev.femboyware.util.TargetUtil;
import java.util.Random;
import java.util.function.Predicate;
import net.minecraft.network.protocol.game.ServerboundPlayerCommandPacket;
import net.minecraft.tags.ItemTags;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * Elytra mace, done the way a player does it: rockets up on the elytra, glides over the target,
 * swaps the chestplate back on (a right click, which ends the glide, since a mace only smashes when
 * you're not gliding), falls onto them with the mace out and smashes, then swaps the elytra back on,
 * opens it and goes again.
 *
 * <p>With no elytra to fly (Auto) or in Wind Charge mode, it walks up to them instead, looks straight
 * down, throws a wind charge at its feet, switches to the mace on the way up and smashes on the way
 * down. A wind charge launch doesn't hurt you when you land back at the same height. Wind Elytra
 * takes off the same way (a wind charge at its feet, much higher and quicker than a jump) and opens
 * the elytra near the top, then flies the elytra run.
 *
 * <p>Semi-legit: the camera turns the way a mouse does, every switch is a real hotbar switch, every
 * swap and rocket a real right click, take-offs real jump presses, drifting onto them real W, and
 * hits only land on whoever is under the crosshair in reach. What it adds is timing: it works out
 * where the fall will land and lets go of the glide at the right moment.
 */
public class ElytraMaceAuraModule extends Module {
	private enum Stage { IDLE, TAKE_OFF, CLIMB, DROP, RECOVER, APPROACH, LAUNCH }

	/** How it gets up: Auto flies the elytra when it can and uses wind charges when it can't. */
	public enum Mode { AUTO, ELYTRA, WIND_CHARGE, WIND_ELYTRA }

	/** About how far a wind charge at your feet throws you, for picking the mace. */
	private static final double WIND_FALL = 7;

	private final EnumSetting<Mode> mode = add(new EnumSetting<>("Mode", "Elytra flies up on rockets; Wind Charge walks up to them and launches off a wind charge at your feet; Wind Elytra takes off on a wind charge at your feet and opens the elytra at the top, then flies the elytra run; Auto flies the elytra when it can (one worn or in the hotbar, and rockets) and uses wind charges when it can't", Mode.AUTO));
	private final NumberSetting launchDistance = add(new NumberSetting("Launch Distance", "How close to walk up to them before the wind charge", 2, 0.5, 5, 0.5)).visibleWhen(() -> !mode.is(Mode.ELYTRA));
	private final NumberSetting range = add(new NumberSetting("Range", "How far away a target can be", 48, 8, 128, 1));
	private final NumberSetting height = add(new NumberSetting("Height", "Blocks above them to climb to before diving (the most it climbs, with Kill Height on): higher hits harder", 18, 6, 40, 1));
	private final BoolSetting killHeight = add(new BoolSetting("Kill Height", "Climb only as high as a no-crit smash needs to kill them (from their armor and health), never above Height", true));
	private final NumberSetting aimSpeed = add(new NumberSetting("Aim Speed", "How quickly the camera turns", 8, 1, 20, 0.5));
	private final NumberSetting actionDelay = add(new NumberSetting("Action Delay", "Ticks between switches, swaps and rockets, so it's never faster than hands", 1, 0, 5, 1));
	private final BoolSetting rockets = add(new BoolSetting("Rockets", "Fire rockets to take off and climb (they need to be in your hotbar)", true));
	private final BoolSetting packetDrop = add(new BoolSetting("Packet Drop", "With no chestplate in your hotbar, end the glide with a packet instead of a swap (less legit)", false));
	private final BoolSetting catchFall = add(new BoolSetting("Catch Misses", "Open the elytra again when a dive misses, so you don't eat the fall", true));
	private final BoolSetting freeLook = add(new BoolSetting("Free Look", "While it flies, your mouse turns the camera instead of you, so moving it can't throw off the aim", true));
	private final BoolSetting thirdPerson = add(new BoolSetting("Third Person", "Switch to third person while Free Look is on", true)).visibleWhen(freeLook::get);

	private final MouseTurner mouse = new MouseTurner();
	private final Random random = new Random();
	private Stage stage = Stage.IDLE;
	private Player target;
	private Vec3 targetLast;
	private Vec3 targetVelocity = Vec3.ZERO;
	/** Where the camera is being turned to this tick (degrees), or NaN for nowhere. */
	private float aimYaw = Float.NaN, aimPitch;
	private int wait, stageTicks, rocketCooldown, jumpTicks, jumpGap;
	private boolean pressingJump, pressingForward;
	private long lastFrame;
	/** Smashes landed since it was turned on, and how far the last one fell. */
	private int smashes;
	private double lastSmashFall;
	/** How far above them this dive was let go, for picking the mace. */
	private double plannedFall;
	/** This run goes up on a wind charge, not the elytra. */
	private boolean windRun;
	private boolean thrown;

	public ElytraMaceAuraModule() {
		super("Elytra Mace Aura", "Semi-legit elytra mace: rockets up, glides over them, chestplate swap to drop, mace smash, elytra back on and again; or with no elytra, walks up and launches off wind charges", Category.LEGIT);
	}

	@Override
	public String getInfo() {
		return target == null ? null : target.getName().getString();
	}

	@Override
	protected void onEnable() {
		stage = Stage.IDLE;
		target = null;
		targetLast = null;
		wait = stageTicks = rocketCooldown = 0;
		mouse.reset();
		lastFrame = 0;
	}

	@Override
	protected void onDisable() {
		letGo();
		target = null;
		stage = Stage.IDLE;
	}

	private void letGo() {
		if (pressingJump) KeyUtil.sync(mc.options.keyJump);
		if (pressingForward) KeyUtil.sync(mc.options.keyUp);
		pressingJump = pressingForward = false;
	}

	// ---------------------------------------------------------------- hands

	private int hotbar(Predicate<ItemStack> what) {
		return InventoryUtil.findHotbar(what);
	}

	private static boolean chestplate(ItemStack stack) {
		return stack.is(ItemTags.CHEST_ARMOR) && !stack.is(Items.ELYTRA);
	}

	/** Holds {@code slot}: true once it's held. Switching uses up this tick's action. */
	private boolean hold(int slot) {
		if (slot < 0) return false;
		if (mc.player.getInventory().getSelectedSlot() == slot) return true;
		InventoryUtil.select(slot);
		wait = actionDelay.getInt();
		return false;
	}

	/** Right clicks with what's held: a swap onto your chest, or a rocket. */
	private void rightClick() {
		mc.gameMode.useItem(mc.player, InteractionHand.MAIN_HAND);
		mc.player.swing(InteractionHand.MAIN_HAND);
		wait = actionDelay.getInt();
	}

	private boolean wearing(Predicate<ItemStack> what) {
		return what.test(mc.player.getItemBySlot(EquipmentSlot.CHEST));
	}

	/** Puts the elytra on from the hotbar: true once it's on. */
	private boolean elytraOn() {
		if (wearing(s -> s.is(Items.ELYTRA))) return true;
		if (wait > 0) return false;
		if (hold(hotbar(s -> s.is(Items.ELYTRA)))) rightClick();
		return false;
	}

	private void pressJump(boolean down) {
		mc.options.keyJump.setDown(down);
		pressingJump = down;
		if (down) jumpTicks = 0;
		else {
			KeyUtil.sync(mc.options.keyJump);
			jumpGap = 1;
		}
	}

	private boolean canPressJump() {
		return !pressingJump && jumpGap == 0;
	}

	// ---------------------------------------------------------------- the loop

	@Override
	public void onTick() {
		if (mc.player == null || mc.level == null) return;
		step();
		// Flying a run: the head is the aura's, the mouse moves a camera of your own
		if (freeLook.get() && stage != Stage.IDLE) FreeLook.hold(thirdPerson.get(), true);
	}

	private void step() {
		// A press is held one tick, then let go for a tick, so the next press counts as new
		if (pressingJump && ++jumpTicks >= 1) pressJump(false);
		else if (jumpGap > 0) jumpGap--;
		if (wait > 0) wait--;
		if (rocketCooldown > 0) rocketCooldown--;
		stageTicks++;
		aimYaw = Float.NaN;
		if (pressingForward && stage != Stage.DROP && stage != Stage.APPROACH) {
			KeyUtil.sync(mc.options.keyUp);
			pressingForward = false;
		}

		pickTarget();
		if (target == null) {
			// Nobody about: land safely if mid-dive, otherwise stand down
			if (stage == Stage.DROP && catchFall.get() && mc.player.fallDistance > 3) {
				go(Stage.RECOVER);
			} else if (stage != Stage.RECOVER || mc.player.onGround()) go(Stage.IDLE);
			if (stage == Stage.RECOVER) recover();
			return;
		}
		switch (stage) {
			case IDLE -> {
				boolean elytra = !mode.is(Mode.WIND_CHARGE) && ready();
				if (elytra) {
					windRun = false;
					go(mc.player.isFallFlying() ? Stage.CLIMB : Stage.TAKE_OFF);
				} else if (!mode.is(Mode.ELYTRA) && windReady()) {
					windRun = true;
					go(Stage.APPROACH);
				}
			}
			case APPROACH -> approach();
			case LAUNCH -> launch();
			case TAKE_OFF -> takeOff();
			case CLIMB -> climb();
			case DROP -> drop();
			case RECOVER -> recover();
		}
	}

	private void go(Stage next) {
		if (pressingForward) {
			KeyUtil.sync(mc.options.keyUp);
			pressingForward = false;
		}
		stage = next;
		stageTicks = 0;
	}

	/** The nearest player in range, and how they're moving (blocks per tick). */
	private void pickTarget() {
		Player now = TargetUtil.closestPlayer(range.get());
		// Keep the one we're diving on while they're still valid
		if (target != null && target.isAlive() && !target.isRemoved() && target.distanceTo(mc.player) <= range.get() + 16
			&& (stage == Stage.DROP || stage == Stage.CLIMB || stage == Stage.LAUNCH)) now = target;
		if (now != target) targetLast = null;
		target = now;
		if (target == null) return;
		Vec3 pos = target.position();
		targetVelocity = targetLast == null ? Vec3.ZERO : targetVelocity.scale(0.6).add(pos.subtract(targetLast).scale(0.4));
		targetLast = pos;
	}

	/** Has what a run needs: an elytra (worn or in the hotbar), a mace in the hotbar, and rockets if taking off. */
	private boolean ready() {
		if (hotbar(s -> s.is(Items.MACE)) < 0) return false;
		if (!wearing(s -> s.is(Items.ELYTRA)) && hotbar(s -> s.is(Items.ELYTRA)) < 0) return false;
		return mc.player.isFallFlying() || !rockets.get() || hotbar(s -> s.is(Items.FIREWORK_ROCKET)) >= 0;
	}

	/** Has what a wind charge run needs: a mace and wind charges in the hotbar, and not up on the elytra. */
	private boolean windReady() {
		return !mc.player.isFallFlying() && hotbar(s -> s.is(Items.MACE)) >= 0 && hotbar(s -> s.is(Items.WIND_CHARGE)) >= 0;
	}

	private void pressForward(boolean forward) {
		if (forward == pressingForward) return;
		mc.options.keyUp.setDown(forward);
		pressingForward = forward;
		if (!forward) KeyUtil.sync(mc.options.keyUp);
	}

	/** Wind charge run: walk up to them (hopping anything in the way), wind charge in hand once close. */
	private void approach() {
		if (stageTicks > 300 || !windReady()) {
			go(Stage.IDLE);
			return;
		}
		lookAtTargetFlat(12);
		double flat = Math.hypot(target.getX() - mc.player.getX(), target.getZ() - mc.player.getZ());
		if (!mc.player.onGround()) {
			// Off a ledge or a hop: keep going, launch once back down
			pressForward(flat > launchDistance.get());
			return;
		}
		if (flat > launchDistance.get()) {
			pressForward(true);
			if (mc.player.horizontalCollision && canPressJump()) pressJump(true);
			if (flat < launchDistance.get() + 5 && wait == 0) hold(hotbar(s -> s.is(Items.WIND_CHARGE)));
			return;
		}
		pressForward(false);
		thrown = false;
		go(Stage.LAUNCH);
	}

	/** Looks straight down and throws the wind charge at your feet; once it throws you up, the dive takes over. */
	private void launch() {
		if (!mc.player.onGround() && mc.player.getDeltaMovement().y > 0.5) {
			plannedFall = WIND_FALL;
			go(Stage.DROP);
			return;
		}
		if (stageTicks > (thrown ? 15 : 40)) {
			// Never got thrown (it hit something else, or they walked off): try again
			go(Stage.APPROACH);
			return;
		}
		lookAtTargetFlat(90);
		if (thrown || !mc.player.onGround() || wait > 0) return;
		int charge = hotbar(s -> s.is(Items.WIND_CHARGE));
		if (!hold(charge) || mc.player.getCooldowns().isOnCooldown(mc.player.getMainHandItem())) return;
		if (mc.player.getXRot() < 84) return;
		rightClick();
		thrown = true;
	}

	/** Elytra on, jump, open it in the air, and a rocket. */
	private void takeOff() {
		if (stageTicks > 100) {
			go(Stage.IDLE);
			return;
		}
		if (mc.player.isFallFlying()) {
			go(Stage.CLIMB);
			return;
		}
		if (!elytraOn()) return;
		lookAtTargetFlat(-55);
		if (mc.player.onGround()) {
			int charge = mode.is(Mode.WIND_ELYTRA) && stageTicks < 60 ? hotbar(s -> s.is(Items.WIND_CHARGE)) : -1;
			if (charge >= 0) {
				// Wind Elytra: straight down at your feet; the elytra opens near the top of the launch
				lookAtTargetFlat(90);
				if (wait > 0 || !hold(charge) || mc.player.getCooldowns().isOnCooldown(mc.player.getMainHandItem())) return;
				if (mc.player.getXRot() >= 84) rightClick();
				return;
			}
			if (canPressJump()) pressJump(true);
			return;
		}
		// In the air past the start of the jump: jump again opens the elytra
		if (canPressJump() && mc.player.getDeltaMovement().y < 0.3) pressJump(true);
	}

	/** Gliding: up to height with rockets, over to them, and let go where the fall lands on them. */
	private void climb() {
		if (!mc.player.isFallFlying()) {
			// Knocked out of the glide, or landed
			go(mc.player.onGround() ? Stage.IDLE : Stage.RECOVER);
			return;
		}
		Vec3 me = mc.player.position(), them = target.position();
		double above = me.y - them.y, flat = Math.hypot(them.x - me.x, them.z - me.z);
		Vec3 velocity = mc.player.getDeltaMovement();
		double speed = velocity.length();
		double climbTo = climbHeight();
		boolean high = above >= climbTo;
		// Climbing steep while low, levelling off up there, slowing down (nose up a touch) once close
		float pitch = !high ? -38 : flat < 20 ? -6 : 2;
		lookAtTargetFlat(pitch);
		if (rockets.get() && wait == 0 && rocketCooldown == 0 && (!high && speed < 1.6 || high && speed < 0.55 && flat > 12)) {
			int rocket = hotbar(s -> s.is(Items.FIREWORK_ROCKET));
			if (rocket >= 0 && hold(rocket)) {
				rightClick();
				rocketCooldown = 25;
			}
		}
		// High enough: let go once the fall from here lands on them
		if (above >= climbTo - 1 && landsOn(velocity)) {
			plannedFall = above;
			go(Stage.DROP);
		}
	}

	/**
	 * How far above them to climb: Height, or with Kill Height just what kills them plus a few blocks
	 * (the hit lands a little before the full drop), worked out without a crit to be safe.
	 */
	private double climbHeight() {
		if (!killHeight.get()) return height.get();
		int mace = MaceDamage.bestMace(mc.player, target, height.get());
		if (mace < 0) return height.get();
		double fall = MaceDamage.fallToKill(mc.player, target, mc.player.getInventory().getItem(mace), false, height.get());
		if (Double.isNaN(fall)) return height.get();
		return Mth.clamp(Math.ceil(fall) + 4, 8, height.get());
	}

	/**
	 * Whether letting go of the glide now would bring you down onto them: the fall worked out tick by
	 * tick (gravity, air drag) against where they'll be by then.
	 */
	private boolean landsOn(Vec3 velocity) {
		double x = mc.player.getX(), y = mc.player.getY(), z = mc.player.getZ();
		double vx = velocity.x, vy = velocity.y, vz = velocity.z;
		double top = target.getBoundingBox().maxY;
		for (int t = 1; t < 120; t++) {
			vy = (vy - 0.08) * 0.98;
			vx *= 0.91;
			vz *= 0.91;
			x += vx;
			y += vy;
			z += vz;
			// The eyes reach their head: in smashing range
			if (y + mc.player.getEyeHeight() <= top + 1.5) {
				Vec3 then = target.position().add(targetVelocity.scale(t));
				return Math.hypot(then.x - x, then.z - z) < 1.6;
			}
		}
		return false;
	}

	/** Chestplate on (ending the glide), mace out, drift onto them, smash. */
	private void drop() {
		if (mc.player.onGround() || stageTicks > 140) {
			go(Stage.IDLE);
			return;
		}
		if (mc.player.isFallFlying()) {
			// Swapped already: the glide ends next tick
			if (wait > 0 || wearing(ElytraMaceAuraModule::chestplate)) return;
			int plate = hotbar(ElytraMaceAuraModule::chestplate);
			if (plate >= 0) {
				if (hold(plate)) rightClick();
			} else if (packetDrop.get()) {
				// Opening the elytra again while gliding makes the server end the glide
				mc.getConnection().send(new ServerboundPlayerCommandPacket(mc.player, ServerboundPlayerCommandPacket.Action.START_FALL_FLYING));
				mc.player.stopFallFlying();
			} else {
				go(Stage.CLIMB);
			}
			return;
		}
		// Falling: mace out, eyes on them, drifting over with W
		int mace = MaceDamage.bestMace(mc.player, target, Math.max(plannedFall, MaceDamage.MIN_FALL + 1));
		if (wait == 0) hold(mace);
		AABB box = target.getBoundingBox();
		Vec3 eye = mc.player.getEyePosition();
		lookAt(new Vec3(Mth.clamp(eye.x, box.minX + 0.15, box.maxX - 0.15), Mth.clamp(eye.y, box.minY + 0.3, box.maxY - 0.2), Mth.clamp(eye.z, box.minZ + 0.15, box.maxZ - 0.15)));
		double flat = Math.hypot(target.getX() - mc.player.getX(), target.getZ() - mc.player.getZ());
		pressForward(flat > 0.6);
		if (smash()) {
			go(Stage.RECOVER);
			return;
		}
		// Gone past their feet without a hit: missed
		if (eye.y < box.minY - 0.5 && (windRun || catchFall.get() && mc.player.fallDistance > 3)) go(Stage.RECOVER);
	}

	/** Hits them if the mace is out, a smash is on, and they're under the crosshair in reach. */
	private boolean smash() {
		if (!mc.player.getMainHandItem().is(Items.MACE) || mc.player.isFallFlying() || mc.player.fallDistance <= 1.5) return false;
		Vec3 eye = mc.player.getEyePosition();
		double reach = mc.player.entityInteractionRange();
		AABB box = target.getBoundingBox();
		if (box.distanceToSqr(eye) > reach * reach) return false;
		Vec3 end = eye.add(mc.player.getViewVector(1).scale(reach));
		if (mc.crosshairPickEntity != target && box.clip(eye, end).isEmpty() && !box.contains(eye)) return false;
		if (windRun && moreFallComing(eye, box, reach)) return false;
		lastSmashFall = mc.player.fallDistance;
		smashes++;
		mc.gameMode.attack(mc.player, target);
		mc.player.swing(InteractionHand.MAIN_HAND);
		return true;
	}

	/**
	 * A wind charge only throws you a few blocks, so every block of fall counts: true while next tick
	 * still has them in reach (and you won't have landed), so the hit can wait for more fall.
	 */
	private boolean moreFallComing(Vec3 eye, AABB box, double reach) {
		Vec3 v = mc.player.getDeltaMovement();
		Vec3 next = new Vec3(v.x * 0.91, (v.y - 0.08) * 0.98, v.z * 0.91);
		if (!mc.level.noCollision(mc.player, mc.player.getBoundingBox().move(next))) return false;
		Vec3 nextEye = eye.add(next);
		AABB nextBox = box.move(targetVelocity);
		double margin = reach - 0.4;
		return nextEye.y > nextBox.minY + 0.4 && nextBox.distanceToSqr(nextEye) <= margin * margin;
	}

	/** After a hit or a miss: elytra back on, opened in the air, and up again. */
	private void recover() {
		if (windRun) {
			// Nothing to catch: a wind charge's own launch height doesn't hurt. Land, then go again
			if (mc.player.onGround() || stageTicks > 80) go(Stage.IDLE);
			else if (target != null) lookAtTargetFlat(30);
			return;
		}
		if (mc.player.isFallFlying()) {
			go(Stage.CLIMB);
			return;
		}
		if (mc.player.onGround() || stageTicks > 80) {
			go(Stage.IDLE);
			return;
		}
		lookAtTargetFlat(-30);
		if (!elytraOn()) return;
		if (canPressJump() && wait == 0) pressJump(true);
	}

	// ---------------------------------------------------------------- aiming

	/** Faces them across the ground, at {@code pitch}. */
	private void lookAtTargetFlat(float pitch) {
		Vec3 to = target.position().subtract(mc.player.position());
		aimYaw = (float) Math.toDegrees(Math.atan2(-to.x, to.z));
		aimPitch = pitch;
	}

	private void lookAt(Vec3 point) {
		Vec3 to = point.subtract(mc.player.getEyePosition());
		aimYaw = (float) Math.toDegrees(Math.atan2(-to.x, to.z));
		aimPitch = (float) -Math.toDegrees(Math.atan2(to.y, Math.hypot(to.x, to.z)));
	}

	/** Turns the camera towards where this tick wants it, a little every frame, the way a mouse does. */
	@Override
	public void onFrame() {
		long now = System.nanoTime();
		float seconds = lastFrame == 0 ? 0 : Math.min(0.25f, (now - lastFrame) / 1e9f);
		lastFrame = now;
		if (mc.player == null || Float.isNaN(aimYaw) || Mc.screen() != null || seconds <= 0) return;
		float yawDelta = Mth.wrapDegrees(aimYaw - mc.player.getYRot());
		float pitchDelta = Mth.clamp(aimPitch, -90, 90) - mc.player.getXRot();
		// Faster while dropping: the crosshair has to be on them for the moment they're in reach
		float follow = 1 - (float) Math.exp(-aimSpeed.get() * (stage == Stage.DROP ? 2.2 : 1) * seconds);
		float wobble = 0.85f + random.nextFloat() * 0.3f;
		mouse.turn(yawDelta * follow * wobble, pitchDelta * follow * wobble);
	}
}
