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
	private static final long STARTED = System.nanoTime();
	/** 26.x clears depth to 0 (reversed), 1.21.11 to 1. */
	//? if >=26.1 {
	/*private static final float REVERSED_DEPTH = 1;
	*///?} else {
	private static final float REVERSED_DEPTH = 0;
	//?}

	private final ColorSetting color = add(new ColorSetting("Glass Tint Color", "The glass's colour (blue like the original)", 0xFF3D9BFF));
	private final NumberSetting tint = add(new NumberSetting("Tint", "How much of the body's shading shows (lower is clearer)", 0.5, 0, 1, 0.05));
	private final NumberSetting edges = add(new NumberSetting("Edges", "How bright the glowing edges are", 1, 0, 2, 0.05));
	private final NumberSetting glow = add(new NumberSetting("Glow", "How far the glow spills round it", 0.6, 0, 2, 0.05));

	private RenderTarget before;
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
		PostChain effect = PostFx.chain(SNAP, Set.of(PostChain.MAIN_TARGET_ID, BEFORE));
		if (effect == null) return;
		before = PostFx.screenTarget(before, "femboyware hand before");
		PostFx.run(effect, Map.of(BEFORE, before));
		snapped = true;
	}

	/** Once the hand is drawn: turn what changed into glass. */
	public void afterHand() {
		if (!snapped || !isEnabled() || before == null) return;
		snapped = false;
		PostChain effect = PostFx.chain(GLASS, Set.of(PostChain.MAIN_TARGET_ID, BEFORE, HAND_DEPTH));
		if (effect == null) return;
		int c = color.get();
		float time = (float) (((System.nanoTime() - STARTED) / 1e9) % 3600);
		try (MemoryStack stack = MemoryStack.stackPush()) {
			PostFx.uniforms(effect, "GlassConfig", Std140Builder.onStack(stack, 32)
				// The alpha says which way depth runs: the hand is found where depth isn't the cleared value
				.putVec4(((c >> 16) & 0xFF) / 255f, ((c >> 8) & 0xFF) / 255f, (c & 0xFF) / 255f, REVERSED_DEPTH)
				.putVec4(tint.getFloat(), edges.getFloat(), glow.getFloat(), time)
				.get());
		}
		PostFx.run(effect, Map.of(BEFORE, before, HAND_DEPTH, handDepth()));
	}

	/**
	 * The depth the hand was drawn into: on 26.3, while any screen effect is on (a sky or visual
	 * effect, spectating a mob), the hand gets a depth buffer of its own and the main one still holds
	 * the whole world, which turned everything to glass.
	 */
	private RenderTarget handDepth() {
		//? if >=26.3 {
		/*if (!mc.gameRenderer.getAppliedPostEffects().isEmpty()) {
			RenderTarget hud = ((dev.femboyware.mixin.GameRendererAccessor) mc.gameRenderer).femboyware$getHud3D();
			if (hud != null) return hud;
		}
		*///?}
		return dev.femboyware.util.Mc.mainRenderTarget();
	}
}
