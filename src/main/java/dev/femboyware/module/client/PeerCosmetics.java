package dev.femboyware.module.client;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import dev.femboyware.FemboyWare;
import dev.femboyware.event.Render3DEvent;
import dev.femboyware.module.Module;
import dev.femboyware.setting.ButtonSetting;
import dev.femboyware.setting.KeySetting;
import dev.femboyware.setting.Setting;
import dev.femboyware.setting.StringSetting;
import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.player.Player;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

/**
 * Everyone's other cosmetics through Client Sync (Furry, Cosmetics and Roblox hats have their own):
 * which they've got on and how they have them set. Here each one is a copy of the module with
 * their settings, drawn on them, so it looks the same as on their screen.
 */
final class PeerCosmetics {
	private static final Minecraft mc = Minecraft.getInstance();

	/** Shared with their settings, and shown here with a copy of the module. */
	private static final List<Class<? extends Module>> COPIED = List.of(
		dev.femboyware.module.render.PlayerModelModule.class,
		dev.femboyware.module.render.WalkStyleModule.class,
		dev.femboyware.module.render.SkinChangerModule.class,
		dev.femboyware.module.render.SwordModelsModule.class,
		dev.femboyware.module.render.PetsModule.class,
		dev.femboyware.module.tung.SahurPetModule.class,
		dev.femboyware.module.render.FloatingRelicsModule.class,
		dev.femboyware.module.render.ParticlesModule.class,
		dev.femboyware.module.effects.WingsModule.class,
		dev.femboyware.module.effects.HaloModule.class,
		dev.femboyware.module.effects.ConeHatModule.class,
		dev.femboyware.module.effects.NekoModule.class,
		dev.femboyware.module.effects.AuraParticlesModule.class,
		dev.femboyware.module.effects.CryptoOrbitModule.class,
		dev.femboyware.module.effects.FairyCompanionModule.class,
		dev.femboyware.module.effects.FlameHandsModule.class,
		dev.femboyware.module.effects.IsraelAuraModule.class,
		dev.femboyware.module.effects.JumpCirclesModule.class,
		dev.femboyware.module.effects.LineGlyphsModule.class,
		dev.femboyware.module.effects.MagicCircleModule.class,
		dev.femboyware.module.effects.RibbonTrailModule.class,
		dev.femboyware.module.effects.SpectralAuraModule.class,
		dev.femboyware.module.effects.SwingTrailModule.class,
		dev.femboyware.module.effects.AstralTrailsModule.class);
	/** Shared by name only: the cape always looks the same. */
	private static final List<Class<? extends Module>> NAMED = List.of(dev.femboyware.module.render.CapeModule.class);
	/** Settings for who you see it on, which mean nothing on someone else's. */
	private static final Set<String> LOCAL = Set.of("Show On", "Others Too", "Friends", "Others Only");

	private static Map<String, Class<? extends Module>> byName;

	/** What one person's wearing: the update it came from, a copy of each module, and every name. */
	private static final class Wearer {
		String json = "";
		final Map<Class<?>, Module> copies = new HashMap<>();
		Set<String> names = Set.of();
		Player entity;
		boolean seen;
	}

	private final Map<UUID, Wearer> wearers = new HashMap<>();
	private final Map<Integer, Wearer> byEntity = new HashMap<>();

	// ---------------------------------------------------------------- yours

	/** Yours, to send: each one you've got on by name, with the settings you've changed from their defaults; null with none on. */
	static JsonObject share() {
		var modules = FemboyWare.getModules();
		JsonObject out = new JsonObject();
		for (List<Class<? extends Module>> list : List.of(COPIED, NAMED)) {
			for (Class<? extends Module> type : list) {
				Module module = modules.get(type);
				if (module == null || !module.sharesWorn()) continue;
				JsonObject settings = new JsonObject();
				if (list == COPIED) {
					for (Setting<?> setting : module.getSettings()) {
						if (!shared(setting) || Objects.equals(setting.get(), setting.getDefault())) continue;
						// Never where things are on your computer (a picture you chose)
						if (setting instanceof StringSetting text && (text.get().contains("/") || text.get().contains("\\") || text.get().contains(":"))) continue;
						settings.add(setting.getName(), setting.toJson());
					}
				}
				out.add(module.getName(), settings);
			}
		}
		return out.size() == 0 ? null : out;
	}

	private static boolean shared(Setting<?> setting) {
		return !(setting instanceof KeySetting) && !(setting instanceof ButtonSetting) && !LOCAL.contains(setting.getName()) && !setting.getName().equals("File");
	}

	private static Class<? extends Module> type(String name) {
		if (byName == null) {
			Map<String, Class<? extends Module>> map = new HashMap<>();
			for (List<Class<? extends Module>> list : List.of(COPIED, NAMED)) {
				for (Class<? extends Module> type : list) {
					Module module = FemboyWare.getModules().get(type);
					if (module != null) map.put(module.getName(), type);
				}
			}
			byName = map;
		}
		return byName.get(name);
	}

	// ---------------------------------------------------------------- theirs

	/** At the start of the tick, before everyone's put on again. */
	void beginTick() {
		for (Wearer wearer : wearers.values()) wearer.seen = false;
	}

	/** Puts what {@code uuid} is wearing on {@code entity}, their player here, for this tick. */
	void wear(UUID uuid, Player entity, JsonObject worn) {
		Wearer wearer = wearers.computeIfAbsent(uuid, k -> new Wearer());
		wearer.seen = true;
		wearer.entity = entity;
		String json = worn.toString();
		if (!json.equals(wearer.json)) {
			wearer.json = json;
			update(wearer, worn);
		}
		for (Module copy : wearer.copies.values()) copy.wearOn(entity);
	}

	/** Their copies brought in line with what they're wearing now: new ones made, old ones gone, settings put on. */
	private static void update(Wearer wearer, JsonObject worn) {
		Map<Class<?>, Module> keep = new HashMap<>();
		Set<String> names = new java.util.HashSet<>();
		for (Map.Entry<String, JsonElement> entry : worn.entrySet()) {
			Class<? extends Module> type = type(entry.getKey());
			if (type == null) continue;
			names.add(entry.getKey());
			if (!COPIED.contains(type) || !entry.getValue().isJsonObject()) continue;
			Module copy = wearer.copies.get(type);
			if (copy == null) copy = make(type);
			if (copy == null) continue;
			apply(copy, entry.getValue().getAsJsonObject());
			keep.put(type, copy);
		}
		for (Map.Entry<Class<?>, Module> old : wearer.copies.entrySet()) {
			if (!keep.containsKey(old.getKey())) old.getValue().dropCopy();
		}
		wearer.copies.clear();
		wearer.copies.putAll(keep);
		wearer.names = names;
	}

	private static Module make(Class<? extends Module> type) {
		try {
			Module copy = type.getDeclaredConstructor().newInstance();
			copy.makeCopy();
			return copy;
		} catch (ReflectiveOperationException | RuntimeException e) {
			FemboyWare.LOGGER.debug("Couldn't copy {} for Client Sync", type.getSimpleName(), e);
			return null;
		}
	}

	/** Their settings on the copy: theirs where they sent one, the default everywhere else. */
	private static void apply(Module copy, JsonObject settings) {
		for (Setting<?> setting : copy.getSettings()) {
			if (!shared(setting)) continue;
			setting.reset();
			JsonElement value = settings.get(setting.getName());
			if (value == null) continue;
			try {
				setting.fromJson(value);
			} catch (RuntimeException e) {
				setting.reset();
			}
		}
		copy.copyReady();
	}

	/** After everyone's been put on: anyone who wasn't (gone, out of sight, nothing on) takes theirs off; then the copies tick. */
	void endTick() {
		wearers.values().removeIf(wearer -> {
			if (wearer.seen) return false;
			drop(wearer);
			return true;
		});
		byEntity.clear();
		for (Wearer wearer : wearers.values()) byEntity.put(wearer.entity.getId(), wearer);
		for (Wearer wearer : wearers.values()) {
			if (wearer.entity.level() != mc.level) continue;
			for (Module copy : wearer.copies.values()) {
				try {
					copy.onTick();
				} catch (RuntimeException e) {
					FemboyWare.LOGGER.debug("Someone's {} failed to tick", copy.getName(), e);
				}
			}
		}
	}

	void render(Render3DEvent event) {
		for (Wearer wearer : wearers.values()) {
			if (wearer.entity.level() != mc.level) continue;
			for (Module copy : wearer.copies.values()) {
				try {
					copy.onRender3D(event);
				} catch (RuntimeException e) {
					FemboyWare.LOGGER.debug("Someone's {} failed to draw", copy.getName(), e);
				}
			}
		}
	}

	/** Everyone takes everything off (another world, or Show Others turned off). */
	void clear() {
		for (Wearer wearer : wearers.values()) drop(wearer);
		wearers.clear();
		byEntity.clear();
	}

	private static void drop(Wearer wearer) {
		for (Module copy : wearer.copies.values()) copy.dropCopy();
		wearer.copies.clear();
	}

	/** The copy of {@code type} someone's wearing on the player with this entity id, or null. */
	Module copyOn(Class<?> type, int entityId) {
		Wearer wearer = byEntity.get(entityId);
		return wearer == null ? null : wearer.copies.get(type);
	}

	/** Whether the player with this UUID has the module called {@code name} on. */
	boolean wears(UUID uuid, String name) {
		Wearer wearer = wearers.get(uuid);
		return wearer != null && wearer.names.contains(name);
	}
}
