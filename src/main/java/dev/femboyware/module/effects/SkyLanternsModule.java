package dev.femboyware.module.effects;

import com.mojang.blaze3d.vertex.VertexConsumer;
import dev.femboyware.event.Render3DEvent;
import dev.femboyware.setting.BoolSetting;
import dev.femboyware.setting.NumberSetting;
import dev.femboyware.util.FxRender;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import net.minecraft.resources.Identifier;
import net.minecraft.world.phys.Vec3;

/** Glowing paper lanterns drifting up into the sky all round you, swaying and flickering as they rise. */
public class SkyLanternsModule extends SkyFxModule {
	private static final Identifier LANTERN = texture("lantern");

	private final NumberSetting count = add(new NumberSetting("Count", "How many lanterns are in the air at once", 40, 5, 300, 5));
	private final NumberSetting spread = add(new NumberSetting("Spread", "How far round you they rise, in blocks", 40, 10, 150, 5));
	private final NumberSetting riseSpeed = add(new NumberSetting("Rise Speed", "How fast they float up, in blocks a second", 1.2, 0.2, 5, 0.1));
	private final NumberSetting size = add(new NumberSetting("Size", "How big each lantern is", 1.5, 0.3, 4, 0.05));
	private final BoolSetting glow = add(new BoolSetting("Glow", "A warm glow round each lantern", true));
	private final BoolSetting nightOnly = add(new BoolSetting("Night Only", "Only release lanterns at night", false));
	private final Palette palette = palette(0xFFFFB060, 0xFFFF77C8);

	private static final class Lantern {
		double x, y, z;
		final float speed, phase, tint;
		/** How much it shows: it fades out under anything built over it instead of cutting through it. */
		float shown;

		Lantern(double x, double y, double z, float speed, float phase, float tint) {
			this.x = x;
			this.y = y;
			this.z = z;
			this.speed = speed;
			this.phase = phase;
			this.tint = tint;
		}
	}

	private final List<Lantern> lanterns = new ArrayList<>();
	private final Random random = new Random();
	private long lastFrame;

	public SkyLanternsModule() {
		super("Sky Lanterns", "Glowing lanterns float up into the sky round you");
	}

	@Override
	protected void onDisable() {
		lanterns.clear();
		lastFrame = 0;
	}

	@Override
	public void onRender3D(Render3DEvent event) {
		long now = System.nanoTime();
		float delta = lastFrame == 0 ? 0 : Math.min(0.1f, (now - lastFrame) / 1e9f);
		lastFrame = now;
		Vec3 cam = event.camera().pos;
		double range = spread.get();

		lanterns.removeIf(l -> l.y > cam.y + 120 || Math.abs(l.x - cam.x) > range * 1.5 || Math.abs(l.z - cam.z) > range * 1.5);
		boolean releasing = !nightOnly.get() || night() > 0.3f;
		// The first batch fills the whole sky; after that new ones start from below
		boolean filling = lanterns.isEmpty();
		float s = size.getFloat();
		while (releasing && lanterns.size() < count.getInt()) {
			double angle = random.nextDouble() * Math.PI * 2, distance = 8 + Math.sqrt(random.nextDouble()) * (range - 8);
			double y = cam.y + (filling ? -15 + random.nextDouble() * 110 : -20 - random.nextDouble() * 10);
			double x = cam.x + Math.cos(angle) * distance, z = cam.z + Math.sin(angle) * distance;
			// Released from open sky: above anything built or growing where it starts, never inside it
			y = Math.max(y, topAt(x, z, s) + s);
			lanterns.add(new Lantern(x, y, z, 0.7f + random.nextFloat() * 0.6f, random.nextFloat() * 100, random.nextFloat()));
		}
		if (lanterns.isEmpty()) return;

		double time = time();
		for (Lantern lantern : lanterns) {
			lantern.y += delta * riseSpeed.get() * lantern.speed;
			// A slow wander on the breeze
			lantern.x += Math.sin(time * 0.3 + lantern.phase) * delta * 0.4;
			lantern.z += Math.cos(time * 0.25 + lantern.phase) * delta * 0.4;
			// Drifted over a pillar or under a roof: fade away rather than poke through it
			boolean clear = lantern.y - s > topAt(lantern.x, lantern.z, s);
			lantern.shown = Math.max(0, Math.min(1, lantern.shown + (clear ? delta : -delta) * 3));
		}

		if (glow.get()) {
			VertexConsumer light = FxRender.textured(event, FxRender.GLOW, true, false);
			for (Lantern lantern : lanterns) {
				if (lantern.shown <= 0) continue;
				float flicker = 0.8f + 0.2f * (float) Math.sin(time * 9 + lantern.phase) * (float) Math.sin(time * 5.3 + lantern.phase * 2);
				FxRender.glow(event, light, new Vec3(lantern.x, lantern.y, lantern.z), 1.8f * s, FxRender.fade(palette.at(lantern.tint), 0.6f * flicker * fadeOut(lantern, cam) * lantern.shown));
			}
		}
		VertexConsumer bodies = FxRender.textured(event, LANTERN, false, false);
		for (Lantern lantern : lanterns) {
			if (lantern.shown <= 0) continue;
			Vec3 pos = new Vec3(lantern.x, lantern.y, lantern.z);
			float sway = (float) Math.sin(time * 1.3 + lantern.phase) * 0.12f;
			FxRender.billboard(event, bodies, (float) (pos.x - cam.x), (float) (pos.y - cam.y), (float) (pos.z - cam.z), 0.6f * s, sway,
				FxRender.fade(FxRender.lighten(palette.at(lantern.tint), 0.45f), fadeOut(lantern, cam) * lantern.shown));
		}
	}

	/** The top of whatever's built or growing under a lantern of size {@code s} at {@code x, z}, its corners included. */
	private double topAt(double x, double z, float s) {
		if (mc.level == null) return Double.NEGATIVE_INFINITY;
		double r = 0.7 * s, top = Double.NEGATIVE_INFINITY;
		for (int i = 0; i < 5; i++) {
			double px = x + (i == 1 ? r : i == 2 ? -r : 0), pz = z + (i == 3 ? r : i == 4 ? -r : 0);
			top = Math.max(top, mc.level.getHeight(net.minecraft.world.level.levelgen.Heightmap.Types.MOTION_BLOCKING, (int) Math.floor(px), (int) Math.floor(pz)));
		}
		return top;
	}

	/** Lanterns fade as they climb out of sight. */
	private static float fadeOut(Lantern lantern, Vec3 cam) {
		return (float) Math.max(0, Math.min(1, (cam.y + 120 - lantern.y) / 40));
	}
}
