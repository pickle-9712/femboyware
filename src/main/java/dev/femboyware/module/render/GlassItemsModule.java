package dev.femboyware.module.render;

import com.mojang.blaze3d.buffers.Std140Builder;
import com.mojang.blaze3d.pipeline.RenderTarget;
import dev.femboyware.module.Category;
import dev.femboyware.module.Module;
import dev.femboyware.setting.ColorSetting;
import dev.femboyware.setting.NumberSetting;
import java.util.Map;
import java.util.Set;
import net.minecraft.client.renderer.PostChain;
import net.minecraft.resources.Identifier;
import org.lwjgl.system.MemoryStack;

/**
 * Your hand and the item in it turn to see-through tinted glass with glowing edges. The frame is
 * kept just before the hand draws, and whatever the hand changed afterwards becomes the glass.
 */
public class GlassItemsModule extends Module {
	private static final Identifier SNAP = Identifier.fromNamespaceAndPath("femboyware", "hand_snap");
	private static final Identifier GLASS = Identifier.fromNamespaceAndPath("femboyware", "glass_hand");
	private static final Identifier BEFORE = Identifier.fromNamespaceAndPath("femboyware", "hand_before");
	private static final Identifier HAND_DEPTH = Identifier.fromNamespaceAndPath("femboyware", "hand_depth");
	private static final Identifier DEPTH_BEFORE = Identifier.fromNamespaceAndPath("femboyware", "hand_depth_before");
	private static final long STARTED = System.nanoTime();

	private final ColorSetting color = add(new ColorSetting("Glass Tint Color", "The glass's colour (blue like the original)", 0xFF3D9BFF));
	private final NumberSetting tint = add(new NumberSetting("Tint", "How much of the body's shading shows (lower is clearer)", 0.5, 0, 1, 0.05));
	private final NumberSetting edges = add(new NumberSetting("Edges", "How bright the glowing edges are", 1, 0, 2, 0.05));
	private final NumberSetting glow = add(new NumberSetting("Glow", "How far the glow spills round it", 0.6, 0, 2, 0.05));

	//? if >=26.3 {
	/*// The depth buffer the game hands the hand pass this frame
	public static com.mojang.renderpearl.api.textures.GpuTextureView handDepthView;
	*///?}
	private RenderTarget before;
	/** The hand's depth buffer just before it drew, packed into a colour. */
	private RenderTarget depthBefore;
	private boolean snapped;

	public GlassItemsModule() {
		super("Glass Items", "Your hand and held items turn to glowing glass", Category.COSMETIC);
	}

	/** The VR headset draws in the hand pass too: leave it alone while you're wearing it. */
	private static boolean headsetOn() {
		// Visor isn't in the 26.2 build
		//? if <26.2 || >=26.3 {
		return dev.femboyware.visor.VisorController.get().state() != dev.femboyware.visor.VisorController.State.OFF;
		//?} else {
		/*return false;
		*///?}
	}

	/** Just before the hand draws: keep the frame as it is. */
	public void beforeHand() {
		snapped = false;
		if (!isEnabled() || mc.level == null || headsetOn()) return;
		PostChain effect = PostFx.chain(SNAP, Set.of(PostChain.MAIN_TARGET_ID, BEFORE, HAND_DEPTH, DEPTH_BEFORE));
		if (effect == null) return;
		before = PostFx.screenTarget(before, "femboyware hand before");
		depthBefore = PostFx.screenTarget(depthBefore, "femboyware hand depth before");
		PostFx.run(effect, Map.of(BEFORE, before, HAND_DEPTH, handDepth(), DEPTH_BEFORE, depthBefore));
		snapped = true;
	}

	/** Once the hand is drawn: turn what changed into glass. */
	public void afterHand() {
		if (!snapped || !isEnabled() || before == null || depthBefore == null) return;
		snapped = false;
		PostChain effect = PostFx.chain(GLASS, Set.of(PostChain.MAIN_TARGET_ID, BEFORE, HAND_DEPTH, DEPTH_BEFORE));
		if (effect == null) return;
		int c = color.get();
		float time = (float) (((System.nanoTime() - STARTED) / 1e9) % 3600);
		try (MemoryStack stack = MemoryStack.stackPush()) {
			PostFx.uniforms(effect, "GlassConfig", Std140Builder.onStack(stack, 32)
				.putVec4(((c >> 16) & 0xFF) / 255f, ((c >> 8) & 0xFF) / 255f, (c & 0xFF) / 255f, 1)
				.putVec4(tint.getFloat(), edges.getFloat(), glow.getFloat(), time)
				.get());
		}
		PostFx.run(effect, Map.of(BEFORE, before, HAND_DEPTH, handDepth(), DEPTH_BEFORE, depthBefore));
	}

	/** The framebuffer whose depth the hand draws into: on 26.3 it gets one of its own while any screen effect is on. */
	private RenderTarget handDepth() {
		//? if >=26.3 {
		/*RenderTarget hud = ((dev.femboyware.mixin.GameRendererAccessor) mc.gameRenderer).femboyware$getHud3D();
		if (hud != null && handDepthView != null && hud.getDepthTextureView() == handDepthView) return hud;
		*///?}
		return dev.femboyware.util.Mc.mainRenderTarget();
	}
}
