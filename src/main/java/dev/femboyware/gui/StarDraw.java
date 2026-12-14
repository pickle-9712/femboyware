package dev.femboyware.gui;

import com.mojang.blaze3d.platform.NativeImage;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.resources.Identifier;
import net.minecraft.util.Mth;

/**
 * Shapes for the Starlight menu: rounded rectangles, pills, circles and outlines with smooth edges,
 * and left-to-right gradients. Each shape is painted once into a small texture at real screen
 * resolution and reused; a plain shape is painted white and tinted when drawn, so one texture
 * serves every colour and fading costs nothing. Coordinates are canvas units.
 */
public final class StarDraw {
	private record Key(int width, int height, int radius, int ring, int left, int right) {
	}

	private static final class Cached {
		final Identifier id;
		final long pixels;
		long used = System.nanoTime();

		Cached(Identifier id, long pixels) {
			this.id = id;
			this.pixels = pixels;
		}
	}

	private static final int MAX_TEXTURES = 400;
	private static final long MAX_PIXELS = 16_000_000;
	private static final long IN_USE_NANOS = 500_000_000L;
	private static final Map<Key, Cached> CACHE = new LinkedHashMap<>(64, 0.75f, true);
	private static long cachedPixels;
	private static int nextId;

	/** Everything drawn is faded by this much (for things fading in and out); 1 is fully shown. */
	public static float alpha = 1;

	private StarDraw() {
	}

	static int faded(int color) {
		if (alpha >= 1) return color;
		return (Math.round((color >>> 24) * Math.max(0, alpha)) << 24) | (color & 0xFFFFFF);
	}

	public static int lerp(int a, int b, float t) {
		t = Math.max(0, Math.min(1, t));
		int out = 0;
		for (int shift = 0; shift <= 24; shift += 8) {
			int x = (a >>> shift) & 0xFF, y = (b >>> shift) & 0xFF;
			out |= Math.round(x + (y - x) * t) << shift;
		}
		return out;
	}

	public static void rect(GuiGraphics context, float x1, float y1, float x2, float y2, float radius, int color) {
		if ((color >>> 24) == 0) return;
		draw(context, x1, y1, x2, y2, radius, 0, 0xFFFFFFFF, 0xFFFFFFFF, color);
	}

	public static void outline(GuiGraphics context, float x1, float y1, float x2, float y2, float radius, int color, int thickness) {
		if ((color >>> 24) == 0) return;
		draw(context, x1, y1, x2, y2, radius, Math.max(1, thickness), 0xFFFFFFFF, 0xFFFFFFFF, color);
	}

	/** Shades from {@code left} to {@code right}; if both share an alpha below full, it's applied when drawn. */
	public static void gradient(GuiGraphics context, float x1, float y1, float x2, float y2, float radius, int left, int right) {
		if (left == right) {
			rect(context, x1, y1, x2, y2, radius, left);
			return;
		}
		int la = left >>> 24, ra = right >>> 24;
		if (la == 0 && ra == 0) return;
		int tint = 0xFFFFFFFF;
		if (la == ra) {
			tint = (la << 24) | 0xFFFFFF;
			left |= 0xFF000000;
			right |= 0xFF000000;
		}
		draw(context, x1, y1, x2, y2, radius, 0, left, right, tint);
	}

	public static void circle(GuiGraphics context, float cx, float cy, float radius, int color) {
		rect(context, cx - radius, cy - radius, cx + radius, cy + radius, radius, color);
	}

	private static void draw(GuiGraphics context, float x1, float y1, float x2, float y2, float radius, int ring, int left, int right, int tint) {
		int d = UiScale.density();
		int w = Math.round((x2 - x1) * d), h = Math.round((y2 - y1) * d);
		if (w <= 0 || h <= 0) return;
		int r = Math.round(Math.min(radius * d, Math.min(w, h) / 2f));
		tint = faded(tint);
		if ((tint >>> 24) == 0) return;
		Key key = new Key(w, h, r, ring, left, right);
		Cached cached = CACHE.get(key);
		if (cached == null) cached = create(key);
		cached.used = System.nanoTime();
		context.pose().pushMatrix();
		context.pose().translate(x1, y1);
		context.pose().scale(1f / d, 1f / d);
		context.blit(RenderPipelines.GUI_TEXTURED, cached.id, 0, 0, 0, 0, w, h, w, h, w, h, tint);
		context.pose().popMatrix();
	}

	private static Cached create(Key key) {
		NativeImage image = new NativeImage(key.width, key.height, true);
		float hw = key.width / 2f, hh = key.height / 2f;
		for (int y = 0; y < key.height; y++) {
			for (int x = 0; x < key.width; x++) {
				float sx = x + 0.5f - hw, sy = y + 0.5f - hh;
				float dist = distance(sx, sy, hw, hh, key.radius);
				float cover = Mth.clamp(0.5f - dist, 0, 1);
				if (key.ring > 0) {
					float inner = distance(sx, sy, hw - key.ring, hh - key.ring, Math.max(0, key.radius - key.ring));
					cover *= Mth.clamp(inner + 0.5f, 0, 1);
				}
				if (cover <= 0) {
					image.setPixel(x, y, 0);
					continue;
				}
				int color = key.left == key.right ? key.left : lerp(key.left, key.right, key.width <= 1 ? 0 : x / (float) (key.width - 1));
				image.setPixel(x, y, ((int) ((color >>> 24) * cover) << 24) | (color & 0xFFFFFF));
			}
		}
		Identifier id = Identifier.fromNamespaceAndPath("femboyware", "star/" + nextId++);
		DynamicTexture texture = new DynamicTexture(() -> "femboyware starlight", image);
		Minecraft.getInstance().getTextureManager().register(id, texture);
		texture.upload();
		Cached cached = new Cached(id, (long) key.width * key.height);
		CACHE.put(key, cached);
		cachedPixels += cached.pixels;
		long now = System.nanoTime();
		Iterator<Map.Entry<Key, Cached>> oldest = CACHE.entrySet().iterator();
		while ((CACHE.size() > MAX_TEXTURES || cachedPixels > MAX_PIXELS) && oldest.hasNext()) {
			Cached old = oldest.next().getValue();
			if (old == cached || now - old.used < IN_USE_NANOS) break;
			oldest.remove();
			cachedPixels -= old.pixels;
			Minecraft.getInstance().getTextureManager().release(old.id);
		}
		return cached;
	}

	/** Signed distance from a point (relative to the centre) to a rounded rectangle's edge; negative inside. */
	private static float distance(float x, float y, float hw, float hh, float r) {
		float qx = Math.abs(x) - (hw - r), qy = Math.abs(y) - (hh - r);
		float outside = (float) Math.sqrt(Math.max(qx, 0) * Math.max(qx, 0) + Math.max(qy, 0) * Math.max(qy, 0));
		return outside + Math.min(Math.max(qx, qy), 0) - r;
	}
}
