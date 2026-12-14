package dev.femboyware.module.effects;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import dev.femboyware.event.Render3DEvent;
import dev.femboyware.module.Category;
import dev.femboyware.module.larp.LarpLight;
import dev.femboyware.setting.BoolSetting;
import dev.femboyware.setting.ColorSetting;
import dev.femboyware.setting.NumberSetting;
import dev.femboyware.util.FxRender;

/**
 * Coloured fog: nested shells of thin mist round the camera, so the further something is the more
 * shells it's behind and the more it fades into the colour, like real fog; thickest low down, with
 * a band of mist lying on the ground if you like.
 */
public class FogModule extends FxModule {
	private static final int SHELLS = 24, SIDES = 40, RINGS = 16;

	private final ColorSetting color = add(new ColorSetting("Color", "The fog's colour", 0xFFF2B8DA));
	private final NumberSetting start = add(new NumberSetting("Start", "Where the fog begins, in blocks", 8, 0, 64, 1));
	private final NumberSetting end = add(new NumberSetting("End", "Where it's at its thickest", 72, 8, 256, 1));
	private final NumberSetting density = add(new NumberSetting("Density", "How thick it gets", 0.75, 0.05, 1, 0.05));
	private final NumberSetting height = add(new NumberSetting("Height", "How far up from you it reaches before thinning out", 40, 4, 160, 1));
	private final BoolSetting night = add(new BoolSetting("Darker At Night", "Dim the fog at night", true));

	public FogModule() {
		super("Fog", "Coloured fog that thickens with distance", Category.SKY);
	}

	@Override
	public void onRender3D(Render3DEvent event) {
		VertexConsumer quads = FxRender.quads(event, false, false);
		PoseStack.Pose pose = event.matrices().last();
		int base = color.get();
		if (night.get()) base = LarpLight.shade(base, 1 - 0.75f * LarpLight.night());
		float near = start.getFloat(), far = Math.max(near + 1, end.getFloat());
		// Each shell's share so that all of them together reach the density at the far end
		float each = 1 - (float) Math.pow(1 - Math.min(0.99, density.get()), 1.0 / SHELLS);
		float top = height.getFloat();
		// Farthest first, so nearer shells blend over them. Each shell is a sphere round the camera, so
		// the ground below you fogs by how far away it really is, the same as anything level with you;
		// above your eyes it thins out to nothing by the Height.
		for (int s = SHELLS - 1; s >= 0; s--) {
			float r = near + (far - near) * (s + 1) / SHELLS;
			for (int j = 0; j < RINGS; j++) {
				double p1 = Math.PI * (j / (double) RINGS - 0.5), p2 = Math.PI * ((j + 1) / (double) RINGS - 0.5);
				float y1 = (float) Math.sin(p1) * r, y2 = (float) Math.sin(p2) * r;
				float c1 = (float) Math.cos(p1) * r, c2 = (float) Math.cos(p2) * r;
				int a1c = FxRender.fade(base, each * thin(y1, top)), a2c = FxRender.fade(base, each * thin(y2, top));
				if (y1 >= top && y2 >= top) continue;
				for (int i = 0; i < SIDES; i++) {
					double t1 = Math.PI * 2 * i / SIDES, t2 = Math.PI * 2 * (i + 1) / SIDES;
					float cx1 = (float) Math.cos(t1), sz1 = (float) Math.sin(t1), cx2 = (float) Math.cos(t2), sz2 = (float) Math.sin(t2);
					FxRender.quad(quads, pose, cx1 * c1, y1, sz1 * c1, a1c, cx2 * c1, y1, sz2 * c1, a1c, cx2 * c2, y2, sz2 * c2, a2c, cx1 * c2, y2, sz1 * c2, a2c);
				}
			}
		}
	}

	/** Full fog at and below your eyes, fading to none at the Height above them. */
	private static float thin(float y, float top) {
		return y <= 0 ? 1 : Math.max(0, 1 - y / top);
	}
}
