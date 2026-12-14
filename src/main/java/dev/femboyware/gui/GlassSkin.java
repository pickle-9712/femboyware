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
 * like glass players in game: see-through with a light frosted wash of the glass colour, your skin's
 * features (face, hair, clothes, hat and jacket) as thin bright lines, and a dark rim with a bright
 * one inside it round each part. It's 4x a normal skin's size so the lines stay thin.
 */
final class GlassSkin {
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
		box(image, src, color, 0, 0, 8, 8, 8, true);
		box(image, src, color, 16, 16, 8, 12, 4, true);
		box(image, src, color, 40, 16, slim ? 3 : 4, 12, 4, true);
		box(image, src, color, 32, 48, slim ? 3 : 4, 12, 4, true);
		box(image, src, color, 0, 16, 4, 12, 4, true);
		box(image, src, color, 16, 48, 4, 12, 4, true);
		// Outer layer (hat, jacket): only its lines, so it never shows as ghost blocks
		if (src != null) {
			box(image, src, color, 32, 0, 8, 8, 8, false);
			box(image, src, color, 16, 32, 8, 12, 4, false);
			box(image, src, color, 40, 32, slim ? 3 : 4, 12, 4, false);
			box(image, src, color, 48, 48, slim ? 3 : 4, 12, 4, false);
			box(image, src, color, 0, 32, 4, 12, 4, false);
			box(image, src, color, 0, 48, 4, 12, 4, false);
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
	private static void box(NativeImage image, NativeImage src, int color, int u, int v, int w, int h, int d, boolean inner) {
		face(image, src, color, u + d, v, w, d, 1.15f, inner);
		face(image, src, color, u + d + w, v, w, d, 0.7f, inner);
		face(image, src, color, u, v + d, d, h, 0.85f, inner);
		face(image, src, color, u + d, v + d, w, h, 1f, inner);
		face(image, src, color, u + d + w, v + d, d, h, 0.85f, inner);
		face(image, src, color, u + d + w + d, v + d, w, h, 0.8f, inner);
	}

	private static void face(NativeImage image, NativeImage src, int color, int x, int y, int w, int h, float light, boolean inner) {
		int x0 = x * SCALE, y0 = y * SCALE, fw = w * SCALE, fh = h * SCALE;
		// Frosted glass: a light wash of the glass colour you can see through, like glass players in game
		int frost = mix(color, 0xFFFFFFFF, 0.55f);
		for (int py = 0; py < fh; py++) {
			for (int px = 0; px < fw; px++) {
				int sx = px / SCALE, sy = py / SCALE, subX = px % SCALE, subY = py % SCALE;
				int pixel = at(src, x, y, w, h, sx, sy, inner);
				int out = 0, a = 0;
				if (inner) {
					float shine = Math.max(0, 1 - Math.abs((px / (float) fw) - (py / (float) fh) * 0.6f - 0.25f) * 5);
					out = scale(frost, light);
					a = Math.round(0x5A + 0x30 * shine);
				}
				// Your skin's features as thin bright lines where its colours change, like the glass shader draws them
				boolean line = (subX == SCALE - 1 && sx + 1 < w && differs(pixel, at(src, x, y, w, h, sx + 1, sy, inner)))
					|| (subY == SCALE - 1 && sy + 1 < h && differs(pixel, at(src, x, y, w, h, sx, sy + 1, inner)));
				if (line) {
					out = 0xFFFFFFFF;
					a = 0xD8;
				}
				if (inner) {
					// The rim: a dark line on the outside with a bright one just inside it
					int edge = Math.min(Math.min(px, fw - 1 - px), Math.min(py, fh - 1 - py));
					if (edge == 0) {
						out = 0xFF2A2D33;
						a = 0xE6;
					} else if (edge == 1) {
						out = 0xFFF4FAFF;
						a = 0xD0;
					}
				}
				if (a > 0) image.setPixel(x0 + px, y0 + py, (out & 0x00FFFFFF) | a << 24);
			}
		}
	}

	/** The skin's pixel at {@code sx, sy} in a face; see-through outer-layer pixels count as none. */
	private static int at(NativeImage src, int x, int y, int w, int h, int sx, int sy, boolean inner) {
		if (src == null) return inner ? 0xFF808080 : 0;
		int pixel = src.getPixel(x + sx, y + sy);
		if (inner) return pixel | 0xFF000000;
		return (pixel >>> 24) < 16 ? 0 : pixel | 0xFF000000;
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
