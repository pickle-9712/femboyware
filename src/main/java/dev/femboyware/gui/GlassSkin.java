package dev.femboyware.gui;

import com.mojang.blaze3d.platform.NativeImage;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.core.ClientAsset;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.player.PlayerModelType;
import net.minecraft.world.entity.player.PlayerSkin;

/**
 * Your skin turned to glass, for the main menu's 3D model when Glass Players is on, made to look
 * like glass players in game: see-through (the back of each part hidden, so it never looks like a
 * wireframe) with a light frosted wash of the glass colour and your skin's shading, your skin's
 * features (hat and jacket flattened on) as thin bright lines, and a bright rim round each part.
 * It's 4x a normal skin's size so the lines stay thin.
 */
public final class GlassSkin {
	private static final int SCALE = 4;
	private static final Identifier ID = Identifier.fromNamespaceAndPath("femboyware", "glass_skin");

	private static int madeColor;
	private static PlayerModelType madeModel;
	private static Identifier madeFrom;
	private static boolean madeWithSkin;
	private static long lastTry;
	private static PlayerSkin skin;

	private GlassSkin() {
	}

	/** Whether {@code texture} is the glass skin (drawn with its back faces hidden). */
	public static boolean isGlass(Identifier texture) {
		return ID.equals(texture);
	}

	/** {@code source} as glass in {@code color}. */
	static PlayerSkin get(int color, PlayerSkin source) {
		color |= 0xFF000000;
		PlayerModelType model = source.model();
		Identifier from = source.body().texturePath();
		boolean same = skin != null && color == madeColor && model == madeModel && from.equals(madeFrom);
		// Your skin may still be downloading: try reading it again now and then until it's there
		if (same && (madeWithSkin || System.currentTimeMillis() - lastTry < 1000)) return skin;
		lastTry = System.currentTimeMillis();
		NativeImage src = read(from);
		if (same && src == null) return skin;
		boolean slim = model == PlayerModelType.SLIM;
		NativeImage image = new NativeImage(64 * SCALE, 64 * SCALE, true);
		// Inner layer: frosted see-through glass with a rim
		// Each part with its hat or jacket layer flattened onto it, so those show on the body itself
		box(image, src, color, 0, 0, 32, 0, 8, 8, 8);
		box(image, src, color, 16, 16, 16, 32, 8, 12, 4);
		box(image, src, color, 40, 16, 40, 32, slim ? 3 : 4, 12, 4);
		box(image, src, color, 32, 48, 48, 48, slim ? 3 : 4, 12, 4);
		box(image, src, color, 0, 16, 0, 32, 4, 12, 4);
		box(image, src, color, 16, 48, 0, 48, 4, 12, 4);
		if (src != null) {
			src.close();
		}
		Minecraft minecraft = Minecraft.getInstance();
		minecraft.getTextureManager().release(ID);
		DynamicTexture texture = new DynamicTexture(() -> "femboyware glass skin", image);
		minecraft.getTextureManager().register(ID, texture);
		texture.upload();
		ClientAsset.ResourceTexture body = new ClientAsset.ResourceTexture(ID, ID);
		skin = PlayerSkin.insecure(body, null, null, model);
		madeColor = color;
		madeModel = model;
		madeFrom = from;
		madeWithSkin = src != null;
		return skin;
	}

	/** The skin's picture: a downloaded skin from the game's skin cache, or a built-in one from the resources. */
	private static NativeImage read(Identifier id) {
		try {
			NativeImage image = null;
			String path = id.getPath();
			if (path.startsWith("skins/")) {
				String hash = path.substring(path.lastIndexOf('/') + 1);
				Path file = assetsDir().resolve("skins").resolve(hash.length() > 2 ? hash.substring(0, 2) : "xx").resolve(hash);
				if (Files.isRegularFile(file)) {
					try (InputStream in = Files.newInputStream(file)) {
						image = NativeImage.read(in);
					}
				}
			} else {
				var resource = Minecraft.getInstance().getResourceManager().getResource(id);
				if (resource.isPresent()) {
					try (InputStream in = resource.get().open()) {
						image = NativeImage.read(in);
					}
				}
			}
			if (image != null && (image.getWidth() != 64 || image.getHeight() != 64)) {
				// Old 64x32 skins and odd sizes: plain glass
				image.close();
				return null;
			}
			return image;
		} catch (Exception e) {
			return null;
		}
	}

	private static Path assetsDir() {
		String[] args = net.fabricmc.loader.api.FabricLoader.getInstance().getLaunchArguments(false);
		for (int i = 0; i + 1 < args.length; i++) if (args[i].equals("--assetsDir")) return Path.of(args[i + 1]);
		return net.fabricmc.loader.api.FabricLoader.getInstance().getGameDir().resolve("assets");
	}

	/** One part's six faces, laid out like a skin's box at {@code u, v} (in normal skin pixels). */
	/** One part's six faces, laid out like a skin's box at {@code u, v}, its outer layer at {@code ou, ov} (in normal skin pixels). */
	private static void box(NativeImage image, NativeImage src, int color, int u, int v, int ou, int ov, int w, int h, int d) {
		int dx = ou - u, dy = ov - v;
		face(image, src, color, u + d, v, w, d, 1.15f, dx, dy);
		face(image, src, color, u + d + w, v, w, d, 0.7f, dx, dy);
		face(image, src, color, u, v + d, d, h, 0.85f, dx, dy);
		face(image, src, color, u + d, v + d, w, h, 1f, dx, dy);
		face(image, src, color, u + d + w, v + d, d, h, 0.85f, dx, dy);
		face(image, src, color, u + d + w + d, v + d, w, h, 0.8f, dx, dy);
	}

	private static void face(NativeImage image, NativeImage src, int color, int x, int y, int w, int h, float light, int dx, int dy) {
		int x0 = x * SCALE, y0 = y * SCALE, fw = w * SCALE, fh = h * SCALE;
		// Frosted glass: a light wash of the glass colour you can see through, like glass players in game
		int frost = mix(color, 0xFFFFFFFF, 0.55f);
		for (int py = 0; py < fh; py++) {
			for (int px = 0; px < fw; px++) {
				int sx = px / SCALE, sy = py / SCALE, subX = px % SCALE, subY = py % SCALE;
				int pixel = at(src, x, y, dx, dy, sx, sy);
				// Your skin's shading faintly under the glass, and a soft diagonal shine
				float shine = Math.max(0, 1 - Math.abs((px / (float) fw) - (py / (float) fh) * 0.6f - 0.25f) * 5);
				int out = scale(frost, light * (0.78f + 0.3f * luma(pixel)));
				int a = Math.round(0x58 + 0x30 * shine);
				// Your skin's features as thin bright lines where its colours change, like the glass shader draws them
				boolean line = (subX == SCALE - 1 && sx + 1 < w && differs(pixel, at(src, x, y, dx, dy, sx + 1, sy)))
					|| (subY == SCALE - 1 && sy + 1 < h && differs(pixel, at(src, x, y, dx, dy, sx, sy + 1)));
				if (line) {
					out = 0xFFFFFFFF;
					a = 0xD8;
				}
				// A bright glassy rim along each edge, fading inwards
				int edge = Math.min(Math.min(px, fw - 1 - px), Math.min(py, fh - 1 - py));
				if (edge == 0) {
					out = mix(color, 0xFFFFFFFF, 0.75f);
					a = 0xD0;
				} else if (edge == 1) {
					out = mix(color, 0xFFFFFFFF, 0.6f);
					a = Math.max(a, 0x80);
				}
				if (a > 0) image.setPixel(x0 + px, y0 + py, (out & 0x00FFFFFF) | a << 24);
			}
		}
	}

	/** The skin's pixel at {@code sx, sy} in a face, with its hat or jacket pixel on top where there is one. */
	private static int at(NativeImage src, int x, int y, int dx, int dy, int sx, int sy) {
		if (src == null) return 0xFF808080;
		int over = src.getPixel(x + dx + sx, y + dy + sy);
		if ((over >>> 24) >= 128) return over | 0xFF000000;
		return src.getPixel(x + sx, y + sy) | 0xFF000000;
	}

	/**
	 * A strong change in brightness between two solid pixels, the same kind of edge the in-game shader
	 * picks out; a hat or jacket pixel next to an empty one isn't, or its box would show as wires.
	 */
	private static boolean differs(int a, int b) {
		if ((a >>> 24) == 0 || (b >>> 24) == 0) return false;
		return Math.abs(luma(a) - luma(b)) > 0.2f;
	}

	private static float luma(int c) {
		return (0.299f * ((c >> 16) & 255) + 0.587f * ((c >> 8) & 255) + 0.114f * (c & 255)) / 255f;
	}

	private static int scale(int c, float f) {
		int r = Math.min(255, Math.round(((c >> 16) & 255) * f));
		int g = Math.min(255, Math.round(((c >> 8) & 255) * f));
		int b = Math.min(255, Math.round((c & 255) * f));
		return 0xFF000000 | r << 16 | g << 8 | b;
	}

	private static int mix(int a, int b, float t) {
		int r = Math.round(((a >> 16) & 255) * (1 - t) + ((b >> 16) & 255) * t);
		int g = Math.round(((a >> 8) & 255) * (1 - t) + ((b >> 8) & 255) * t);
		int bl = Math.round((a & 255) * (1 - t) + (b & 255) * t);
		return 0xFF000000 | r << 16 | g << 8 | bl;
	}
}
