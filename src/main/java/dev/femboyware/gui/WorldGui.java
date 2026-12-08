package dev.femboyware.gui;

import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.pipeline.TextureTarget;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.textures.FilterMode;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import dev.femboyware.FemboyWare;
import dev.femboyware.event.Render3DEvent;
import dev.femboyware.module.client.ClickGuiModule;
import dev.femboyware.util.FxRender;
import dev.femboyware.util.Mc;
import dev.femboyware.util.ProjectionUtil;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.render.GuiRenderer;
import net.minecraft.client.renderer.texture.AbstractTexture;
import net.minecraft.resources.Identifier;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.joml.Vector4f;

/**
 * The ClickGUI as a floating screen in the world: while it's on, the GUI is drawn into a texture of
 * its own (by a second GUI renderer, after the normal one) instead of onto your screen, and that
 * texture hangs where you were looking when it opened, facing you, and stays there. Your mouse stays
 * locked and turns your camera, and the crosshair is traced onto it, so you point at what you click.
 */
public final class WorldGui {
	private static final Identifier TEXTURE = Identifier.fromNamespaceAndPath("femboyware", "dynamic/world_gui");
	/** How far in front of you it appears, at most. */
	private static final double DISTANCE = 2.0;

	//? if >=26.1 {
	/*private static net.minecraft.client.renderer.state.gui.GuiRenderState state;
	*///?} else {
	private static net.minecraft.client.gui.render.state.GuiRenderState state;
	//?}
	private static GuiRenderer renderer;
	private static RenderTarget target;
	private static boolean registered;
	private static TargetTexture texture;

	/** Where the screen hangs (its centre), which way is right and up along it, and its size in blocks. */
	private static Vec3 center, right, up;
	private static double width, height;
	/** The ClickGUI it was placed for; a new one gets placed again. */
	private static ClickGuiScreen placedFor;

	private WorldGui() {
	}

	private static ClickGuiModule module() {
		return FemboyWare.getModules() == null ? null : FemboyWare.getModules().get(ClickGuiModule.class);
	}

	/** Whether {@code screen} is showing in the world rather than on your screen. */
	public static boolean showing(ClickGuiScreen screen) {
		ClickGuiModule module = module();
		return module != null && (module.worldScreen() || module.orbit()) && Minecraft.getInstance().level != null && Minecraft.getInstance().player != null
			&& !screen.isHudEditing() && placedFor == screen && center != null && !screen.orbitFlat();
	}

	/** True while the GUI is being drawn into the world screen's texture. */
	public static boolean drawing;

	/** The renderer drawing the world screen, so its draws go to the texture (see GuiRendererMixin). */
	public static boolean isOurs(Object guiRenderer) {
		return guiRenderer != null && guiRenderer == renderer;
	}

	public static RenderTarget target() {
		return target;
	}

	/** Hangs the screen in front of you, facing you, where it stays until it's closed. */
	public static void place(ClickGuiScreen screen) {
		Minecraft mc = Minecraft.getInstance();
		ClickGuiModule module = module();
		if (module == null || !(module.worldScreen() || module.orbit()) || mc.player == null || mc.level == null) {
			placedFor = null;
			return;
		}
		Vec3 eye = mc.player.getEyePosition();
		Vec3 look = mc.player.getViewVector(1);
		// Not through a wall: in front of whatever's in the way
		double distance = DISTANCE;
		HitResult hit = mc.level.clip(new ClipContext(eye, eye.add(look.scale(DISTANCE)), ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, mc.player));
		if (hit.getType() != HitResult.Type.MISS) distance = Math.max(0.6, hit.getLocation().distanceTo(eye) - 0.25);
		center = eye.add(look.scale(distance));
		// Facing you: right is across your view, up is your view's up
		Vec3 r = look.cross(new Vec3(0, 1, 0));
		if (r.lengthSqr() < 1e-6) r = Vec3.directionFromRotation(0, mc.player.getYRot() + 90);
		right = r.normalize();
		up = right.cross(look).normalize();
		height = module.worldSize() * distance / DISTANCE;
		double aspect = mc.getWindow().getGuiScaledHeight() == 0 ? 16 / 9.0 : mc.getWindow().getGuiScaledWidth() / (double) mc.getWindow().getGuiScaledHeight();
		width = height * aspect;
		// Orbit: the first panel starts in front of you
		orbitYaw = mc.player.getYRot();
		orbitStart = System.nanoTime();
		spinAngle = 0;
		spinRate = 1;
		lastSpin = 0;
		panels = java.util.List.of();
		placedFor = screen;
	}

	public static void forget(ClickGuiScreen screen) {
		if (placedFor == screen) placedFor = null;
	}

	// ---------------------------------------------------------------- the cursor

	/** The GUI coordinates the cursor's pointing at on the screen in the world, or far off it if it isn't on it. */
	public static double[] toGui(double mouseX, double mouseY) {
		Minecraft mc = Minecraft.getInstance();
		double guiW = mc.getWindow().getGuiScaledWidth(), guiH = mc.getWindow().getGuiScaledHeight();
		if (center == null || guiW <= 0 || guiH <= 0) return new double[]{-10_000, -10_000};
		// With the mouse locked you aim with the crosshair, in the middle of the screen
		if (mc.mouseHandler.isMouseGrabbed()) {
			mouseX = guiW / 2;
			mouseY = guiH / 2;
		}
		// The cursor as a ray from the camera, through the last frame's view and projection
		float ndcX = (float) (mouseX / guiW * 2 - 1), ndcY = (float) (1 - mouseY / guiH * 2);
		Matrix4f inverse = new Matrix4f(ProjectionUtil.projection()).mul(ProjectionUtil.view()).invert();
		Vector4f a = inverse.transform(new Vector4f(ndcX, ndcY, -0.5f, 1));
		Vector4f b = inverse.transform(new Vector4f(ndcX, ndcY, 0.5f, 1));
		Vec3 p0 = new Vec3(a.x / a.w, a.y / a.w, a.z / a.w), p1 = new Vec3(b.x / b.w, b.y / b.w, b.z / b.w);
		Vec3 dir = p1.subtract(p0);
		Vec3 cam = ProjectionUtil.camera();
		if (module() != null && module().orbit()) return pickOrbit(p0, dir, cam, guiW, guiH);
		Vec3 c = center.subtract(cam);
		Vec3 normal = right.cross(up);
		double denominator = dir.dot(normal);
		if (Math.abs(denominator) < 1e-9) return new double[]{-10_000, -10_000};
		double t = c.subtract(p0).dot(normal) / denominator;
		Vec3 point = p0.add(dir.scale(t)).subtract(c);
		// Behind you doesn't count
		if (point.add(c).dot(c) <= 0) return new double[]{-10_000, -10_000};
		double u = point.dot(right) / width + 0.5, v = 0.5 - point.dot(up) / height;
		return new double[]{u * guiW, v * guiH};
	}

	/** The cursor's GUI coordinates on the world screen right now. */
	public static double[] cursor() {
		Minecraft mc = Minecraft.getInstance();
		double x = mc.mouseHandler.xpos() * mc.getWindow().getGuiScaledWidth() / Math.max(1, mc.getWindow().getScreenWidth());
		double y = mc.mouseHandler.ypos() * mc.getWindow().getGuiScaledHeight() / Math.max(1, mc.getWindow().getScreenHeight());
		return toGui(x, y);
	}

	// ---------------------------------------------------------------- drawing the GUI into the texture

	/** After the normal GUI each frame: draws the ClickGUI into the world screen's texture. */
	public static void renderPass() {
		Minecraft mc = Minecraft.getInstance();
		if (!(Mc.screen() instanceof ClickGuiScreen screen) || !showing(screen)) return;
		int w = mc.getWindow().getWidth(), h = mc.getWindow().getHeight();
		if (w <= 0 || h <= 0) return;
		if (target == null) {
			//? if >=26.3 {
			/*target = new TextureTarget("femboyware world gui", w, h, com.mojang.renderpearl.api.GpuFormat.RGBA8_UNORM, com.mojang.renderpearl.api.GpuFormat.D32_FLOAT);
			*///?} else if >=26.1 {
			/*target = new TextureTarget("femboyware world gui", w, h, true, com.mojang.blaze3d.GpuFormat.RGBA8_UNORM);
			*///?} else {
			target = new TextureTarget("femboyware world gui", w, h, true);
			//?}
		} else if (target.width != w || target.height != h) {
			target.resize(w, h);
		}
		if (!registered) {
			texture = new TargetTexture();
			mc.getTextureManager().register(TEXTURE, texture);
			registered = true;
		}
		texture.sync();
		if (state == null) {
			//? if >=26.1 {
			/*state = new net.minecraft.client.renderer.state.gui.GuiRenderState();
			renderer = new GuiRenderer(state, mc.gameRenderer.featureRenderDispatcher(), java.util.List.of());
			*///?} else {
			state = new net.minecraft.client.gui.render.state.GuiRenderState();
			renderer = new GuiRenderer(state, mc.renderBuffers().bufferSource(), mc.gameRenderer.getSubmitNodeStorage(), mc.gameRenderer.getFeatureRenderDispatcher(), java.util.List.of());
			//?}
		}
		// Clear to see-through, then draw the ClickGUI into it with the cursor traced onto it
		//? if >=26.1 {
		/*RenderSystem.getDevice().createCommandEncoder().clearColorAndDepthTextures(target.getColorTexture(), new org.joml.Vector4f(0, 0, 0, 0), target.getDepthTexture(), 0.0);
		*///?} else {
		RenderSystem.getDevice().createCommandEncoder().clearColorAndDepthTextures(target.getColorTexture(), 0, target.getDepthTexture(), 1.0);
		//?}
		double[] mouse = cursor();
		GuiGraphics context = new GuiGraphics(mc, state, (int) mouse[0], (int) mouse[1]);
		drawing = true;
		try {
			screen.paintForWorld(context, (int) mouse[0], (int) mouse[1], mc.getDeltaTracker().getGameTimeDeltaPartialTick(false));
			//? if >=26.1 {
			/*renderer.render();
			renderer.endFrame();
			*///?} else {
			renderer.render(((dev.femboyware.mixin.GameRendererAccessor) mc.gameRenderer).femboyware$getFog().getBuffer(net.minecraft.client.renderer.fog.FogRenderer.FogMode.NONE));
			//?}
		} finally {
			drawing = false;
		}
	}

	/** The world screen's texture, as the render target the GUI was drawn into. */
	private static final class TargetTexture extends AbstractTexture {
		TargetTexture() {
			sampler = RenderSystem.getSamplerCache().getClampToEdge(FilterMode.LINEAR);
		}

		/** Points at the target's texture (again after a resize, which makes a new one). */
		void sync() {
			texture = target.getColorTexture();
			textureView = target.getColorTextureView();
		}

		@Override
		public void close() {
			// The render target owns it
		}
	}

	// ---------------------------------------------------------------- drawing the screen in the world

	// ---------------------------------------------------------------- Orbit

	/** One column floating round you: its middle, which way is right and up along it, its size in blocks, and which part of the GUI it shows (layout units). */
	private record Panel(Vec3 center, Vec3 right, Vec3 up, double width, double height, int[] rect, dev.femboyware.module.Category.Group group) {
	}

	/** Locks the mouse again (Orbit, a column going back into the ring) without closing the screen like grabMouse() would. */
	public static void lockMouse() {
		Minecraft mc = Minecraft.getInstance();
		if (mc.mouseHandler.isMouseGrabbed()) return;
		dev.femboyware.mixin.MouseHandlerAccessor handler = (dev.femboyware.mixin.MouseHandlerAccessor) mc.mouseHandler;
		handler.femboyware$setMouseGrabbed(true);
		handler.femboyware$setIgnoreFirstMove(true);
		//? if >=26.3 {
		/*dev.femboyware.util.GLFW.glfwSetInputMode(mc.getWindow().handle(), dev.femboyware.util.GLFW.GLFW_CURSOR, dev.femboyware.util.GLFW.GLFW_CURSOR_DISABLED);
		*///?} else {
		org.lwjgl.glfw.GLFW.glfwSetInputMode(mc.getWindow().handle(), org.lwjgl.glfw.GLFW.GLFW_CURSOR, org.lwjgl.glfw.GLFW.GLFW_CURSOR_DISABLED);
		//?}
	}

	private static float orbitYaw;
	private static double spinAngle, spinRate = 1;
	private static long lastSpin;
	private static long orbitStart;
	/** Which column the crosshair was last found on (null: the search bar or nothing). */
	private static dev.femboyware.module.Category.Group hitGroup;

	public static dev.femboyware.module.Category.Group hitGroup() {
		return hitGroup;
	}

	/** Where the panels were drawn last frame, for the crosshair to hit the same ones. */
	private static java.util.List<Panel> panels = java.util.List.of();

	/**
	 * Lays the columns out in a ring round {@code eye}, each facing you, spread evenly and turning
	 * slowly, bobbing a little out of step with each other. They keep their height from the 2D
	 * layout, so the top bar floats above the rest.
	 */
	private static java.util.List<Panel> layoutOrbit(ClickGuiScreen screen, Vec3 eye) {
		Minecraft mc = Minecraft.getInstance();
		ClickGuiModule module = module();
		java.util.List<int[]> rects = screen.orbitRects();
		if (module == null || rects.isEmpty()) return java.util.List.of();
		// Blocks per layout unit: every column the same size whatever your screen, about a block wide
		double k = 1.05 / 124 * module.worldSize() / 1.6 / screen.ringScale();
		double seconds = (System.nanoTime() - orbitStart) / 1e9;
		// The ring's turn adds up frame by frame, so its speed can ease down (to a crawl while a
		// column is out) and back up without the panels jumping
		long now = System.nanoTime();
		double dt = lastSpin == 0 ? 0 : Math.min(0.1, (now - lastSpin) / 1e9);
		lastSpin = now;
		double target = screen.orbitFocused() ? 0.1 : 1;
		spinRate += (target - spinRate) * Math.min(1, dt * 2.5);
		spinAngle += dt * module.orbitSpeed() * spinRate;
		double spin = spinAngle;
		java.util.List<Panel> out = new java.util.ArrayList<>();
		java.util.List<dev.femboyware.module.Category.Group> groups = screen.orbitGroups();
		int columns = rects.size() - 1;
		// Far enough out that neighbours never touch
		double widest = 0, tallest = 0;
		for (int i = 1; i < rects.size(); i++) {
			widest = Math.max(widest, (rects.get(i)[2] - rects.get(i)[0]) * k);
			tallest = Math.max(tallest, (rects.get(i)[3] - rects.get(i)[1]) * k);
		}
		double radius = Math.max(module.orbitRadius(), columns * widest * 1.35 / (2 * Math.PI));
		// The columns hang from one line above your eyes (tops lined up), the tallest centred a bit above eye level
		double topY = tallest / 2 + Math.min(0.3, tallest * 0.2);
		for (int i = 1; i < rects.size(); i++) {
			int[] r = rects.get(i);
			double rad = Math.toRadians(orbitYaw + spin + (i - 1) * 360.0 / Math.max(1, columns));
			Vec3 outward = new Vec3(-Math.sin(rad), 0, Math.cos(rad));
			Vec3 right = outward.cross(new Vec3(0, 1, 0)).normalize();
			// Each panel drifts on its own: a few slow waves at odd speeds per panel, so the motion
			// never visibly repeats or moves in step with the others
			double p = i * 2.399;
			double wave = Math.sin(seconds * (0.9 + 0.23 * (i % 3)) + p) * 0.6 + Math.sin(seconds * (1.7 + 0.11 * (i % 4)) + p * 1.7) * 0.4;
			double bob = wave * module.orbitBob() * 1.6;
			double drift = Math.sin(seconds * (0.53 + 0.07 * i) + p * 0.6) * module.orbitBob() * 1.2;
			double roll = Math.toRadians(2.2) * Math.sin(seconds * (0.7 + 0.13 * (i % 5)) + p * 1.3) * Math.min(1, module.orbitBob() / 0.06);
			Vec3 up = new Vec3(0, 1, 0);
			Vec3 tiltedRight = right.scale(Math.cos(roll)).add(up.scale(Math.sin(roll))).normalize();
			Vec3 tiltedUp = up.scale(Math.cos(roll)).subtract(right.scale(Math.sin(roll))).normalize();
			double h = (r[3] - r[1]) * k;
			Vec3 c = eye.add(outward.scale(radius + drift)).add(0, topY - h / 2 + bob, 0);
			right = tiltedRight;
			out.add(new Panel(c, right, tiltedUp, (r[2] - r[0]) * k, h, r, i < groups.size() ? groups.get(i) : null));
		}
		// The search bar floats in front of you, just above the ring's tops and a little nearer
		if (!rects.isEmpty()) {
			int[] r = rects.get(0);
			double rad = Math.toRadians(orbitYaw);
			Vec3 outward = new Vec3(-Math.sin(rad), 0, Math.cos(rad));
			Vec3 right = outward.cross(new Vec3(0, 1, 0)).normalize();
			double h = (r[3] - r[1]) * k;
			out.add(new Panel(eye.add(outward.scale(radius * 0.92)).add(0, topY + 0.1 + h / 2, 0), right, new Vec3(0, 1, 0), (r[2] - r[0]) * k, h, r, null));
		}
		return out;
	}

	/** The crosshair against the panels drawn last frame: GUI coordinates on the nearest one it hits. */
	private static double[] pickOrbit(Vec3 p0, Vec3 dir, Vec3 cam, double guiW, double guiH) {
		// A column flying to or from your screen: nothing to aim at until it's settled
		if (Mc.screen() instanceof ClickGuiScreen screen && screen.orbitFlying()) return new double[]{-10_000, -10_000};
		float scale = UiScale.scale();
		double best = Double.MAX_VALUE;
		double[] hit = {-10_000, -10_000};
		hitGroup = null;
		for (Panel panel : panels) {
			Vec3 c = panel.center().subtract(cam);
			Vec3 normal = panel.right().cross(panel.up());
			double denominator = dir.dot(normal);
			if (Math.abs(denominator) < 1e-9) continue;
			double t = c.subtract(p0).dot(normal) / denominator;
			if (t <= 0 || t >= best) continue;
			Vec3 point = p0.add(dir.scale(t)).subtract(c);
			double u = point.dot(panel.right()) / panel.width() + 0.5, v = 0.5 - point.dot(panel.up()) / panel.height();
			if (u < 0 || u > 1 || v < 0 || v > 1) continue;
			best = t;
			hitGroup = panel.group();
			int[] r = panel.rect();
			hit = new double[] {(r[0] + u * (r[2] - r[0])) * scale, (r[1] + v * (r[3] - r[1])) * scale};
		}
		return hit;
	}

	/** Orbit: each column drawn from its own part of the GUI texture, on its own panel round you. */
	private static void drawOrbit(Render3DEvent event, ClickGuiScreen screen) {
		Minecraft mc = Minecraft.getInstance();
		Vec3 cam = event.camera().pos;
		panels = layoutOrbit(screen, cam);
		double guiW = mc.getWindow().getGuiScaledWidth(), guiH = mc.getWindow().getGuiScaledHeight();
		float scale = UiScale.scale();
		VertexConsumer quads = FxRender.onTop(event, TEXTURE);
		PoseStack.Pose pose = event.matrices().last();
		boolean flat = screen.orbitFlat();
		float fly = flat ? 1 : screen.flyProgress();
		boolean flying = screen.orbitFlying() || flat;
		Panel front = screen.orbitFlying() ? frontPose(screen, mc, cam) : null;
		for (Panel ringPanel : panels) {
			Panel panel = ringPanel;
			int alpha = 0xFF;
			if (flying) {
				// (the column on your screen has its own search bar)
				if (flat && ringPanel.group() == null) continue;
				if (ringPanel.group() == screen.focusGroup() && ringPanel.group() != null) {
					// On your screen it's drawn flat; in the air it's this panel
					if (flat || front == null) continue;
					panel = flight(ringPanel, front, fly);
				} else {
					// The rest of the ring fades and drifts back while one's out
					alpha = (int) (0xFF - 0xB0 * fly);
					Vec3 away = ringPanel.center().subtract(cam).multiply(1, 0, 1);
					if (away.lengthSqr() > 1e-6) panel = new Panel(ringPanel.center().add(away.normalize().scale(0.6 * fly)), ringPanel.right(), ringPanel.up(),
						ringPanel.width(), ringPanel.height(), ringPanel.rect(), ringPanel.group());
				}
			}
			Vec3 c = panel.center().subtract(cam);
			Vec3 r = panel.right().scale(panel.width() / 2), u = panel.up().scale(panel.height() / 2);
			Vec3 topLeft = c.subtract(r).add(u), topRight = c.add(r).add(u), bottomRight = c.add(r).subtract(u), bottomLeft = c.subtract(r).subtract(u);
			int[] rect = panel.rect();
			float u1 = (float) (rect[0] * scale / guiW), u2 = (float) (rect[2] * scale / guiW);
			// Render targets are stored bottom row first
			float v1 = (float) (1 - rect[1] * scale / guiH), v2 = (float) (1 - rect[3] * scale / guiH);
			int color = alpha << 24 | 0xFFFFFF;
			FxRender.textured(quads, pose, (float) bottomLeft.x, (float) bottomLeft.y, (float) bottomLeft.z, u1, v2, color);
			FxRender.textured(quads, pose, (float) bottomRight.x, (float) bottomRight.y, (float) bottomRight.z, u2, v2, color);
			FxRender.textured(quads, pose, (float) topRight.x, (float) topRight.y, (float) topRight.z, u2, v1, color);
			FxRender.textured(quads, pose, (float) topLeft.x, (float) topLeft.y, (float) topLeft.z, u1, v1, color);
		}
	}

	/**
	 * Where the picked column ends up: square to your view, just in front of you, exactly the size
	 * and place the flat 2D column then takes on your screen, so the swap to 2D is seamless.
	 */
	private static Panel frontPose(ClickGuiScreen screen, Minecraft mc, Vec3 cam) {
		Panel ring = null;
		for (Panel p : panels) if (p.group() == screen.focusGroup() && p.group() != null) ring = p;
		if (ring == null) return null;
		float scale = UiScale.scale();
		double guiW = mc.getWindow().getGuiScaledWidth(), guiH = mc.getWindow().getGuiScaledHeight();
		double cw = guiW / scale, ch = guiH / scale;
		float zoom = screen.focusZoom();
		int[] spot = screen.flatSpot();
		int[] rect = ring.rect();
		// (the ring's part of the texture may be drawn smaller; the flat column is full size)
		double w = (rect[2] - rect[0]) / screen.ringScale(), h = (rect[3] - rect[1]) / screen.ringScale();
		// Its middle on the screen, in layout units, after the zoom about the screen's middle
		double midX = cw / 2 + (spot[0] + w / 2 - cw / 2) * zoom, midY = ch / 2 + (spot[1] + h / 2 - ch / 2) * zoom;
		Matrix4f projection = ProjectionUtil.projection();
		double d = 1.0;
		Vec3 look = mc.player.getViewVector(mc.getDeltaTracker().getGameTimeDeltaPartialTick(false));
		Vec3 right = look.cross(new Vec3(0, 1, 0));
		if (right.lengthSqr() < 1e-6) right = new Vec3(1, 0, 0);
		right = right.normalize();
		Vec3 up = right.cross(look).normalize();
		double width = 2 * d * (w * zoom / cw) / projection.m00(), height = 2 * d * (h * zoom / ch) / projection.m11();
		double offX = 2 * d * ((midX - cw / 2) / cw) / projection.m00(), offY = -2 * d * ((midY - ch / 2) / ch) / projection.m11();
		Vec3 c = cam.add(look.scale(d)).add(right.scale(offX)).add(up.scale(offY));
		return new Panel(c, right, up, width, height, rect, ring.group());
	}

	/**
	 * Partway between its place in the ring and in front of you: it swoops up on an arc, turns a
	 * full circle on the way, and grows to its 2D size, all eased so it leaves and lands softly.
	 */
	private static Panel flight(Panel ring, Panel front, float t) {
		// A soft curve: it lifts a little on the way and comes in already slowing down
		Vec3 center = ring.center().lerp(front.center(), t).add(0, Math.sin(Math.PI * t) * 0.12, 0);
		Vec3 right = ring.right().lerp(front.right(), t), up = ring.up().lerp(front.up(), t);
		if (right.lengthSqr() < 1e-6) right = front.right();
		if (up.lengthSqr() < 1e-6) up = front.up();
		right = right.normalize();
		up = up.normalize();
		// A gentle tilt mid-flight (leaning back, turning slightly), always showing its front, square on landing
		double wave = Math.sin(Math.PI * t);
		Vec3 normal = right.cross(up).normalize();
		double yawTilt = Math.toRadians(14) * wave, pitchTilt = Math.toRadians(-10) * wave;
		right = right.scale(Math.cos(yawTilt)).add(normal.scale(Math.sin(yawTilt))).normalize();
		normal = right.cross(up).normalize();
		up = up.scale(Math.cos(pitchTilt)).add(normal.scale(Math.sin(pitchTilt))).normalize();
		double width = ring.width() + (front.width() - ring.width()) * t;
		double height = ring.height() + (front.height() - ring.height()) * t;
		return new Panel(center, right, up, width, height, ring.rect(), ring.group());
	}

	/** Hangs the texture in the world, from the ClickGUI module's world drawing. */
	public static void drawPanel(Render3DEvent event) {
		if (!(Mc.screen() instanceof ClickGuiScreen screen) || target == null || !registered) return;
		// With a column out on your screen the rest of the ring stays behind it, faded, turning slowly
		boolean behind = module() != null && module().orbit() && screen.orbitFlat() && placedFor == screen && center != null;
		if (!showing(screen) && !behind) return;
		if (module() != null && module().orbit()) {
			drawOrbit(event, screen);
			return;
		}
		Vec3 cam = event.camera().pos;
		Vec3 c = center.subtract(cam);
		Vec3 r = right.scale(width / 2), u = up.scale(height / 2);
		Vec3 topLeft = c.subtract(r).add(u), topRight = c.add(r).add(u), bottomRight = c.add(r).subtract(u), bottomLeft = c.subtract(r).subtract(u);
		VertexConsumer quads = FxRender.onTop(event, TEXTURE);
		PoseStack.Pose pose = event.matrices().last();
		// Render targets are stored bottom row first
		FxRender.textured(quads, pose, (float) bottomLeft.x, (float) bottomLeft.y, (float) bottomLeft.z, 0, 0, 0xFFFFFFFF);
		FxRender.textured(quads, pose, (float) bottomRight.x, (float) bottomRight.y, (float) bottomRight.z, 1, 0, 0xFFFFFFFF);
		FxRender.textured(quads, pose, (float) topRight.x, (float) topRight.y, (float) topRight.z, 1, 1, 0xFFFFFFFF);
		FxRender.textured(quads, pose, (float) topLeft.x, (float) topLeft.y, (float) topLeft.z, 0, 1, 0xFFFFFFFF);
	}
}
