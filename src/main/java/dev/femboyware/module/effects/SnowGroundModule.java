package dev.femboyware.module.effects;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import dev.femboyware.event.Render3DEvent;
import dev.femboyware.module.Category;
import dev.femboyware.module.larp.LarpLight;
import dev.femboyware.setting.BoolSetting;
import dev.femboyware.setting.EnumSetting;
import dev.femboyware.setting.NumberSetting;
import dev.femboyware.util.FxRender;
import net.minecraft.world.phys.Vec3;

/**
 * Snow lying on the ground around you, on your screen only. Blocks: a layer of real Minecraft snow
 * on top of every block that could hold one, as if it had snowed. Drifts: it lies in soft drifts rather than a
 * flat sheet: its depth rises and falls smoothly across blocks, it's lit by the sun on the slopes
 * that face it and a cold blue in the hollows, it slumps over the edges of steps, and ice crystals
 * glint here and there.
 */
public class SnowGroundModule extends FxModule {
	/** Each block's snow is split this many ways each side, so the drifts can roll. */
	private static final int GRID = 3;

	public enum Look { BLOCKS, DRIFTS }

	private final EnumSetting<Look> look = add(new EnumSetting<>("Look", "Blocks: Minecraft snow layers on top of every block. Drifts: soft rolling drifts", Look.BLOCKS));
	private final NumberSetting layers = add(new NumberSetting("Layers", "How many snow layers deep (8 is a full block)", 1, 1, 8, 1)).visibleWhen(() -> look.get() == Look.BLOCKS);
	private final NumberSetting radius = add(new NumberSetting("Radius", "How far round you it snows", 48, 6, 128, 1));
	private final NumberSetting depth = add(new NumberSetting("Depth", "How deep the snow lies", 0.1, 0.02, 0.4, 0.01)).visibleWhen(this::drifting);
	private final NumberSetting drifts = add(new NumberSetting("Drifts", "How much the depth rolls", 1.3, 0, 2, 0.05)).visibleWhen(this::drifting);
	private final NumberSetting cover = add(new NumberSetting("Cover", "How completely it covers the ground", 1, 0.3, 1, 0.05)).visibleWhen(this::drifting);
	private final BoolSetting glints = add(new BoolSetting("Glints", "Ice crystals catching the light", true)).visibleWhen(this::drifting);
	private final BoolSetting falling = add(new BoolSetting("Snowfall", "Flakes falling round you", true));

	/** The ground under trees too: a thinner dusting there, where the branches caught most of it. */
	private final GroundTops ground = new GroundTops(true);

	public SnowGroundModule() {
		super("Snow Ground", "Snow lies on the ground around you, as Minecraft snow layers or drifts", Category.SKY);
	}

	private boolean drifting() {
		return look.get() == Look.DRIFTS;
	}

	/** The Blocks look: snow layers, built from the same ground. */
	private final SnowLayers blocks = new SnowLayers();

	@Override
	protected void onDisable() {
		blocks.clear();
		ground.clear();
		vertices = 0;
		glintSpots = new float[0];
	}

	@Override
	public void onRender3D(Render3DEvent event) {
		int r = radius.getInt();
		var tops = ground.around(r);
		if (tops.isEmpty()) return;
		Vec3 cam = event.camera().pos;
		if (!drifting()) {
			blocks.render(event, tops, ground.version(), layers.getInt());
			if (falling.get()) snowfall(event, cam);
			return;
		}
		String settings = r + ";" + depth.get() + ";" + drifts.get() + ";" + cover.get();
		if (ground.version() != builtVersion || !settings.equals(builtSettings)) build(tops, r, settings);
		recolour();
		PoseStack.Pose pose = event.matrices().last();
		VertexConsumer quads = FxRender.quads(event, false, false);
		float ox = (float) (anchorX - cam.x), oz = (float) (anchorZ - cam.z), oy = (float) -cam.y;
		float[] p = positions;
		int[] c = colours;
		for (int v = 0, i = 0; v < vertices; v++, i += 3) {
			FxRender.vertex(quads, pose, p[i] + ox, p[i + 1] + oy, p[i + 2] + oz, c[v]);
		}
		if (glints.get()) glints(event, cam);
		if (falling.get()) snowfall(event, cam);
	}

	// ---------------------------------------------------------------- the snow, built once per change of ground

	/** Near you the drifts roll within each block; further out each block is one gently sloped square. */
	private static final float FINE_RADIUS = 14;

	private int builtVersion = -1;
	private String builtSettings = "";
	/** Block coordinates the positions are measured from, so floats stay precise far from 0,0. */
	private int anchorX, anchorZ;
	private int vertices;
	/** Each vertex's position (x, y, z from the anchor) and colour. */
	private float[] positions = new float[0];
	private int[] colours = new int[0];
	/** What each vertex's colour is made from, so it can be relit as the sun moves without rebuilding. */
	private float[] lambertX = new float[0], lambertY = new float[0], lambertZ = new float[0], hollow = new float[0], light = new float[0], fade = new float[0];
	private float[] glintSpots = new float[0];
	private int lastSunBucket = Integer.MIN_VALUE;

	private void build(java.util.List<GroundTops.Top> tops, int r, String settings) {
		builtVersion = ground.version();
		builtSettings = settings;
		lastSunBucket = Integer.MIN_VALUE;
		anchorX = mc.player.getBlockX();
		anchorZ = mc.player.getBlockZ();
		double px = mc.player.getX(), pz = mc.player.getZ();
		Builder out = new Builder(tops.size() * 24);
		java.util.List<Float> spots = new java.util.ArrayList<>();
		float[][] h = new float[GRID + 1][GRID + 1];
		float[][] nx = new float[GRID + 1][GRID + 1], nz = new float[GRID + 1][GRID + 1], hol = new float[GRID + 1][GRID + 1];
		for (GroundTops.Top top : tops) {
			if (cover.getFloat() < 1 && Noise.fbm(top.x() + 0.5, top.z() + 0.5, 4) > cover.getFloat()) continue;
			double dist = Math.sqrt((top.x() + 0.5 - px) * (top.x() + 0.5 - px) + (top.z() + 0.5 - pz) * (top.z() + 0.5 - pz));
			float edge = (float) Math.max(0, Math.min(1, (r - dist) / Math.max(4, r / 6.0)));
			if (edge <= 0) continue;
			int grid = dist < FINE_RADIUS ? GRID : 1;
			float step = 1f / grid;
			float under = top.underLeaves() ? 0.4f : 1f;
			float[] n = top.neighbours();
			// Where the ground steps down beside it, the snow slumps toward that edge
			boolean dropN = !(n[0] >= top.y() - 0.01f), dropS = !(n[1] >= top.y() - 0.01f), dropW = !(n[2] >= top.y() - 0.01f), dropE = !(n[3] >= top.y() - 0.01f);
			for (int i = 0; i <= grid; i++) {
				for (int j = 0; j <= grid; j++) {
					double wx = top.x() + i * step, wz = top.z() + j * step;
					float d = height(wx, wz);
					float slump = 1;
					if (dropW && i == 0 || dropE && i == grid || dropN && j == 0 || dropS && j == grid) slump = 0.3f;
					h[i][j] = d * slump * under;
					nx[i][j] = (height(wx + 0.15, wz) - height(wx - 0.15, wz)) * -22;
					nz[i][j] = (height(wx, wz + 0.15) - height(wx, wz - 0.15)) * -22;
					hol[i][j] = Math.max(0, 0.5f - d / depth.getFloat()) * 0.5f;
				}
			}
			float bx = top.x() - anchorX, bz = top.z() - anchorZ, base = top.y();
			for (int i = 0; i < grid; i++) {
				for (int j = 0; j < grid; j++) {
					float x1 = bx + i * step, z1 = bz + j * step, x2 = x1 + step, z2 = z1 + step;
					out.add(x1, base + h[i][j], z1, nx[i][j], nz[i][j], hol[i][j], top.light(), edge, false);
					out.add(x1, base + h[i][j + 1], z2, nx[i][j + 1], nz[i][j + 1], hol[i][j + 1], top.light(), edge, false);
					out.add(x2, base + h[i + 1][j + 1], z2, nx[i + 1][j + 1], nz[i + 1][j + 1], hol[i + 1][j + 1], top.light(), edge, false);
					out.add(x2, base + h[i + 1][j], z1, nx[i + 1][j], nz[i + 1][j], hol[i + 1][j], top.light(), edge, false);
				}
			}
			// The snow's side where the ground steps down, so it has thickness
			for (int k = 0; k < grid; k++) {
				float a = bx + k * step, b = a + step, za = bz + k * step, zb = za + step;
				if (dropN) side(out, a, base + h[k][0], bz, b, base + h[k + 1][0], bz, base, nx[k][0], nz[k][0], top.light(), edge);
				if (dropS) side(out, b, base + h[k + 1][grid], bz + 1, a, base + h[k][grid], bz + 1, base, nx[k][grid], nz[k][grid], top.light(), edge);
				if (dropW) side(out, bx, base + h[0][k + 1], zb, bx, base + h[0][k], za, base, nx[0][k], nz[0][k], top.light(), edge);
				if (dropE) side(out, bx + 1, base + h[grid][k], za, bx + 1, base + h[grid][k + 1], zb, base, nx[grid][k], nz[grid][k], top.light(), edge);
			}
			// Where ice crystals can glint: a couple of spots on some blocks
			for (int g = 0; g < 2 && dist < 28; g++) {
				float hsh = Noise.hash(top.x() * 3 + g * 101, top.z() * 7);
				if (hsh > 0.22f) continue;
				float gx = top.x() + 0.1f + 0.8f * Noise.hash(top.z() + g, top.x()), gz = top.z() + 0.1f + 0.8f * Noise.hash(top.x() + 9, top.z() + g);
				spots.add(gx);
				spots.add(top.y() + height(gx, gz) + 0.01f);
				spots.add(gz);
				spots.add(hsh);
				spots.add(top.light());
			}
		}
		vertices = out.count;
		positions = out.positions;
		lambertX = out.nx;
		lambertZ = out.nz;
		hollow = out.hollow;
		light = out.light;
		fade = out.fade;
		lambertY = out.darker;
		colours = new int[vertices];
		glintSpots = new float[spots.size()];
		for (int i = 0; i < glintSpots.length; i++) glintSpots[i] = spots.get(i);
	}

	/** A strip of the snow's side, a little darker than its top. */
	private static void side(Builder out, float x1, float y1, float z1, float x2, float y2, float z2, float base, float nx, float nz, float light, float edge) {
		out.add(x1, base, z1, nx, nz, 0, light, edge, true);
		out.add(x1, y1, z1, nx, nz, 0, light, edge, true);
		out.add(x2, y2, z2, nx, nz, 0, light, edge, true);
		out.add(x2, base, z2, nx, nz, 0, light, edge, true);
	}

	/** Relights the snow when the sun has moved enough to see: lit on the slopes facing it, cold blue in the hollows. */
	private void recolour() {
		int bucket = (int) (dev.femboyware.util.Mc.dayTime() / 100) * 4 + (int) (LarpLight.night() * 3.99f);
		if (bucket == lastSunBucket) return;
		lastSunBucket = bucket;
		Vec3 sun = sunDirection();
		float night = LarpLight.night();
		for (int v = 0; v < vertices; v++) {
			double len = Math.sqrt(lambertX[v] * lambertX[v] + 1 + lambertZ[v] * lambertZ[v]);
			float lambert = (float) Math.max(0, (lambertX[v] * sun.x + sun.y + lambertZ[v] * sun.z) / len);
			float lit = 0.3f + 0.7f * lambert * (1 - night);
			int tone = FxRender.mix(0xFFB4C6DE, 0xFFFBFDFF, lit);
			tone = FxRender.mix(tone, 0xFF9DB4D4, hollow[v]);
			if (lambertY[v] > 0) tone = FxRender.mix(tone, 0xFF8EA4C2, 0.25f) & 0x00FFFFFF | tone & 0xFF000000;
			colours[v] = FxRender.fade(LarpLight.shade(tone, light[v]), fade[v]);
		}
	}

	/** Grows arrays of vertices as the snow is built. */
	private static final class Builder {
		float[] positions, nx, nz, hollow, light, fade, darker;
		int count;

		Builder(int capacity) {
			capacity = Math.max(64, capacity);
			positions = new float[capacity * 3];
			nx = new float[capacity];
			nz = new float[capacity];
			hollow = new float[capacity];
			light = new float[capacity];
			fade = new float[capacity];
			darker = new float[capacity];
		}

		void add(float x, float y, float z, float normalX, float normalZ, float hol, float lit, float edge, boolean side) {
			if (count == nx.length) {
				int size = count * 2;
				positions = java.util.Arrays.copyOf(positions, size * 3);
				nx = java.util.Arrays.copyOf(nx, size);
				nz = java.util.Arrays.copyOf(nz, size);
				hollow = java.util.Arrays.copyOf(hollow, size);
				light = java.util.Arrays.copyOf(light, size);
				fade = java.util.Arrays.copyOf(fade, size);
				darker = java.util.Arrays.copyOf(darker, size);
			}
			positions[count * 3] = x;
			positions[count * 3 + 1] = y;
			positions[count * 3 + 2] = z;
			nx[count] = normalX;
			nz[count] = normalZ;
			hollow[count] = hol;
			light[count] = lit;
			fade[count] = edge;
			darker[count] = side ? 1 : 0;
			count++;
		}
	}

	/** How deep the snow is at a point: its depth rolling in drifts across the ground. */
	private float height(double x, double z) {
		float roll = Noise.fbm(x, z, 2.6);
		return depth.getFloat() * Math.max(0.25f, 1 + (roll - 0.5f) * 1.6f * drifts.getFloat());
	}

	/** Ice crystals catching the light: each flashes briefly as the angle catches it. */
	private void glints(Render3DEvent event, Vec3 cam) {
		VertexConsumer glow = FxRender.textured(event, FxRender.GLOW, true, false);
		double t = time();
		float day = 1 - LarpLight.night() * 0.7f;
		float[] s = glintSpots;
		for (int i = 0; i < s.length; i += 5) {
			float hsh = s[i + 3];
			float twinkle = (float) Math.max(0, Math.sin(t * (1.2 + hsh * 5) + hsh * 40 + cam.x * 0.7 + cam.z * 0.5));
			if (twinkle < 0.85f) continue;
			FxRender.billboard(event, glow, (float) (s[i] - cam.x), (float) (s[i + 1] - cam.y), (float) (s[i + 2] - cam.z), 0.035f, 0,
				FxRender.fade(0xFFFFFFFF, (twinkle - 0.85f) / 0.15f * s[i + 4] * day));
		}
	}

	/** Flakes drifting down round you, tumbling a little as they fall, wrapped round so there are always some. */
	private void snowfall(Render3DEvent event, Vec3 cam) {
		VertexConsumer glow = FxRender.textured(event, FxRender.GLOW, false, false);
		double t = time();
		float light = LarpLight.at(cam.x, cam.y + 2, cam.z);
		for (int i = 0; i < 320; i++) {
			float hx = Noise.hash(i, 1), hz = Noise.hash(i, 2), hy = Noise.hash(i, 3);
			double speed = 0.6 + hy * 0.5;
			double fx = wrap(hx * 26 + Math.sin(t * 0.9 + i) * 0.35 + t * 0.25 - cam.x, 26);
			double fz = wrap(hz * 26 + Math.cos(t * 0.7 + i * 1.3) * 0.35 - cam.z, 26);
			double fy = wrap(hy * 18 - t * speed - cam.y, 18) - 5;
			float size = 0.025f + hx * 0.025f;
			FxRender.billboard(event, glow, (float) fx, (float) fy, (float) fz, size, 0, FxRender.fade(LarpLight.shade(0xFFFFFFFF, light), 0.9f));
		}
	}

	/** Which way the sun is from you, from the time of day. */
	private Vec3 sunDirection() {
		if (mc.level == null) return new Vec3(0, 1, 0);
		double angle = (dev.femboyware.util.Mc.dayTime() % 24000) / 24000.0 * Math.PI * 2;
		Vec3 sun = new Vec3(Math.cos(angle), Math.sin(angle), 0.25);
		// At night, the moon's on the other side
		return (sun.y < 0 ? sun.scale(-1) : sun).normalize();
	}

	private static double wrap(double v, double size) {
		return v - Math.floor(v / size + 0.5) * size;
	}

	/** A steady pseudo-random 0..1 for a spot. */
	static float hash(int x, int z) {
		return Noise.hash(x, z);
	}
}
