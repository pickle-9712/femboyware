package dev.femboyware.gui;

import net.minecraft.client.gui.GuiGraphics;

/**
 * Shapes for the Starlight menu, drawn in real screen pixels so curves stay smooth at any scale:
 * rounded rectangles and pills with soft (anti-aliased) corners, outlines, and left-to-right
 * gradients. Coordinates are canvas units, as everywhere else on our canvas.
 */
final class StarDraw {
	private StarDraw() {
	}

	private static int alpha(int color, float a) {
		int base = color >>> 24;
		return (Math.round(base * Math.max(0, Math.min(1, a))) << 24) | (color & 0xFFFFFF);
	}

	static int lerp(int a, int b, float t) {
		t = Math.max(0, Math.min(1, t));
		int out = 0;
		for (int shift = 0; shift <= 24; shift += 8) {
			int x = (a >>> shift) & 0xFF, y = (b >>> shift) & 0xFF;
			out |= Math.round(x + (y - x) * t) << shift;
		}
		return out;
	}

	/** How far in from the top (and bottom) the rounded edge is in column {@code i} of a corner of radius {@code r}. */
	private static float inset(float r, float i) {
		float dx = r - (i + 0.5f);
		if (dx <= 0) return 0;
		return r - (float) Math.sqrt(Math.max(0, r * r - dx * dx));
	}

	/** A filled rounded rectangle. */
	static void rect(GuiGraphics context, float x1, float y1, float x2, float y2, float radius, int color) {
		gradient(context, x1, y1, x2, y2, radius, color, color);
	}

	/** A filled rounded rectangle shading from {@code left} to {@code right}. */
	static void gradient(GuiGraphics context, float x1, float y1, float x2, float y2, float radius, int left, int right) {
		if ((left >>> 24) == 0 && (right >>> 24) == 0) return;
		int d = UiScale.density();
		int li = Math.round(x1 * d), ri = Math.round(x2 * d), ti = Math.round(y1 * d), bi = Math.round(y2 * d);
		if (ri <= li || bi <= ti) return;
		float r = Math.min(radius * d, Math.min(ri - li, bi - ti) / 2f);
		int rr = (int) Math.ceil(r);
		context.pose().pushMatrix();
		context.pose().scale(1f / d, 1f / d);
		int width = ri - li;
		boolean flat = left == right;
		if (flat && ri - rr > li + rr) context.fill(li + rr, ti, ri - rr, bi, left);
		for (int x = li; x < ri; x++) {
			int i = x - li;
			boolean corner = i < rr || i >= width - rr;
			if (flat && !corner) continue;
			int color = flat ? left : lerp(left, right, width <= 1 ? 0 : i / (float) (width - 1));
			if (!corner) {
				context.fill(x, ti, x + 1, bi, color);
				continue;
			}
			float in = inset(r, i < rr ? i : width - 1 - i);
			float top = ti + in, bottom = bi - in;
			int ct = (int) Math.ceil(top), fb = (int) Math.floor(bottom);
			if (fb > ct) context.fill(x, ct, x + 1, fb, color);
			// The part-covered pixels at the curve, faded by how much of them is inside
			float topCover = ct - top, bottomCover = bottom - fb;
			if (topCover > 0.02f && ct - 1 >= ti) context.fill(x, ct - 1, x + 1, ct, alpha(color, topCover));
			if (bottomCover > 0.02f && fb < bi) context.fill(x, fb, x + 1, fb + 1, alpha(color, bottomCover));
		}
		context.pose().popMatrix();
	}

	/** A one-pixel (real pixel) outline of a rounded rectangle, {@code thickness} pixels wide. */
	static void outline(GuiGraphics context, float x1, float y1, float x2, float y2, float radius, int color, int thickness) {
		if ((color >>> 24) == 0) return;
		int d = UiScale.density();
		int li = Math.round(x1 * d), ri = Math.round(x2 * d), ti = Math.round(y1 * d), bi = Math.round(y2 * d);
		if (ri <= li || bi <= ti) return;
		float r = Math.min(radius * d, Math.min(ri - li, bi - ti) / 2f);
		int rr = (int) Math.ceil(r), t = Math.max(1, thickness);
		context.pose().pushMatrix();
		context.pose().scale(1f / d, 1f / d);
		if (ri - rr > li + rr) {
			context.fill(li + rr, ti, ri - rr, ti + t, color);
			context.fill(li + rr, bi - t, ri - rr, bi, color);
		}
		if (bi - rr > ti + rr) {
			context.fill(li, ti + rr, li + t, bi - rr, color);
			context.fill(ri - t, ti + rr, ri, bi - rr, color);
		}
		float inner = Math.max(0, r - t);
		int width = ri - li;
		for (int i = 0; i < rr; i++) {
			int ot = Math.round(ti + inset(r, i));
			int end = i < t ? ti + rr : Math.max(ot + t, Math.round(ti + t + inset(inner, i - t)));
			end = Math.min(end, ti + rr);
			if (end <= ot) continue;
			for (int side = 0; side < 2; side++) {
				int x = side == 0 ? li + i : li + width - 1 - i;
				context.fill(x, ot, x + 1, end, color);
				context.fill(x, bi - (end - ti), x + 1, bi - (ot - ti), color);
			}
		}
		context.pose().popMatrix();
	}

	static void circle(GuiGraphics context, float cx, float cy, float radius, int color) {
		rect(context, cx - radius, cy - radius, cx + radius, cy + radius, radius, color);
	}
}
