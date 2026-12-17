/*
 * Based on MaceKill from Trouser-Streak by etianl (https://github.com/etianl/Trouser-Streak).
 * Credit to etianl for the technique: before a mace hit, spam rotation packets to raise the
 * server's move allowance, report a position high above you, report your real position again so
 * the server counts the drop as a fall, then let the attack through as a smash. Follow-up hits
 * from higher up get past totems. Rewritten as Aura's Mace page; Bypass Totems follow-ups go out in the
 * first hit's tick (or one per tick), with falls worked out to beat the totem. Mace Mode Fly (a real climb and drop)
 * is femboyware's own.
 * Mace Mode Trouser Streak runs the MaceKill as it is: every follow-up in the same tick, no ceiling check.
 */
package dev.femboyware.module.combat;

import dev.femboyware.event.PacketEvent;
import dev.femboyware.setting.BoolSetting;
import dev.femboyware.setting.EnumSetting;
import dev.femboyware.setting.NumberSetting;
import dev.femboyware.setting.Setting;
import dev.femboyware.util.ChatUtil;
import dev.femboyware.util.InventoryUtil;
import dev.femboyware.util.MaceDamage;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.function.BooleanSupplier;
import java.util.function.Function;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.network.protocol.game.ClientboundPlayerPositionPacket;
import net.minecraft.network.protocol.game.ClientboundSetEntityMotionPacket;
import net.minecraft.network.protocol.game.ServerboundInteractPacket;
import net.minecraft.network.protocol.game.ServerboundMovePlayerPacket;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * Aura's Mace Kill: turns every mace hit into a smash from a fake fall. Port of Trouser-Streak's
 * MaceKill (credit: etianl). Mace damage scales with fall distance, so a 19 block fake fall hits
 * very hard. Needs a server without an anticheat that checks movement.
 */
public class MaceKill {
	private static final Minecraft mc = Minecraft.getInstance();

	private final BooleanSupplier enabled;
	private final BoolSetting maceSwitch;
	private final NumberSetting fallHeight;
	private final NumberSetting spamPackets;
	private final BoolSetting ceilingCheck;
	private final BoolSetting noClipRoof;
	private final BoolSetting disableWhenBlocked;
	private final BoolSetting noBounce;
	private final BoolSetting bypassTotems;
	private final NumberSetting attacks;
	public enum Timing { SAME_TICK, NEXT_TICKS }
	private final EnumSetting<Timing> totemTiming;
	private final BoolSetting autoHeight;
	private final NumberSetting heightIncrease;
	/** A follow-up has to get this much past their defences: the totem leaves 1 health and 8 absorption, plus 1 to spare. */
	private static final double TOTEM_HEALTH = 10;
	private final BoolSetting swing;
	private final BoolSetting useOffset;
	private final NumberSetting offsetHorizontal;
	private final NumberSetting offsetY;
	private final BoolSetting debug;
	public enum Mode { FAKE_FALL, TROUSER_STREAK, FLY, WIND_CHARGE }
	/** The standalone module's modes: no Fly there. */
	public enum FakeMode { FAKE_FALL, TROUSER_STREAK }
	private final EnumSetting<Mode> mode;
	private final EnumSetting<FakeMode> fakeMode;
	private final NumberSetting flyHeight;
	private final NumberSetting riseSpeed;
	private final NumberSetting diveSpeed;
	private final NumberSetting followSpeed;
	private final NumberSetting startRange;
	private final NumberSetting flyDelay;
	private final NumberSetting windRange;
	private final NumberSetting windDelay;
	private final BoolSetting windLowest;

	private enum FlyState { IDLE, RISING, FALLING }
	private FlyState flyState = FlyState.IDLE;
	private double peakY;
	private int flyWait, flyAirTicks;

	private Vec3 home;
	private LivingEntity pending;
	private int height;
	private int previousSlot = -1;
	private int ticks, lastFakeTick = -100;
	private volatile int bounceTicks, bounces, flagTicks, flagHeight;
	// Bypass Totems follow-ups still to send, one per tick
	private LivingEntity followTarget;
	private int followUps;
	// Bypass Totems follow-up falls for the current swing, and how many have gone out
	private int[] plan = new int[0];
	private int planned;

	/** Aura's Mace page: a Mace Kill switch, and Mace Mode to pick Fake Fall or Fly. */
	public MaceKill(Function<Setting<?>, Setting<?>> add, BooleanSupplier page) {
		this(add, page, false);
	}

	/**
	 * {@code standalone}: for a module of its own. No on/off switch (the module is the switch) and
	 * no Mace Mode: always Fake Fall.
	 */
	public MaceKill(Function<Setting<?>, Setting<?>> add, BooleanSupplier page, boolean standalone) {
		if (standalone) {
			enabled = () -> true;
			mode = null;
			fakeMode = (EnumSetting<FakeMode>) add.apply(new EnumSetting<>("Mode", "Fake Fall: femboyware's version (ceiling check, Bypass Totems follow-ups spread one per tick). Trouser Streak: Trouser-Streak's MaceKill exactly as it is (every follow-up in the same tick, no ceiling check; high falls and totem bypass are Paper/Spigot only)", FakeMode.FAKE_FALL).visibleWhen(page));
		} else {
			BoolSetting toggle = bool(add, "Mace Kill", "Hit with the mace for smash damage. Mace Mode picks how the fall happens: Fake Fall fakes one with packets before each hit (port of Trouser-Streak's MaceKill by etianl), Trouser Streak runs that MaceKill exactly as it is, Fly really flies you up and drops you on the target", false, page);
			enabled = toggle::get;
			fakeMode = null;
			mode = (EnumSetting<Mode>) add.apply(new EnumSetting<>("Mace Mode", "Fake Fall: a packet fall before each hit, you stay on the ground (movement anticheats rubberband it). Trouser Streak: Trouser-Streak's MaceKill exactly as it is (every follow-up in the same tick, no ceiling check; high falls and totem bypass are Paper/Spigot only). Fly: really fly up and drop on the target (flying checks flag the climb). Wind Charge: throws a wind charge at your feet when they're close and smashes them on the way down, a real fall any server takes (wind charges in your hotbar)", Mode.FAKE_FALL).visibleWhen(() -> page.getAsBoolean() && enabled.getAsBoolean()));
		}
		BooleanSupplier on = () -> page.getAsBoolean() && fakeOn();
		BooleanSupplier ours = () -> on.getAsBoolean() && !trouser();
		BooleanSupplier flyOn = () -> page.getAsBoolean() && flyOn();
		// Fly settings only exist where Mace Mode does; flyOn() is never true without them
		flyHeight = standalone ? null : num(add, "Fly Height", "Blocks to fly up before dropping (more = harder smash; a ceiling stops it sooner)", 8, 2, 40, 1, flyOn);
		riseSpeed = standalone ? null : num(add, "Rise Speed", "Blocks a tick going up", 1.0, 0.2, 5, 0.1, flyOn);
		diveSpeed = standalone ? null : num(add, "Dive Speed", "Blocks a tick coming down (0 = just fall with gravity)", 0, 0, 5, 0.1, flyOn);
		followSpeed = standalone ? null : num(add, "Follow Speed", "Blocks a tick to drift towards the target while up in the air, so you come down on them", 0.3, 0, 1.5, 0.05, flyOn);
		startRange = standalone ? null : num(add, "Start Range", "Take off when the target is this close (flat distance)", 3.5, 1, 8, 0.1, flyOn);
		flyDelay = standalone ? null : num(add, "Fly Delay", "Ticks on the ground after landing before flying up again", 2, 0, 40, 1, flyOn);
		BooleanSupplier windOn = () -> page.getAsBoolean() && windOn();
		windRange = standalone ? null : num(add, "Wind Range", "Throw the wind charge when they're this close (flat distance)", 2.5, 0.5, 5, 0.1, windOn);
		windDelay = standalone ? null : num(add, "Wind Delay", "Ticks on the ground after landing before the next wind charge", 2, 0, 40, 1, windOn);
		windLowest = standalone ? null : bool(add, "Hit Lowest", "Hold the hit until the last tick they're still in reach on the way down, so every block of the fall counts (off: hit as soon as the fall is a smash)", true, windOn);
		maceSwitch = bool(add, "Mace Switch", "Hit with the mace in your hotbar every time (swapped to for the hit and back after), even when no fall can be faked", true, () -> page.getAsBoolean() && enabled.getAsBoolean());
		fallHeight = num(add, "Fall Height", "Fakes a fall from this many blocks: set it to the most your server takes without rubberbanding (vanilla: up to 19 with 3 Spam Packets, 22 with 4; Paper allows far more). Bypass Totems follow-ups never go higher", 19, 1, standalone ? 30 : 169, 1, on);
		spamPackets = num(add, "Spam Packets", "Rotation packets sent first. The server allows 5 move packets a tick and anything more makes it reject the fall, so 3 leaves room for your normal one", 3, 1, 17, 1, on);
		ceilingCheck = bool(add, "Ceiling Check", "Lower the fall height to the free space above you so the server doesn't rubberband you", true, ours);
		noClipRoof = bool(add, "NoClip Roof", "While NoClip (or NoClip Aura) is on, a roof doesn't cut the fall short: the fake fall goes straight up through it to the full Fall Height. Works where the server lets NoClip through blocks", true, () -> ours.getAsBoolean() && ceilingCheck.get());
		disableWhenBlocked = bool(add, "Skip Blocking", "Don't fake the fall if the target is blocking or can't be hurt (a blocked smash leaves you with the fall damage)", true, on);
		noBounce = bool(add, "No Bounce", "Ignore the server stopping your fall after a smash, so you don't hang in the air", true, on);
		bypassTotems = bool(add, "Bypass Totems", "Kill them before their Auto Totem can put a new totem in: the first hit pops the totem, follow-up hits from higher up (each beating the last hit's damage cooldown) finish them right after. How much it can get through depends on Fall Height: with ~10 blocks it takes Density or a low target", false, on);
		BooleanSupplier totems = () -> on.getAsBoolean() && bypassTotems.get();
		attacks = num(add, "Totem Attacks", "Hits per swing with Bypass Totems (the first plus the follow-ups)", 3, 1, 3, 1, totems);
		totemTiming = (EnumSetting<Timing>) add.apply(new EnumSetting<>("Totem Timing", "Same Tick: every follow-up goes out right after the first hit, so the server takes them before their Auto Totem's swap (vanilla rules allow only ~10 blocks past the 5th move packet in a tick, so this needs Paper/Spigot). Next Ticks: one follow-up a tick (fits vanilla's move limits, but a fast Auto Totem swaps in time)", Timing.SAME_TICK).visibleWhen(() -> totems.getAsBoolean() && !trouser()));
		autoHeight = bool(add, "Auto Height", "Work the falls out from their health, armor and Protection, with Fall Height as the most the server takes: when a follow-up can kill through the popped totem, the first hit falls just far enough to pop it and each follow-up just far enough to beat the last hit by the totem's 1 health and 8 absorption; when none can (they're too healthy or armored for your Fall Height), one full hit. Off: Fall Height, then Height Increase more each follow-up (the first hit crits and follow-ups can't, so small increases do nothing)", true, totems);
		heightIncrease = num(add, "Height Increase", "Blocks added to the fall for each follow-up hit", 9, 1, 100, 1, () -> totems.getAsBoolean() && !autoHeight.get());
		swing = bool(add, "Follow-up Swing", "Swing your arm on follow-up hits", true, totems);
		useOffset = bool(add, "Use Offset", "Nudge your position after the hits so a missed smash doesn't land you with the fall damage", true, on);
		BooleanSupplier offset = () -> on.getAsBoolean() && useOffset.get();
		offsetHorizontal = num(add, "Horizontal Offset", "Sideways nudge after the hits", 0.05, 0, 0.99, 0.01, offset);
		offsetY = num(add, "Y Offset", "Upward nudge after the hits (keep some: it clears the fake fall if the smash missed)", 0.01, 0, 0.99, 0.01, offset);
		debug = bool(add, "Mace Debug", "Say in chat what each hit did: the fall it faked, why it skipped one, or that the server rubberbanded it", false, () -> page.getAsBoolean() && enabled.getAsBoolean());
	}

	private static NumberSetting num(Function<Setting<?>, Setting<?>> add, String name, String desc, double def, double min, double max, double step, BooleanSupplier visible) {
		return (NumberSetting) add.apply(new NumberSetting(name, desc, def, min, max, step).visibleWhen(visible));
	}

	private static BoolSetting bool(Function<Setting<?>, Setting<?>> add, String name, String desc, boolean def, BooleanSupplier visible) {
		return (BoolSetting) add.apply(new BoolSetting(name, desc, def).visibleWhen(visible));
	}

	/** The fake fall in front of each hit (Fake Fall or Trouser Streak), or 0. */
	public int fakeFallHeight() {
		return fakeOn() ? fallHeight.getInt() : 0;
	}

	/** Aura hits with the mace (either Mace Mode). */
	public boolean isOn() {
		return enabled.getAsBoolean();
	}

	/** Mace Kill is on and fakes falls (Fake Fall or Trouser Streak, not Fly). */
	public boolean fakeOn() {
		return enabled.getAsBoolean() && (mode == null || mode.is(Mode.FAKE_FALL) || mode.is(Mode.TROUSER_STREAK));
	}

	/** Trouser Streak mode: Trouser-Streak's MaceKill as it is, every hit of a swing in one tick. */
	private boolean trouser() {
		return mode != null ? mode.is(Mode.TROUSER_STREAK) : fakeMode.is(FakeMode.TROUSER_STREAK);
	}

	private boolean windOn() {
		return mode != null && enabled.getAsBoolean() && mode.is(Mode.WIND_CHARGE);
	}

	private boolean flyOn() {
		return mode != null && enabled.getAsBoolean() && mode.is(Mode.FLY);
	}

	/**
	 * Mace Fly, once a tick before you move: take off near the target, climb to Fly Height, then
	 * drop on it. Steering is done by setting your motion, so the server sees you really move.
	 */
	public void flyTick(LivingEntity target) {
		if (windOn() && mc.player != null) {
			windTick(target);
			return;
		}
		if (!flyOn() || mc.player == null) {
			flyState = FlyState.IDLE;
			return;
		}
		if (mc.player.isPassenger() || mc.player.isInWater() || mc.player.isInLava() || mc.player.isFallFlying() || mc.player.getAbilities().flying) {
			flyState = FlyState.IDLE;
			return;
		}
		switch (flyState) {
			case IDLE -> {
				if (flyWait > 0) {
					flyWait--;
					return;
				}
				if (target == null || !target.isAlive() || !mc.player.onGround() || !hasMace()) return;
				if (flatDistance(target) > startRange.get()) return;
				int room = freeSpaceAbove(flyHeight.getInt());
				if (room < 2) {
					say("fly skipped: only " + room + " blocks of open space above you");
					flyWait = 10;
					return;
				}
				peakY = mc.player.getY() + room;
				flyAirTicks = 0;
				flyState = FlyState.RISING;
				say("flying up " + room + " blocks");
				rise();
			}
			case RISING -> {
				flyAirTicks++;
				if (target == null || mc.player.getY() >= peakY - 0.05 || (flyAirTicks > 1 && mc.player.verticalCollision) || flyAirTicks > 60) {
					flyState = FlyState.FALLING;
					Vec3 v = mc.player.getDeltaMovement();
					mc.player.setDeltaMovement(v.x, 0, v.z);
					return;
				}
				rise();
				steer(target);
			}
			case FALLING -> {
				if (mc.player.onGround()) {
					flyState = FlyState.IDLE;
					flyWait = flyDelay.getInt();
					return;
				}
				steer(target);
				if (diveSpeed.get() > 0) {
					Vec3 v = mc.player.getDeltaMovement();
					mc.player.setDeltaMovement(v.x, Math.min(v.y, -diveSpeed.get()), v.z);
				}
			}
		}
	}

	/**
	 * Mace Wind Charge, once a tick before you move: on the ground with them close, throws a wind
	 * charge at your feet (looking straight down for the throw only, swapped to and back in the same
	 * tick), then waits out the climb and the fall. Aura's hit comes on the way down.
	 */
	private void windTick(LivingEntity target) {
		if (mc.player.isPassenger() || mc.player.isInWater() || mc.player.isInLava() || mc.player.isFallFlying() || mc.player.getAbilities().flying) {
			flyState = FlyState.IDLE;
			return;
		}
		switch (flyState) {
			case IDLE -> {
				if (flyWait > 0) {
					flyWait--;
					return;
				}
				if (target == null || !target.isAlive() || !mc.player.onGround() || !hasMace() || dev.femboyware.util.Mc.screen() != null) return;
				if (flatDistance(target) > windRange.get()) return;
				int charge = InventoryUtil.findHotbar(stack -> stack.is(Items.WIND_CHARGE));
				if (charge < 0) {
					say("wind charge skipped: none in your hotbar");
					flyWait = 20;
					return;
				}
				if (mc.player.getCooldowns().isOnCooldown(mc.player.getInventory().getItem(charge))) return;
				// The swing has to be charged by the time we come down, or the smash loses its crit
				if (mc.player.getAttackStrengthScale(12f) < 0.95f) return;
				if (freeSpaceAbove(3) < 3) {
					say("wind charge skipped: no open space above you");
					flyWait = 10;
					return;
				}
				float pitch = mc.player.getXRot();
				InventoryUtil.withSlot(charge, InventoryUtil.SwitchMode.SILENT, () -> {
					mc.player.setXRot(90f);
					mc.gameMode.useItem(mc.player, InteractionHand.MAIN_HAND);
					mc.player.swing(InteractionHand.MAIN_HAND);
					mc.player.setXRot(pitch);
				});
				flyAirTicks = 0;
				flyState = FlyState.RISING;
				say("wind charge thrown");
			}
			case RISING -> {
				flyAirTicks++;
				if (!mc.player.onGround() && mc.player.getDeltaMovement().y <= 0) flyState = FlyState.FALLING;
				else if (flyAirTicks > 10 && mc.player.onGround()) {
					// The charge didn't throw us (it missed, or the server ate it)
					flyState = FlyState.IDLE;
					flyWait = windDelay.getInt();
				}
			}
			case FALLING -> {
				if (mc.player.onGround()) {
					flyState = FlyState.IDLE;
					flyWait = windDelay.getInt();
				}
			}
		}
	}

	/** Aura waits with its hit while Mace Fly climbs, and until the fall is big enough to smash. */
	public boolean holdsHit(LivingEntity target) {
		if (windOn() && mc.player != null) {
			if (flyState == FlyState.RISING) return true;
			if (flyState != FlyState.FALLING) return false;
			if (mc.player.fallDistance <= 1.5) return true;
			return windLowest.get() && target != null && moreFallInReach(target);
		}
		if (!flyOn() || mc.player == null) return false;
		return flyState == FlyState.RISING || (flyState == FlyState.FALLING && mc.player.fallDistance <= 1.5);
	}

	/**
	 * Still falling next tick with them still in reach and no ground in the way: waiting a tick adds a
	 * block or so to the smash.
	 */
	private boolean moreFallInReach(LivingEntity target) {
		Vec3 v = mc.player.getDeltaMovement();
		double dy = (v.y - 0.08) * 0.98;
		if (dy >= 0) return false;
		if (!mc.level.noCollision(mc.player, mc.player.getBoundingBox().move(v.x, dy - 0.1, v.z))) return false;
		Vec3 eye = mc.player.getEyePosition().add(v.x, dy, v.z);
		AABB box = target.getBoundingBox().move(target.getDeltaMovement());
		Vec3 near = new Vec3(Math.clamp(eye.x, box.minX, box.maxX), Math.clamp(eye.y, box.minY, box.maxY), Math.clamp(eye.z, box.minZ, box.maxZ));
		double reach = mc.player.entityInteractionRange() - 0.3;
		return eye.distanceToSqr(near) < reach * reach;
	}

	private void rise() {
		Vec3 v = mc.player.getDeltaMovement();
		mc.player.setDeltaMovement(v.x, Math.min(riseSpeed.get(), peakY - mc.player.getY()), v.z);
	}

	/** Drift towards the target, stopping about a block short so you don't fly past. */
	private void steer(LivingEntity target) {
		if (target == null || followSpeed.get() <= 0) return;
		double dx = target.getX() - mc.player.getX(), dz = target.getZ() - mc.player.getZ();
		double dist = Math.sqrt(dx * dx + dz * dz);
		double speed = Math.min(followSpeed.get(), Math.max(0, dist - 0.8));
		Vec3 v = mc.player.getDeltaMovement();
		if (speed <= 0 || dist < 1e-4) mc.player.setDeltaMovement(0, v.y, 0);
		else mc.player.setDeltaMovement(dx / dist * speed, v.y, dz / dist * speed);
	}

	private double flatDistance(Entity e) {
		double dx = e.getX() - mc.player.getX(), dz = e.getZ() - mc.player.getZ();
		return Math.sqrt(dx * dx + dz * dz);
	}

	/** With Mace Switch, a mace anywhere in the hotbar counts as holding one. */
	public boolean hasMace() {
		return mc.player.getMainHandItem().is(Items.MACE) || (maceSwitch.get() && InventoryUtil.findHotbar(stack -> stack.is(Items.MACE)) >= 0);
	}

	public void reset() {
		pending = null;
		stopFollowUps();
		bounceTicks = bounces = flagTicks = 0;
		// ticks only counts while on, so a fake fall from before turning off would block the first hit after
		lastFakeTick = ticks - 100;
		previousSlot = -1;
		flyState = FlyState.IDLE;
		flyWait = 0;
	}

	public void onTick() {
		ticks++;
		if (bounceTicks > 0) bounceTicks--;
		if (flagTicks > 0) flagTicks--;
		if (followUps > 0) followUp();
	}

	private void stopFollowUps() {
		followTarget = null;
		followUps = 0;
	}

	/**
	 * One Bypass Totems follow-up: its own spam packets and a fall {@code Height Increase} higher than
	 * the last, so it fits in this tick's move packets. Sending them all in the first hit's tick goes
	 * past the server's 5 a tick, which drops the allowed move to ~10 blocks and rubberbands them.
	 */
	private void followUp() {
		LivingEntity target = followTarget;
		if (--followUps <= 0) followTarget = null;
		if (!fakeOn() || !bypassTotems.get() || mc.player == null || mc.getConnection() == null || target == null) {
			stopFollowUps();
			return;
		}
		if (!target.isAlive() || target.isRemoved() || mc.player.isPassenger()) {
			say("follow-up skipped: target is gone or you're riding something");
			stopFollowUps();
			return;
		}
		Vec3 eye = mc.player.getEyePosition();
		AABB box = target.getBoundingBox();
		Vec3 near = new Vec3(Math.clamp(eye.x, box.minX, box.maxX), Math.clamp(eye.y, box.minY, box.maxY), Math.clamp(eye.z, box.minZ, box.maxZ));
		double range = mc.player.entityInteractionRange();
		if (eye.distanceToSqr(near) > range * range) {
			say("follow-up skipped: target out of reach");
			stopFollowUps();
			return;
		}
		if (planned >= plan.length) {
			stopFollowUps();
			return;
		}
		int next = plan[planned++];
		if (limitedByRoof() && freeSpaceAbove(next) < next) {
			say("follow-up skipped: no room for a " + next + " block fall above you");
			stopFollowUps();
			return;
		}
		int slot = -1;
		if (!mc.player.getMainHandItem().is(Items.MACE)) {
			int mace = maceSwitch.get() ? InventoryUtil.findHotbar(stack -> stack.is(Items.MACE)) : -1;
			if (mace < 0) {
				say("follow-up skipped: no mace to hit with");
				stopFollowUps();
				return;
			}
			slot = mc.player.getInventory().getSelectedSlot();
			InventoryUtil.select(mace);
		}

		height = next;
		lastFakeTick = ticks;
		home = mc.player.position();
		spam();
		fakeFall(height);
		watch(height);
		if (swing.get()) mc.player.swing(InteractionHand.MAIN_HAND);
		sendAttack(target);
		if (useOffset.get()) nudge();
		if (slot >= 0) InventoryUtil.select(slot);
		say("follow-up hit from a " + height + " block fall");
	}

	/**
	 * A follow-up in the first hit's own tick, so the server takes it before their Auto Totem's swap.
	 * No spam packets of its own: the first hit's already set this tick's move allowance.
	 */
	private boolean hitAgainNow(LivingEntity target) {
		int next = plan[planned++];
		if (!trouser() && limitedByRoof() && freeSpaceAbove(next) < next) {
			say("follow-up skipped: no room for a " + next + " block fall above you");
			return false;
		}
		height = next;
		fakeFall(height);
		watch(height);
		if (swing.get()) mc.player.swing(InteractionHand.MAIN_HAND);
		sendAttack(target);
		say("follow-up hit from a " + height + " block fall (same tick)");
		return true;
	}

	/**
	 * Bypass Totems: the falls for this swing. Inside the target's damage cooldown each hit only deals
	 * what it beats the last one by, so all the hits together deal the hardest one. The server crits
	 * the first hit (x1.5) unless you're sprinting; follow-ups never crit and swing at a fifth (the
	 * first hit just reset the cooldown). So with Auto Height, when a follow-up from at most
	 * {@code first} (Fall Height, the most the server takes) can get through a popped totem, the first
	 * hit is lowered to the least that pops it and each follow-up gets the least fall that beats the
	 * last hit by the totem's health after their armor and Protection. When none can, it's one full
	 * hit from {@code first}: a lowered hit plus weak follow-ups would deal less. Returns the first fall.
	 */
	private int planFalls(LivingEntity target, int first) {
		plan = new int[0];
		planned = 0;
		int follow = bypassTotems.get() ? attacks.getInt() - 1 : 0;
		if (follow == 0) return first;
		if (!autoHeight.get()) {
			plan = new int[follow];
			int h = first;
			for (int i = 0; i < follow; i++) plan[i] = h += heightIncrease.getInt();
			return first;
		}
		if (!MaceDamage.totem(target)) {
			say("no totem in their hands, so one full hit");
			return first;
		}
		ItemStack mace = mc.player.getMainHandItem();
		double swingDamage = MaceDamage.swing(mc.player, mace);
		boolean crit = !mc.player.isSprinting() && !mc.player.isInWater() && !mc.player.onClimbable();
		double pop = MaceDamage.fallToKill(mc.player, target, mace, crit, first);
		if (Double.isNaN(pop)) {
			say("a " + first + " block fall can't pop their totem, so one full hit");
			return first;
		}
		int low = Math.min(first, Math.max(2, (int) Math.ceil(pop + 0.25)));
		double last = MaceDamage.raw(swingDamage, mace, low, crit);
		double popLast = last;
		List<Integer> falls = new ArrayList<>();
		int h = low;
		for (int i = 0; i < follow; i++) {
			int next = h + 1;
			while (next <= first && MaceDamage.defended(target, mace, MaceDamage.raw(swingDamage * 0.2, mace, next, false) - last) < TOTEM_HEALTH) next++;
			if (next > first) break;
			falls.add(h = next);
			last = MaceDamage.raw(swingDamage * 0.2, mace, h, false);
		}
		if (falls.isEmpty()) {
			double past = MaceDamage.defended(target, mace, MaceDamage.raw(swingDamage * 0.2, mace, first, false) - popLast) - 1;
			say("can't kill through the totem: a follow-up from Fall Height " + first + " gets only " + String.format("%.1f", Math.max(0, past) / 2)
				+ " of the totem's 4.5 hearts after the pop (needs a higher fall, Density, or them lower), so one full hit");
			return first;
		}
		plan = new int[falls.size()];
		for (int i = 0; i < plan.length; i++) plan[i] = falls.get(i);
		if (debug.get()) {
			StringBuilder text = new StringBuilder().append(low);
			for (int f : plan) text.append(", ").append(f);
			say("falls planned: " + text);
		}
		return low;
	}

	private void say(String message) {
		if (debug.get()) ChatUtil.chat("Mace Kill: " + message);
	}

	/** Spots the server rubberbanding a fake fall, and drops the smash's stop-falling velocity. Netty thread. */
	public void onPacketReceive(PacketEvent event) {
		if (event.getPacket() instanceof ClientboundPlayerPositionPacket && flyOn() && flyState != FlyState.IDLE) {
			mc.execute(() -> {
				flyState = FlyState.IDLE;
				flyWait = 20;
				say("the server rubberbanded the fly, so it's waiting a second before trying again");
			});
		}
		if (!fakeOn() || mc.player == null) return;
		if (event.getPacket() instanceof ClientboundPlayerPositionPacket && flagTicks > 0) {
			flagTicks = 0;
			int h = flagHeight;
			mc.execute(() -> say("the server rubberbanded the " + h + " block fall, so no smash. Lower Fall Height, or Spam Packets by 1; if even 5 blocks gets rubberbanded, the server's anticheat blocks this"));
			return;
		}
		if (!noBounce.get() || bounceTicks <= 0 || bounces <= 0) return;
		if (!(event.getPacket() instanceof ClientboundSetEntityMotionPacket motion)) return;
		//? if >=26.1 {
		/*boolean own = motion.id() == mc.player.getId();
		*///?} else {
		boolean own = motion.getId() == mc.player.getId();
		//?}
		// One stop-falling velocity per smash; a Bypass Totems chain sends several
		if (own) {
			event.cancel();
			bounces--;
		}
	}

	public void onPreAttack(Entity target) {
		pending = null;
		previousSlot = -1;
		if (!isOn()) return;
		// An axe is going at their raised shield: no mace, no fake fall
		if (ShieldBreakerModule.axeHit(target)) return;
		// Every hit is made with the mace, even one that can't get a fake fall
		if (!mc.player.getMainHandItem().is(Items.MACE)) {
			int slot = maceSwitch.get() ? InventoryUtil.findHotbar(stack -> stack.is(Items.MACE)) : -1;
			if (slot < 0) {
				say("skipped: no mace " + (maceSwitch.get() ? "in your hotbar" : "in your hand"));
				return;
			}
			// The attack sends the new slot before its own packet
			previousSlot = mc.player.getInventory().getSelectedSlot();
			InventoryUtil.select(slot);
		}
		if (!fakeOn()) return;
		if (mc.player.isPassenger()) {
			say("skipped: you're riding something");
			return;
		}
		if (!(target instanceof LivingEntity living) || !living.isAlive()) return;
		if (disableWhenBlocked.get() && (living.isBlocking() || living.isInvulnerable() || living.hasInfiniteMaterials())) {
			say("skipped: target is blocking or can't be hurt");
			return;
		}
		if (trouser()) {
			// Trouser-Streak's MaceKill: spam, up, back down, then the hit (the game's own attack, right after this)
			stopFollowUps();
			height = planFalls(living, fallHeight.getInt());
			home = mc.player.position();
			spam();
			fakeFall(height);
			pending = living;
			watch(height);
			say("faked a " + height + " block fall (Trouser Streak)");
			return;
		}

		if (followUps > 0) {
			say("skipped: Bypass Totems follow-ups are still going");
			return;
		}
		height = planFalls(living, fallHeight.getInt());
		int wanted = height;
		int roofRoom = freeSpaceAbove(plan.length > 0 ? Math.max(height, plan[plan.length - 1]) : height);
		if (limitedByRoof()) height = Math.min(height, roofRoom);
		else if (roofRoom < height && ceilingCheck.get()) say("NoClip is on, so going through the roof " + (roofRoom + 1) + " blocks up");
		if (height < 2) {
			say("skipped: only " + height + " blocks of open space above you (needs 2+, the more the better). Fight under open sky");
			return;
		}
		// A second fake fall in the same server tick goes over its 5 move packets limit and gets rubberbanded
		if (ticks - lastFakeTick < 2) {
			say("skipped: hit again too soon after the last fake fall");
			return;
		}

		lastFakeTick = ticks;

		home = mc.player.position();
		spam();
		fakeFall(height);
		pending = living;
		watch(height);
		say("faked a " + height + " block fall" + (height < wanted ? " (ceiling limited it from " + wanted + ")" : ""));
	}

	public void onPostAttack(Entity target) {
		LivingEntity living = pending;
		pending = null;
		if (living != null && living == target) {
			if (trouser() || totemTiming.is(Timing.SAME_TICK)) {
				// Every follow-up right now, before their Auto Totem's swap reaches the server
				while (planned < plan.length && hitAgainNow(living)) {
				}
			} else if (plan.length > 0) {
				// Follow-ups go out on the next ticks, while the target's damage cooldown (10 ticks) still lasts
				followTarget = living;
				followUps = plan.length;
			}
			if (useOffset.get()) nudge();
		}
		if (previousSlot >= 0) InventoryUtil.select(previousSlot);
		previousSlot = -1;
	}

	private void spam() {
		for (int i = 0; i < spamPackets.getInt(); i++) {
			mc.getConnection().send(new ServerboundMovePlayerPacket.Rot(mc.player.getYRot(), mc.player.getXRot(), false, mc.player.horizontalCollision));
		}
	}

	/** Watches for the server rubberbanding this fall, and for the smash's stop-falling velocity. */
	private void watch(int blocks) {
		bounces++;
		bounceTicks = 10;
		flagHeight = blocks;
		flagTicks = 10;
	}

	private void nudge() {
		Vec3 offset = offsetHome();
		sendMove(offset);
		mc.player.setPos(offset);
	}

	/** Reports a spot {@code blocks} above home, then home again, so the server sees the drop as a fall. */
	private void fakeFall(int blocks) {
		sendMove(home.add(0, blocks, 0));
		sendMove(home);
		mc.player.setPos(home);
	}

	private void sendMove(Vec3 pos) {
		mc.getConnection().send(new ServerboundMovePlayerPacket.PosRot(pos.x, pos.y, pos.z, mc.player.getYRot(), mc.player.getXRot(), false, mc.player.horizontalCollision));
	}

	private void sendAttack(Entity target) {
		//? if >=26.1 {
		/*mc.getConnection().send(new net.minecraft.network.protocol.game.ServerboundAttackPacket(target.getId()));
		*///?} else {
		mc.getConnection().send(ServerboundInteractPacket.createAttackPacket(target, mc.player.isShiftKeyDown()));
		//?}
	}

	/** Ceiling Check caps the fall at the roof, unless NoClip Roof sends it through (NoClip or NoClip Aura is clipping you). */
	private boolean limitedByRoof() {
		return ceilingCheck.get() && !(noClipRoof.get() && dev.femboyware.module.movement.NoClipModule.clips(mc.player));
	}

	/** Whole blocks your hitbox can rise straight up before hitting something, up to {@code max}. */
	private int freeSpaceAbove(int max) {
		AABB box = mc.player.getBoundingBox();
		for (int i = 1; i <= max; i++) {
			if (!mc.level.noCollision(mc.player, box.move(0, i, 0))) return i - 1;
		}
		return max;
	}

	/** A nearby spot just above home that is safe to stand in, tried in a random order. */
	private Vec3 offsetHome() {
		double dx = offsetHorizontal.get();
		double dy = offsetY.get();
		List<Vec3> spots = new ArrayList<>(List.of(
			home.add(dx, dy, 0), home.add(-dx, dy, 0), home.add(0, dy, dx), home.add(0, dy, -dx),
			home.add(dx, dy, dx), home.add(-dx, dy, -dx), home.add(-dx, dy, dx), home.add(dx, dy, -dx)));
		Collections.shuffle(spots);
		for (Vec3 spot : spots) if (safe(spot)) return spot;
		Vec3 up = home.add(0, dy, 0);
		return safe(up) ? up : home;
	}

	private boolean safe(Vec3 pos) {
		BlockPos center = BlockPos.containing(pos);
		if (mc.level.getChunkSource().getChunkNow(center.getX() >> 4, center.getZ() >> 4) == null) return false;
		for (BlockPos p : BlockPos.betweenClosed(center.offset(-1, -1, -1), center.offset(1, 1, 1))) {
			BlockState state = mc.level.getBlockState(p);
			if (state.is(Blocks.LAVA) || state.is(Blocks.FIRE) || state.is(Blocks.SOUL_FIRE) || state.is(Blocks.MAGMA_BLOCK)
				|| state.is(Blocks.CAMPFIRE) || state.is(Blocks.SWEET_BERRY_BUSH) || state.is(Blocks.POWDER_SNOW)) return false;
		}
		AABB box = mc.player.getBoundingBox().move(pos.subtract(mc.player.position()));
		for (Entity e : mc.level.getEntities(mc.player, box)) if (e.canBeCollidedWith(mc.player)) return false;
		return mc.level.noCollision(mc.player, box);
	}
}
