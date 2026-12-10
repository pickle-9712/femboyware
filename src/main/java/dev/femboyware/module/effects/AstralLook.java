package dev.femboyware.module.effects;

import dev.femboyware.setting.BoolSetting;
import dev.femboyware.setting.ColorSetting;
import dev.femboyware.setting.EnumSetting;
import dev.femboyware.setting.NumberSetting;
import dev.femboyware.setting.Setting;
import dev.femboyware.util.VoidRender;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.client.renderer.rendertype.TextureTransform;
import net.minecraft.resources.Identifier;
import org.joml.Matrix4f;

import java.awt.Color;
import java.util.function.Consumer;

/**
 * One Astral void's look: its style, colours, stars, size, speed and brightness. Astral Armor,
 * Astral Items and Astral Sky each have their own, set in their own settings, so your armour can be
 * radioactive green while the sky stays purple.
 */
public final class AstralLook {
	public enum Style { VOID, PORTAL, GALAXY, NEON, DIGITAL, SOLID }

	private final Consumer<Setting<?>> adder;
	public final EnumSetting<Style> style;
	private final ColorSetting color;
	private final ColorSetting second;
	private final BoolSetting rainbow;
	private final NumberSetting rainbowSpeed;
	private final NumberSetting detail;
	private final ColorSetting detailColor;
	private final NumberSetting stars;
	private final NumberSetting scale;
	private final NumberSetting speed;
	private final NumberSetting brightness;
	private final TextureTransform transform;
	private final boolean sky;

	/**
	 * Adds the look's settings to a module (through {@code adder}) in their usual order. {@code id}
	 * tells its render types apart from the other looks'. A {@code sky} look has no features of its own
	 * to glow through, and its pattern is placed by the texture coordinates it's drawn with, so it stays
	 * put in the sky; any other is fixed to the screen.
	 */
	public AstralLook(String id, Consumer<Setting<?>> adder, int mainColor, int secondColor, boolean sky) {
		this.adder = adder;
		this.sky = sky;
		boolean details = !sky;
		style = add(new EnumSetting<>("Style", "Void: deep space. Portal: end portal layers. Galaxy: a spiral galaxy. Neon: black with glowing lines. Digital: falling code. Solid: flat colour", Style.VOID));
		color = add(new ColorSetting("Color", "The void's main colour", mainColor));
		second = add(new ColorSetting("Second Color", "The colour it swirls into", secondColor));
		rainbow = add(new BoolSetting("Rainbow", "Cycle the colours round the rainbow", false));
		rainbowSpeed = add(new NumberSetting("Rainbow Speed", "How fast the colours cycle", 0.3, 0.05, 2, 0.05)).visibleWhen(rainbow::get);
		detail = add(new NumberSetting("Detail", "How much of its own features glow through as lines", details ? 0.25 : 0, 0, 1, 0.05)).visibleWhen(() -> details);
		detailColor = add(new ColorSetting("Detail Color", "The colour of those lines", 0xFFD9C8FF)).visibleWhen(() -> details && detail.get() > 0);
		stars = add(new NumberSetting("Stars", "How many stars glint in it", 0.6, 0, 1, 0.05));
		scale = add(new NumberSetting("Scale", "How big the pattern is", 1, 0.3, 3, 0.05));
		speed = add(new NumberSetting("Speed", "How fast it moves", 1, 0, 4, 0.05));
		brightness = add(new NumberSetting("Brightness", "How bright the void is", 1, 0.2, 2, 0.05));
		transform = new TextureTransform("femboyware_void_" + id, this::params);
	}

	private <S extends Setting<?>> S add(S setting) {
		adder.accept(setting);
		return setting;
	}

	/** {@code texture}'s model drawn as this look's void. */
	public RenderType type(Identifier texture) {
		return VoidRender.type(texture, transform);
	}

	/**
	 * The shader's settings, packed into the texture matrix column by column:
	 * colour + style, second colour + speed, detail colour + detail, then stars, scale, brightness, time.
	 */
	private Matrix4f params() {
		int a = color.get(), b = second.get();
		float time = (float) (FxModule.time() % 3600.0);
		if (rainbow.get()) {
			float shift = (float) (FxModule.time() * rainbowSpeed.get() * 0.1);
			a = hueShift(a, shift);
			b = hueShift(b, shift);
		}
		int d = detailColor.get();
		return new Matrix4f(
			r(a), g(a), bl(a), style.get().ordinal(),
			r(b), g(b), bl(b), speed.getFloat(),
			// Detail below zero tells the shader it's the sky
			r(d), g(d), bl(d), sky ? -1 : detail.getFloat(),
			stars.getFloat(), scale.getFloat(), brightness.getFloat(), time);
	}

	private static int hueShift(int argb, float shift) {
		float[] hsb = Color.RGBtoHSB((argb >> 16) & 0xFF, (argb >> 8) & 0xFF, argb & 0xFF, null);
		return Color.HSBtoRGB(hsb[0] + shift, hsb[1], hsb[2]);
	}

	private static float r(int argb) {
		return ((argb >> 16) & 0xFF) / 255f;
	}

	private static float g(int argb) {
		return ((argb >> 8) & 0xFF) / 255f;
	}

	private static float bl(int argb) {
		return (argb & 0xFF) / 255f;
	}
}
