package dev.femboyware.module.themes;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.femboyware.FemboyWare;
import dev.femboyware.module.Category;
import dev.femboyware.module.Module;
import dev.femboyware.module.effects.FxModule;
import dev.femboyware.module.hud.ModuleNotificationsModule;
import dev.femboyware.setting.BoolSetting;
import dev.femboyware.setting.NumberSetting;
import dev.femboyware.setting.Setting;
import dev.femboyware.setting.StringSetting;
import dev.femboyware.util.FxRender;
import dev.femboyware.util.Mc;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * A whole look in one switch. Turning a theme on switches on the effect modules it's made of, set
 * the way it wants them, recolours grass, leaves and water, and (optionally) gives the ClickGUI and
 * HUD its wallpaper and colours. Your own settings for those modules are kept, across restarts too,
 * and put back exactly as they were when it goes off. Only one theme runs at a time.
 */
public abstract class ThemeModule extends FxModule {
	/** A recolour: the colour, and how far towards it (0 keeps the original). */
	protected record Tint(int color, float amount) {
	}

	protected final BoolSetting plants = add(new BoolSetting("Plants", "Recolour grass, leaves and water to match", true));
	protected final NumberSetting tint = add(new NumberSetting("Tint", "How strongly the sky and the world are coloured", 1, 0, 2, 0.05));
	protected final BoolSetting menu = add(new BoolSetting("Menu", "Give the ClickGUI and HUD the theme's wallpaper and colours", true));
	protected final BoolSetting clearSky = add(new BoolSetting("Clear Sky", "Turn your other sky and space effects (planets, lanterns, swirls, trails) off while the theme is on; they come back after", true));
	protected final BoolSetting soundsOn = add(new BoolSetting("Sounds", "The theme's own sounds: wind, footsteps, chimes and the like", true));
	protected final NumberSetting soundVolume = add(new NumberSetting("Sound Volume", "How loud the theme's sounds are", 1, 0, 2, 0.05)).visibleWhen(soundsOn::get);
	protected final ThemeSounds sounds = new ThemeSounds();
	/** What the modules it changed were like before, to put back; empty while it's off. Hidden. */
	private final StringSetting saved = add(new StringSetting("Saved", "", "")).visibleWhen(() -> false);

	private static ThemeModule active;
	private String applied;
	/** Whether grass and leaves were recoloured when chunks were last rebuilt for this theme. */
	private Boolean plantsBuilt;

	protected ThemeModule(String name, String description) {
		super(name, description, Category.THEMES);
	}

	/** The modules this theme is made of, and how it sets them. */
	protected abstract void build(Preset preset);

	protected abstract Tint grass();

	protected abstract Tint foliage();

	protected abstract Tint water();

	/** The theme's sounds for this tick: loops it wants kept playing, sounds now and then, footsteps. */
	protected void sounds(ThemeSounds sounds) {
	}

	/** How the theme changes the blocks themselves, if it does. */
	protected ThemeBlocks.Look blocks() {
		return ThemeBlocks.Look.NONE;
	}

	@Override
	protected void onEnable() {
		// One theme at a time: the last one puts its modules back first
		if (FemboyWare.getModules() != null) {
			for (Module module : FemboyWare.getModules().getModules()) {
				if (module != this && module instanceof ThemeModule theme && theme.isEnabled()) theme.setEnabled(false);
			}
		}
		active = this;
		plantsBuilt = null;
		ThemeBlocks.set(blocks());
		apply();
	}

	@Override
	protected void onDisable() {
		sounds.stop();
		restore();
		if (active == this) {
			active = null;
			ThemeBlocks.set(ThemeBlocks.Look.NONE);
		}
		plantsBuilt = null;
		reloadPlants();
	}

	@Override
	public void onTick() {
		// Its blocks were switched on or off: every chunk has to be built again
		if (active == this && ThemeBlocks.look != blocks()) {
			ThemeBlocks.set(blocks());
			reloadPlants();
		}
		// A theme setting changed: undo and redo it with the new ones
		if (!signature().equals(applied)) {
			restore();
			apply();
		}
		sounds.master(soundVolume.getFloat());
		sounds.beginTick();
		if (soundsOn.get() && mc.player != null && mc.level != null && !mc.isPaused()) sounds(sounds);
		sounds.endTick();
	}

	private void apply() {
		Preset preset = new Preset();
		build(preset);
		// Other sky effects would clash with the theme's: off for now, back when it ends
		if (clearSky.get() && FemboyWare.getModules() != null) {
			for (Module module : FemboyWare.getModules().getModules()) {
				if (module.isEnabled() && !preset.entries.containsKey(module) && clashes(module)) preset.entries.put(module, Preset.OFF);
			}
		}
		ModuleNotificationsModule.quiet = true;
		try {
			// Keep what they were like, unless that's already kept (it was on when the game closed)
			if (saved.get().isEmpty() && FemboyWare.getConfig() != null) {
				JsonObject before = new JsonObject();
				preset.entries.forEach((module, values) -> before.add(module.getName(), touched(module, values)));
				saved.set(before.toString());
			}
			preset.entries.forEach(ThemeModule::set);
		} finally {
			ModuleNotificationsModule.quiet = false;
		}
		applied = signature();
		// Rebuilding every chunk is heavy, so only when the plant colours actually change
		if (plantsBuilt == null || plantsBuilt != plants.get()) {
			plantsBuilt = plants.get();
			reloadPlants();
		}
	}

	protected static void reloadPlants() {
		if (mc.level == null) return;
		mc.level.clearTintCaches();
		Mc.reloadChunks();
	}

	/** Puts every module it changed back the way it was. */
	private void restore() {
		if (saved.get().isEmpty() || FemboyWare.getConfig() == null || FemboyWare.getModules() == null) return;
		ModuleNotificationsModule.quiet = true;
		try {
			JsonObject before = JsonParser.parseString(saved.get()).getAsJsonObject();
			for (String name : before.keySet()) {
				Module module = FemboyWare.getModules().get(name);
				if (module != null) putBack(module, before.getAsJsonObject(name));
			}
		} catch (RuntimeException e) {
			FemboyWare.LOGGER.warn("Couldn't put back what {} changed", getName(), e);
		} finally {
			ModuleNotificationsModule.quiet = false;
		}
		saved.set("");
		applied = null;
	}

	/**
	 * What the theme is about to change on a module, as it is now: whether it's on, and only the
	 * settings the theme sets. Anything else you change while the theme is on stays yours.
	 */
	private static JsonObject touched(Module module, Map<String, Object> values) {
		JsonObject json = new JsonObject();
		json.addProperty("enabled", module.persistsEnabled() && module.isEnabled());
		JsonObject settings = new JsonObject();
		for (Setting<?> setting : module.getSettings()) {
			if (values.containsKey(setting.getName())) settings.add(setting.getName(), setting.toJson());
		}
		json.add("settings", settings);
		return json;
	}

	/** Puts back what {@link #touched} kept, leaving the module's other settings alone. */
	private static void putBack(Module module, JsonObject json) {
		if (json.has("settings") && json.get("settings").isJsonObject()) {
			JsonObject settings = json.getAsJsonObject("settings");
			for (Setting<?> setting : module.getSettings()) {
				com.google.gson.JsonElement element = settings.get(setting.getName());
				if (element == null) continue;
				try {
					setting.fromJson(element);
				} catch (RuntimeException e) {
					FemboyWare.LOGGER.warn("Couldn't put back {}.{}", module.getName(), setting.getName());
				}
			}
		}
		if (json.has("enabled")) {
			boolean on = json.get("enabled").getAsBoolean();
			if (module.persistsEnabled() && on != module.isEnabled()) module.setEnabled(on);
		}
	}

	/** Sky and space effects that don't belong in a theme's look. */
	private static boolean clashes(Module module) {
		return module instanceof dev.femboyware.module.effects.SkyFxModule || module.getCategory() == Category.SKY
			|| module instanceof dev.femboyware.module.effects.AstralTrailsModule;
	}

	@SuppressWarnings({"unchecked", "rawtypes"})
	private static void set(Module module, Map<String, Object> values) {
		if (values == Preset.OFF) {
			if (module.isEnabled()) module.setEnabled(false);
			return;
		}
		for (Setting<?> setting : module.getSettings()) {
			if (!values.containsKey(setting.getName())) continue;
			Object value = values.get(setting.getName());
			try {
				if (setting instanceof NumberSetting number) number.set(((Number) value).doubleValue());
				else ((Setting) setting).set(value);
			} catch (RuntimeException e) {
				FemboyWare.LOGGER.warn("Theme couldn't set {}.{}", module.getName(), setting.getName());
			}
		}
		if (!module.isEnabled()) module.setEnabled(true);
	}

	/** The theme's own settings, to notice when one changes. */
	private String signature() {
		StringBuilder builder = new StringBuilder();
		for (Setting<?> setting : getSettings()) {
			if (setting != saved && setting != soundsOn && setting != soundVolume) builder.append(setting.getName()).append('=').append(setting.toJson()).append(';');
		}
		return builder.toString();
	}

	/** The tint setting applied to a strength, for the sky and world colours. */
	protected double tinted(double strength) {
		return Math.min(1, strength * tint.get());
	}

	// ---------------------------------------------------------------- grass, leaves and water (BiomeColorMixin)

	private static int recolour(int original, Tint target) {
		if (active == null || !active.isEnabled() || !active.plants.get() || target == null || target.amount() <= 0) return original;
		return FxRender.mix(0xFF000000 | original, target.color(), Math.min(1, target.amount())) & 0x00FFFFFF | original & 0xFF000000;
	}

	public static int grassColor(int original) {
		return active == null ? original : recolour(original, active.grass());
	}

	public static int foliageColor(int original) {
		return active == null ? original : recolour(original, active.foliage());
	}

	/** Leaf colour at a spot, for themes whose trees vary from place to place (FoliageColorMixin). */
	public static int foliageAt(int color, double x, double z) {
		ThemeModule theme = active;
		if (theme == null || !theme.isEnabled() || !theme.plants.get()) return color;
		return theme.foliageAt(color, (int) Math.floor(x), (int) Math.floor(z));
	}

	/** Birch leaves' own colour, which doesn't come from the biome. */
	public static final int BIRCH = -8345771;

	/** A fixed leaf colour (birch's), for themes that change it (BirchColorMixin). */
	public static int fixedLeafColor(int color) {
		ThemeModule theme = active;
		if (theme == null || !theme.isEnabled() || !theme.plants.get()) return color;
		return theme.fixedLeaf(color);
	}

	/** This theme's version of a fixed leaf colour; most keep it. */
	protected int fixedLeaf(int color) {
		return color;
	}

	/** This theme's leaf colour at a spot; most keep the one they were given. */
	protected int foliageAt(int color, int x, int z) {
		return color;
	}

	public static int waterColor(int original) {
		return active == null ? original : recolour(original, active.water());
	}

	// ---------------------------------------------------------------- building a theme

	/** The modules a theme turns on, each with the settings it gives them. */
	protected static final class Preset {
		/** Marks a module the theme turns off rather than on. */
		static final Map<String, Object> OFF = Map.of();
		private final Map<Module, Map<String, Object>> entries = new LinkedHashMap<>();
		private Module current;

		/** Turns {@code type} on; the {@link #set} calls after it are its settings. */
		public Preset on(Class<? extends Module> type) {
			current = FemboyWare.getModules().get(type);
			entries.computeIfAbsent(current, m -> new LinkedHashMap<>());
			return this;
		}

		public Preset set(String setting, Object value) {
			entries.get(current).put(setting, value);
			return this;
		}
	}

	/** Every theme's name, for the GUI and tests. */
	public static List<ThemeModule> all() {
		List<ThemeModule> themes = new ArrayList<>();
		if (FemboyWare.getModules() == null) return themes;
		for (Module module : FemboyWare.getModules().getModules()) if (module instanceof ThemeModule theme) themes.add(theme);
		return themes;
	}
}
