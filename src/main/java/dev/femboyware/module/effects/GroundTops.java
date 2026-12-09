package dev.femboyware.module.effects;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.shapes.VoxelShape;

/**
 * The ground open to the sky around you, for effects that lie on it (snow, wet ground): for each
 * column, the top of its highest solid block. Found again every so often as you move, not every frame.
 */
public final class GroundTops {
	/**
	 * One column: where its top is, how high its four neighbours' tops are (for edges), how lit it
	 * is, and (when looking through leaves) whether a tree's leaves hang over it.
	 */
	public record Top(int x, int z, float y, float[] neighbours, float light, boolean underLeaves) {
	}

	/** What counts as the top of a column. */
	public enum Mode {
		/** The highest solid thing, leaves included. */
		GROUND,
		/** The ground under trees, rather than the tops of their leaves. */
		THROUGH_LEAVES,
		/** Open water's surface, and nothing else. */
		WATER
	}

	private final Mode mode;
	/** Whether the ground under trees counts, rather than the tops of their leaves. */
	private final boolean throughLeaves;

	private final List<Top> tops = new ArrayList<>();
	private int cx = Integer.MIN_VALUE, cz, radius;
	private long scannedAt;
	/** Goes up each time a scan finds the ground different from the last one. */
	private int version;
	private long contentHash;

	public GroundTops() {
		this(false);
	}

	public GroundTops(boolean throughLeaves) {
		this(throughLeaves ? Mode.THROUGH_LEAVES : Mode.GROUND);
	}

	public GroundTops(Mode mode) {
		this.mode = mode;
		this.throughLeaves = mode == Mode.THROUGH_LEAVES;
	}

	public List<Top> around(int wantRadius) {
		Minecraft mc = Minecraft.getInstance();
		if (mc.player == null || mc.level == null) {
			tops.clear();
			return tops;
		}
		int px = mc.player.getBlockX(), pz = mc.player.getBlockZ();
		long now = System.currentTimeMillis();
		// The wider the area, the further you can walk and the longer it can wait before it's looked at again
		int slack = Math.max(2, wantRadius / 8);
		boolean moved = Math.abs(px - cx) > slack || Math.abs(pz - cz) > slack || wantRadius != radius;
		if (scanning == null && (moved || now - scannedAt > Math.max(1500, wantRadius * 50L))) {
			begin(px, pz, wantRadius, now);
			// Nothing to show yet: do the first one all at once
			if (tops.isEmpty() || wantRadius != radius) step(Integer.MAX_VALUE);
		}
		// A big area is looked over a few rows a frame, so it never stalls one
		if (scanning != null) step(24);
		return tops;
	}

	public void clear() {
		tops.clear();
		scanning = null;
		cx = Integer.MIN_VALUE;
		version++;
	}

	/** Changes whenever the tops do, so effects can keep what they built from them until then. */
	public int version() {
		return version;
	}

	// A scan in progress: heights row by row, then the tops row by row
	private float[][] scanning;
	private List<Top> building;
	private int scanX, scanZ, scanR, row;
	private long scanHash;

	private void begin(int px, int pz, int r, long now) {
		scanX = px;
		scanZ = pz;
		scanR = r;
		scannedAt = now;
		scanning = new float[r * 2 + 3][r * 2 + 3];
		building = new ArrayList<>();
		row = 0;
		scanHash = 17;
	}

	/** Does up to {@code rows} rows of the scan in progress, and finishes it when it's done. */
	private void step(int rows) {
		Minecraft mc = Minecraft.getInstance();
		int r = scanR, size = r * 2 + 3, px = scanX, pz = scanZ;
		float[][] heights = scanning;
		for (int done = 0; done < rows && scanning != null; done++, row++) {
			if (row < size) {
				int dx = row - r - 1;
				for (int dz = -r - 1; dz <= r + 1; dz++) heights[row][dz + r + 1] = mode == Mode.WATER ? water(px + dx, pz + dz) : top(px + dx, pz + dz, throughLeaves);
				continue;
			}
			int dx = row - size - r;
			if (dx > r) {
				cx = px;
				cz = pz;
				radius = r;
				tops.clear();
				tops.addAll(building);
				scanning = null;
				building = null;
				finish(scanHash);
				return;
			}
			for (int dz = -r; dz <= r; dz++) {
				if (dx * dx + dz * dz > r * r) continue;
				int i = dx + r + 1, j = dz + r + 1;
				float y = heights[i][j];
				if (Float.isNaN(y)) continue;
				// North, south, west, east
				float[] around = {heights[i][j - 1], heights[i][j + 1], heights[i - 1][j], heights[i + 1][j]};
				float light = dev.femboyware.module.larp.LarpLight.at(px + dx + 0.5, y + 0.5, pz + dz + 0.5);
				boolean underLeaves = throughLeaves && mc.level.getHeight(Heightmap.Types.MOTION_BLOCKING, px + dx, pz + dz) > y + 0.5f;
				building.add(new Top(px + dx, pz + dz, y, around, light, underLeaves));
				scanHash = scanHash * 31 + (px + dx) * 73856093L ^ (pz + dz) * 19349663L ^ Float.floatToIntBits(y) * 83492791L ^ Math.round(light * 32)
					^ java.util.Arrays.hashCode(around) * 2654435761L ^ (underLeaves ? 1 : 0);
			}
		}
	}

	private void finish(long hash) {
		if (hash != contentHash) {
			contentHash = hash;
			version++;
		}
	}

	/** The surface of open water in a column (water with air above it), or NaN. */
	private static float water(int x, int z) {
		Minecraft mc = Minecraft.getInstance();
		int height = mc.level.getHeight(Heightmap.Types.MOTION_BLOCKING, x, z);
		BlockPos pos = new BlockPos(x, height - 1, z);
		var fluid = mc.level.getFluidState(pos);
		if (!fluid.is(net.minecraft.tags.FluidTags.WATER) || !mc.level.getBlockState(pos.above()).isAir()) return Float.NaN;
		return pos.getY() + fluid.getHeight(mc.level, pos);
	}

	/** The top of the highest thing in a column that something could lie on, or NaN. */
	private static float top(int x, int z, boolean throughLeaves) {
		Minecraft mc = Minecraft.getInstance();
		int height = mc.level.getHeight(throughLeaves ? Heightmap.Types.MOTION_BLOCKING_NO_LEAVES : Heightmap.Types.MOTION_BLOCKING, x, z);
		BlockPos pos = new BlockPos(x, height - 1, z);
		BlockState state = mc.level.getBlockState(pos);
		if (state.isAir() || !state.getFluidState().isEmpty()) return Float.NaN;
		VoxelShape shape = state.getCollisionShape(mc.level, pos);
		if (shape.isEmpty()) return Float.NaN;
		return pos.getY() + (float) shape.max(Direction.Axis.Y);
	}
}
