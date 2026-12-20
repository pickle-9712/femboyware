package dev.femboyware.module.combat;

import dev.femboyware.FemboyWare;
import dev.femboyware.module.Category;
import dev.femboyware.module.Module;
import dev.femboyware.setting.BoolSetting;
import dev.femboyware.setting.NumberSetting;
import dev.femboyware.util.Rotation;
import net.minecraft.network.protocol.game.ServerboundMovePlayerPacket;
import net.minecraft.network.protocol.game.ServerboundPlayerCommandPacket;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;

/**
 * Knocks people towards you instead of away. A hit pushes them 0.4 away from where you stand, then
 * a sprint hit (or Knockback) pushes them again the way the server thinks your body faces, halving
 * the first push. With the server thinking you face the other way at that moment, the second push
 * comes back through you: they end up moving about 0.3 towards you, more with Knockback.
 * <p>
 * Flick (the default) does it like the mouse flick: your click waits a tick, that tick's movement
 * packet faces away, and the hit goes out at the start of the next, before the packet that faces
 * them again. No packets of its own, so anticheats (Grim and the like) let it through. Packet sends
 * a rotation the other way just before the hit and your real one straight after, so it's instant
 * and works on any hit, Aura's included, but those extra rotation packets get dropped by servers
 * with an anticheat, and then the hit knocks them away as usual.
 */
public class ReverseKbDisplaceModule extends Module {
	private final BoolSetting playersOnly = add(new BoolSetting("Players Only", "Only pull players, not mobs", true));
	private final BoolSetting sprint = add(new BoolSetting("Sprint Hit", "Send your sprint again before each hit, so every hit of a combo is a sprint hit and pulls (otherwise only the first does)", true));
	private final NumberSetting minCharge = add(new NumberSetting("Min Charge", "Only hits at least this charged; under 0.9 a hit isn't a sprint hit, so it only pulls with Knockback", 0.9, 0, 1, 0.05));
	public enum Mode { FLICK, PACKET }

	private final dev.femboyware.setting.EnumSetting<Mode> mode = add(new dev.femboyware.setting.EnumSetting<>("Mode",
		"Flick: your click waits a tick while the server sees you face away, works with anticheats. Packet: instant and on every hit (Aura's too), only on servers without an anticheat", Mode.FLICK));
	private final BoolSetting debug = add(new BoolSetting("Debug", "Say in chat what happened to each hit: pulled, or why not", false));

	/** A hit sent the other way that still needs your real rotation sent after it. */
	private boolean reversed;
	/** Flick: the click being held a tick, and whether the hit is this module's own (not held again). */
	private Entity held;
	private boolean hitting;
	/** The yaw facing away, whether a movement packet has carried it yet, and ticks waited for one. */
	private float awayYaw;
	private boolean away;
	private int waited;

	public ReverseKbDisplaceModule() {
		super("Reverse KB Displace", "Your hits knock people towards you instead of away", Category.ATTACK);
	}

	@Override
	public String getInfo() {
		return mode.getDisplayName();
	}

	/** Flick's held hit goes at the start of the tick, before its movement packet. */
	@Override
	public boolean actsBeforeMovement() {
		return mode.is(Mode.FLICK);
	}

	@Override
	protected void onDisable() {
		held = null;
		reversed = false;
	}

	private boolean pulls(Entity target) {
		if (!(target instanceof LivingEntity) || playersOnly.get() && !(target instanceof Player)) return false;
		float charge = mc.player.getAttackStrengthScale(0.5f);
		if (charge < minCharge.getFloat()) {
			say("normal hit: charge " + round(charge) + " is under Min Charge");
			return false;
		}
		return true;
	}

	private void say(String what) {
		if (debug.get()) dev.femboyware.util.ChatUtil.chat("Reverse KB: " + what);
	}

	private static String round(double v) {
		return String.format(java.util.Locale.ROOT, "%.2f", v);
	}

	/** Facing straight away from {@code target}, so the sprint push sends them right at you. */
	private static float awayFrom(Entity target) {
		double dx = mc.player.getX() - target.getX(), dz = mc.player.getZ() - target.getZ();
		if (dx * dx + dz * dz < 1e-4) return Mth.wrapDegrees(mc.player.getYRot() + 180);
		return Mth.wrapDegrees((float) Math.toDegrees(Math.atan2(dz, dx)) - 90f);
	}

	/** Whether this hit will be a sprint hit: sprinting, or about to be with Sprint Hit while moving. */
	private boolean sprintHit() {
		return mc.player.isSprinting() || sprint.get() && mc.player.input.getMoveVector().lengthSquared() > 0;
	}

	/** Before the attack packet: you face the other way on the server, sprinting. */
	@Override
	public void onPreAttack(Entity target) {
		if (hitting || !mode.is(Mode.PACKET) || !pulls(target)) return;
		resprint();
		Rotation real = FemboyWare.getRotations().getServerRotation();
		if (!sprintHit()) say("not sprinting, so only the normal push (hold W, or turn on Sprint Hit)");
		mc.getConnection().send(new ServerboundMovePlayerPacket.Rot(awayFrom(target), real.pitch(), mc.player.onGround(), mc.player.horizontalCollision));
		reversed = true;
	}

	/** After it: your real rotation back straight away, so only the hit saw you facing away. */
	@Override
	public void onPostAttack(Entity target) {
		if (!reversed) return;
		reversed = false;
		Rotation real = FemboyWare.getRotations().getServerRotation();
		mc.getConnection().send(new ServerboundMovePlayerPacket.Rot(real.yaw(), real.pitch(), mc.player.onGround(), mc.player.horizontalCollision));
	}

	private void resprint() {
		if (!sprint.get() || mc.player.input.getMoveVector().lengthSquared() == 0) return;
		if (mc.player.isSprinting()) {
			mc.getConnection().send(new ServerboundPlayerCommandPacket(mc.player, ServerboundPlayerCommandPacket.Action.STOP_SPRINTING));
		}
		mc.getConnection().send(new ServerboundPlayerCommandPacket(mc.player, ServerboundPlayerCommandPacket.Action.START_SPRINTING));
		mc.player.setSprinting(true);
	}

	// ---------------------------------------------------------------- Flick

	/**
	 * From the attack mixin: in Flick, holds your own click for a tick (not other modules' hits)
	 * and turns this tick's movement packet the other way. True if it was held.
	 */
	public static boolean hold(Entity target) {
		var modules = FemboyWare.getModules();
		if (modules == null) return false;
		ReverseKbDisplaceModule self = modules.get(ReverseKbDisplaceModule.class);
		if (!self.isEnabled() || !self.mode.is(Mode.FLICK) || self.hitting || dev.femboyware.util.Grim.current() != null || mc.player == null) return false;
		// Clicking again while one's held: it's the same hit, so the wait isn't started over
		if (self.held != null) return true;
		if (!self.pulls(target)) return false;
		self.held = target;
		self.away = false;
		self.waited = 0;
		self.faceAway();
		return true;
	}

	private void faceAway() {
		awayYaw = awayFrom(held);
		FemboyWare.getRotations().request(new Rotation(awayYaw, mc.player.getXRot()), 250, 180f, false, false);
	}

	/** Keeps asking to face away until a movement packet has carried it. */
	@Override
	public void onTick() {
		if (held != null && !away) faceAway();
	}

	@Override
	public void onPacketSend(dev.femboyware.event.PacketEvent event) {
		// The click's swing waits with its hit: a swing resets your attack charge on the server, so sent now
		// the held hit would land weak, with no sprint knockback (26.3 has no swing packet: the server swings)
		//? if <26.3 {
		if (held != null && !hitting && event.getPacket() instanceof net.minecraft.network.protocol.game.ServerboundSwingPacket) {
			event.cancel();
			return;
		}
		//?}
		if (held != null && event.getPacket() instanceof ServerboundMovePlayerPacket packet && packet.hasRotation()
			&& Math.abs(Mth.wrapDegrees(packet.getYRot(0) - awayYaw)) < 1) away = true;
	}

	/** Run at the start of the tick after the click, before its movement packet. */
	@Override
	public void onPostMotion() {
		if (held == null) return;
		// The hit goes once the server has you facing away (or as a normal hit if that never got sent)
		if (!away && ++waited < 3) return;
		Entity target = held;
		held = null;
		// Still there and in vanilla reach after the tick it waited
		if (!target.isAlive() || target.isRemoved() || target.level() != mc.level) {
			say("dropped: they're gone");
			return;
		}
		double reach = Math.sqrt(target.getBoundingBox().distanceToSqr(mc.player.getEyePosition()));
		if (reach > dev.femboyware.util.Grim.REACH) {
			say("dropped: out of reach after the wait (" + round(reach) + " blocks)");
			return;
		}
		if (!away) say("normal hit: something else kept your rotation (another module turning you), so it never faced away");
		else if (!sprintHit()) say("not sprinting, so only the normal push (hold W, or turn on Sprint Hit)");
		else say("pulled " + target.getName().getString());
		resprint();
		hitting = true;
		try {
			mc.gameMode.attack(mc.player, target);
			dev.femboyware.arch.AttackUtils.swingAttack(mc);
		} finally {
			hitting = false;
		}
	}
}
