package dev.femboyware.module.effects;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import dev.femboyware.event.Render3DEvent;
import dev.femboyware.module.larp.LarpLight;
import dev.femboyware.util.FxRender;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.resources.Identifier;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.VoxelShape;

/**
 * Snow Ground's Blocks look: a layer of Minecraft's own snow on top of every block round you that
 * could hold one, shaded like a real block (bright on top, darker on the sides). Only the sides that
 * show get drawn, so neighbouring layers read as one blanket and steps show their snow's edge.
 */
final class SnowLayers {
	private static final Identifier SNOW = Identifier.withDefaultNamespace("textures/block/snow.png");

	private int builtVersion = -1, builtLayers = -1;
	private int anchorX, anchorZ;
	private int vertices;
	/** Each vertex: x, y, z from the anchor, then u, v. */
	private float[] data = new float[0];
	private int[] colours = new int[0];

	void clear() {
		builtVersion = -1;
		vertices = 0;
	}

	void render(Render3DEvent event, List<GroundTops.Top> tops, int version, int layers) {
		if (version != builtVersion || layers != builtLayers) build(tops, version, layers);
		if (vertices == 0) return;
		Vec3 cam = event.camera().pos;
		PoseStack.Pose pose = event.matrices().last();
		VertexConsumer out = FxRender.solid(event, SNOW);
		float ox = (float) (anchorX - cam.x), oy = (float) -cam.y, oz = (float) (anchorZ - cam.z);
		float[] d = data;
		for (int v = 0, i = 0; v < vertices; v++, i += 5) {
			FxRender.textured(out, pose, d[i] + ox, d[i + 1] + oy, d[i + 2] + oz, d[i + 3], d[i + 4], colours[v]);
		}
	}

	private void build(List<GroundTops.Top> tops, int version, int layers) {
		Minecraft mc = Minecraft.getInstance();
		builtVersion = version;
		builtLayers = layers;
		anchorX = mc.player.getBlockX();
		anchorZ = mc.player.getBlockZ();
		float h = layers / 8f;
		Builder b = new Builder(tops.size() * 8);
		BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
		for (GroundTops.Top top : tops) {
			if (!holdsSnow(mc, pos, top)) continue;
			float x = top.x() - anchorX, z = top.z() - anchorZ, y = top.y(), t = y + h;
			int up = LarpLight.shade(0xFFFFFFFF, top.light()), ns = LarpLight.shade(0xFFCCCCCC, top.light()), ew = LarpLight.shade(0xFF999999, top.light());
			// The top
			b.quad(x, t, z, 0, 0, x, t, z + 1, 0, 1, x + 1, t, z + 1, 1, 1, x + 1, t, z, 1, 0, up);
			float[] n = top.neighbours();
			// North, south, west, east: drawn from wherever the neighbour's own snow ends up to the top
			float vLow = 1, vHigh = 1 - h;
			float bn = below(n[0], y, h), bs = below(n[1], y, h), bw = below(n[2], y, h), be = below(n[3], y, h);
			if (bn < t) b.quad(x + 1, bn, z, 1, vLow, x + 1, t, z, 1, vHigh, x, t, z, 0, vHigh, x, bn, z, 0, vLow, ns);
			if (bs < t) b.quad(x, bs, z + 1, 0, vLow, x, t, z + 1, 0, vHigh, x + 1, t, z + 1, 1, vHigh, x + 1, bs, z + 1, 1, vLow, ns);
			if (bw < t) b.quad(x, bw, z, 0, vLow, x, t, z, 0, vHigh, x, t, z + 1, 1, vHigh, x, bw, z + 1, 1, vLow, ew);
			if (be < t) b.quad(x + 1, be, z + 1, 0, vLow, x + 1, t, z + 1, 0, vHigh, x + 1, t, z, 1, vHigh, x + 1, be, z, 1, vLow, ew);
		}
		vertices = b.count;
		data = b.data;
		colours = b.colours;
	}

	/** Where a side starts: the layer's bottom, or higher where the neighbour's ground (and its snow) covers it. */
	private static float below(float neighbour, float y, float h) {
		if (Float.isNaN(neighbour)) return y;
		return Math.max(y, Math.min(y + h, neighbour + h));
	}

	/** Snow settles on anything with a whole flat top (blocks, slabs, stairs, paths), not on fence posts or walls. */
	private static boolean holdsSnow(Minecraft mc, BlockPos.MutableBlockPos pos, GroundTops.Top top) {
		pos.set(top.x(), (int) Math.floor(top.y() - 0.001), top.z());
		BlockState state = mc.level.getBlockState(pos);
		VoxelShape shape = state.getCollisionShape(mc.level, pos);
		if (shape.isEmpty()) return false;
		var box = shape.bounds();
		return box.minX <= 0.001 && box.minZ <= 0.001 && box.maxX >= 0.999 && box.maxZ >= 0.999 && box.maxY <= 1.001
			&& !state.is(net.minecraft.world.level.block.Blocks.ICE) && !state.is(net.minecraft.world.level.block.Blocks.PACKED_ICE);
	}

	private static final class Builder {
		float[] data;
		int[] colours;
		int count;

		Builder(int capacity) {
			capacity = Math.max(64, capacity);
			data = new float[capacity * 5];
			colours = new int[capacity];
		}

		void quad(float x1, float y1, float z1, float u1, float v1, float x2, float y2, float z2, float u2, float v2,
				  float x3, float y3, float z3, float u3, float v3, float x4, float y4, float z4, float u4, float v4, int colour) {
			add(x1, y1, z1, u1, v1, colour);
			add(x2, y2, z2, u2, v2, colour);
			add(x3, y3, z3, u3, v3, colour);
			add(x4, y4, z4, u4, v4, colour);
		}

		private void add(float x, float y, float z, float u, float v, int colour) {
			if (count == colours.length) {
				data = java.util.Arrays.copyOf(data, data.length * 2);
				colours = java.util.Arrays.copyOf(colours, colours.length * 2);
			}
			int i = count * 5;
			data[i] = x;
			data[i + 1] = y;
			data[i + 2] = z;
			data[i + 3] = u;
			data[i + 4] = v;
			colours[count++] = colour;
		}
	}
}
