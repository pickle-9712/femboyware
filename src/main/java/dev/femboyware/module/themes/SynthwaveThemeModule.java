package dev.femboyware.module.themes;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import dev.femboyware.event.Render3DEvent;
import dev.femboyware.module.effects.GroundTops;
import dev.femboyware.module.effects.SkyShaderModule;
import dev.femboyware.module.effects.StarfieldModule;
import dev.femboyware.module.effects.WorldColorModule;
import dev.femboyware.module.render.PinkSkyModule;
import dev.femboyware.module.render.TimeChangerModule;
import dev.femboyware.module.theme.WallpaperModule;
import dev.femboyware.setting.BoolSetting;
import dev.femboyware.util.FxRender;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3f;

/**
 * Synthwave: an endless neon dusk. A huge striped sun sinks on the western horizon over a glowing
 * grid, the sky fades from hot pink to violet to black and fills with stars, grass turns deep
 * purple, leaves magenta and water neon cyan, and everything takes a pink and cyan grade.
 */
public class SynthwaveThemeModule extends ThemeModule {
	private static final int SUN_TOP = 0xFFFFE45C, SUN_BOTTOM = 0xFFFF2E93, GRID = 0xFFFF4FD8, GRID_CYAN = 0xFF3DE7FF;
	private static final int GRID_RADIUS = 28, GRID_SPACING = 4;

	private final GroundTops ground = new GroundTops();

	private final BoolSetting dusk = add(new BoolSetting("Dusk", "Keep it at sunset all the time", true));
	private final BoolSetting sun = add(new BoolSetting("Retro Sun", "A huge striped sun on the western horizon", true));
	private final BoolSetting grid = add(new BoolSetting("Grid", "Neon grid lines over the ground round you", true));
	private final BoolSetting stars = add(new BoolSetting("Stars", "Stars and shooting stars, even by day", true));

	public SynthwaveThemeModule() {
		super("Synthwave", "Neon dusk: a striped retro sun over a glowing grid, a pink to violet sky, purple grass and cyan water");
	}

	@Override
	protected void build(Preset preset) {
		if (dusk.get()) preset.on(TimeChangerModule.class).set("Time", 12700);
		preset.on(SkyShaderModule.class).set("Look", SkyShaderModule.Look.CUSTOM)
			.set("Horizon", 0xFFFF4F8B).set("Middle", 0xFF8A2BB0).set("Zenith", 0xFF12051F)
			.set("Strength", tinted(0.85)).set("Light Bands", true).set("Speed", 1).set("Night Only", false);
		if (stars.get()) preset.on(StarfieldModule.class).set("Shape", StarfieldModule.Shape.SPARKLES).set("Count", 1400).set("Daytime", true).set("Twinkle", true).set("Shooting Stars", true);
		preset.on(PinkSkyModule.class).set("Color", 0xFFFF4FD8).set("Strength", tinted(0.7))
			.set("Everything", true).set("Everything Strength", tinted(0.3))
			.set("Sky", true).set("Fog", true).set("Clouds", true).set("Sunset", true).set("Water Fog", true)
			.set("World Tint", true).set("World Strength", tinted(0.3));
		preset.on(WorldColorModule.class).set("Look", WorldColorModule.Look.VAPORWAVE).set("Strength", tinted(0.12));
		if (menu.get()) preset.on(WallpaperModule.class).set("Preset", WallpaperModule.Preset.SYNTHWAVE);
	}

	@Override
	protected Tint grass() {
		return new Tint(0xFF3A0F6B, 0.85f);
	}

	@Override
	protected Tint foliage() {
		return new Tint(0xFFFF3FC8, 0.8f);
	}

	@Override
	protected Tint water() {
		return new Tint(0xFF2BF0FF, 0.75f);
	}

	@Override
	protected void onDisable() {
		super.onDisable();
		ground.clear();
	}

	@Override
	public void onRender3D(Render3DEvent event) {
		if (!mc.level.dimensionType().hasSkyLight()) return;
		// Out past the loaded terrain but inside the far plane, so hills still hide it
		float distance = mc.options.getEffectiveRenderDistance() * 16 * 2.2f;
		if (grid.get()) grid(event);
		if (sun.get()) sun(event, distance);
	}

	/** The sun: a disc of horizontal bands, yellow at the top to hot pink at the bottom, its lower half cut by widening gaps. */
	private void sun(Render3DEvent event, float distance) {
		Vector3f centre = direction(270, 6);
		Vector3f across = new Vector3f(centre).cross(0, 1, 0).normalize();
		Vector3f up = new Vector3f(across).cross(centre).normalize();
		float radius = (float) Math.tan(Math.toRadians(13)) * distance;
		Vector3f middle = new Vector3f(centre).mul(distance);

		// A soft glow behind it
		VertexConsumer glow = FxRender.textured(event, FxRender.GLOW, true, false);
		FxRender.billboard(event, glow, middle.x, middle.y, middle.z, radius * 2.4f, 0, FxRender.fade(0xFFFF5FA0, 0.55f));

		PoseStack.Pose pose = event.matrices().last();
		VertexConsumer quads = FxRender.quads(event, false, false);
		int slices = 48;
		for (int i = 0; i < slices; i++) {
			float v1 = -1 + 2f * i / slices, v2 = -1 + 2f * (i + 1) / slices, v = (v1 + v2) / 2;
			// Below a line a little above the middle, gaps that get wider towards the bottom
			if (v < 0.35f) {
				float gap = Math.min(1, (0.35f - v) / 1.35f) * 0.7f;
				float band = (0.35f - v) / 0.16f;
				if (band - (float) Math.floor(band) < gap) continue;
			}
			float w1 = (float) Math.sqrt(Math.max(0, 1 - v1 * v1)), w2 = (float) Math.sqrt(Math.max(0, 1 - v2 * v2));
			int c1 = FxRender.mix(SUN_BOTTOM, SUN_TOP, (v1 + 1) / 2), c2 = FxRender.mix(SUN_BOTTOM, SUN_TOP, (v2 + 1) / 2);
			Vector3f bl = point(middle, across, up, -w1 * radius, v1 * radius), br = point(middle, across, up, w1 * radius, v1 * radius);
			Vector3f tr = point(middle, across, up, w2 * radius, v2 * radius), tl = point(middle, across, up, -w2 * radius, v2 * radius);
			FxRender.quad(quads, pose, bl.x, bl.y, bl.z, c1, br.x, br.y, br.z, c1, tr.x, tr.y, tr.z, c2, tl.x, tl.y, tl.z, c2);
			FxRender.quad(quads, pose, tl.x, tl.y, tl.z, c2, tr.x, tr.y, tr.z, c2, br.x, br.y, br.z, c1, bl.x, bl.y, bl.z, c1);
		}
	}

	/**
	 * Neon lines over the ground round you every few blocks, magenta one way and cyan the other, fading
	 * with distance, with a slow pulse rippling out from you. They follow hills and steps block by block.
	 */
	private void grid(Render3DEvent event) {
		var tops = ground.around(GRID_RADIUS);
		if (tops.isEmpty()) return;
		Vec3 cam = event.camera().pos;
		PoseStack.Pose pose = event.matrices().last();
		VertexConsumer quads = FxRender.quads(event, true, false);
		double px = mc.player.getX(), pz = mc.player.getZ(), t = time();
		for (GroundTops.Top top : tops) {
			boolean alongZ = Math.floorMod(top.x(), GRID_SPACING) == 0, alongX = Math.floorMod(top.z(), GRID_SPACING) == 0;
			if (!alongZ && !alongX) continue;
			double d = Math.sqrt((top.x() + 0.5 - px) * (top.x() + 0.5 - px) + (top.z() + 0.5 - pz) * (top.z() + 0.5 - pz));
			float reach = (float) Math.max(0, 1 - d / GRID_RADIUS);
			if (reach <= 0) continue;
			float pulse = 0.65f + 0.35f * (float) Math.sin(d * 0.45 - t * 3);
			float alpha = (float) Math.pow(reach, 1.2) * pulse * 0.9f;
			float x = (float) (top.x() - cam.x), z = (float) (top.z() - cam.z), y = (float) (top.y() - cam.y) + 0.02f;
			if (alongZ) {
				int c = FxRender.fade(GRID, alpha);
				FxRender.strokeXZ(quads, pose, x, z, x, z + 1, y, 0.07f, c, c);
			}
			if (alongX) {
				int c = FxRender.fade(GRID_CYAN, alpha);
				FxRender.strokeXZ(quads, pose, x, z, x + 1, z, y, 0.07f, c, c);
			}
		}
	}

	private static Vector3f point(Vector3f middle, Vector3f across, Vector3f up, float x, float y) {
		return new Vector3f(middle).add(new Vector3f(across).mul(x)).add(new Vector3f(up).mul(y));
	}

	/** The unit vector towards a compass bearing (0 north, 90 east) and an elevation, both in degrees. */
	private static Vector3f direction(double azimuth, double elevation) {
		double az = Math.toRadians(azimuth), el = Math.toRadians(elevation);
		return new Vector3f((float) (Math.sin(az) * Math.cos(el)), (float) Math.sin(el), (float) (-Math.cos(az) * Math.cos(el)));
	}
}
