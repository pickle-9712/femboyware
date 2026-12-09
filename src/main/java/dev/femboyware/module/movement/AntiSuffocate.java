package dev.femboyware.module.movement;

import dev.femboyware.event.PacketEvent;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ServerboundMovePlayerPacket;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.BooleanOp;
import net.minecraft.world.phys.shapes.Shapes;

import java.util.ArrayList;
import java.util.List;

/**
 * No suffocation while noclipping. The server only hurts you for being in a wall if, when it ticks
 * you, the little box round your eyes is inside a suffocating block, and it only knows where you are
 * from your movement packets. So while the spot you're moving to would put your eyes in a wall, your
 * movement packets are held back; as soon as one puts your eyes in the clear, the held ones go first
 * and it straight after, all together, so the server runs through the whole path inside the same
 * tick and ends it with you in the open. It never sees a tick end with you in the blocks.
 * <p>
 * Your eye height on the server follows its own pose rules (standing if you fit, else crouching,
 * else crawling, which puts your eyes 0.4 off the ground), so every height it could pick is checked.
 * One shared queue, for NoClip and NoClip Aura alike.
 */
public final class AntiSuffocate {
	private static final Minecraft mc = Minecraft.getInstance();
	private static final List<Packet<?>> held = new ArrayList<>();
	private static boolean sending;
	/** The last position the server was actually sent. */
	private static Vec3 sent;

	private AntiSuffocate() {
	}

	/** How many movement packets are being held back right now. */
	public static int holding() {
		return held.size();
	}

	/** Whether the server's last known spot for you has your eyes in the clear. */
	public static boolean serverClear() {
		return held.isEmpty() && (sent == null || clear(sent));
	}

	/** From a module's packet hook: holds movement packets while {@code active} and they'd put you in a wall. */
	public static void onSend(PacketEvent event, boolean active) {
		if (sending || event.isCancelled() || !(event.getPacket() instanceof ServerboundMovePlayerPacket move) || mc.player == null) return;
		if (!active) {
			if (!held.isEmpty()) flush();
			if (move.hasPosition()) sent = position(move);
			return;
		}
		if (move.hasPosition()) {
			Vec3 to = position(move);
			if (!clear(to)) {
				event.cancel();
				held.add(move);
				return;
			}
			if (!held.isEmpty()) {
				// Out of the blocks: the whole held path first, then this, in one go
				event.cancel();
				held.add(move);
				flush();
			}
			sent = to;
			return;
		}
		// A turn or on-ground packet while holding keeps its place in the queue
		if (!held.isEmpty()) {
			event.cancel();
			held.add(move);
		}
	}

	/** Sends everything held back now (before a hit that has to happen where you really are, or when turning off). */
	public static void flush() {
		if (held.isEmpty()) return;
		if (mc.getConnection() == null) {
			held.clear();
			return;
		}
		sending = true;
		try {
			for (Packet<?> packet : thinned()) {
				mc.getConnection().send(packet);
				if (packet instanceof ServerboundMovePlayerPacket move && move.hasPosition()) sent = position(move);
			}
		} finally {
			sending = false;
			held.clear();
		}
	}

	/**
	 * The held path, thinned out so a long stay in the blocks doesn't land as hundreds of packets at
	 * once (Paper kicks for that): a position every 3 blocks or so, well inside how far the server
	 * lets one packet move you, and always the last one; turns and on-ground packets only at the end.
	 */
	private static List<Packet<?>> thinned() {
		if (held.size() <= 20) return held;
		List<Packet<?>> out = new ArrayList<>();
		Vec3 last = sent;
		int lastPosition = -1;
		for (int i = 0; i < held.size(); i++) if (held.get(i) instanceof ServerboundMovePlayerPacket move && move.hasPosition()) lastPosition = i;
		for (int i = 0; i < held.size(); i++) {
			if (!(held.get(i) instanceof ServerboundMovePlayerPacket move)) continue;
			if (!move.hasPosition()) {
				if (i > lastPosition) out.add(move);
				continue;
			}
			Vec3 at = position(move);
			if (i == lastPosition || last == null || at.distanceTo(last) >= 3) {
				out.add(move);
				last = at;
			}
		}
		return out;
	}

	/** Forgets everything (a new world, or the server set you back: the held path is no good any more). */
	public static void reset() {
		held.clear();
		sent = null;
	}

	/** Whether standing with your feet at {@code feet}, the server would see your eyes out of any wall. */
	public static boolean clear(Vec3 feet) {
		if (mc.player == null || mc.level == null) return true;
		Pose desired = mc.player.isShiftKeyDown() ? Pose.CROUCHING : Pose.STANDING;
		// The pose the server would put you in, if it can tell; if you don't even fit crawling it keeps the last one
		Pose pose = fits(feet, Pose.SWIMMING) ? (fits(feet, desired) ? desired : fits(feet, Pose.CROUCHING) ? Pose.CROUCHING : Pose.SWIMMING) : null;
		if (pose != null) return !inWall(feet, pose);
		return !inWall(feet, Pose.STANDING) && !inWall(feet, Pose.CROUCHING) && !inWall(feet, Pose.SWIMMING);
	}

	private static boolean fits(Vec3 feet, Pose pose) {
		return mc.level.noCollision(mc.player, mc.player.getDimensions(pose).makeBoundingBox(feet).deflate(1.0E-7));
	}

	/** The server's own check: a flat box at eye height, 80% of your width, against suffocating blocks. */
	private static boolean inWall(Vec3 feet, Pose pose) {
		var size = mc.player.getDimensions(pose);
		float width = size.width() * 0.8f;
		AABB eyes = AABB.ofSize(feet.add(0, size.eyeHeight(), 0), width, 1.0E-6, width);
		for (BlockPos pos : BlockPos.betweenClosed(BlockPos.containing(eyes.minX, eyes.minY, eyes.minZ), BlockPos.containing(eyes.maxX, eyes.maxY, eyes.maxZ))) {
			BlockState state = mc.level.getBlockState(pos);
			if (state.isAir() || !state.isSuffocating(mc.level, pos)) continue;
			if (Shapes.joinIsNotEmpty(state.getCollisionShape(mc.level, pos).move(pos.getX(), pos.getY(), pos.getZ()), Shapes.create(eyes), BooleanOp.AND)) return true;
		}
		return false;
	}

	private static Vec3 position(ServerboundMovePlayerPacket move) {
		return new Vec3(move.getX(mc.player.getX()), move.getY(mc.player.getY()), move.getZ(mc.player.getZ()));
	}
}
