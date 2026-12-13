package dev.femboyware.arch;

import net.minecraft.world.phys.Vec3;

/** Arch client's Rotation (FamilyFunction, used with permission), as written. */
public record Rotation(float yaw, float pitch) {
	public Rotation(float yaw, float pitch) {
		yaw = Float.isFinite(yaw) ? yaw : 0.0F;
		pitch = Float.isFinite(pitch) ? pitch : 0.0F;
		pitch = Math.clamp(pitch, -90.0F, 90.0F);
		this.yaw = yaw;
		this.pitch = pitch;
	}

	public Rotation nearestTo(Rotation reference) {
		return new Rotation(reference.yaw + RotationUtils.yawDifference(reference.yaw, this.yaw), this.pitch);
	}

	public Vec3 direction() {
		double pitchRadians = Math.toRadians((double) this.pitch);
		double yawRadians = Math.toRadians((double) (-this.yaw));
		double horizontal = Math.cos(pitchRadians);
		return new Vec3(Math.sin(yawRadians) * horizontal, -Math.sin(pitchRadians), Math.cos(yawRadians) * horizontal);
	}

	/** To femboyware's rotation type, for its rotation manager. */
	public dev.femboyware.util.Rotation ours() {
		return new dev.femboyware.util.Rotation(yaw, pitch);
	}

	public static Rotation of(dev.femboyware.util.Rotation rotation) {
		return new Rotation(rotation.yaw(), rotation.pitch());
	}
}
