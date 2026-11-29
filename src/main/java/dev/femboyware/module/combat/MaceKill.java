/*
 * Based on MaceKill from Trouser-Streak by etianl (https://github.com/etianl/Trouser-Streak).
 * Credit to etianl for the technique: before a mace hit, spam rotation packets to raise the
 * server's move allowance, report a position high above you, report your real position again so
 * the server counts the drop as a fall, then let the attack through as a smash. Follow-up hits
 * from higher up get past totems. Rewritten as Aura's Mace page; follow-up hits are spread one per
 * tick so each stays inside the server's 5 move packets a tick.
 */
package dev.femboyware.module.combat;

import dev.femboyware.event.PacketEvent;
import dev.femboyware.setting.BoolSetting;
import dev.femboyware.setting.NumberSetting;
import dev.femboyware.setting.Setting;
import dev.femboyware.util.ChatUtil;
import dev.femboyware.util.InventoryUtil;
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

	private final BoolSetting enabled;
	private final BoolSetting maceSwitch;
	private final NumberSetting fallHeight;
	private final NumberSetting spamPackets;
	private final BoolSetting ceilingCheck;
	private final BoolSetting disableWhenBlocked;
	private final BoolSetting noBounce;
	private final BoolSetting bypassTotems;
	private final NumberSetting attacks;
	private final NumberSetting heightIncrease;
	private final BoolSetting swing;
	private final BoolSetting useOffset;
	private final NumberSetting offsetHorizontal;
	private final NumberSetting offsetY;
	private final BoolSetting debug;

	private Vec3 home;
	private LivingEntity pending;
	private int height;
	private int previousSlot = -1;
	private int ticks, lastFakeTick = -100;
	private volatile int bounceTicks, bounces, flagTicks, flagHeight;
	// Bypass Totems follow-ups still to send, one per tick
	private LivingEntity followTarget;
	private int followUps;

	public MaceKill(Function<Setting<?>, Setting<?>> add, BooleanSupplier page) {
		enabled = bool(add, "Mace Kill", "Fake a big fall before every mace hit for huge smash damage (port of Trouser-Streak's MaceKill by etianl). Servers whose anticheat checks movement rubberband it", false, page);
		BooleanSupplier on = () -> page.getAsBoolean() && enabled.get();
		maceSwitch = bool(add, "Mace Switch", "Hit with the mace in your hotbar every time (swapped to for the hit and back after), even when no fall can be faked", true, on);
		fallHeight = num(add, "Fall Height", "Fakes a fall from this many blocks (vanilla: up to 19 with 3 Spam Packets, 22 with 4; Paper allows far more)", 19, 1, 169, 1, on);
		spamPackets = num(add, "Spam Packets", "Rotation packets sent first. The server allows 5 move packets a tick and anything more makes it reject the fall, so 3 leaves room for your normal one", 3, 1, 17, 1, on);
		ceilingCheck = bool(add, "Ceiling Check", "Lower the fall height to the free space above you so the server doesn't rubberband you", true, on);
		disableWhenBlocked = bool(add, "Skip Blocking", "Don't fake the fall if the target is blocking or can't be hurt (a blocked smash leaves you with the fall damage)", true, on);
		noBounce = bool(add, "No Bounce", "Ignore the server stopping your fall after a smash, so you don't hang in the air", true, on);
		bypassTotems = bool(add, "Bypass Totems", "Hit again on each of the next ticks from higher up, so each hit beats the last one's damage cooldown and gets past a totem. Every tick has its own move limit: on vanilla rules keep the highest fall at 20 or less (e.g. Fall Height 2, Increase 9); Paper allows far more (e.g. 49 height, 8 spam packets, 9 increase)", false, on);
		BooleanSupplier totems = () -> on.getAsBoolean() && bypassTotems.get();
		attacks = num(add, "Totem Attacks", "Hits per swing with Bypass Totems (the first plus one per following tick)", 3, 1, 3, 1, totems);
		heightIncrease = num(add, "Height Increase", "Blocks added to the fall for each follow-up hit", 9, 1, 100, 1, totems);
		swing = bool(add, "Follow-up Swing", "Swing your arm on follow-up hits", true, totems);
		useOffset = bool(add, "Use Offset", "Nudge your position after the hits so a missed smash doesn't land you with the fall damage", true, on);
		BooleanSupplier offset = () -> on.getAsBoolean() && useOffset.get();
		offsetHorizontal = num(add, "Horizontal Offset", "Sideways nudge after the hits", 0.05, 0, 0.99, 0.01, offset);
		offsetY = num(add, "Y Offset", "Upward nudge after the hits (keep some: it clears the fake fall if the smash missed)", 0.01, 0, 0.99, 0.01, offset);
		debug = bool(add, "Mace Debug", "Say in chat what each hit did: the fall it faked, why it skipped one, or that the server rubberbanded it", false, on);
	}

	private static NumberSetting num(Function<Setting<?>, Setting<?>> add, String name, String desc, double def, double min, double max, double step, BooleanSupplier visible) {
		return (NumberSetting) add.apply(new NumberSetting(name, desc, def, min, max, step).visibleWhen(visible));
	}

	private static BoolSetting bool(Function<Setting<?>, Setting<?>> add, String name, String desc, boolean def, BooleanSupplier visible) {
		return (BoolSetting) add.apply(new BoolSetting(name, desc, def).visibleWhen(visible));
	}

	public boolean isOn() {
		return enabled.get();
	}

	/** With Mace Switch, a mace anywhere in the hotbar counts as holding one. */
	public boolean hasMace() {
		return mc.player.getMainHandItem().is(Items.MACE) || (maceSwitch.get() && InventoryUtil.findHotbar(stack -> stack.is(Items.MACE)) >= 0);
	}

	public void reset() {
		pending = null;
		stopFollowUps();
		bounceTicks = bounces = flagTicks = 0;
		previousSlot = -1;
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
		if (!enabled.get() || !bypassTotems.get() || mc.player == null || mc.getConnection() == null || target == null) {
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
		int next = height + heightIncrease.getInt();
		if (ceilingCheck.get() && freeSpaceAbove(next) < next) {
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

	private void say(String message) {
		if (debug.get()) ChatUtil.chat("Mace Kill: " + message);
	}

	/** Spots the server rubberbanding a fake fall, and drops the smash's stop-falling velocity. Netty thread. */
	public void onPacketReceive(PacketEvent event) {
		if (!enabled.get() || mc.player == null) return;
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
		if (!enabled.get()) return;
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
		if (mc.player.isPassenger()) {
			say("skipped: you're riding something");
			return;
		}
		if (!(target instanceof LivingEntity living) || !living.isAlive()) return;
		if (disableWhenBlocked.get() && (living.isBlocking() || living.isInvulnerable() || living.hasInfiniteMaterials())) {
			say("skipped: target is blocking or can't be hurt");
			return;
		}

		height = fallHeight.getInt();
		if (ceilingCheck.get()) height = Math.min(height, freeSpaceAbove(height + (bypassTotems.get() ? (attacks.getInt() - 1) * heightIncrease.getInt() : 0)));
		if (height < 2) {
			say("skipped: only " + height + " blocks of open space above you (needs 2+, the more the better). Fight under open sky");
			return;
		}
		if (followUps > 0) {
			say("skipped: Bypass Totems follow-ups are still going");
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
		say("faked a " + height + " block fall" + (height < fallHeight.getInt() ? " (ceiling limited it from " + fallHeight.getInt() + ")" : ""));
	}

	public void onPostAttack(Entity target) {
		LivingEntity living = pending;
		pending = null;
		if (living != null && living == target) {
			// Follow-ups go out on the next ticks, while the target's damage cooldown (10 ticks) still lasts
			if (bypassTotems.get() && attacks.getInt() > 1) {
				followTarget = living;
				followUps = attacks.getInt() - 1;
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
