package dev.femboyware.gui;

import com.mojang.blaze3d.platform.NativeImage;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.core.ClientAsset;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.player.PlayerModelType;
import net.minecraft.world.entity.player.PlayerSkin;

/**
 * A made-up skin that draws the player model as blue glass, for the main menu's 3D model when Glass
 * Players is on: each part a blue wash, lighter at the top, with bright cyan-white edges, and the
 * outer layer (hat, jacket) left empty. It's 4x a normal skin's size so the edges stay thin.
 */
final class GlassSkin {
	private static final int SCALE = 4;
	private static final Identifier ID = Identifier.fromNamespaceAndPath("femboyware", "glass_skin");

	private static int madeColor;
	private static PlayerModelType madeModel;
	private static PlayerSkin skin;

	private GlassSkin() {
	}

	/** The glass skin in {@code color}, with the same arms (wide or slim) as {@code model}. */
	static PlayerSkin get(int color, PlayerModelType model) {
		color |= 0xFF000000;
		if (skin != null && color == madeColor && model == madeModel) return skin;
		boolean slim = model == PlayerModelType.SLIM;
		NativeImage image = new NativeImage(64 * SCALE, 64 * SCALE, true);
		box(image, color, 0, 0, 8, 8, 8);
		box(image, color, 16, 16, 8, 12, 4);
		box(image, color, 40, 16, slim ? 3 : 4, 12, 4);
		box(image, color, 32, 48, slim ? 3 : 4, 12, 4);
		box(image, color, 0, 16, 4, 12, 4);
		box(image, color, 16, 48, 4, 12, 4);
		Minecraft minecraft = Minecraft.getInstance();
		minecraft.getTextureManager().release(ID);
		DynamicTexture texture = new DynamicTexture(() -> "femboyware glass skin", image);
		minecraft.getTextureManager().register(ID, texture);
		texture.upload();
		ClientAsset.ResourceTexture body = new ClientAsset.ResourceTexture(ID, ID);
		skin = PlayerSkin.insecure(body, null, null, model);
		madeColor = color;
		madeModel = model;
		return skin;
	}

	/** One part's six faces, laid out like a skin's box at {@code u, v} (in normal skin pixels). */
	private static void box(NativeImage image, int color, int u, int v, int w, int h, int d) {
		face(image, color, u + d, v, w, d, 1.15f);
		face(image, color, u + d + w, v, w, d, 0.7f);
		face(image, color, u, v + d, d, h, 0.85f);
		face(image, color, u + d, v + d, w, h, 1f);
		face(image, color, u + d + w, v + d, d, h, 0.85f);
		face(image, color, u + d + w + d, v + d, w, h, 0.8f);
	}

	private static void face(NativeImage image, int color, int x, int y, int w, int h, float light) {
		int x0 = x * SCALE, y0 = y * SCALE, fw = w * SCALE, fh = h * SCALE;
		for (int py = 0; py < fh; py++) {
			float down = fh <= 1 ? 0 : py / (float) (fh - 1);
			for (int px = 0; px < fw; px++) {
				int edge = Math.min(Math.min(px, fw - 1 - px), Math.min(py, fh - 1 - py));
				float shade = light * (1.05f - 0.35f * down);
				int body = scale(color, shade);
				int out;
				if (edge == 0) out = mix(body, 0xFFE8FBFF, 0.85f);
				else if (edge == 1) out = mix(body, 0xFFBFEFFF, 0.45f);
				else if (edge == 2) out = mix(body, 0xFF9FDFFF, 0.15f);
				else out = (body & 0x00FFFFFF) | 0xD8000000;
				image.setPixel(x0 + px, y0 + py, out);
			}
		}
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
