package dev.femboyware.util;

import net.minecraft.util.Mth;

/**
 * Flies an elytra to a point without ever hitting anything: each tick it tries a fan of looks in
 * {@link ElytraSim}, and only takes one that after it still leaves a way out, with no help from a rocket that
 * isn't lit yet. Whatever it picks, there's always a next tick; the goal only decides between what's safe.
 */
public final class FlightPilot {
	/** Ticks a look is held for before it has to have a way out: the next tick's choice, and two in hand. */
	private static final int COMMIT = 3;
	/** Ticks of a way out that have to be clear. */
	private static final int ESCAPE = 26;
	private static final int AHEAD = 12;
	/** Room to leave round you, tried in turn: only tight spots get less. */
	private static final double[] MARGINS = {0.7, 0.35, 0.1, 0.02};
	private static final float[] YAWS = {0, 7, -7, 16, -16, 30, -30, 50, -50, 80, -80, 120, -120, 180};
	private static final float[] PITCHES = {0, -6, 6, -14, 14, -28, 26};
	/** Ways out: how far round and how steep. Straight on and gently up first, as that's nearly always enough. */
	private static final float[][] ESCAPES = {{0, -25}, {0, -50}, {35, -30}, {-35, -30}, {80, -30}, {-80, -30}, {140, -35}, {-140, -35}, {0, -80}, {0, 0}, {50, 0}, {-50, 0}};

	private final FlightGrid grid;
	private final ElytraSim sim = new ElytraSim(), out = new ElytraSim();
	/** The look picked, and whether it has a way out. */
	public float yaw, pitch;
	public boolean safe;
	/** Room round the path picked. */
	public double margin;
	/**
	 * Ticks a rocket might burn for instead of what's in the sim, or -1 when that's certain: one on its last
	 * legs goes out when it likes, and one just lit kicks in when it gets here. What's safe is safe both ways.
	 */
	public int otherBoost = -1;

	public FlightPilot(FlightGrid grid) {
		this.grid = grid;
	}

	/**
	 * Picks where to look this tick to get to a point.
	 *
	 * @param turn       degrees a tick the head turns at most
	 * @param rocketIn   ticks until a rocket lit now would push, or -1 with none to light: only counted on when
	 *                   you're too slow to climb without
	 * @param most       room to leave round you at most: on a line that's been found clear with less, wanting more
	 *                   would only turn you off it
	 */
	public void steer(ElytraSim now, double gx, double gy, double gz, float turn, int rocketIn, double most) {
		double dx = gx - now.x, dy = gy - now.y, dz = gz - now.z;
		float toYaw = (float) Math.toDegrees(Math.atan2(-dx, dz));
		float toPitch = (float) -Math.toDegrees(Math.atan2(dy, Math.hypot(dx, dz)));
		for (double room : MARGINS) {
			if (room > most) continue;
			// Already closer to something than that: nothing would pass
			if (!grid.fits(now.x, now.y, now.z, room) && room > MARGINS[MARGINS.length - 1]) continue;
			double best = Double.MAX_VALUE;
			for (float yawOff : YAWS) {
				for (float pitchOff : PITCHES) {
					float tryYaw = toYaw + yawOff, tryPitch = Mth.clamp(toPitch + pitchOff, -85, 70);
					double cost = cost(now, tryYaw, tryPitch, gx, gy, gz, turn, room);
					if (cost >= best || !safe(now, tryYaw, tryPitch, turn, room, rocketIn)) continue;
					best = cost;
					yaw = tryYaw;
					pitch = tryPitch;
				}
			}
			if (best < Double.MAX_VALUE) {
				safe = true;
				margin = room;
				return;
			}
		}
		safe = false;
		margin = 0;
		lastResort(now, toYaw, turn, rocketIn);
	}

	/** How good a look is for getting there: how close it leaves you, pointing which way, how flat, and with how much room. */
	private double cost(ElytraSim now, float toYaw, float toPitch, double gx, double gy, double gz, float turn, double room) {
		sim.copy(now);
		double cost = 0;
		for (int i = 1; i <= AHEAD; i++) {
			double ox = sim.x, oy = sim.y, oz = sim.z;
			sim.fly(toYaw, toPitch, turn);
			if (!grid.clear(ox, oy, oz, sim.x, sim.y, sim.z, room)) {
				// There's time to turn off before that, but something clear is better
				cost += 4 * (AHEAD + 1 - i);
				break;
			}
			if (i % 4 == 0 && !grid.fits(sim.x, sim.y, sim.z, room + 0.8)) cost += 1.5;
		}
		double dx = gx - sim.x, dy = gy - sim.y, dz = gz - sim.z;
		double distance = Math.sqrt(dx * dx + dy * dy + dz * dz), speed = sim.speed();
		cost += distance + 0.5 * Math.abs(dy);
		if (distance > 0.5 && speed > 0.05) cost += 5 * (1 - (dx * sim.vx + dy * sim.vy + dz * sim.vz) / distance / speed);
		return cost + Math.abs(toPitch) * 0.03 + Math.abs(Mth.wrapDegrees(toYaw - now.yaw)) * 0.008;
	}

	/** Whether a look can be held for a few ticks and still be got out of. */
	public boolean safe(ElytraSim now, float toYaw, float toPitch, float turn, double room, int rocketIn) {
		return safe(now, now.boost, toYaw, toPitch, turn, room, rocketIn) && (otherBoost < 0 || safe(now, otherBoost, toYaw, toPitch, turn, room, rocketIn));
	}

	private boolean safe(ElytraSim now, int boost, float toYaw, float toPitch, float turn, double room, int rocketIn) {
		sim.copy(now);
		sim.boost = boost;
		for (int i = 0; i < COMMIT; i++) {
			double ox = sim.x, oy = sim.y, oz = sim.z;
			sim.fly(toYaw, toPitch, turn);
			if (!grid.clear(ox, oy, oz, sim.x, sim.y, sim.z, room)) return false;
		}
		for (float[] way : ESCAPES) if (escape(sim, way[0], way[1], turn, room, rocketIn) >= ESCAPE) return true;
		return false;
	}

	/** Ticks a way out stays clear for. */
	private int escape(ElytraSim from, float round, float up, float turn, double room, int rocketIn) {
		out.copy(from);
		float toYaw = (float) Math.toDegrees(Math.atan2(-from.vx, from.vz)) + round;
		// Too slow to climb on what you've got: it's a rocket or nothing
		int light = from.speed() < 1 && from.boost < 6 ? rocketIn : -1;
		for (int i = 0; i < ESCAPE; i++) {
			if (light >= 0 && i == light) out.boost = Math.max(out.boost, 15);
			double ox = out.x, oy = out.y, oz = out.z;
			// Once slow, level off: holding the nose up would only drop you
			out.fly(toYaw, out.boost == 0 && out.speed() < 0.55 ? 5 : up, turn);
			if (!grid.clear(ox, oy, oz, out.x, out.y, out.z, room)) return i;
		}
		return ESCAPE;
	}

	/** Nothing's sure to work: whatever lasts longest. */
	private void lastResort(ElytraSim now, float toYaw, float turn, int rocketIn) {
		int longest = -1;
		for (float up : new float[] {-40, -75, -15, 0}) {
			for (float round : YAWS) {
				int lasts = 0;
				sim.copy(now);
				for (int i = 0; i < 40; i++) {
					if (rocketIn >= 0 && i == rocketIn) sim.boost = Math.max(sim.boost, 15);
					double ox = sim.x, oy = sim.y, oz = sim.z;
					sim.fly(toYaw + round, up, turn);
					if (!grid.clear(ox, oy, oz, sim.x, sim.y, sim.z, 0.02)) break;
					lasts++;
				}
				if (lasts <= longest) continue;
				longest = lasts;
				yaw = toYaw + round;
				pitch = up;
			}
		}
	}
}
