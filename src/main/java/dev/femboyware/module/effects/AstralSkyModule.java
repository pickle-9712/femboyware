package dev.femboyware.module.effects;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import dev.femboyware.event.Render3DEvent;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.Identifier;
import org.joml.Vector3f;

/**
 * The whole sky as the Astral void: moving deep space, portal, galaxy or neon, in a look of its own.
 * Hills, trees and clouds stand in front of it.
 */
public class AstralSkyModule extends SkyFxModule {
	private static final Identifier WHITE = texture("astral_white");
	private static final int RINGS = 24, SEGMENTS = 64;
	private final AstralLook look = new AstralLook("sky", this::add, 0xFF8A2BFF, 0xFF20D8FF, true);

	public AstralSkyModule() {
		super("Astral Sky", "The sky becomes the Astral void, in its own colours");
	}

	@Override
	public String getInfo() {
		return look.style.getDisplayName();
	}

	@Override
	public void onRender3D(Render3DEvent event) {
		if (mc.level == null || !hasSky()) return;
		float distance = skyDistance();
		VertexConsumer out = event.consumers().getBuffer(look.type(WHITE));
		PoseStack.Pose pose = event.matrices().last();
		for (int i = 0; i < RINGS; i++) {
			double e1 = 90 - i * 180.0 / RINGS, e2 = 90 - (i + 1) * 180.0 / RINGS;
			for (int j = 0; j < SEGMENTS; j++) {
				double a1 = j * 360.0 / SEGMENTS, a2 = (j + 1) * 360.0 / SEGMENTS;
				vertex(out, pose, direction(a1, clamp(e1)), distance);
				vertex(out, pose, direction(a2, clamp(e1)), distance);
				vertex(out, pose, direction(a2, clamp(e2)), distance);
				vertex(out, pose, direction(a1, clamp(e2)), distance);
			}
		}
	}

	private static void vertex(VertexConsumer out, PoseStack.Pose pose, Vector3f direction, float distance) {
		// Where this spot of sky is in the pattern: the sky seen from straight below the top, so it's one
		// piece all the way round (no join), true to shape, and the same spot whichever way you look.
		// Far below the horizon it stops spreading out, rather than running off to infinity.
		float spread = 1 / Math.max(1 + direction.y, 0.15f);
		float u = direction.x * spread, v = direction.z * spread;
		Vector3f p = new Vector3f(direction).mul(distance);
		// The shader ignores the texture's colours: a plain white one keeps it whole
		out.addVertex(pose, p.x, p.y, p.z).setColor(0xFFFFFFFF).setUv(u, v).setOverlay(OverlayTexture.NO_OVERLAY).setLight(0xF000F0).setNormal(pose, 0, 1, 0);
	}

	private static double clamp(double elevation) {
		return Math.max(-89.9, Math.min(89.9, elevation));
	}
}
