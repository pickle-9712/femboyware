package dev.femboyware.arch;

import dev.femboyware.FemboyWare;
import net.minecraft.client.Minecraft;

/**
 * Stands in for Arch's {@code ArchClient.rotations()}: the copied Arch code asks for rotations through
 * this, and it hands them to femboyware's rotation manager (the "runs on our rotation manager" part).
 * Arch priorities are small numbers; they're lifted into femboyware's range.
 */
public final class ArchRotations {
	private static final int PRIORITY_BASE = 80;

	private ArchRotations() {
	}

	/** Silent: sent in the movement packet without turning the camera. */
	public static void requestSilent(Rotation target, float maxDegreesPerTick, int priority, boolean movefix) {
		FemboyWare.getRotations().request(target.ours(), PRIORITY_BASE + priority, maxDegreesPerTick, false, movefix);
	}

	/** Turns the camera itself. */
	public static void request(Rotation target, float maxDegreesPerTick, int priority) {
		FemboyWare.getRotations().request(target.ours(), PRIORITY_BASE + priority, maxDegreesPerTick, true);
	}

	/**
	 * The rotation the server has from us. Arch reads the one about to go in this tick's packet; here
	 * clicks happen at the start of the tick, so that's the one the last packet carried.
	 */
	public static Rotation packetRotation() {
		return Rotation.of(FemboyWare.getRotations().getServerRotation());
	}

	public static Rotation serverRotation() {
		return packetRotation();
	}

	/** Keeps this tick's packet on the camera's rotation, which the click just used. */
	public static void holdLocalRotation(Minecraft client, boolean movefix) {
		if (client.player == null) return;
		FemboyWare.getRotations().request(new dev.femboyware.util.Rotation(client.player.getYRot(), client.player.getXRot()), PRIORITY_BASE + 50, 180f, false, movefix);
	}

	public static void clear() {
	}
}
