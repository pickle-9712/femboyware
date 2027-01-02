package dev.femboyware.util;

import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.util.Mth;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;

/**
 * Which blocks round you an elytra flight has to stay out of, looked up once a tick each however many paths
 * are tried. A block is all or nothing here: a slab counts as a whole one, and so does everything in a chunk
 * that isn't loaded, as there's no telling what's in it.
 */
public final class FlightGrid {
	private static final Minecraft mc = Minecraft.getInstance();
	private static final int SIZE = 128, HALF = SIZE / 2;
	/** Gliding, you're a cube this wide. */
	private static final double BODY = 0.6;

	/** The tick a cell was looked up in, doubled, plus one if it's in the way. */
	private final int[] cells = new int[SIZE * SIZE * SIZE];
	private final BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();
	private int stamp, fromX, fromY, fromZ;
	private LevelChunk chunk;
	private int chunkX = Integer.MIN_VALUE, chunkZ;

	/** Forgets last tick's blocks. Call before anything else each tick. */
	public void begin(double x, double y, double z) {
		if (++stamp > 1_000_000_000) {
			java.util.Arrays.fill(cells, 0);
			stamp = 1;
		}
		fromX = Mth.floor(x) - HALF;
		fromY = Mth.floor(y) - HALF;
		fromZ = Mth.floor(z) - HALF;
		chunkX = Integer.MIN_VALUE;
	}

	public boolean blocked(int x, int y, int z) {
		int i = x - fromX, j = y - fromY, k = z - fromZ;
		if (((i | j | k) & -SIZE) != 0) return look(x, y, z);
		int index = (i * SIZE + k) * SIZE + j;
		int cell = cells[index];
		if (cell >> 1 == stamp) return (cell & 1) != 0;
		boolean blocked = look(x, y, z);
		cells[index] = stamp << 1 | (blocked ? 1 : 0);
		return blocked;
	}

	private boolean look(int x, int y, int z) {
		if (y < mc.level.getMinY()) return true;
		if (y > mc.level.getMaxY()) return false;
		if (x >> 4 != chunkX || z >> 4 != chunkZ) {
			chunkX = x >> 4;
			chunkZ = z >> 4;
			chunk = mc.level.getChunkSource().getChunkNow(chunkX, chunkZ);
		}
		if (chunk == null) return true;
		BlockState state = chunk.getBlockState(cursor.set(x, y, z));
		if (state.isAir()) return false;
		// Things with nothing to bump into that stop you or send you elsewhere all the same
		if (!state.getFluidState().isEmpty() || state.is(Blocks.COBWEB) || state.is(Blocks.POWDER_SNOW) || state.is(Blocks.SWEET_BERRY_BUSH)
			|| state.is(Blocks.NETHER_PORTAL) || state.is(Blocks.END_PORTAL) || state.is(Blocks.END_GATEWAY)) return true;
		return !state.getCollisionShape(mc.level, cursor).isEmpty();
	}

	/** Whether you'd fit gliding with your feet at a point, and {@code margin} to spare all round. */
	public boolean fits(double x, double y, double z, double margin) {
		double side = BODY / 2 + margin;
		int x1 = Mth.floor(x - side), x2 = Mth.floor(x + side), z1 = Mth.floor(z - side), z2 = Mth.floor(z + side);
		int y1 = Mth.floor(y - margin), y2 = Mth.floor(y + BODY + margin);
		for (int i = x1; i <= x2; i++) {
			for (int k = z1; k <= z2; k++) {
				for (int j = y1; j <= y2; j++) if (blocked(i, j, k)) return false;
			}
		}
		return true;
	}

	/** Whether you'd get from one point to another in a straight line without touching anything. */
	public boolean clear(double ax, double ay, double az, double bx, double by, double bz, double margin) {
		double length = Math.sqrt((bx - ax) * (bx - ax) + (by - ay) * (by - ay) + (bz - az) * (bz - az));
		int steps = Math.max(1, Mth.ceil(length / 0.4));
		for (int i = 1; i <= steps; i++) {
			double t = (double) i / steps;
			if (!fits(ax + (bx - ax) * t, ay + (by - ay) * t, az + (bz - az) * t, margin)) return false;
		}
		return true;
	}

	/** Whether nothing's in the way of a line: a little strict, as blocks count whole. */
	public boolean sees(double ax, double ay, double az, double bx, double by, double bz) {
		double length = Math.sqrt((bx - ax) * (bx - ax) + (by - ay) * (by - ay) + (bz - az) * (bz - az));
		int steps = Math.max(1, Mth.ceil(length / 0.1));
		for (int i = 0; i <= steps; i++) {
			double t = (double) i / steps;
			if (blocked(Mth.floor(ax + (bx - ax) * t), Mth.floor(ay + (by - ay) * t), Mth.floor(az + (bz - az) * t))) return false;
		}
		return true;
	}
}
