package dev.femboyware.module.render;

import com.mojang.blaze3d.buffers.Std140Builder;
import com.mojang.blaze3d.pipeline.RenderTarget;
import dev.femboyware.module.Category;
import dev.femboyware.module.Module;
import dev.femboyware.setting.ColorSetting;
import dev.femboyware.setting.NumberSetting;
import dev.femboyware.util.Mc;
import java.util.Map;
import java.util.Set;
import net.minecraft.client.Camera;
import net.minecraft.client.renderer.PostChain;
import net.minecraft.resources.Identifier;
import org.lwjgl.system.MemoryStack;

/** Replaces the sky with a dark storm, glowing tendrils of lightning flowing through it. */
public class StormSkyModule extends Module {
	private static final Identifier EFFECT = Identifier.fromNamespaceAndPath("femboyware", "storm_sky");
	private static final long STARTED = System.nanoTime();

	private final ColorSetting color = add(new ColorSetting("Color", "The lightning's colour", 0xFFE6EAF5));
	private final NumberSetting lightning = add(new NumberSetting("Lightning", "How bright the tendrils are", 1, 0, 2, 0.05));
	private final NumberSetting clouds = add(new NumberSetting("Clouds", "How light the storm clouds are", 1, 0, 2, 0.05));
	private final NumberSetting strength = add(new NumberSetting("Strength", "How much of the normal sky it covers", 1, 0, 1, 0.05));

	public StormSkyModule() {
		super("Storm Sky", "A dark storm sky full of flowing lightning", Category.SKY);
	}

	/** Set when the storm already went in under the world this frame (26.x), so the late pass skips. */
	private boolean underWorld;

	/** Straight after the sky, before the world (26.x): the whole screen is still sky here. */
	public void applyUnderWorld() {
		if (!isEnabled() || mc.level == null) return;
		paint();
		underWorld = true;
	}

	/** After the world's drawn: paints the storm wherever the sky shows, unless it went in under the world already. */
	public void apply() {
		if (underWorld) {
			underWorld = false;
			return;
		}
		if (!isEnabled() || mc.level == null) return;
		paint();
	}

	private void paint() {
		PostChain effect = PostFx.chain(EFFECT, Set.of(PostChain.MAIN_TARGET_ID));
		if (effect == null) return;
		Camera camera = Mc.camera();
		double yaw = Math.toRadians(camera.yRot()), pitch = Math.toRadians(camera.xRot());
		float fx = (float) (-Math.sin(yaw) * Math.cos(pitch)), fy = (float) -Math.sin(pitch), fz = (float) (Math.cos(yaw) * Math.cos(pitch));
		float rx = (float) -Math.cos(yaw), rz = (float) -Math.sin(yaw);
		// up = right x forward
		float ux = -rz * fy, uy = rz * fx - rx * fz, uz = rx * fy;
		RenderTarget main = Mc.mainRenderTarget();
		float tanHalf = (float) Math.tan(Math.toRadians(mc.options.fov().get()) / 2);
		float aspect = main.width / (float) Math.max(1, main.height);
		float time = (float) (((System.nanoTime() - STARTED) / 1e9) % 3600);
		//? if >=26.1 {
		/*float skyDepth = 0;
		*///?} else {
		float skyDepth = 1;
		//?}
		int c = color.get();
		try (MemoryStack stack = MemoryStack.stackPush()) {
			PostFx.uniforms(effect, "StormConfig", Std140Builder.onStack(stack, 80)
				.putVec4(fx, fy, fz, tanHalf)
				.putVec4(rx, 0, rz, aspect)
				.putVec4(ux, uy, uz, time)
				.putVec4(skyDepth, strength.getFloat(), lightning.getFloat(), clouds.getFloat())
				.putVec4(((c >> 16) & 0xFF) / 255f, ((c >> 8) & 0xFF) / 255f, (c & 0xFF) / 255f, 1)
				.get());
		}
		PostFx.run(effect, Map.of());
	}
}
