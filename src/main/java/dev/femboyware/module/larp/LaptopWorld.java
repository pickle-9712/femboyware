package dev.femboyware.module.larp;

import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.pipeline.TextureTarget;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.textures.FilterMode;
import dev.femboyware.util.ProjectionUtil;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.render.GuiRenderer;
import net.minecraft.client.renderer.texture.AbstractTexture;
import net.minecraft.resources.Identifier;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.joml.Vector4f;

/**
 * The placed laptop's screen, working: every frame the laptop's display is drawn into a texture of
 * its own (by a second GUI renderer, after the normal one, like the ClickGUI's world screen) and the
 * lid shows it. While you're using it, your cursor is traced from the camera onto the lid, so you
 * point and click at it in the world.
 */
public final class LaptopWorld {
	static final Identifier TEXTURE = Identifier.fromNamespaceAndPath("femboyware", "dynamic/laptop_screen");

	//? if >=26.1 {
	/*private static net.minecraft.client.renderer.state.gui.GuiRenderState state;
	*///?} else {
	private static net.minecraft.client.gui.render.state.GuiRenderState state;
	//?}
	private static GuiRenderer renderer;
	private static RenderTarget target;
	private static boolean registered;
	private static TargetTexture texture;
	private static long lastPass;

	private LaptopWorld() {
	}

	/** The renderer drawing the laptop's screen, so its draws go to the texture (see GuiRendererMixin). */
	public static boolean isOurs(Object guiRenderer) {
		return guiRenderer != null && guiRenderer == renderer;
	}

	public static RenderTarget target() {
		return target;
	}

	/** Whether there's a fresh picture of the screen to put on the lid. */
	static boolean ready() {
		return target != null && registered && System.currentTimeMillis() - lastPass < 500;
	}

	/** After the normal GUI each frame: draws the placed laptop's display into its texture. */
	public static void renderPass() {
		Minecraft mc = Minecraft.getInstance();
		LaptopScreen display = LaptopProp.display();
		if (display == null) return;
		int w = mc.getWindow().getWidth(), h = mc.getWindow().getHeight();
		int guiW = mc.getWindow().getGuiScaledWidth(), guiH = mc.getWindow().getGuiScaledHeight();
		if (w <= 0 || h <= 0 || guiW <= 0 || guiH <= 0) return;
		if (target == null) {
			//? if >=26.3 {
			/*target = new TextureTarget("femboyware laptop screen", w, h, com.mojang.renderpearl.api.GpuFormat.RGBA8_UNORM, com.mojang.renderpearl.api.GpuFormat.D32_FLOAT);
			*///?} else if >=26.1 {
			/*target = new TextureTarget("femboyware laptop screen", w, h, true, com.mojang.blaze3d.GpuFormat.RGBA8_UNORM);
			*///?} else {
			target = new TextureTarget("femboyware laptop screen", w, h, true);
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
		//? if >=26.1 {
		/*RenderSystem.getDevice().createCommandEncoder().clearColorAndDepthTextures(target.getColorTexture(), new org.joml.Vector4f(0, 0, 0, 1), target.getDepthTexture(), 0.0);
		*///?} else {
		RenderSystem.getDevice().createCommandEncoder().clearColorAndDepthTextures(target.getColorTexture(), 0xFF000000, target.getDepthTexture(), 1.0);
		//?}
		// Only the one you're sitting at follows your mouse
		double[] mouse = LaptopProp.using() ? cursor() : new double[]{-1000, -1000};
		GuiGraphics context = new GuiGraphics(mc, state, -1000, -1000);
		try {
			display.paintWorld(context, guiW, guiH, mouse[0], mouse[1]);
			//? if >=26.1 {
			/*renderer.render();
			renderer.endFrame();
			*///?} else {
			renderer.render(((dev.femboyware.mixin.GameRendererAccessor) mc.gameRenderer).femboyware$getFog().getBuffer(net.minecraft.client.renderer.fog.FogRenderer.FogMode.NONE));
			//?}
			lastPass = System.currentTimeMillis();
		} catch (RuntimeException e) {
			dev.femboyware.FemboyWare.LOGGER.warn("Laptop screen", e);
		}
	}

	/** Where the mouse is on the laptop's display right now, in display units. */
	static double[] cursor() {
		Minecraft mc = Minecraft.getInstance();
		double x = mc.mouseHandler.xpos() * mc.getWindow().getGuiScaledWidth() / Math.max(1, mc.getWindow().getScreenWidth());
		double y = mc.mouseHandler.ypos() * mc.getWindow().getGuiScaledHeight() / Math.max(1, mc.getWindow().getScreenHeight());
		return toDisplay(x, y);
	}

	/**
	 * The point on the laptop's display under GUI position ({@code mouseX}, {@code mouseY}): the
	 * cursor as a ray from the camera, through the last frame's view, onto the lid. In display units;
	 * off the display it's outside 0..DW, 0..DH.
	 */
	static double[] toDisplay(double mouseX, double mouseY) {
		Minecraft mc = Minecraft.getInstance();
		Vec3[] quad = LaptopProp.screenQuad();
		double guiW = mc.getWindow().getGuiScaledWidth(), guiH = mc.getWindow().getGuiScaledHeight();
		if (quad == null || guiW <= 0 || guiH <= 0) return new double[]{-10_000, -10_000};
		float ndcX = (float) (mouseX / guiW * 2 - 1), ndcY = (float) (1 - mouseY / guiH * 2);
		Matrix4f inverse = new Matrix4f(ProjectionUtil.projection()).mul(ProjectionUtil.view()).invert();
		Vector4f a = inverse.transform(new Vector4f(ndcX, ndcY, -0.5f, 1));
		Vector4f b = inverse.transform(new Vector4f(ndcX, ndcY, 0.5f, 1));
		Vec3 p0 = new Vec3(a.x / a.w, a.y / a.w, a.z / a.w), p1 = new Vec3(b.x / b.w, b.y / b.w, b.z / b.w);
		Vec3 dir = p1.subtract(p0);
		Vec3 cam = ProjectionUtil.camera();
		// The display's top left, and along its top and down its side
		Vec3 topLeft = quad[3].subtract(cam), across = quad[2].subtract(quad[3]), down = quad[0].subtract(quad[3]);
		Vec3 normal = across.cross(down);
		double denominator = dir.dot(normal);
		if (Math.abs(denominator) < 1e-12) return new double[]{-10_000, -10_000};
		double t = topLeft.subtract(p0).dot(normal) / denominator;
		if (t <= 0) return new double[]{-10_000, -10_000};
		Vec3 point = p0.add(dir.scale(t)).subtract(topLeft);
		double u = point.dot(across) / across.lengthSqr(), v = point.dot(down) / down.lengthSqr();
		return new double[]{u * LaptopScreen.DW, v * LaptopScreen.DH};
	}

	/** The screen's texture, as the render target the display was drawn into. */
	private static final class TargetTexture extends AbstractTexture {
		TargetTexture() {
			sampler = RenderSystem.getSamplerCache().getClampToEdge(FilterMode.LINEAR);
		}

		void sync() {
			texture = target.getColorTexture();
			textureView = target.getColorTextureView();
		}

		@Override
		public void close() {
			// The render target owns it
		}
	}
}
