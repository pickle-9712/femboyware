package dev.femboyware.arch;

import dev.femboyware.setting.BoolSetting;
import dev.femboyware.setting.EnumSetting;
import dev.femboyware.setting.NumberSetting;
import dev.femboyware.setting.Setting;
import java.util.function.Consumer;
import net.minecraft.client.Minecraft;

/**
 * Arch client's RotationSettings (FamilyFunction, used with permission): Speed, Rotation (Linear or
 * Interpolated), Silent and Movefix, as written, asking femboyware's rotation manager for the turn.
 */
public final class RotationSettings {
	public enum Mode { INTERPOLATED, LINEAR }

	private static final float MAX_DEGREES_PER_TICK = 180.0F;
	private final NumberSetting speed = new NumberSetting("Speed", "Rotation speed, percent", 100, 1, 100, 1);
	private final EnumSetting<Mode> rotationMode = new EnumSetting<>("Rotation", "Linear snaps, Interpolated eases in", Mode.LINEAR);
	private final BoolSetting silent = new BoolSetting("Silent", "Send rotations without turning the camera", true);
	private final BoolSetting movefix = new BoolSetting("Movefix", "Correct movement while rotations are spoofed (femboyware's Move Fix)", true);

	public RotationSettings(Consumer<Setting<?>> register) {
		register.accept(this.speed);
		register.accept(this.rotationMode);
		register.accept(this.silent);
		this.movefix.visibleWhen(this.silent::get);
		register.accept(this.movefix);
	}

	public boolean silent() {
		return this.silent.get();
	}

	public void request(Minecraft client, Rotation target, int priority) {
		Rotation rotation = this.interpolate(client, target);
		if (this.silent.get()) {
			ArchRotations.requestSilent(rotation, this.degreesPerTick(), priority, this.movefix.get());
		} else {
			ArchRotations.request(rotation, this.degreesPerTick(), priority);
		}
	}

	public void requestCamera(Minecraft client, Rotation target, int priority) {
		if (client.player != null) {
			ArchRotations.request(target, this.degreesPerTick(), priority);
		}
	}

	public void holdLocalRotation(Minecraft client) {
		ArchRotations.holdLocalRotation(client, this.silent.get() && this.movefix.get());
	}

	public Rotation current(Minecraft client) {
		Rotation current = this.silent.get() ? ArchRotations.packetRotation() : null;
		if (current == null && this.silent.get()) {
			current = ArchRotations.serverRotation();
		}
		return current != null ? current : new Rotation(client.player.getYRot(), client.player.getXRot());
	}

	public Rotation interpolate(Minecraft client, Rotation target) {
		if (this.rotationMode.is(Mode.LINEAR)) {
			return target;
		} else {
			Rotation current = this.current(client);
			float yawDelta = RotationUtils.yawDifference(current.yaw(), target.yaw());
			float pitchDelta = target.pitch() - current.pitch();
			float yawStep = this.rotationStep(yawDelta);
			float pitchStep = this.rotationStep(pitchDelta);
			if (this.silent.get()) {
				Rotation snapped = RotationUtils.snapToSensitivity(new Rotation(current.yaw() + yawStep, current.pitch() + pitchStep), current);
				Rotation snappedTarget = RotationUtils.snapToSensitivity(target, current);
				float minimumStep = (float) RotationUtils.sensitivityStep();
				if (snapped.yaw() == current.yaw() && snappedTarget.yaw() != current.yaw()) {
					yawStep = Math.copySign(minimumStep, yawDelta);
				}
				if (snapped.pitch() == current.pitch() && snappedTarget.pitch() != current.pitch()) {
					pitchStep = Math.copySign(minimumStep, pitchDelta);
				}
			}
			return new Rotation(current.yaw() + yawStep, current.pitch() + pitchStep);
		}
	}

	private float rotationStep(float difference) {
		return Math.abs(difference) <= 0.001F ? difference : difference * ((float) this.speed.getInt() / 100.0F);
	}

	private float degreesPerTick() {
		return MAX_DEGREES_PER_TICK * (float) this.speed.getInt() / 100.0F;
	}
}
