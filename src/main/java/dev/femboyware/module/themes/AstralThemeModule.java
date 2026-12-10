package dev.femboyware.module.themes;

import dev.femboyware.module.effects.AstralArmorModule;
import dev.femboyware.module.effects.AstralItemsModule;
import dev.femboyware.module.effects.AstralSkyModule;
import dev.femboyware.module.effects.FogModule;
import dev.femboyware.module.render.PinkSkyModule;
import dev.femboyware.module.theme.WallpaperModule;
import dev.femboyware.setting.BoolSetting;
import dev.femboyware.setting.ColorSetting;
import net.minecraft.sounds.SoundEvents;

/**
 * Astral: the world turned to space. Every solid block is twinkling nebula (deep void for stone,
 * purple or blue for the rest, by their colour), the sky is the Astral void, players' armour
 * and what they hold go void too, and everything takes a violet tint with a purple haze in the
 * distance. Every colour is its own setting here; Astral Sky, Armor and Items keep their own looks.
 */
public class AstralThemeModule extends ThemeModule {
	private final BoolSetting blocks = add(new BoolSetting("Astral Blocks", "Every solid block in twinkling nebula", true));
	private final BoolSetting sky = add(new BoolSetting("Astral Sky", "The sky as the Astral void", true));
	private final BoolSetting armor = add(new BoolSetting("Astral Armor", "Players' armour goes void", true));
	private final BoolSetting items = add(new BoolSetting("Astral Items", "Held and dropped items go void", true));
	private final BoolSetting haze = add(new BoolSetting("Haze", "A purple haze in the distance", true));
	private final ColorSetting voidColor = add(new ColorSetting("Void Color", "Stone, dirt and other grey and black blocks", 0xFF8C5AFF)).visibleWhen(blocks::get);
	private final ColorSetting nebulaColor = add(new ColorSetting("Nebula Color", "Wood, sand, grass and other warm or green blocks", 0xFFDC64FF)).visibleWhen(blocks::get);
	private final ColorSetting cosmicColor = add(new ColorSetting("Cosmic Color", "Blue, purple and pink blocks", 0xFF4696FF)).visibleWhen(blocks::get);
	private final ColorSetting tintColor = add(new ColorSetting("Tint Color", "The colour the whole world and sky are tinted", 0xFF8A4BFF));
	private final ColorSetting hazeColor = add(new ColorSetting("Haze Color", "The haze in the distance", 0xFF3A1F6E)).visibleWhen(haze::get);
	private final ColorSetting grassColor = add(new ColorSetting("Grass Color", "Grass and plants", 0xFF5A2AA8));
	private final ColorSetting leafColor = add(new ColorSetting("Leaf Color", "Leaves and vines", 0xFF8A4BFF));
	private final ColorSetting waterColor = add(new ColorSetting("Water Color", "Water", 0xFFB45AFF));

	/** The block and plant colours last built into the world, and ones picked since, waiting to settle. */
	private long builtColors, pendingColors;
	private int settleTicks;

	public AstralThemeModule() {
		super("Astral", "The world as space: nebula blocks, an Astral sky, void armour and items, and a violet tint");
	}

	@Override
	protected void build(Preset preset) {
		if (sky.get()) preset.on(AstralSkyModule.class);
		if (armor.get()) preset.on(AstralArmorModule.class);
		if (items.get()) preset.on(AstralItemsModule.class);
		preset.on(PinkSkyModule.class).set("Color", tintColor.get()).set("Strength", tinted(0.7))
			.set("Everything", true).set("Everything Strength", tinted(0.25))
			.set("Sky", true).set("Fog", true).set("Clouds", true).set("Sunset", true).set("Water Fog", true)
			.set("World Tint", true).set("World Strength", tinted(0.3));
		if (haze.get()) preset.on(FogModule.class).set("Color", hazeColor.get()).set("Start", 14).set("End", 120).set("Density", 0.45).set("Height", 40).set("Darker At Night", true);
		if (menu.get()) preset.on(WallpaperModule.class).set("Preset", WallpaperModule.Preset.MIDNIGHT);
	}

	@Override
	protected void onEnable() {
		ThemeBlocks.astralColors(voidColor.get(), nebulaColor.get(), cosmicColor.get());
		builtColors = pendingColors = colors();
		super.onEnable();
	}

	@Override
	public void onTick() {
		super.onTick();
		// A block or plant colour changed: once it's stopped changing (a colour being dragged), build the world again with it
		long now = colors();
		if (now != pendingColors) {
			pendingColors = now;
			settleTicks = 0;
		} else if (now != builtColors && ++settleTicks >= 8) {
			builtColors = now;
			ThemeBlocks.astralColors(voidColor.get(), nebulaColor.get(), cosmicColor.get());
			reloadPlants();
		}
	}

	private long colors() {
		long h = 17;
		for (ColorSetting c : new ColorSetting[] {voidColor, nebulaColor, cosmicColor, grassColor, leafColor, waterColor}) h = h * 31 + c.get();
		return h;
	}

	@Override
	protected ThemeBlocks.Look blocks() {
		return blocks.get() ? ThemeBlocks.Look.ASTRAL : ThemeBlocks.Look.NONE;
	}

	@Override
	protected Tint grass() {
		return new Tint(grassColor.get(), 0.85f);
	}

	@Override
	protected Tint foliage() {
		return new Tint(leafColor.get(), 0.8f);
	}

	@Override
	protected Tint water() {
		return new Tint(waterColor.get(), 0.75f);
	}

	@Override
	protected void sounds(ThemeSounds sounds) {
		// The hum of space, and now and then a crystal chiming somewhere near
		sounds.loop(SoundEvents.BEACON_AMBIENT, 0.08f, 0.5f);
		if (sounds.every(9)) sounds.around(SoundEvents.AMETHYST_BLOCK_CHIME, 0.35f, 0.6f + sounds.random().nextFloat() * 0.6f, 8);
	}
}
