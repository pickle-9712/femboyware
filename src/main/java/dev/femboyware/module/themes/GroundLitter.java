package dev.femboyware.module.themes;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import dev.femboyware.event.Render3DEvent;
import dev.femboyware.module.effects.GroundTops;
import dev.femboyware.module.effects.Noise;
import dev.femboyware.module.larp.LarpLight;
import dev.femboyware.util.FxRender;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.Identifier;
import net.minecraft.world.phys.Vec3;

import java.util.Arrays;

/**
 * Things lying on the ground round you, for themes: Sakura's fallen petals, Autumn's fallen leaves.
 * They gather in drifts, thickest under the trees, each turned its own way and in its own colour,
 * lit like the ground they lie on. Worked out once whenever the ground round you changes, then only
 * drawn each frame.
 */
public final class GroundLitter {
	private final GroundTops ground;
	/** Floating on water: each piece bobs and drifts a little about its spot. */
	private final boolean drift;
	private final Identifier texture;
	private final int[] colours;
	private final int radius;
	/** Pieces per block in the open and under trees, before the amount setting. */
	private final float open, underTrees;
	/** How big a piece is, half its width at the smallest and how much bigger it can be. */
	private final float size, sizeRange;

	private int builtVersion = -1;
	private float builtAmount = -1;
	private int anchorX, anchorZ;
	private int vertices;
	private float[] positions = new float[0], uvs = new float[0];
	private int[] vertexColours = new int[0];
	private float[] phases = new float[0];

	public GroundLitter(Identifier texture, int[] colours, int radius, float open, float underTrees, float size, float sizeRange) {
		this(GroundTops.Mode.THROUGH_LEAVES, texture, colours, radius, open, underTrees, size, sizeRange);
	}

	/** On {@link GroundTops.Mode#WATER} the pieces float, drifting slowly about. */
	public GroundLitter(GroundTops.Mode mode, Identifier texture, int[] colours, int radius, float open, float underTrees, float size, float sizeRange) {
		this.ground = new GroundTops(mode);
		this.drift = mode == GroundTops.Mode.WATER;
		this.texture = texture;
		this.colours = colours;
		this.radius = radius;
		this.open = open;
		this.underTrees = underTrees;
		this.size = size;
		this.sizeRange = sizeRange;
	}

	public void clear() {
		ground.clear();
		vertices = 0;
	}

	public void render(Render3DEvent event, float amount) {
		var tops = ground.around(radius);
		if (tops.isEmpty()) return;
		if (ground.version() != builtVersion || amount != builtAmount) build(tops, amount);
		if (vertices == 0) return;
		Vec3 cam = event.camera().pos;
		PoseStack.Pose pose = event.matrices().last();
		VertexConsumer consumer = FxRender.textured(event, texture, false, false);
		float ox = (float) (anchorX - cam.x), oy = (float) -cam.y, oz = (float) (anchorZ - cam.z);
		float[] p = positions, t = uvs;
		int[] c = vertexColours;
		if (!drift) {
			for (int v = 0; v < vertices; v++) {
				FxRender.textured(consumer, pose, p[v * 3] + ox, p[v * 3 + 1] + oy, p[v * 3 + 2] + oz, t[v * 2], t[v * 2 + 1], c[v]);
			}
			return;
		}
		// Floating: each piece wanders slowly round its spot and bobs on the ripples
		double time = System.nanoTime() / 1e9;
		for (int v = 0; v < vertices; v += 4) {
			float phase = phases[v / 4];
			float dx = (float) Math.sin(time * 0.23 + phase) * 0.22f, dz = (float) Math.cos(time * 0.19 + phase * 1.7) * 0.22f;
			float dy = (float) Math.sin(time * 1.3 + phase * 3) * 0.006f;
			for (int k = v; k < v + 4; k++) {
				FxRender.textured(consumer, pose, p[k * 3] + ox + dx, p[k * 3 + 1] + oy + dy, p[k * 3 + 2] + oz + dz, t[k * 2], t[k * 2 + 1], c[k]);
			}
		}
	}

	private void build(java.util.List<GroundTops.Top> tops, float amount) {
		Minecraft mc = Minecraft.getInstance();
		builtVersion = ground.version();
		builtAmount = amount;
		anchorX = mc.player.getBlockX();
		anchorZ = mc.player.getBlockZ();
		double px = mc.player.getX(), pz = mc.player.getZ();
		int capacity = Math.max(64, tops.size() * 8);
		float[] pos = new float[capacity * 3], uv = new float[capacity * 2];
		int[] col = new int[capacity];
		int n = 0;
		for (GroundTops.Top top : tops) {
			double dx = top.x() + 0.5 - px, dz = top.z() + 0.5 - pz;
			float edge = (float) Math.min(1, (radius - Math.sqrt(dx * dx + dz * dz)) / 4);
			if (edge <= 0) continue;
			// Drifts: some patches gather more than others, and under the trees most of all
			float drift = Noise.fbm(top.x() + 0.5, top.z() + 0.5, 3.5);
			float density = (top.underLeaves() ? underTrees : open) * (0.35f + drift * 1.3f) * amount;
			int count = (int) density;
			if (Noise.hash(top.x() * 5 + 17, top.z() * 3 - 9) < density - count) count++;
			count = Math.min(count, 14);
			if (count <= 0) continue;
			if (n + count * 4 > col.length) {
				int grown = Math.max(col.length * 2, n + count * 4);
				pos = Arrays.copyOf(pos, grown * 3);
				uv = Arrays.copyOf(uv, grown * 2);
				col = Arrays.copyOf(col, grown);
			}
			float bx = top.x() - anchorX, bz = top.z() - anchorZ;
			for (int k = 0; k < count; k++) {
				float h1 = Noise.hash(top.x() * 31 + k * 7, top.z() * 17 - k * 13);
				float h2 = Noise.hash(top.x() * 13 - k * 11, top.z() * 29 + k * 5);
				float h3 = Noise.hash(top.x() * 7 + k * 23, top.z() * 11 + k * 3);
				float x = bx + 0.08f + h1 * 0.84f, z = bz + 0.08f + h2 * 0.84f;
				// Stacked a hair apart so overlapping pieces don't flicker
				float y = top.y() + 0.004f + k * 0.0015f;
				float half = size + h3 * sizeRange;
				double angle = h1 * 40 + h2 * 13;
				float cos = (float) Math.cos(angle) * half, sin = (float) Math.sin(angle) * half;
				int colour = FxRender.fade(LarpLight.shade(colours[(int) (h3 * colours.length) % colours.length], top.light()), edge);
				float[][] corners = {{x - cos + sin, z - sin - cos, 0, 1}, {x - cos - sin, z - sin + cos, 0, 0}, {x + cos - sin, z + sin + cos, 1, 0}, {x + cos + sin, z + sin - cos, 1, 1}};
				for (float[] corner : corners) {
					pos[n * 3] = corner[0];
					pos[n * 3 + 1] = y;
					pos[n * 3 + 2] = corner[1];
					uv[n * 2] = corner[2];
					uv[n * 2 + 1] = corner[3];
					col[n] = colour;
					n++;
				}
			}
		}
		positions = pos;
		uvs = uv;
		vertexColours = col;
		vertices = n;
		phases = new float[n / 4 + 1];
		for (int i = 0; i < phases.length; i++) phases[i] = Noise.hash(i * 7 + 3, i * 13 + anchorX) * 40;
	}
}
