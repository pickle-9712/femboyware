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
	private static final int RINGS = 12, SEGMENTS = 32;
	private final AstralLook look = new AstralLook("sky", this::add, 0xFF8A2BFF, 0xFF20D8FF, false);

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
				Vector3f p1 = direction(a1, clamp(e1)).mul(distance), p2 = direction(a2, clamp(e1)).mul(distance);
				Vector3f p3 = direction(a2, clamp(e2)).mul(distance), p4 = direction(a1, clamp(e2)).mul(distance);
				vertex(out, pose, p1);
				vertex(out, pose, p2);
				vertex(out, pose, p3);
				vertex(out, pose, p4);
			}
		}
	}

	private static void vertex(VertexConsumer out, PoseStack.Pose pose, Vector3f p) {
		// The shader ignores the texture's colours: a plain white one keeps it whole
		out.addVertex(pose, p.x, p.y, p.z).setColor(0xFFFFFFFF).setUv(0.5f, 0.5f).setOverlay(OverlayTexture.NO_OVERLAY).setLight(0xF000F0).setNormal(pose, 0, 1, 0);
	}

	private static double clamp(double elevation) {
		return Math.max(-89.9, Math.min(89.9, elevation));
	}
}
