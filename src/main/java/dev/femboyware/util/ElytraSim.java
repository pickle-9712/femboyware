package dev.femboyware.util;

import net.minecraft.util.Mth;

/**
 * An elytra flight a tick at a time, with the same sums in the same order as the game
 * ({@code LivingEntity.updateFallFlyingMovement}, then the rocket's own tick), so where it says you'll be is
 * where you end up.
 */
public final class ElytraSim {
	private static final float RAD = 0.017453292f;

	public double x, y, z, vx, vy, vz;
	/** Where the head points. */
	public float yaw, pitch;
	/** Ticks the rocket still burns for. */
	public int boost;
	public double gravity = 0.08;

	public ElytraSim copy(ElytraSim from) {
		x = from.x;
		y = from.y;
		z = from.z;
		vx = from.vx;
		vy = from.vy;
		vz = from.vz;
		yaw = from.yaw;
		pitch = from.pitch;
		boost = from.boost;
		gravity = from.gravity;
		return this;
	}

	public double speed() {
		return Math.sqrt(vx * vx + vy * vy + vz * vz);
	}

	/** Turns towards a look by at most {@code turn} degrees on each axis, then flies a tick. */
	public void fly(float toYaw, float toPitch, float turn) {
		yaw += Mth.clamp(Mth.wrapDegrees(toYaw - yaw), -turn, turn);
		pitch = Mth.clamp(pitch + Mth.clamp(toPitch - pitch, -turn, turn), -90, 90);
		step();
	}

	private void step() {
		float f = pitch * RAD, g = -yaw * RAD;
		double flat = Mth.cos(f);
		double lx = Mth.sin(g) * flat, ly = -Mth.sin(f), lz = Mth.cos(g) * flat;
		double across = Math.sqrt(lx * lx + lz * lz);
		double along = Math.sqrt(vx * vx + vz * vz);
		double lift = Math.cos(f) * Math.cos(f);
		vy += gravity * (-1 + lift * 0.75);
		if (vy < 0 && across > 0) {
			double push = vy * -0.1 * lift;
			vx += lx * push / across;
			vy += push;
			vz += lz * push / across;
		}
		if (f < 0 && across > 0) {
			double climb = along * -Mth.sin(f) * 0.04;
			vx += -lx * climb / across;
			vy += climb * 3.2;
			vz += -lz * climb / across;
		}
		if (across > 0) {
			vx += (lx / across * along - vx) * 0.1;
			vz += (lz / across * along - vz) * 0.1;
		}
		vx *= 0.9900000095367432;
		vy *= 0.9800000190734863;
		vz *= 0.9900000095367432;
		x += vx;
		y += vy;
		z += vz;
		if (boost > 0) {
			boost--;
			vx += lx * 0.1 + (lx * 1.5 - vx) * 0.5;
			vy += ly * 0.1 + (ly * 1.5 - vy) * 0.5;
			vz += lz * 0.1 + (lz * 1.5 - vz) * 0.5;
		}
	}
}
