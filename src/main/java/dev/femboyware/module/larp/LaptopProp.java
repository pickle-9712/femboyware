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
 * centred on it and squared to its edges, with its screen turned to you. Right-click it to use it.
 * Only on your screen.
 */
public final class LaptopProp {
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
	/** How much bigger than a real laptop it's drawn, from the Phone module's Laptop Size. */
	private static float scale = 3;
	/** Put down on the Support Desk's desk ({@code .ledger place}) rather than on a block. */
	private static boolean onDesk;
	/** The desk's middle on the floor, and its height. */
	private static Vec3 deskAt;
	private static final float DESK_TOP = 0.8f;
	/** What's on its screen: one laptop, kept while it's out, drawn onto the lid every frame (see LaptopWorld). */
	private static LaptopScreen display;

	/** The placed laptop's display while it's near enough to see, or null. */
	static LaptopScreen display() {
		Minecraft mc = Minecraft.getInstance();
		if (at == null || level != mc.level || mc.player == null) return null;
		if (!using() && mc.player.position().distanceToSqr(at) > 24 * 24) return null;
		if (display == null) display = new LaptopScreen(dev.femboyware.FemboyWare.getModules().get(PhoneModule.class), true);
		return display;
	}

	private static long sitStart;
	/** How far the view has closed in on the screen, 0 to 1, easing in as you sit and out as you get up. */
	private static float zoom;
	private static long zoomFrame;

	/**
	 * While you're sitting at it the field of view narrows until its screen fills most of your view,
	 * so it's big enough to read and click; it eases back when you get up.
	 */
	public static float modifyFov(float fov) {
		Minecraft mc = Minecraft.getInstance();
		long now = System.currentTimeMillis();
		float dt = zoomFrame == 0 ? 0 : Math.min(0.1f, (now - zoomFrame) / 1000f);
		zoomFrame = now;
		boolean sitting = using() && mc.player != null;
		zoom = sitting ? Math.min(1, zoom + dt * 3.5f) : Math.max(0, zoom - dt * 3.5f);
		if (zoom <= 0 || at == null || mc.player == null) return fov;
		Vec3[] q = screenQuad();
		double height = q[3].distanceTo(q[0]), distance = q[0].add(q[2]).scale(0.5).distanceTo(mc.player.getEyePosition());
		// The screen's height over most of the view
		float target = (float) Math.toDegrees(2 * Math.atan(height / 2 / distance / 0.82));
		target = Math.max(15, Math.min(fov, target));
		float t = zoom * zoom * (3 - 2 * zoom);
		return fov + (target - fov) * t;
	}

	/** Whether you're sitting at it right now. */
	static boolean using() {
		return display != null && dev.femboyware.util.Mc.screen() == display;
	}

	/** Its display's corners in the world: bottom left, bottom right, top right, top left. */
	static Vec3[] screenQuad() {
		if (at == null) return null;
		float sin = (float) Math.sin(LEAN), cos = (float) Math.cos(LEAN);
		float[][] q = onLid(BASE, -HALF_D, cos, -sin, 0, sin, cos, -SCREEN_X, SCREEN_X, SCREEN_LOW, SCREEN_HIGH, 0.0025f);
		Quaternionf turn = new Quaternionf().rotateY((float) Math.toRadians(-yaw));
		Vec3[] out = new Vec3[4];
		for (int i = 0; i < 4; i++) {
			org.joml.Vector3f v = new org.joml.Vector3f(q[i][0], q[i][1], q[i][2]).mul(scale).rotate(turn);
			out[i] = at.add(v.x, v.y, v.z);
		}
		return out;
	}

	/** Where the display sits on the lid: half its width, and its bottom and top along the lid. */
	private static final float SCREEN_X = HALF_W - 0.012f, SCREEN_LOW = 0.012f, SCREEN_HIGH = LID - 0.014f;

	/**
	 * {@code .ledger place}: the Support Desk emote's desk, on the floor in front of you and square to
	 * the world, with the laptop open on it facing you.
	 */
	static String placeDesk() {
		Minecraft mc = Minecraft.getInstance();
		if (mc.player == null || mc.level == null) return "Join a world first";
		float facing = Math.round(mc.player.getYRot() / 90f) * 90f;
		Vec3 forward = Vec3.directionFromRotation(0, facing);
		float[] desk = deskSize();
		// Its front edge a step in front of you
		double ahead = 0.8 + desk[2];
		deskAt = new Vec3(mc.player.getX() + forward.x * ahead, Math.floor(mc.player.getY() + 1e-4), mc.player.getZ() + forward.z * ahead);
		yaw = facing + 180f;
		at = deskAt.add(0, DESK_TOP, 0);
		level = mc.level;
		onDesk = true;
		return "Desk's set up with your laptop on it. Right-click the laptop to use it";
	}

	/** The desk's half width, how far it goes back, and how far forward: round the laptop with room either side. */
	private static float[] deskSize() {
		float sin = (float) Math.sin(LEAN);
		return new float[]{HALF_W * scale + 0.4f, (HALF_D + LID * sin + LID_T) * scale + 0.12f, HALF_D * scale + 0.18f};
	}

	static void setScale(float size) {
		scale = size;
	}

	/**
	 * Right-clicking the laptop opens it. Called at the start of the client tick, before the game
	 * reads clicks, so the click never reaches the block under it or the server.
	 */
	public static void tick() {
		Minecraft mc = Minecraft.getInstance();
		if (at == null || level != mc.level || mc.player == null || dev.femboyware.util.Mc.screen() != null || !lookingAt(mc)) return;
		boolean used = false;
		while (mc.options.keyUse.consumeClick()) used = true;
		if (used) {
			PhoneModule phone = dev.femboyware.FemboyWare.getModules().get(PhoneModule.class);
			if (!phone.isEnabled()) phone.setEnabled(true);
			// Sit down at it: your mouse is freed and goes onto its screen
			LaptopScreen screen = display();
			if (screen != null) {
				LarpSounds.play(LarpSounds.PHONE_UNLOCK, 0.8f, 0.5f);
				// Face it square on
				Vec3[] q = screenQuad();
				Vec3 middle = q[0].add(q[2]).scale(0.5), d = middle.subtract(mc.player.getEyePosition());
				mc.player.setYRot((float) Math.toDegrees(Math.atan2(-d.x, d.z)));
				mc.player.setXRot((float) Math.toDegrees(-Math.atan2(d.y, Math.sqrt(d.x * d.x + d.z * d.z))));
				sitStart = System.currentTimeMillis();
				dev.femboyware.util.Mc.setScreen(screen);
			}
		}
	}

	/** Whether the crosshair's on the laptop (its base or its lid), nearer than whatever block it would otherwise hit. */
	private static boolean lookingAt(Minecraft mc) {
		Vec3 eye = mc.player.getEyePosition(), look = mc.player.getViewVector(1);
		// Into the laptop's own space: x across, y up, z toward the front
		org.joml.Quaternionf back = new org.joml.Quaternionf().rotateY((float) Math.toRadians(yaw));
		org.joml.Vector3f e = new org.joml.Vector3f((float) (eye.x - at.x), (float) (eye.y - at.y), (float) (eye.z - at.z)).rotate(back).div(scale);
		org.joml.Vector3f d = new org.joml.Vector3f((float) look.x, (float) look.y, (float) look.z).rotate(back);
		float sin = (float) Math.sin(LEAN), cos = (float) Math.cos(LEAN);
		float[] min = {-HALF_W, 0, -HALF_D - LID * sin - LID_T}, max = {HALF_W, BASE + LID * cos, HALF_D};
		float[] o = {e.x, e.y, e.z}, dir = {d.x, d.y, d.z};
		float near = 0, far = Float.MAX_VALUE;
		for (int i = 0; i < 3; i++) {
			if (Math.abs(dir[i]) < 1e-6) {
				if (o[i] < min[i] || o[i] > max[i]) return false;
				continue;
			}
			float t1 = (min[i] - o[i]) / dir[i], t2 = (max[i] - o[i]) / dir[i];
			near = Math.max(near, Math.min(t1, t2));
			far = Math.min(far, Math.max(t1, t2));
			if (near > far) return false;
		}
		// Back to blocks, and within reach
		float distance = near * scale;
		if (distance > 6) return false;
		HitResult hit = mc.hitResult;
		return hit == null || hit.getType() == HitResult.Type.MISS || hit.getLocation().distanceTo(eye) >= distance - 0.05;
	}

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
		onDesk = false;
		return "Laptop's on the " + mc.level.getBlockState(pos).getBlock().getName().getString().toLowerCase(java.util.Locale.ROOT) + " in front of you. Right-click it to use it";
	}

	/** The height of a block's top face, from its collision shape (so slabs and carpets work too), or null if it has none. */
	private static Double top(Level world, BlockPos pos) {
		VoxelShape shape = world.getBlockState(pos).getCollisionShape(world, pos);
		if (shape.isEmpty()) return null;
		return pos.getY() + shape.max(Direction.Axis.Y);
	}

	static boolean remove() {
		boolean had = at != null;
		if (using()) dev.femboyware.util.Mc.setScreen(null);
		at = null;
		level = null;
		onDesk = false;
		display = null;
		return had;
	}

	static void render(Render3DEvent event) {
		Minecraft mc = Minecraft.getInstance();
		if (at == null || level != mc.level) return;
		Vec3 cam = event.camera().pos;
		if (cam.distanceToSqr(at) > 96 * 96) return;
		if (onDesk) drawDesk(event, cam);
		// Drawn at its size by scaling everything about the camera: the spot it's at, divided back down, lands in the same place
		event.matrices().pushPose();
		event.matrices().scale(scale, scale, scale);
		try {
			draw(event, (float) (at.x - cam.x) / scale, (float) (at.y - cam.y) / scale, (float) (at.z - cam.z) / scale);
		} finally {
			event.matrices().popPose();
		}
	}

	private static void draw(Render3DEvent event, float ox, float oy, float oz) {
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
		// The real screen over all that, once it's been drawn: the laptop, working (see LaptopWorld)
		if (LaptopWorld.ready()) {
			float[][] q = onLid(hy, hz, uy, uz, nx, ny, nz, -SCREEN_X, SCREEN_X, SCREEN_LOW, SCREEN_HIGH, 0.0025f);
			com.mojang.blaze3d.vertex.VertexConsumer live = FxRender.solid(event, LaptopWorld.TEXTURE);
			com.mojang.blaze3d.vertex.PoseStack.Pose pose = event.matrices().last();
			// Render targets are stored bottom row first
			float[][] uv = {{0, 0}, {1, 0}, {1, 1}, {0, 1}};
			for (int i = 0; i < 4; i++) {
				org.joml.Vector3f v = new org.joml.Vector3f(q[i][0], q[i][1], q[i][2]).rotate(turn).add(ox, oy, oz);
				FxRender.textured(live, pose, v.x, v.y, v.z, uv[i][0], uv[i][1], 0xFFFFFFFF);
			}
		}
	}

	/** The Support Desk emote's desk, sized round the laptop: a white top on steel legs, with the mug and the nameplate. */
	private static void drawDesk(Render3DEvent event, Vec3 cam) {
		float[] size = deskSize();
		float half = size[0], back = -size[1], front = size[2], mid = (back + front) / 2;
		Quaternionf turn = new Quaternionf().rotateY((float) Math.toRadians(-yaw));
		ShapeBuilder b = new ShapeBuilder(FxRender.solidQuads(event), event.matrices().last(), turn,
			(float) (deskAt.x - cam.x), (float) (deskAt.y - cam.y), (float) (deskAt.z - cam.z));
		int white = 0xFFE9EAEC, steel = 0xFF3A3D44, paper = 0xFFF5F7FA, blue = 0xFF0052FF;
		float top = DESK_TOP;
		b.box(-half, top - 0.04f, back, half, top, front, white);
		for (float lx : new float[]{-half + 0.1f, half - 0.1f}) {
			b.box(lx - 0.03f, 0, mid - 0.02f, lx + 0.03f, top - 0.04f, mid + 0.04f, steel);
			b.box(lx - 0.035f, 0, back + 0.06f, lx + 0.035f, 0.03f, front - 0.04f, steel);
		}
		b.box(-half + 0.1f, top - 0.1f, mid - 0.03f, half - 0.1f, top - 0.04f, mid + 0.05f, steel);
		// The mug on the right, the nameplate with the logo on the left
		float mx = half - 0.2f;
		b.box(mx, top, back + 0.2f, mx + 0.08f, top + 0.1f, back + 0.28f, paper);
		b.box(mx + 0.01f, top + 0.04f, back + 0.199f, mx + 0.07f, top + 0.07f, back + 0.2f, blue);
		float nx = -half + 0.08f;
		b.box(nx, top, front - 0.18f, nx + 0.24f, top + 0.06f, front - 0.14f, blue);
		b.box(nx + 0.1f, top + 0.015f, front - 0.139f, nx + 0.14f, top + 0.045f, front - 0.137f, paper);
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
