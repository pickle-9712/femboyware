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
 * A theme's own look for open water round you: frozen over with ice (Winter), or a dark glossy
 * mirror with a neon grid on it (Synthwave). Laid just over the water's surface, worked out once
 * when the water round you changes and only drawn each frame.
 */
public final class WaterLook {
	public enum Style { ICE, NEON }

	private static final Identifier ICE = Identifier.withDefaultNamespace("textures/block/ice.png");

	private final GroundTops water = new GroundTops(GroundTops.Mode.WATER);
	private final Style style;
	private final int radius;

	private int builtVersion = -1;
	private int anchorX, anchorZ;
	private int vertices;
	private float[] positions = new float[0];
	private int[] colours = new int[0];
	/** Neon: where the grid lines run, as x1, z1, x2, z2, y and how far in from the edge. */
	private float[] lines = new float[0];
	private int lineCount;

	public WaterLook(Style style, int radius) {
		this.style = style;
		this.radius = radius;
	}

	public void clear() {
		water.clear();
		vertices = 0;
		lineCount = 0;
	}

	public void render(Render3DEvent event) {
		var tops = water.around(radius);
		if (tops.isEmpty()) return;
		if (water.version() != builtVersion) build(tops);
		if (vertices == 0) return;
		Vec3 cam = event.camera().pos;
		PoseStack.Pose pose = event.matrices().last();
		float ox = (float) (anchorX - cam.x), oy = (float) -cam.y, oz = (float) (anchorZ - cam.z);
		float[] p = positions;
		int[] c = colours;
		if (style == Style.ICE) {
			VertexConsumer consumer = FxRender.textured(event, ICE, false, false);
			for (int v = 0; v < vertices; v++) {
				// Each block shows the whole ice texture, corner by corner
				int k = v & 3;
				FxRender.textured(consumer, pose, p[v * 3] + ox, p[v * 3 + 1] + oy, p[v * 3 + 2] + oz, k == 2 || k == 3 ? 1 : 0, k == 1 || k == 2 ? 1 : 0, c[v]);
			}
			return;
		}
		// Neon: the dark glassy surface, then the grid glowing on it, pulsing outward from you
		VertexConsumer quads = FxRender.quads(event, false, false);
		for (int v = 0; v < vertices; v++) FxRender.vertex(quads, pose, p[v * 3] + ox, p[v * 3 + 1] + oy, p[v * 3 + 2] + oz, c[v]);
		VertexConsumer glow = FxRender.quads(event, true, false);
		double time = System.nanoTime() / 1e9;
		for (int i = 0; i < lineCount; i++) {
			int o = i * 6;
			float mx = (lines[o] + lines[o + 2]) / 2, mz = (lines[o + 1] + lines[o + 3]) / 2;
			float dist = (float) Math.sqrt(mx * mx + mz * mz);
			float pulse = 0.55f + 0.45f * (float) Math.max(0, Math.sin(dist * 0.35 - time * 2.2));
			int colour = FxRender.fade(lines[o] == lines[o + 2] ? 0xFFFF4FD8 : 0xFF3DE7FF, pulse * lines[o + 5]);
			FxRender.strokeXZ(glow, pose, lines[o] + ox, lines[o + 1] + oz, lines[o + 2] + ox, lines[o + 3] + oz, lines[o + 4] + oy, 0.06f, colour, colour);
		}
	}

	private void build(java.util.List<GroundTops.Top> tops) {
		Minecraft mc = Minecraft.getInstance();
		builtVersion = water.version();
		anchorX = mc.player.getBlockX();
		anchorZ = mc.player.getBlockZ();
		double px = mc.player.getX(), pz = mc.player.getZ();
		float[] pos = new float[Math.max(16, tops.size() * 12)];
		int[] col = new int[Math.max(4, tops.size() * 4)];
		float[] grid = new float[Math.max(12, tops.size() * 12)];
		int n = 0, lineN = 0;
		for (GroundTops.Top top : tops) {
			double dx = top.x() + 0.5 - px, dz = top.z() + 0.5 - pz;
			float edge = (float) Math.min(1, (radius - Math.sqrt(dx * dx + dz * dz)) / Math.max(4, radius / 6.0));
			if (edge <= 0) continue;
			float x = top.x() - anchorX, z = top.z() - anchorZ, y = top.y() + 0.01f;
			int colour;
			if (style == Style.ICE) {
				// Clear, slightly blue ice, a little frostier in patches
				float frost = Noise.fbm(top.x() + 0.5, top.z() + 0.5, 6);
				colour = FxRender.fade(LarpLight.shade(FxRender.mix(0xFFCFE6F5, 0xFFF4FAFF, frost), top.light()), (0.82f + frost * 0.12f) * edge);
			} else {
				colour = FxRender.fade(LarpLight.shade(0xFF14072A, Math.max(0.6f, top.light())), 0.72f * edge);
			}
			float[][] corners = {{x, z}, {x, z + 1}, {x + 1, z + 1}, {x + 1, z}};
			for (float[] corner : corners) {
				pos[n * 3] = corner[0];
				pos[n * 3 + 1] = y;
				pos[n * 3 + 2] = corner[1];
				col[n] = colour;
				n++;
			}
			// Neon grid lines every 3 blocks, along each block's west and north edge
			if (style == Style.NEON) {
				if (Math.floorMod(top.x(), 3) == 0) {
					grid[lineN * 6] = x;
					grid[lineN * 6 + 1] = z;
					grid[lineN * 6 + 2] = x;
					grid[lineN * 6 + 3] = z + 1;
					grid[lineN * 6 + 4] = y + 0.005f;
					grid[lineN * 6 + 5] = edge;
					lineN++;
				}
				if (Math.floorMod(top.z(), 3) == 0) {
					grid[lineN * 6] = x;
					grid[lineN * 6 + 1] = z;
					grid[lineN * 6 + 2] = x + 1;
					grid[lineN * 6 + 3] = z;
					grid[lineN * 6 + 4] = y + 0.005f;
					grid[lineN * 6 + 5] = edge;
					lineN++;
				}
			}
		}
		positions = pos;
		colours = col;
		vertices = n;
		lines = Arrays.copyOf(grid, Math.max(6, lineN * 6));
		lineCount = lineN;
	}
}
