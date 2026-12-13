package dev.femboyware.visor.module;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.mojang.blaze3d.platform.InputConstants;
import dev.femboyware.visor.setting.BoolSetting;
import dev.femboyware.visor.setting.ColorSetting;
import dev.femboyware.visor.setting.KeySetting;
import dev.femboyware.visor.setting.ModeSetting;
import dev.femboyware.visor.setting.SettingsStore;
import dev.femboyware.visor.setting.SliderSetting;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.client.Minecraft;
import org.jspecify.annotations.Nullable;

/**
 * All modules of the client, per category in menu order. Most of them are still empty shells:
 * name, settings, saving and keybinds work, and their behaviour goes in onEnable/onDisable.
 */
public final class ModuleManager {
	private static final Map<String, Module> MODULES = new LinkedHashMap<>();
	private static final Map<Module, Boolean> KEY_STATE = new HashMap<>();
	private static final int[] REDS = {0xFFF43F5E, 0xFFEF4444, 0xFFF97316, 0xFFFFFFFF, 0xFF2F7BFF, 0xFFA855F7};
	private static final int[] OUTLINES = {0xFFFFFFFF, 0xFF2F7BFF, 0xFF22C55E, 0xFFF59E0B, 0xFFEC4899, 0xFF000000};

	private ModuleManager() {
	}

	public static void init() {
		// The headset menu lists femboyware's own modules (see bridge()), not Visor's placeholders.
	}

	/**
	 * Fills the menu with femboyware's modules the first time it's needed (they're made by the
	 * main client entrypoint), in the ClickGUI's categories and order. Toggling one here toggles
	 * the real module, and its settings are the real settings.
	 */
	private static void bridge() {
		if (!MODULES.isEmpty() || dev.femboyware.FemboyWare.getModules() == null) {
			return;
		}
		List<dev.femboyware.module.Module> modules = new ArrayList<>(dev.femboyware.FemboyWare.getModules().getModules());
		modules.sort(java.util.Comparator.comparing((dev.femboyware.module.Module m) -> m.getCategory().ordinal())
			.thenComparing(m -> m.getName().toLowerCase(java.util.Locale.ROOT)));
		for (dev.femboyware.module.Module module : modules) {
			Category category = switch (module.getCategory().getGroup()) {
				case PVP -> Category.PVP;
				case MOVEMENT -> Category.MOVEMENT;
				case VISUAL -> Category.VISUAL;
				case UTILITY -> Category.UTILITY;
				case HUD -> Category.HUD;
				case CLICKGUI -> Category.CLICKGUI;
				case CUSTOMIZE -> Category.CUSTOMIZE;
			};
			add(new Bridged(module, category));
		}
	}

	/** One of femboyware's modules, shown, toggled and set up from the headset. */
	private static final class Bridged extends Module {
		private final dev.femboyware.module.Module target;
		private final List<Runnable> pulls = new ArrayList<>();

		Bridged(dev.femboyware.module.Module target, Category category) {
			super("fw_" + target.getName().toLowerCase(java.util.Locale.ROOT).replace(' ', '_'), target.getName(),
				target.getCategory().getDisplayName() + " · " + (target.getDescription() == null ? "" : target.getDescription()),
				category.icon(), category);
			this.target = target;
			List<dev.femboyware.visor.setting.Setting<?>> settings = new ArrayList<>();
			int i = 0;
			for (dev.femboyware.setting.Setting<?> setting : target.getSettings()) {
				dev.femboyware.visor.setting.Setting<?> mirror = this.mirror(setting, "s" + i++);
				if (mirror != null) {
					settings.add(mirror);
				}
			}
			if (!settings.isEmpty()) {
				this.group("Settings", settings.toArray(new dev.femboyware.visor.setting.Setting<?>[0]));
			}
		}

		/** A headset setting that shows and edits {@code setting}, or null for kinds it can't show. */
		@SuppressWarnings({"unchecked", "rawtypes"})
		private dev.femboyware.visor.setting.Setting<?> mirror(dev.femboyware.setting.Setting<?> setting, String id) {
			String name = setting.getName();
			String desc = setting.getDescription() == null ? "" : setting.getDescription();
			dev.femboyware.visor.setting.Setting<?> mirror;
			if (setting instanceof dev.femboyware.setting.ButtonSetting) {
				return null;
			} else if (setting instanceof dev.femboyware.setting.BoolSetting bool) {
				BoolSetting m = new BoolSetting(id, name, desc, bool.get());
				m.onChange(() -> bool.set(m.get()));
				this.pulls.add(() -> m.syncFrom(bool.get()));
				mirror = m;
			} else if (setting instanceof dev.femboyware.setting.NumberSetting number) {
				double step = number.getStep() > 0 ? number.getStep() : (number.getMax() - number.getMin()) / 100.0;
				SliderSetting m = new SliderSetting(id, name, desc, number.get(), number.getMin(), number.getMax(), step, "");
				m.onChange(() -> number.set(m.get()));
				this.pulls.add(() -> m.syncFrom(number.get()));
				mirror = m;
			} else if (setting instanceof dev.femboyware.setting.Choice choice) {
				List<String> options = choice.optionNames();
				if (options.isEmpty()) {
					return null;
				}
				String current = options.get(Math.max(0, Math.min(options.size() - 1, choice.selectedIndex())));
				ModeSetting m = new ModeSetting(id, name, desc, current, options.toArray(new String[0]));
				m.onChange(() -> choice.setIndex(options.indexOf(m.get())));
				this.pulls.add(() -> {
					int index = choice.selectedIndex();
					if (index >= 0 && index < options.size()) {
						m.syncFrom(options.get(index));
					}
				});
				mirror = m;
			} else if (setting instanceof dev.femboyware.setting.ColorSetting color) {
				int now = color.get();
				ColorSetting m = new ColorSetting(id, name, desc, now,
					now, 0xFFFF7EB6, 0xFFA855F7, 0xFF2F7BFF, 0xFF22C55E, 0xFFF59E0B, 0xFFF43F5E, 0xFFFFFFFF);
				m.onChange(() -> color.set(m.get()));
				this.pulls.add(() -> m.syncFrom(color.get()));
				mirror = m;
			} else {
				return null;
			}
			mirror.visibleWhen(setting::isVisible);
			return mirror;
		}

		@Override
		public List<dev.femboyware.visor.setting.SettingGroup> groups() {
			// Changes made in the ClickGUI or by commands show up here too
			for (Runnable pull : this.pulls) {
				pull.run();
			}
			return super.groups();
		}

		@Override
		public boolean enabled() {
			return this.target.isEnabled();
		}

		@Override
		public void setEnabled(boolean enabled) {
			this.target.setEnabled(enabled);
		}

		@Override
		public void resetSettings() {
			for (dev.femboyware.setting.Setting<?> setting : this.target.getSettings()) {
				if (!(setting instanceof dev.femboyware.setting.ButtonSetting)) {
					setting.reset();
				}
			}
		}
	}

	public static List<Module> all() {
		bridge();
		return List.copyOf(MODULES.values());
	}

	public static List<Module> of(Category category) {
		bridge();
		List<Module> list = new ArrayList<>();
		for (Module module : MODULES.values()) {
			if (module.category() == category) {
				list.add(module);
			}
		}
		return Collections.unmodifiableList(list);
	}

	public static @Nullable Module get(String id) {
		bridge();
		return MODULES.get(id);
	}

	public static int enabledCount() {
		bridge();
		int count = 0;
		for (Module module : MODULES.values()) {
			if (module.enabled()) {
				count++;
			}
		}
		return count;
	}

	public static int enabledCount(Category category) {
		int count = 0;
		for (Module module : of(category)) {
			if (module.enabled()) {
				count++;
			}
		}
		return count;
	}

	/** Toggles modules whose keybind was just pressed (only while no screen is open). */
	public static void tickKeybinds(Minecraft minecraft, boolean keyboardCaptured) {
		boolean allowed = dev.femboyware.util.Mc.screen() == null && minecraft.player != null && !keyboardCaptured && !dev.femboyware.util.VrLock.active();
		for (Module module : MODULES.values()) {
			KeySetting key = module.keybind();
			boolean down = allowed && key.bound() && dev.femboyware.util.KeyUtil.isKeyDown(key.get());
			boolean wasDown = KEY_STATE.getOrDefault(module, false);
			if (down && !wasDown) {
				module.toggle();
			}
			KEY_STATE.put(module, down);
		}
	}

	private static Module add(Module module) {
		MODULES.put(module.id(), module);
		return module;
	}

	// ------------------------------------------------------------------------------------------
	// Persistence

	private static JsonObject write() {
		JsonObject root = SettingsStore.stamp(new JsonObject());
		for (Module module : MODULES.values()) {
			JsonObject json = new JsonObject();
			json.addProperty("enabled", module.enabled());
			json.add("key", module.keybind().toJson());
			json.add("settings", SettingsStore.write(module.settings()));
			root.add(module.id(), json);
		}
		return root;
	}

	private static void read(JsonObject root) {
		int version = SettingsStore.version(root);
		for (Map.Entry<String, JsonElement> entry : root.entrySet()) {
			Module module = MODULES.get(entry.getKey());
			if (module == null || !entry.getValue().isJsonObject()) {
				continue;
			}
			JsonObject json = entry.getValue().getAsJsonObject();
			if (json.has("enabled")) {
				module.loadEnabled(json.get("enabled").getAsBoolean());
			}
			if (json.has("key")) {
				module.keybind().fromJson(json.get("key"));
			}
			if (json.has("settings") && json.get("settings").isJsonObject()) {
				SettingsStore.read(json.getAsJsonObject("settings"), module.settings(), version);
			}
		}
	}

}
