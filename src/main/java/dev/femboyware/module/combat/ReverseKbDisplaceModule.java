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
	private final BoolSetting sprint = add(new BoolSetting("Force Sprint", "Makes every hit a sprint hit, so it pulls: tells the server you're sprinting right before it, even standing still or after a hit stopped your sprint", true));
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
		this("Reverse KB Displace", "Your hits knock people towards you instead of away");
	}

	protected ReverseKbDisplaceModule(String name, String description) {
		super(name, description, Category.ATTACK);
	}

	/**
	 * The way the server should think you face for the hit's sprint push, or NaN for a normal hit.
	 * Here straight away from them, so they come back at you; KB Steer aims it elsewhere.
	 */
	protected float pushYaw(Entity target) {
		return awayFrom(target);
	}

	/**
	 * Where a sprint hit sends them: the hit halves their speed and adds 0.4 away from you, then the
	 * sprint push halves it again and adds 0.5 the way you face, so 0.2 away from you plus 0.5 along
	 * your facing. The yaw to face so the two together go exactly along {@code dx, dz}.
	 */
	protected static float yawToSend(Entity target, double dx, double dz) {
		double ax = target.getX() - mc.player.getX(), az = target.getZ() - mc.player.getZ();
		double al = Math.sqrt(ax * ax + az * az), dl = Math.sqrt(dx * dx + dz * dz);
		if (dl < 1e-4) return Float.NaN;
		dx /= dl;
		dz /= dl;
		if (al < 1e-4) {
			ax = 0;
			az = 0;
		} else {
			ax /= al;
			az /= al;
		}
		// 0.5 * look = k * want - 0.2 * away, with look one long: k^2 - 0.4 k (want . away) - 0.21 = 0
		double dot = dx * ax + dz * az;
		double k = 0.2 * dot + Math.sqrt(0.04 * dot * dot + 0.21);
		double lx = (k * dx - 0.2 * ax) / 0.5, lz = (k * dz - 0.2 * az) / 0.5;
		return Mth.wrapDegrees((float) Math.toDegrees(Math.atan2(-lx, lz)));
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

	protected boolean pulls(Entity target) {
		if (!(target instanceof LivingEntity) || playersOnly.get() && !(target instanceof Player)) return false;
		float charge = mc.player.getAttackStrengthScale(0.5f);
		if (charge < minCharge.getFloat()) {
			say("normal hit: charge " + round(charge) + " is under Min Charge");
			return false;
		}
		return true;
	}

	protected void say(String what) {
		if (debug.get()) dev.femboyware.util.ChatUtil.chat(getName() + ": " + what);
	}

	protected static String round(double v) {
		return String.format(java.util.Locale.ROOT, "%.2f", v);
	}

	/** Facing straight away from {@code target}, so the sprint push sends them right at you. */
	private static float awayFrom(Entity target) {
		double dx = mc.player.getX() - target.getX(), dz = mc.player.getZ() - target.getZ();
		if (dx * dx + dz * dz < 1e-4) return Mth.wrapDegrees(mc.player.getYRot() + 180);
		return Mth.wrapDegrees((float) Math.toDegrees(Math.atan2(dz, dx)) - 90f);
	}

	/** Whether this hit will be a sprint hit: sprinting, or made one by Force Sprint. */
	private boolean sprintHit() {
		return mc.player.isSprinting() || sprint.get();
	}

	/** Before the attack packet: you face the other way on the server, sprinting. */
	@Override
	public void onPreAttack(Entity target) {
		if (hitting || !mode.is(Mode.PACKET) || !pulls(target)) return;
		float yaw = pushYaw(target);
		if (Float.isNaN(yaw)) return;
		resprint();
		Rotation real = FemboyWare.getRotations().getServerRotation();
		if (!sprintHit()) say("not sprinting, so only the normal push (turn on Force Sprint)");
		mc.getConnection().send(new ServerboundMovePlayerPacket.Rot(yaw, real.pitch(), mc.player.onGround(), mc.player.horizontalCollision));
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

	/** Right before the hit: the server has you sprinting, whatever you're doing (only the sprint push pulls). */
	private void resprint() {
		if (!sprint.get()) return;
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
		// KB Steer first when it's on: both work the same way, only where they're sent differs
		ReverseKbDisplaceModule self = modules.get(KbSteerModule.class);
		if (!self.isEnabled()) self = modules.get(ReverseKbDisplaceModule.class);
		if (!self.isEnabled() || !self.mode.is(Mode.FLICK) || self.hitting || dev.femboyware.util.Grim.current() != null || mc.player == null) return false;
		// Clicking again while one's held: it's the same hit, so the wait isn't started over
		if (self.held != null) return true;
		if (!self.pulls(target)) return false;
		float yaw = self.pushYaw(target);
		if (Float.isNaN(yaw)) return false;
		self.held = target;
		self.awayYaw = yaw;
		// Already facing that way (sending them straight on): no turn to wait for, the next packet has it
		self.away = Math.abs(Mth.wrapDegrees(FemboyWare.getRotations().getServerRotation().yaw() - yaw)) < 1;
		self.waited = 0;
		self.faceAway();
		return true;
	}

	protected boolean playersOnly() {
		return playersOnly.get();
	}

	/** Flick: a click is being held for its hit. */
	protected boolean holding() {
		return held != null;
	}

	private void faceAway() {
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
		else if (!sprintHit()) say("not sprinting, so only the normal push (turn on Force Sprint)");
		else say((this instanceof KbSteerModule ? "steered " : "pulled ") + target.getName().getString());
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
