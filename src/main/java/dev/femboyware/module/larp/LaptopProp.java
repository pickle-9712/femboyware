package dev.femboyware.module.larp;

import dev.femboyware.event.Render3DEvent;
import dev.femboyware.util.FxRender;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.joml.Quaternionf;

/**
 * The laptop put down in the world with {@code .laptop place}: open, sitting dead level on the top
 * of the block in front of you (the one you're looking at, or else the one ahead of your feet),
 * centred on it and squared to its edges, with its screen turned to you. Only on your screen.
 */
final class LaptopProp {
	private LaptopProp() {
	}

	/** Half the base's width and depth, its thickness, and the lid's height, in blocks. */
	private static final float HALF_W = 0.19f, HALF_D = 0.13f, BASE = 0.018f, LID = 0.25f, LID_T = 0.008f;
	/** How far the lid leans back from upright, in radians. */
	private static final float LEAN = (float) Math.toRadians(16);
	private static final int ALUMINIUM = 0xFFC9CACF, KEYS = 0xFF1A1A1D, BEZEL = 0xFF0A0A0C;

	private static Vec3 at;
	private static float yaw;
	private static Level level;

	/**
	 * Puts it down. Returns what to tell you: where it went, or why it couldn't.
	 */
	static String place() {
		Minecraft mc = Minecraft.getInstance();
		if (mc.player == null || mc.level == null) return "Join a world first";
		BlockPos pos = null;
		HitResult hit = mc.hitResult;
		if (hit instanceof BlockHitResult block && hit.getType() == HitResult.Type.BLOCK
			&& block.getLocation().distanceToSqr(mc.player.getEyePosition()) < 6 * 6) pos = block.getBlockPos();
		if (pos == null) {
			// Not looking at a block: the one ahead at your feet (a table, a counter), else the floor ahead
			pos = mc.player.blockPosition().relative(mc.player.getDirection());
			if (top(mc.level, pos) == null) pos = pos.below();
		}
		Double top = top(mc.level, pos);
		if (top == null) return "There's no block in front of you to put it on";
		if (!mc.level.getBlockState(pos.above()).getCollisionShape(mc.level, pos.above()).isEmpty() && top >= pos.getY() + 1 - 1e-6)
			return "There's no room on top of that block";
		at = new Vec3(pos.getX() + 0.5, top, pos.getZ() + 0.5);
		// Squared to the block and facing you
		yaw = Math.round(mc.player.getYRot() / 90f) * 90f + 180f;
		level = mc.level;
		return "Laptop's on the " + mc.level.getBlockState(pos).getBlock().getName().getString().toLowerCase(java.util.Locale.ROOT) + " in front of you";
	}

	/** The height of a block's top face, from its collision shape (so slabs and carpets work too), or null if it has none. */
	private static Double top(Level world, BlockPos pos) {
		VoxelShape shape = world.getBlockState(pos).getCollisionShape(world, pos);
		if (shape.isEmpty()) return null;
		return pos.getY() + shape.max(Direction.Axis.Y);
	}

	static boolean remove() {
		boolean had = at != null;
		at = null;
		level = null;
		return had;
	}

	static void render(Render3DEvent event) {
		Minecraft mc = Minecraft.getInstance();
		if (at == null || level != mc.level) return;
		Vec3 cam = event.camera().pos;
		if (cam.distanceToSqr(at) > 96 * 96) return;
		float ox = (float) (at.x - cam.x), oy = (float) (at.y - cam.y), oz = (float) (at.z - cam.z);
		Quaternionf turn = new Quaternionf().rotateY((float) Math.toRadians(-yaw));
		ShapeBuilder b = new ShapeBuilder(FxRender.solidQuads(event), event.matrices().last(), turn, ox, oy, oz);
		// The base: +z is the front edge, toward you; the keyboard well and the trackpad on top
		b.box(-HALF_W, 0, -HALF_D, HALF_W, BASE, HALF_D, ALUMINIUM);
		float deck = BASE + 0.0006f;
		b.plate(new float[][]{{-HALF_W + 0.022f, deck, -HALF_D + 0.016f}, {HALF_W - 0.022f, deck, -HALF_D + 0.016f}, {HALF_W - 0.022f, deck, 0.005f}, {-HALF_W + 0.022f, deck, 0.005f}},
			0, 1, 0, 0.0008f, KEYS);
		// Rows of keys, a shade lighter than the well
		for (int row = 0; row < 5; row++) {
			float z1 = -HALF_D + 0.02f + row * 0.0235f, z2 = z1 + 0.018f;
			b.plate(new float[][]{{-HALF_W + 0.026f, deck + 0.0008f, z1}, {HALF_W - 0.026f, deck + 0.0008f, z1}, {HALF_W - 0.026f, deck + 0.0008f, z2}, {-HALF_W + 0.026f, deck + 0.0008f, z2}},
				0, 1, 0, 0.0006f, 0xFF2A2A2E);
		}
		b.plate(new float[][]{{-0.07f, deck, 0.024f}, {0.07f, deck, 0.024f}, {0.07f, deck, HALF_D - 0.014f}, {-0.07f, deck, HALF_D - 0.014f}}, 0, 1, 0, 0.0008f, 0xFFB4B5BA);

		// The lid, hinged along the back edge and leaning back a little
		float sin = (float) Math.sin(LEAN), cos = (float) Math.cos(LEAN);
		float hy = BASE, hz = -HALF_D;
		// Up the lid, and out of its front (toward you)
		float ux = 0, uy = cos, uz = -sin, nx = 0, ny = sin, nz = cos;
		float[][] lid = {
			{-HALF_W, hy, hz}, {HALF_W, hy, hz}, {HALF_W, hy + uy * LID, hz + uz * LID}, {-HALF_W, hy + uy * LID, hz + uz * LID}};
		// Centred on the hinge plane, pushed back by half its thickness so its front sits on the hinge
		float[][] shell = offset(lid, -nx * LID_T / 2, -ny * LID_T / 2, -nz * LID_T / 2);
		b.plate(shell, nx, ny, nz, LID_T, ALUMINIUM);
		// The black glass over its front, then the screen
		float[][] glass = offset(inset(lid, 0.004f, 0.004f, uy, uz), nx * 0.0006f, ny * 0.0006f, nz * 0.0006f);
		b.plate(glass, nx, ny, nz, 0.0004f, BEZEL);
		ShapeBuilder screen = new ShapeBuilder(FxRender.solidQuads(event), event.matrices().last(), turn, ox, oy, oz).lit(1f);
		// The wallpaper, in bands from purple at the top to the pink glow at the bottom
		float sx = HALF_W - 0.012f, s0 = 0.012f, s1 = LID - 0.014f;
		int bands = 6;
		for (int i = 0; i < bands; i++) {
			float a = s0 + (s1 - s0) * i / bands, c = s0 + (s1 - s0) * (i + 1) / bands;
			int color = FxRender.mix(0xFF4A2380, 0xFFB0408A, (bands - 1 - i) / (float) (bands - 1));
			screen.plate(onLid(hy, hz, uy, uz, nx, ny, nz, -sx, sx, a, c, 0.0012f), nx, ny, nz, 0.0002f, color);
		}
		// The menu bar along the top and the dock along the bottom
		screen.plate(onLid(hy, hz, uy, uz, nx, ny, nz, -sx, sx, s1 - 0.008f, s1, 0.0016f), nx, ny, nz, 0.0002f, 0xFF2A1638);
		screen.plate(onLid(hy, hz, uy, uz, nx, ny, nz, -0.09f, 0.09f, s0 + 0.008f, s0 + 0.026f, 0.0016f), nx, ny, nz, 0.0002f, 0xFFD9C8E6);
		for (int i = 0; i < 8; i++) {
			float x = -0.082f + i * 0.0215f;
			int icon = new int[]{0xFF34C759, 0xFF2AABEE, 0xFF5865F2, 0xFF16181C, 0xFF0B3D91, 0xFF0052FF, 0xFF1DB954, 0xFFE0559A}[i];
			screen.plate(onLid(hy, hz, uy, uz, nx, ny, nz, x, x + 0.0155f, s0 + 0.0105f, s0 + 0.0235f, 0.002f), nx, ny, nz, 0.0002f, icon);
		}
		// A widget card on the left
		screen.plate(onLid(hy, hz, uy, uz, nx, ny, nz, -sx + 0.012f, -sx + 0.08f, s1 - 0.07f, s1 - 0.018f, 0.002f), nx, ny, nz, 0.0002f, 0xFF7A5A9A);
	}

	/** A rectangle on the lid's front: {@code x1..x2} across, {@code a..c} up from the hinge, {@code lift} out from it. */
	private static float[][] onLid(float hy, float hz, float uy, float uz, float nx, float ny, float nz, float x1, float x2, float a, float c, float lift) {
		return new float[][]{
			{x1 + nx * lift, hy + uy * a + ny * lift, hz + uz * a + nz * lift},
			{x2 + nx * lift, hy + uy * a + ny * lift, hz + uz * a + nz * lift},
			{x2 + nx * lift, hy + uy * c + ny * lift, hz + uz * c + nz * lift},
			{x1 + nx * lift, hy + uy * c + ny * lift, hz + uz * c + nz * lift}};
	}

	private static float[][] offset(float[][] corners, float dx, float dy, float dz) {
		float[][] out = new float[corners.length][];
		for (int i = 0; i < corners.length; i++) out[i] = new float[]{corners[i][0] + dx, corners[i][1] + dy, corners[i][2] + dz};
		return out;
	}

	/** The lid's outline pulled in {@code side} at the sides and {@code edge} at the top and bottom (along the lid). */
	private static float[][] inset(float[][] lid, float side, float edge, float uy, float uz) {
		return new float[][]{
			{lid[0][0] + side, lid[0][1] + uy * edge, lid[0][2] + uz * edge},
			{lid[1][0] - side, lid[1][1] + uy * edge, lid[1][2] + uz * edge},
			{lid[2][0] - side, lid[2][1] - uy * edge, lid[2][2] - uz * edge},
			{lid[3][0] + side, lid[3][1] - uy * edge, lid[3][2] - uz * edge}};
	}
}
