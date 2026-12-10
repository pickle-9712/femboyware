package dev.femboyware.module.themes;

import dev.femboyware.module.effects.AstralArmorModule;
import dev.femboyware.module.effects.AstralItemsModule;
import dev.femboyware.module.effects.AstralSkyModule;
import dev.femboyware.module.effects.FogModule;
import dev.femboyware.module.render.PinkSkyModule;
import dev.femboyware.module.theme.WallpaperModule;
import dev.femboyware.setting.BoolSetting;
import net.minecraft.sounds.SoundEvents;

/**
 * Astral: the world turned to space. Every solid block is twinkling nebula (deep void for stone,
 * purple, blue and rose for the rest, by their colour), the sky is the Astral void, players' armour
 * and what they hold go void too, and everything takes a violet tint with a purple haze in the
 * distance. Its void follows Astral Armor's style and colours.
 */
public class AstralThemeModule extends ThemeModule {
	private final BoolSetting blocks = add(new BoolSetting("Astral Blocks", "Every solid block in twinkling nebula", true));
	private final BoolSetting sky = add(new BoolSetting("Astral Sky", "The sky as the Astral void", true));
	private final BoolSetting armor = add(new BoolSetting("Astral Armor", "Players' armour goes void", true));
	private final BoolSetting items = add(new BoolSetting("Astral Items", "Held and dropped items go void", true));
	private final BoolSetting haze = add(new BoolSetting("Haze", "A purple haze in the distance", true));

	public AstralThemeModule() {
		super("Astral", "The world as space: nebula blocks, an Astral sky, void armour and items, and a violet tint");
	}

	@Override
	protected void build(Preset preset) {
		if (sky.get()) preset.on(AstralSkyModule.class);
		if (armor.get()) preset.on(AstralArmorModule.class);
		if (items.get()) preset.on(AstralItemsModule.class);
		preset.on(PinkSkyModule.class).set("Color", 0xFF8A4BFF).set("Strength", tinted(0.7))
			.set("Everything", true).set("Everything Strength", tinted(0.25))
			.set("Sky", true).set("Fog", true).set("Clouds", true).set("Sunset", true).set("Water Fog", true)
			.set("World Tint", true).set("World Strength", tinted(0.3));
		if (haze.get()) preset.on(FogModule.class).set("Color", 0xFF3A1F6E).set("Start", 14).set("End", 120).set("Density", 0.45).set("Height", 40).set("Darker At Night", true);
		if (menu.get()) preset.on(WallpaperModule.class).set("Preset", WallpaperModule.Preset.MIDNIGHT);
	}

	@Override
	protected ThemeBlocks.Look blocks() {
		return blocks.get() ? ThemeBlocks.Look.ASTRAL : ThemeBlocks.Look.NONE;
	}

	@Override
	protected Tint grass() {
		return new Tint(0xFF5A2AA8, 0.85f);
	}

	@Override
	protected Tint foliage() {
		return new Tint(0xFF8A4BFF, 0.8f);
	}

	@Override
	protected Tint water() {
		return new Tint(0xFFB45AFF, 0.75f);
	}

	@Override
	protected void sounds(ThemeSounds sounds) {
		// The hum of space, and now and then a crystal chiming somewhere near
		sounds.loop(SoundEvents.BEACON_AMBIENT, 0.08f, 0.5f);
		if (sounds.every(9)) sounds.around(SoundEvents.AMETHYST_BLOCK_CHIME, 0.35f, 0.6f + sounds.random().nextFloat() * 0.6f, 8);
	}
}
