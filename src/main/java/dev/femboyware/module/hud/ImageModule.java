package dev.femboyware.module.hud;

import com.mojang.blaze3d.platform.NativeImage;
import dev.femboyware.FemboyWare;
import dev.femboyware.setting.ButtonSetting;
import dev.femboyware.setting.NumberSetting;
import dev.femboyware.setting.StringSetting;
import java.io.ByteArrayOutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.resources.Identifier;

/**
 * Pictures from your computer on the HUD, as many as you like: Add Picture opens a file picker
 * (PNG, JPG, GIF's first frame or BMP). In the HUD editor each picture moves on its own, its corner
 * resizes it (it keeps its shape), and a right-click takes it off.
 */
public class ImageModule extends HudElement {
	private final List<Picture> pictures = new ArrayList<>();
	/** Each picture on a line: file|x|y|size. */
	private final StringSetting data = add(new StringSetting("Pictures", "Your pictures, one a line: file|x|y|size", "")).visibleWhen(() -> false);
	private final ButtonSetting addPicture = add(new ButtonSetting("Add Picture", "Pick a picture from your computer to put on the HUD; add as many as you like",
		() -> dev.femboyware.util.FilePicker.pick("Choose a picture for the HUD", "Pictures", dev.femboyware.util.FilePicker.PICTURES, path -> {
			sync();
			// Each new one a little down and right of the last, so they don't all land on top of each other
			double offset = (pictures.size() % 6) * 4;
			pictures.add(new Picture(path.toString(), 40 + offset, 35 + offset, 96));
			save();
			if (!isEnabled()) setEnabled(true);
			FemboyWare.getConfig().save();
		})));
	private final ButtonSetting removeLast = add(new ButtonSetting("Remove Last", "Takes off the picture added last (or right-click any picture in the HUD editor)", () -> {
		sync();
		if (!pictures.isEmpty()) pictures.remove(pictures.size() - 1).release();
		save();
	}));
	private final ButtonSetting removeAll = add(new ButtonSetting("Remove All", "Takes every picture off", () -> {
		sync();
		for (Picture p : pictures) p.release();
		pictures.clear();
		save();
	}));
	private final NumberSetting opacity = add(new NumberSetting("Opacity", "How see-through they are, 1 is solid", 1, 0.05, 1, 0.05));
	// From when each Image element held one picture; moved into the list once
	private final StringSetting legacyFile = add(new StringSetting("File", "Old single picture", "")).visibleWhen(() -> false);
	private final NumberSetting legacySize = add(new NumberSetting("Size", "Old single picture's width", 96, 8, 640, 1)).visibleWhen(() -> false);

	/** The data last read into or written from {@link #pictures}. */
	private String parsed;
	private static int textures;

	public ImageModule() {
		super("Image", "Pictures from your computer on the HUD, as many as you like", 50, 50, false);
		hidePosition();
	}

	@Override
	public String getInfo() {
		sync();
		return pictures.isEmpty() ? null : pictures.size() == 1 ? "1 picture" : pictures.size() + " pictures";
	}

	public static Path folder() {
		return net.fabricmc.loader.api.FabricLoader.getInstance().getGameDir().resolve("femboyware").resolve("images");
	}

	@Override
	public List<HudElement> parts() {
		sync();
		return new ArrayList<>(pictures);
	}

	/** Reads the list again when the saved data changed underneath it (a config load). */
	private void sync() {
		String now = data.get();
		if (!now.equals(parsed)) {
			for (Picture p : pictures) p.release();
			pictures.clear();
			for (String line : now.split("\n")) {
				String[] f = line.split("\\|");
				if (f.length < 4 || f[0].isBlank()) continue;
				try {
					pictures.add(new Picture(f[0], Double.parseDouble(f[1]), Double.parseDouble(f[2]), Integer.parseInt(f[3].trim())));
				} catch (NumberFormatException ignored) {
				}
			}
			parsed = now;
		}
		if (!legacyFile.get().isEmpty()) {
			pictures.add(new Picture(legacyFile.get(), xPercent(), yPercent(), legacySize.getInt()));
			legacyFile.set("");
			save();
		}
	}

	private void save() {
		StringBuilder out = new StringBuilder();
		for (Picture p : pictures) out.append(p.file).append('|').append(p.xPercent()).append('|').append(p.yPercent()).append('|').append(p.size).append('\n');
		data.set(out.toString());
		parsed = data.get();
	}

	@Override
	public int width(boolean editing) {
		sync();
		return pictures.isEmpty() ? 0 : 1;
	}

	@Override
	public int height(boolean editing) {
		return 1;
	}

	@Override
	protected void draw(GuiGraphics context, int left, int top, boolean editing) {
		for (Picture p : pictures) p.draw(context, p.left(context.guiWidth(), editing), p.top(context.guiHeight(), editing), editing);
	}

	@Override
	protected void onDisable() {
		for (Picture p : pictures) p.release();
	}

	/** One picture: its own place and width, moved and sized in the HUD editor. */
	private final class Picture extends HudElement {
		final String file;
		int size;
		private Identifier texture;
		private int texWidth, texHeight;
		private boolean loading, failed;

		Picture(String file, double x, double y, int size) {
			super(nameOf(file), "A picture on the HUD", x, y, false);
			this.file = file;
			this.size = Math.clamp(size, 8, 640);
		}

		@Override
		public boolean resizable() {
			return true;
		}

		@Override
		public void resizeTo(int width, int height, int screenWidth, int screenHeight) {
			// Whichever way the corner was dragged further, keeping the picture's shape
			size = Math.clamp(Math.max(width, Math.round(height / aspect())), 8, 640);
			save();
		}

		@Override
		public void moveTo(int left, int top, int screenWidth, int screenHeight) {
			super.moveTo(left, top, screenWidth, screenHeight);
			save();
		}

		@Override
		public boolean editorRightClick() {
			pictures.remove(this);
			release();
			save();
			return true;
		}

		/** Height over width; square until the picture has loaded. */
		private float aspect() {
			return texWidth > 0 && texHeight > 0 ? texHeight / (float) texWidth : 1;
		}

		@Override
		public int width(boolean editing) {
			return size;
		}

		@Override
		public int height(boolean editing) {
			return Math.max(1, Math.round(size * aspect()));
		}

		@Override
		protected void draw(GuiGraphics context, int left, int top, boolean editing) {
			load();
			int w = width(editing), h = height(editing);
			if (texture == null) {
				// Still loading, or it couldn't be read: a placeholder while placing it
				if (editing) {
					context.fill(left, top, left + w, top + h, 0x40FFFFFF);
					String text = failed ? "Can't read it" : "Loading...";
					context.drawString(mc.font, text, left + (w - mc.font.width(text)) / 2, top + (h - 8) / 2, 0xFFFFFFFF, true);
				}
				return;
			}
			int alpha = Math.round(opacity.getFloat() * 255);
			context.blit(RenderPipelines.GUI_TEXTURED, texture, left, top, 0, 0, w, h, texWidth, texHeight, texWidth, texHeight, (alpha << 24) | 0xFFFFFF);
		}

		private void load() {
			if (texture != null || loading || failed) return;
			loading = true;
			CompletableFuture.supplyAsync(() -> {
				try {
					return read(file);
				} catch (Exception e) {
					FemboyWare.LOGGER.warn("Image: couldn't load {} ({})", file, e.getMessage());
					return null;
				}
			}).thenAccept(image -> mc.execute(() -> {
				loading = false;
				if (image == null) {
					failed = true;
					return;
				}
				if (!pictures.contains(this) || !ImageModule.this.isEnabled()) {
					image.close();
					return;
				}
				Identifier location = Identifier.fromNamespaceAndPath("femboyware", "hud_image/" + ++textures);
				DynamicTexture tex = new DynamicTexture(() -> "femboyware hud image", image);
				mc.getTextureManager().register(location, tex);
				tex.upload();
				texture = location;
				texWidth = image.getWidth();
				texHeight = image.getHeight();
			}));
		}

		void release() {
			if (texture != null) mc.getTextureManager().release(texture);
			texture = null;
			failed = false;
		}
	}

	private static String nameOf(String file) {
		try {
			return Path.of(file).getFileName().toString();
		} catch (Exception e) {
			return file;
		}
	}

	private static NativeImage read(String name) throws Exception {
		Path dir = folder();
		Files.createDirectories(dir);
		Path path = Path.of(name);
		if (!path.isAbsolute()) path = dir.resolve(name);
		if (!Files.exists(path)) throw new java.io.FileNotFoundException("no such file");
		// Through ImageIO so JPGs, GIFs and BMPs work too, then handed over as a PNG
		java.awt.image.BufferedImage picture = javax.imageio.ImageIO.read(path.toFile());
		if (picture == null) throw new java.io.IOException("not a picture");
		ByteArrayOutputStream png = new ByteArrayOutputStream();
		javax.imageio.ImageIO.write(picture, "png", png);
		return NativeImage.read(png.toByteArray());
	}
}
