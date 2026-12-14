package dev.femboyware.module.hud;

import com.mojang.blaze3d.platform.NativeImage;
import dev.femboyware.FemboyWare;
import dev.femboyware.setting.NumberSetting;
import dev.femboyware.setting.StringSetting;
import java.io.ByteArrayOutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.CompletableFuture;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.resources.Identifier;

/**
 * A picture from your computer on the HUD: Choose Picture opens a file picker (PNG, JPG, GIF's
 * first frame or BMP), then drag it where you want it in the ClickGUI and drag its corner to size
 * it. It keeps its shape; Opacity fades it. There are a few of these, for more than one picture.
 */
public class ImageModule extends HudElement {
	private final StringSetting file = add(new StringSetting("File", "The picture's full path, or a file in .minecraft/femboyware/images", ""));
	private final dev.femboyware.setting.ButtonSetting choose = add(new dev.femboyware.setting.ButtonSetting("Choose Picture", "Pick a picture from your computer",
		() -> dev.femboyware.util.FilePicker.pick("Choose a picture for the HUD", "Pictures", dev.femboyware.util.FilePicker.PICTURES, path -> {
			file.set(path.toString());
			if (!isEnabled()) setEnabled(true);
			FemboyWare.getConfig().save();
		})));
	private final NumberSetting size = add(new NumberSetting("Size", "How wide it is (it keeps its shape); or drag its corner in the ClickGUI", 96, 8, 640, 1));
	private final NumberSetting opacity = add(new NumberSetting("Opacity", "How see-through it is, 1 is solid", 1, 0.05, 1, 0.05));

	private Identifier texture;
	private int texWidth, texHeight;
	private String loadedFor;
	private int generation;
	private final String id;

	public ImageModule(String name, String id, double defaultX, double defaultY) {
		super(name, "A picture from your computer on the HUD", defaultX, defaultY, false);
		this.id = id;
	}

	@Override
	public String getInfo() {
		String name = file.get();
		if (name.isEmpty()) return null;
		return Path.of(name).getFileName().toString();
	}

	public static Path folder() {
		return net.fabricmc.loader.api.FabricLoader.getInstance().getGameDir().resolve("femboyware").resolve("images");
	}

	@Override
	public boolean resizable() {
		return true;
	}

	@Override
	public void resizeTo(int width, int height, int screenWidth, int screenHeight) {
		// Whichever way the corner was dragged further, keeping the picture's shape
		float aspect = aspect();
		int byHeight = Math.round(height / aspect);
		size.set((double) Math.clamp(Math.max(width, byHeight), 8, 640));
	}

	/** Height over width; square until the picture has loaded. */
	private float aspect() {
		return texWidth > 0 && texHeight > 0 ? texHeight / (float) texWidth : 1;
	}

	@Override
	public int width(boolean editing) {
		return size.getInt();
	}

	@Override
	public int height(boolean editing) {
		return Math.max(1, Math.round(size.getInt() * aspect()));
	}

	@Override
	protected void draw(GuiGraphics context, int left, int top, boolean editing) {
		ensureTexture();
		int w = width(editing), h = height(editing);
		if (texture == null) {
			// Nothing chosen yet (or it couldn't be read): a placeholder while placing it
			if (editing) {
				context.fill(left, top, left + w, top + h, 0x40FFFFFF);
				String text = file.get().isEmpty() ? "Choose Picture" : "Can't read it";
				context.drawString(mc.font, text, left + (w - mc.font.width(text)) / 2, top + (h - 8) / 2, 0xFFFFFFFF, true);
			}
			return;
		}
		int alpha = Math.round(opacity.getFloat() * 255);
		context.blit(RenderPipelines.GUI_TEXTURED, texture, left, top, 0, 0, w, h, texWidth, texHeight, texWidth, texHeight, (alpha << 24) | 0xFFFFFF);
	}

	@Override
	protected void onDisable() {
		if (texture != null) mc.getTextureManager().release(texture);
		texture = null;
		loadedFor = null;
	}

	private void ensureTexture() {
		String name = file.get();
		if (name.equals(loadedFor)) return;
		loadedFor = name;
		int gen = ++generation;
		if (name.isEmpty()) {
			if (texture != null) mc.getTextureManager().release(texture);
			texture = null;
			return;
		}
		CompletableFuture.supplyAsync(() -> {
			try {
				return read(name);
			} catch (Exception e) {
				FemboyWare.LOGGER.warn("{}: couldn't load {} ({})", getName(), name, e.getMessage());
				return null;
			}
		}).thenAccept(image -> mc.execute(() -> {
			if (image == null) {
				if (gen == generation && texture != null) {
					mc.getTextureManager().release(texture);
					texture = null;
				}
				return;
			}
			if (gen != generation) {
				image.close();
				return;
			}
			Identifier location = Identifier.fromNamespaceAndPath("femboyware", "hud_image/" + id + "_" + gen);
			DynamicTexture tex = new DynamicTexture(() -> "femboyware hud image", image);
			mc.getTextureManager().register(location, tex);
			tex.upload();
			if (texture != null) mc.getTextureManager().release(texture);
			texture = location;
			texWidth = image.getWidth();
			texHeight = image.getHeight();
		}));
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
