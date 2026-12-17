package dev.femboyware.module.combat;

import dev.femboyware.FemboyWare;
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
import net.minecraft.client.KeyMapping;
import net.minecraft.network.protocol.game.ServerboundPlayerCommandPacket;
import net.minecraft.tags.ItemTags;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.boss.enderdragon.EndCrystal;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * Elytra mace, done the way a player does it: rockets up on the elytra, then rockets straight down
 * at the target still gliding (steep enough that the whole drop counts as fall), swaps the chestplate
 * back on (a right click, which ends the glide, since a mace only smashes when you're not gliding)
 * timed so the glide ends as they come into reach, steers onto them through the air with WASD and
 * smashes, then swaps the elytra back on, opens it and goes again.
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
	private enum Stage { IDLE, TAKE_OFF, CLIMB, DIVE, DROP, RECOVER, APPROACH, LAUNCH }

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
	private final BoolSetting crystalAbort = add(new BoolSetting("Crystal Abort", "Don't start a dive while an end crystal has been sitting by them (half a second or more: ones they place and blow straight away don't count), and pull up if one shows up while still high; once you're committed (chestplate going on, or 8 blocks off) the hit goes ahead", true));
	private final NumberSetting crystalRange = add(new NumberSetting("Crystal Range", "How close to them a crystal has to be to call the dive off", 6, 2, 12, 0.5)).visibleWhen(crystalAbort::get);
	private final BoolSetting airSteer = add(new BoolSetting("Air Steer", "Once the glide ends, steer through the air with WASD onto where they'll be when you come down, in case they move", true));
	private final BoolSetting hitAssist = add(new BoolSetting("Hit Assist", "While falling: snappier aim that leads them when they move, and a hit counts with the crosshair just off their hitbox", true));
	private final BoolSetting freeLook = add(new BoolSetting("Free Look", "While it flies, your mouse turns the camera instead of you, so moving it can't throw off the aim", true));
	private final BoolSetting thirdPerson = add(new BoolSetting("Third Person", "Switch to third person while Free Look is on", true)).visibleWhen(freeLook::get);
	private final PopSnipe popSnipe = new PopSnipe(s -> add(s), () -> true);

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
	/** Which of W, S, A, D we're holding down. */
	private final boolean[] moving = new boolean[4];
	private long lastFrame;
	/** Smashes landed since it was turned on, and how far the last one fell. */
	private int smashes;
	private double lastSmashFall;
	/** How far above them this dive was let go, for picking the mace. */
	private double plannedFall;
	/** This run goes up on a wind charge, not the elytra. */
	private boolean windRun;
	private boolean thrown;
	/** This dive: rocket fired, chestplate swapped on, and the tick it was swapped. */
	private boolean diveRocket, diveSwapped;
	private int swapTicks;
	/** Ticks from the chestplate swap until the glide actually ended last time (your ping, roughly). */
	private int glideEndTicks = 2;
	/** Dives called off for a crystal since it was turned on. */
	private int crystalAborts;
	/** Below this far above them a dive is committed: a crystal no longer calls it off. */
	private static final double CRYSTAL_COMMIT = 8;
	/** How long a crystal has to have been there before it calls a dive off: half a second. */
	private static final int STANDING_CRYSTAL_TICKS = 10;
	/** After a hit: who, their health before it, and ticks until their health is logged again. */
	private Player hitTarget;
	private float hitHealth;
	private int hitCheck;

	public ElytraMaceAuraModule() {
		super("Elytra Mace Aura", "Semi-legit elytra mace: rockets up, rocket dives at them, chestplate swap to drop, steers onto them, mace smash, elytra back on and again; or with no elytra, walks up and launches off wind charges", Category.LEGIT);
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
		releaseMove();
		pressingJump = false;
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
		popSnipe.tick(mc.player.entityInteractionRange(), false);
		step();
		// Flying a run: the head is the aura's, the mouse moves a camera of your own
		if (freeLook.get() && stage != Stage.IDLE) FreeLook.hold(thirdPerson.get(), true);
	}

	private void step() {
		if (hitCheck > 0 && --hitCheck == 0 && hitTarget != null) {
			float now = hitTarget.getHealth() + hitTarget.getAbsorptionAmount();
			log("after the smash: their health " + fmt(now) + " (was " + fmt(hitHealth) + ")" + (hitTarget.isAlive() ? "" : ", dead"));
		}
		// A press is held one tick, then let go for a tick, so the next press counts as new
		if (pressingJump && ++jumpTicks >= 1) pressJump(false);
		else if (jumpGap > 0) jumpGap--;
		if (wait > 0) wait--;
		if (rocketCooldown > 0) rocketCooldown--;
		stageTicks++;
		aimYaw = Float.NaN;
		if (pressingForward && stage != Stage.DROP && stage != Stage.APPROACH) releaseMove();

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
			case DIVE -> dive();
			case DROP -> drop();
			case RECOVER -> recover();
		}
	}

	private void go(Stage next) {
		if (pressingForward) releaseMove();
		if (next != stage) log(stage + " -> " + next);
		stage = next;
		stageTicks = 0;
	}

	/** The nearest player in range, and how they're moving (blocks per tick). */
	private void pickTarget() {
		Player now = TargetUtil.closestPlayer(range.get());
		// Keep the one we're diving on while they're still valid
		if (target != null && target.isAlive() && !target.isRemoved() && target.distanceTo(mc.player) <= range.get() + 16
			&& (stage == Stage.DROP || stage == Stage.CLIMB || stage == Stage.DIVE || stage == Stage.LAUNCH)) now = target;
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
		steer(forward ? 1 : 0, 0);
	}

	private KeyMapping[] moveKeys() {
		return new KeyMapping[] {mc.options.keyUp, mc.options.keyDown, mc.options.keyLeft, mc.options.keyRight};
	}

	/** Holds W or S ({@code forward} 1 or -1) and A or D ({@code strafe} 1 left, -1 right), real key presses. */
	private void steer(int forward, int strafe) {
		boolean[] want = {forward > 0, forward < 0, strafe > 0, strafe < 0};
		KeyMapping[] keys = moveKeys();
		boolean any = false;
		for (int i = 0; i < 4; i++) {
			if (want[i] != moving[i]) {
				keys[i].setDown(want[i]);
				moving[i] = want[i];
				if (!want[i]) KeyUtil.sync(keys[i]);
			}
			any |= want[i];
		}
		pressingForward = any;
	}

	private void releaseMove() {
		KeyMapping[] keys = moveKeys();
		for (int i = 0; i < 4; i++) {
			if (moving[i]) KeyUtil.sync(keys[i]);
			moving[i] = false;
		}
		pressingForward = false;
	}

	/**
	 * WASD towards a spot, from where the head faces: keys for whichever of the eight directions is
	 * closest, nothing once you're on it.
	 */
	private void steerTowards(double dx, double dz, double deadZone) {
		double length = Math.hypot(dx, dz);
		if (length < deadZone) {
			steer(0, 0);
			return;
		}
		double yaw = Math.toRadians(mc.player.getYRot());
		double ahead = (-Math.sin(yaw) * dx + Math.cos(yaw) * dz) / length;
		double left = (Math.cos(yaw) * dx + Math.sin(yaw) * dz) / length;
		steer(ahead > 0.38 ? 1 : ahead < -0.38 ? -1 : 0, left > 0.38 ? 1 : left < -0.38 ? -1 : 0);
	}

	/** Ticks of falling (from now) until your eyes are down at the top of their head, at most 30. */
	private int ticksToHead() {
		double y = mc.player.getEyeY(), vy = mc.player.getDeltaMovement().y, top = target.getBoundingBox().maxY;
		for (int t = 1; t <= 30; t++) {
			vy = (vy - 0.08) * 0.98;
			y += vy;
			if (y <= top + 0.5) return t;
		}
		return 30;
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
		if (crystalByThem()) return;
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
		boolean overThem = !high && flat < 16;
		if (overThem) {
			// Low and close (right after a hit): straight up on rockets. Steering at them from here
			// just circles them low, turning round every time it passes over
			lookAtTargetFlat(-72);
			if (flat < 4) aimYaw = mc.player.getYRot();
		} else {
			// Climbing steep while low, levelling off up there, slowing down (nose up a touch) once close
			lookAtTargetFlat(!high ? -38 : flat < 20 ? -6 : 2);
		}
		boolean slow = overThem ? speed < 1.2 || velocity.y < 0.6 : speed < 1.6;
		if (rockets.get() && wait == 0 && rocketCooldown == 0 && (!high && slow || high && speed < 0.55 && flat > 12)) {
			int rocket = hotbar(s -> s.is(Items.FIREWORK_ROCKET));
			if (rocket >= 0 && hold(rocket)) {
				rightClick();
				rocketCooldown = overThem ? 12 : 25;
			}
		}
		// High enough and close enough to come down on them steeply: dive (not onto a crystal)
		if (above >= climbTo - 1 && flat <= above * 1.1 && !crystalByThem()) {
			diveRocket = diveSwapped = false;
			go(Stage.DIVE);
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
	 * Rockets straight down at them still gliding (a dive this steep keeps the fall distance counting,
	 * so the whole drop goes into the smash), and swaps the chestplate on just in time for the glide
	 * to end as they come into reach: then the mace is already out and the hit lands at full speed.
	 */
	private void dive() {
		if (!mc.player.isFallFlying()) {
			if (diveSwapped) glideEndTicks = Mth.clamp(swapTicks, 1, 6);
			plannedFall = Math.max(mc.player.fallDistance, MaceDamage.MIN_FALL + 1);
			go(Stage.DROP);
			drop();
			return;
		}
		if (diveSwapped) swapTicks++;
		AABB box = target.getBoundingBox();
		Vec3 eye = mc.player.getEyePosition();
		lookAt(new Vec3(target.getX(), box.minY + box.getYsize() * 0.6, target.getZ()));
		double above = mc.player.getY() - target.getY();
		Vec3 to = target.position().subtract(mc.player.position());
		Vec3 v = mc.player.getDeltaMovement();
		boolean passed = v.y < 0 && v.x * to.x + v.z * to.z < 0 && Math.hypot(to.x, to.z) > 3;
		if (!diveSwapped && above > CRYSTAL_COMMIT && crystalByThem()) {
			// A crystal by them while still well up: pull up and wait it out. Once the chestplate's
			// going on (or this close) the hit goes ahead: pulling out right on top of them is worse
			crystalAborts++;
			log("crystal by them, pulling up from " + fmt(above));
			go(Stage.CLIMB);
			return;
		}
		if (!diveSwapped && (above < 2.5 || passed || stageTicks > 80)) {
			// Too low or gone past without committing: pull up and come round again
			go(Stage.CLIMB);
			return;
		}
		if (wait > 0) return;
		// Rocket first, for the speed down
		if (!diveRocket && rockets.get() && stageTicks < 12) {
			int rocket = hotbar(s -> s.is(Items.FIREWORK_ROCKET));
			if (rocket >= 0) {
				if (hold(rocket)) {
					rightClick();
					diveRocket = true;
				}
				return;
			}
		}
		if (diveSwapped) {
			// Mace out while the glide winds down, so the hit can land the tick it ends
			hold(MaceDamage.bestMace(mc.player, target, Math.max(above, MaceDamage.MIN_FALL + 1)));
			return;
		}
		int plate = hotbar(ElytraMaceAuraModule::chestplate);
		if (plate < 0 && !packetDrop.get()) {
			// Nothing to end the glide with
			go(Stage.CLIMB);
			return;
		}
		if (plate >= 0 && !hold(plate)) return;
		int reachIn = ticksToReach();
		if (reachIn < 0 || reachIn > glideEndTicks + 1) return;
		if (plate >= 0) rightClick();
		else {
			mc.getConnection().send(new ServerboundPlayerCommandPacket(mc.player, ServerboundPlayerCommandPacket.Action.START_FALL_FLYING));
			mc.player.stopFallFlying();
		}
		diveSwapped = true;
		swapTicks = 0;
	}

	/**
	 * An end crystal that's been sitting within Crystal Range of them for a while, with Crystal Abort
	 * on. A crystal PvPer has crystals going down and blowing up by them all the time; those last a few
	 * ticks and counting them would call off every dive. One left standing is waiting for you to land.
	 */
	private boolean crystalByThem() {
		if (!crystalAbort.get() || target == null) return false;
		return !mc.level.getEntitiesOfClass(EndCrystal.class, target.getBoundingBox().inflate(crystalRange.get()),
			crystal -> crystal.isAlive() && crystal.tickCount >= STANDING_CRYSTAL_TICKS).isEmpty();
	}

	/**
	 * Ticks until they're in reach on this line: still gliding straight for as long as the glide takes
	 * to end, then falling free. -1 if it doesn't get there soon.
	 */
	private int ticksToReach() {
		Vec3 p = mc.player.getEyePosition();
		Vec3 v = mc.player.getDeltaMovement();
		AABB box = target.getBoundingBox();
		double reach = mc.player.entityInteractionRange() - 0.3;
		for (int t = 1; t <= 14; t++) {
			if (t > glideEndTicks) v = new Vec3(v.x * 0.91, (v.y - 0.08) * 0.98, v.z * 0.91);
			p = p.add(v);
			if (box.move(targetVelocity.scale(t)).distanceToSqr(p) <= reach * reach) return t;
		}
		return -1;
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
		// Falling: mace out, eyes on them, steering onto them
		int mace = MaceDamage.bestMace(mc.player, target, Math.max(plannedFall, MaceDamage.MIN_FALL + 1));
		if (wait == 0) hold(mace);
		AABB box = target.getBoundingBox();
		Vec3 eye = mc.player.getEyePosition();
		int toHead = ticksToHead();
		// Aim where they'll be in a moment, not where they were
		AABB aimBox = hitAssist.get() ? box.move(targetVelocity.scale(Math.min(toHead, 3))) : box;
		lookAt(new Vec3(Mth.clamp(eye.x, aimBox.minX + 0.15, aimBox.maxX - 0.15), Mth.clamp(eye.y, aimBox.minY + 0.3, aimBox.maxY - 0.2), Mth.clamp(eye.z, aimBox.minZ + 0.15, aimBox.maxZ - 0.15)));
		if (airSteer.get()) {
			// Where they'll be when we're down at their head, against where our own drift takes us by then
			Vec3 them = target.position().add(targetVelocity.scale(toHead));
			Vec3 v = mc.player.getDeltaMovement();
			double coast = (1 - Math.pow(0.91, toHead)) / 0.09;
			steerTowards(them.x - (mc.player.getX() + v.x * coast), them.z - (mc.player.getZ() + v.z * coast), 0.35);
		} else {
			pressForward(Math.hypot(target.getX() - mc.player.getX(), target.getZ() - mc.player.getZ()) > 0.6);
		}
		if (smash()) {
			go(Stage.RECOVER);
			return;
		}
		// Gone past their feet without a hit: missed
		if (eye.y < box.minY - 0.5 && (windRun || catchFall.get() && mc.player.fallDistance > 3)) {
			log("missed: fell past them, fall " + fmt(mc.player.fallDistance) + ", holding " + mc.player.getMainHandItem().getItem());
			go(Stage.RECOVER);
		}
	}

	/** Hits them if the mace is out, a smash is on, and they're under the crosshair in reach. */
	private boolean smash() {
		if (!mc.player.getMainHandItem().is(Items.MACE) || mc.player.isFallFlying() || mc.player.fallDistance <= 1.5) return false;
		Vec3 eye = mc.player.getEyePosition();
		double reach = mc.player.entityInteractionRange();
		AABB box = target.getBoundingBox();
		if (box.distanceToSqr(eye) > reach * reach) return false;
		Vec3 end = eye.add(mc.player.getViewVector(1).scale(reach));
		AABB aimed = hitAssist.get() ? box.inflate(0.3) : box;
		if (mc.crosshairPickEntity != target && aimed.clip(eye, end).isEmpty() && !aimed.contains(eye)) return false;
		if (windRun && moreFallComing(eye, box, reach)) return false;
		lastSmashFall = mc.player.fallDistance;
		smashes++;
		hitTarget = target;
		hitHealth = target.getHealth() + target.getAbsorptionAmount();
		hitCheck = 10;
		log("smash: fall " + fmt(mc.player.fallDistance) + ", gliding " + mc.player.isFallFlying() + ", holding " + mc.player.getMainHandItem().getItem()
			+ ", their health " + fmt(hitHealth) + ", reach " + fmt(Math.sqrt(box.distanceToSqr(eye))) + ", ping " + ping());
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
		if (target != null) lookAtTargetFlat(-30);
		if (!elytraOn()) return;
		if (canPressJump() && wait == 0) pressJump(true);
	}

	// ---------------------------------------------------------------- log

	/** A line in latest.log, so a run on a real server can be gone through afterwards. */
	private void log(String what) {
		Vec3 me = mc.player == null ? Vec3.ZERO : mc.player.position();
		String where = target == null || mc.player == null ? "" : " [" + fmt(me.y - target.getY()) + " up, " + fmt(Math.hypot(target.getX() - me.x, target.getZ() - me.z)) + " out]";
		FemboyWare.LOGGER.info("[Elytra Mace Aura] " + what + where);
	}

	private static String fmt(double value) {
		return String.format(java.util.Locale.ROOT, "%.1f", value);
	}

	private int ping() {
		var info = mc.getConnection() == null ? null : mc.getConnection().getPlayerInfo(mc.player.getUUID());
		return info == null ? -1 : info.getLatency();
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
		float follow = 1 - (float) Math.exp(-aimSpeed.get() * (stage == Stage.DROP || stage == Stage.DIVE ? hitAssist.get() ? 3.5 : 2.2 : 1) * seconds);
		float wobble = 0.85f + random.nextFloat() * 0.3f;
		mouse.turn(yawDelta * follow * wobble, pitchDelta * follow * wobble);
	}
}
