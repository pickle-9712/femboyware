package dev.femboyware.module.movement;

import dev.femboyware.event.Render3DEvent;
import dev.femboyware.module.Category;
import dev.femboyware.module.Module;
import dev.femboyware.setting.BoolSetting;
import dev.femboyware.setting.EnumSetting;
import dev.femboyware.setting.NumberSetting;
import dev.femboyware.util.ChatUtil;
import dev.femboyware.util.Grim;
import dev.femboyware.util.InventoryUtil;
import dev.femboyware.util.PlaceUtil;
import dev.femboyware.util.RenderUtil;
import dev.femboyware.util.TargetUtil;
import dev.femboyware.util.Timer;
import it.unimi.dsi.fastutil.ints.IntOpenHashSet;
import it.unimi.dsi.fastutil.ints.IntSet;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.network.protocol.game.ServerboundMovePlayerPacket;
import net.minecraft.network.protocol.game.ServerboundPlayerCommandPacket;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.throwableitemprojectile.ThrownEnderpearl;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

/**
 * When someone pearls away, works out where the pearl lands and gets you there first. Teleport sends
 * you there in one tick, the way Click TP does (padding move packets first so the server allows the
 * long move, over the top if a wall's in the way), so you're stood waiting when they land: servers
 * without an anticheat only. Elytra flies you there with rockets, and takes off for you if you're
 * wearing one: works anywhere.
 */
public class PearlRushModule extends Module {
	public enum Mode { TELEPORT, ELYTRA }

	private static final double GRAVITY = 0.03;
	private static final double DRAG = 0.99;
	private static final double BLOCKS_PER_PACKET = 10;
	private static final int MAX_PADDING = 19;

	private final EnumSetting<Mode> mode = add(new EnumSetting<>("Mode", "Teleport: there in one tick, no anticheat servers only. Elytra: flies you there with rockets, anywhere", Mode.TELEPORT));
	private final NumberSetting range = add(new NumberSetting("Range", "Only chase pearls thrown by players this close", 24, 4, 64, 1));
	private final NumberSetting maxDistance = add(new NumberSetting("Max Distance", "Furthest landing spot it goes to", 80, 10, 200, 5));
	private final NumberSetting stopShort = add(new NumberSetting("Stop Short", "Blocks short of their landing spot to stand (towards you), so their pearl doesn't land on you", 1.5, 0, 4, 0.5)).visibleWhen(() -> mode.is(Mode.TELEPORT));
	private final BoolSetting rockets = add(new BoolSetting("Rockets", "Fire rockets from your hotbar to keep flying fast", true)).visibleWhen(() -> mode.is(Mode.ELYTRA));
	private final NumberSetting minSpeed = add(new NumberSetting("Rocket Below", "Fire a rocket when slower than this many blocks a tick", 1.6, 0.3, 3, 0.1)).visibleWhen(() -> mode.is(Mode.ELYTRA) && rockets.get());
	private final BoolSetting takeOff = add(new BoolSetting("Take Off", "Jump and open your elytra for you when you're on the ground", true)).visibleWhen(() -> mode.is(Mode.ELYTRA));
	private final BoolSetting show = add(new BoolSetting("Show", "Mark where their pearl lands", true));
	private final BoolSetting announce = add(new BoolSetting("Announce", "Say in chat where you went", false));

	private final IntSet seen = new IntOpenHashSet();
	/** Where the last chased pearl lands, whose it was, and when it was seen. */
	private Vec3 goal;
	private String owner;
	private long goalAt;
	/** Elytra: still flying to the goal, ticks since jumping, and the gap between rockets. */
	private boolean flying;
	private int takeoff;
	private final Timer rocketTimer = new Timer();

	public PearlRushModule() {
		super("Pearl Rush", "Gets you to where an enemy's pearl lands before they do", Category.RAGE);
	}

	@Override
	public String getInfo() {
		return mode.getDisplayName();
	}

	@Override
	protected void onDisable() {
		seen.clear();
		goal = null;
		stopFlying();
	}

	@Override
	public void onTick() {
		if (mc.player == null || mc.level == null) return;
		IntSet alive = new IntOpenHashSet();
		for (Entity entity : mc.level.entitiesForRendering()) {
			if (!(entity instanceof ThrownEnderpearl pearl)) continue;
			alive.add(pearl.getId());
			if (!seen.add(pearl.getId())) continue;
			if (!(pearl.getOwner() instanceof Player thrower) || !TargetUtil.isValid(thrower) || mc.player.distanceTo(thrower) > range.get()) continue;
			Vec3 landing = simulate(pearl.position(), pearl.getDeltaMovement(), pearl);
			if (landing == null || landing.distanceTo(mc.player.position()) > maxDistance.get()) continue;
			goal = landing;
			owner = thrower.getName().getString();
			goalAt = System.currentTimeMillis();
			if (mode.is(Mode.TELEPORT)) teleport(landing);
			else {
				flying = true;
				takeoff = 0;
			}
		}
		seen.retainAll(alive);
		if (mode.is(Mode.ELYTRA) && flying) fly();
	}

	// ---------------------------------------------------------------- Teleport

	private void teleport(Vec3 landing) {
		if (Grim.on()) {
			ChatUtil.chat("Pearl Rush: Teleport doesn't get past Grim, use Elytra");
			return;
		}
		Vec3 from = mc.player.position();
		Vec3 spot = standSpot(landing, from);
		if (spot == null) return;
		List<Vec3> path = path(from, spot);
		if (path == null) return;
		double length = 0;
		Vec3 last = from;
		for (Vec3 point : path) {
			length += last.distanceTo(point);
			last = point;
		}
		int padding = Math.min(MAX_PADDING, (int) Math.ceil(length / BLOCKS_PER_PACKET) - 1);
		for (int i = 0; i < padding; i++) mc.player.connection.send(new ServerboundMovePlayerPacket.StatusOnly(true, mc.player.horizontalCollision));
		for (Vec3 point : path) mc.player.connection.send(new ServerboundMovePlayerPacket.Pos(point.x, point.y, point.z, false, false));
		mc.player.setPos(spot);
		mc.player.setDeltaMovement(Vec3.ZERO);
		mc.player.resetFallDistance();
		if (announce.get()) ChatUtil.chat("Pearl Rush: waiting where " + owner + "'s pearl lands");
	}

	/** Somewhere to stand by {@code landing}, a little way towards us, with ground under it. */
	private Vec3 standSpot(Vec3 landing, Vec3 from) {
		Vec3 back = new Vec3(from.x - landing.x, 0, from.z - landing.z);
		back = back.lengthSqr() < 1e-4 ? Vec3.ZERO : back.normalize();
		double[] shorts = {stopShort.get(), stopShort.get() + 1, Math.max(0, stopShort.get() - 1), 0};
		for (double s : shorts) {
			Vec3 base = landing.add(back.scale(s));
			for (int dy = 1; dy >= -3; dy--) {
				Vec3 feet = new Vec3(base.x, Math.floor(base.y) + dy, base.z);
				// Stand on the block's top
				BlockPos below = BlockPos.containing(feet.x, feet.y - 0.5, feet.z);
				var shape = mc.level.getBlockState(below).getCollisionShape(mc.level, below);
				if (shape.isEmpty()) continue;
				Vec3 on = new Vec3(feet.x, below.getY() + shape.max(net.minecraft.core.Direction.Axis.Y), feet.z);
				if (fits(on)) return on;
			}
		}
		return null;
	}

	/** Straight there if clear, else up, across and down; null if no way over within 24 blocks up. */
	private List<Vec3> path(Vec3 from, Vec3 to) {
		if (clearLine(from, to)) return List.of(to);
		double top = Math.max(from.y, to.y);
		for (int up = 2; up <= 24; up += 2) {
			Vec3 a = new Vec3(from.x, top + up, from.z), b = new Vec3(to.x, top + up, to.z);
			if (clearLine(from, a) && clearLine(a, b) && clearLine(b, to)) {
				List<Vec3> path = new ArrayList<>();
				path.add(a);
				path.add(b);
				path.add(to);
				return path;
			}
		}
		return null;
	}

	private boolean clearLine(Vec3 a, Vec3 b) {
		int steps = Math.max(1, (int) Math.ceil(a.distanceTo(b) / 0.5));
		for (int i = 1; i <= steps; i++) {
			if (!fits(a.lerp(b, (double) i / steps))) return false;
		}
		return true;
	}

	private boolean fits(Vec3 feet) {
		AABB box = mc.player.getDimensions(mc.player.getPose()).makeBoundingBox(feet).deflate(0.01);
		return mc.level.noCollision(mc.player, box);
	}

	// ---------------------------------------------------------------- Elytra

	private void fly() {
		var p = mc.player;
		if (goal == null || System.currentTimeMillis() - goalAt > 15000) {
			stopFlying();
			return;
		}
		Vec3 to = goal.add(0, 1.5, 0);
		double flat = Math.hypot(to.x - p.getX(), to.z - p.getZ());
		if (flat < 3) {
			if (announce.get()) ChatUtil.chat("Pearl Rush: at " + owner + "'s pearl");
			stopFlying();
			return;
		}
		if (!p.isFallFlying()) {
			if (!takeOff.get() || !p.getItemBySlot(EquipmentSlot.CHEST).is(Items.ELYTRA)) {
				stopFlying();
				return;
			}
			if (p.onGround()) {
				mc.options.keyJump.setDown(true);
				takeoff = 0;
				return;
			}
			mc.options.keyJump.setDown(false);
			if (++takeoff >= 2 && p.getDeltaMovement().y < 0 && p.tryToStartFallFlying()) {
				mc.getConnection().send(new ServerboundPlayerCommandPacket(p, ServerboundPlayerCommandPacket.Action.START_FALL_FLYING));
				if (rockets.get()) PlaceUtil.useItem(s -> s.is(Items.FIREWORK_ROCKET), InventoryUtil.SwitchMode.SILENT);
				rocketTimer.reset();
			}
			return;
		}
		// Your own look steers an elytra (and points the rockets), so the camera turns with it
		float yaw = (float) Math.toDegrees(Math.atan2(to.z - p.getZ(), to.x - p.getX())) - 90;
		float pitch = (float) -Math.toDegrees(Math.atan2(to.y - p.getY(), flat));
		// Climb a little when far, so the glide down doesn't run out
		if (flat > 20) pitch = Math.min(pitch, -8);
		p.setYRot(p.getYRot() + Mth.wrapDegrees(yaw - p.getYRot()) * 0.5f);
		p.setXRot(Mth.clamp(p.getXRot() + (pitch - p.getXRot()) * 0.4f, -60, 60));
		if (rockets.get() && p.getDeltaMovement().length() < minSpeed.get() && rocketTimer.passed(500)) {
			if (PlaceUtil.useItem(s -> s.is(Items.FIREWORK_ROCKET), InventoryUtil.SwitchMode.SILENT)) rocketTimer.reset();
		}
	}

	private void stopFlying() {
		if (flying && mc.options != null) mc.options.keyJump.setDown(false);
		flying = false;
	}

	// ---------------------------------------------------------------- shared

	/** Where a pearl starting at {@code pos} with {@code velocity} hits a block, or null if it never does. */
	private Vec3 simulate(Vec3 pos, Vec3 velocity, Entity ignored) {
		for (int i = 0; i < 300; i++) {
			Vec3 next = pos.add(velocity);
			HitResult hit = mc.level.clip(new ClipContext(pos, next, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, ignored));
			if (hit.getType() != HitResult.Type.MISS) return hit.getLocation();
			pos = next;
			velocity = velocity.scale(DRAG).add(0, -GRAVITY, 0);
			if (pos.y < mc.level.getMinY()) return null;
		}
		return null;
	}

	@Override
	public void onRender3D(Render3DEvent event) {
		if (!show.get() || goal == null || System.currentTimeMillis() - goalAt > 4000) return;
		AABB box = new AABB(goal.x - 0.5, goal.y, goal.z - 0.5, goal.x + 0.5, goal.y + 0.1, goal.z + 0.5);
		RenderUtil.drawBox(event, box, 0x44B266FF, 0xFFB266FF, 2f, true);
		RenderUtil.drawText(event, owner + "'s pearl", goal.add(0, 0.8, 0), 0xFFE0C8FF, 1f);
	}
}
