package dev.femboyware.manager;

import com.google.gson.Gson;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.femboyware.FemboyWare;
import dev.femboyware.util.DonutGoliaths;
import dev.femboyware.util.DonutStaff;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.world.level.Level;

/**
 * Which DonutSMP goliath you last came across each player on, for Player Finder. Saved to
 * {@code .minecraft/femboyware/sightings.json} and only ever kept on this PC. Main thread only.
 */
public final class PlayerSightings {
	public record Sighting(String name, String place, long at) {
	}

	private static final Minecraft mc = Minecraft.getInstance();
	private static final int MOST = 20_000, LOOK_TICKS = 100;
	private static final long KEEP = 30L * 24 * 60 * 60 * 1000, SAVE_EVERY = 60_000;
	private static final Path FILE = FabricLoader.getInstance().getGameDir().resolve("femboyware").resolve("sightings.json");
	/** Oldest first. */
	private static Map<String, Sighting> seen;
	private static boolean changed;
	private static long savedAt;
	private static int ticks;

	private PlayerSightings() {
	}

	/** Where you are, like "NA East 54", or null when it's no goliath. */
	public static String place() {
		if (mc.level == null || mc.player == null || !DonutStaff.onDonut()) return null;
		if (mc.level.dimension() == Level.END) return "the End";
		boolean nether = mc.level.dimension() == Level.NETHER;
		double scale = nether ? 8 : 1;
		DonutGoliaths.Goliath at = DonutGoliaths.at(mc.player.getX() * scale, mc.player.getZ() * scale);
		return at == null ? null : at.label() + (nether ? " (nether)" : "");
	}

	public static void tick() {
		if (++ticks % LOOK_TICKS != 0) return;
		String place = place();
		if (place != null && mc.getConnection() != null) {
			for (AbstractClientPlayer player : mc.level.players()) {
				// Negative ids are femboyware's own fake players; NPCs aren't on the server's player list
				if (player == mc.player || player.getId() < 0 || mc.getConnection().getPlayerInfo(player.getUUID()) == null) continue;
				put(player.getGameProfile().name(), place);
			}
		}
		if (changed && (System.currentTimeMillis() - savedAt > SAVE_EVERY || mc.level == null)) save();
	}

	public static void put(String name, String place) {
		load();
		String key = name.toLowerCase(Locale.ROOT);
		seen.remove(key);
		seen.put(key, new Sighting(name, place, System.currentTimeMillis()));
		if (seen.size() > MOST) seen.remove(seen.keySet().iterator().next());
		changed = true;
	}

	/** Null if you've never come across them. */
	public static Sighting last(String name) {
		load();
		return seen.get(name.toLowerCase(Locale.ROOT));
	}

	private static void load() {
		if (seen != null) return;
		seen = new LinkedHashMap<>();
		if (!Files.exists(FILE)) return;
		try {
			long oldest = System.currentTimeMillis() - KEEP;
			JsonParser.parseString(Files.readString(FILE)).getAsJsonObject().entrySet().forEach(entry -> {
				JsonObject json = entry.getValue().getAsJsonObject();
				Sighting one = new Sighting(entry.getKey(), json.get("place").getAsString(), json.get("at").getAsLong());
				if (one.at > oldest) seen.put(one.name.toLowerCase(Locale.ROOT), one);
			});
		} catch (IOException | RuntimeException e) {
			FemboyWare.LOGGER.error("Couldn't read sightings.json, starting it again", e);
			seen.clear();
		}
	}

	private static void save() {
		changed = false;
		savedAt = System.currentTimeMillis();
		JsonObject all = new JsonObject();
		for (Sighting one : seen.values()) {
			JsonObject json = new JsonObject();
			json.addProperty("place", one.place);
			json.addProperty("at", one.at);
			all.add(one.name, json);
		}
		try {
			Files.createDirectories(FILE.getParent());
			Path part = FILE.resolveSibling("sightings.json.part");
			Files.writeString(part, new Gson().toJson(all));
			Files.move(part, FILE, StandardCopyOption.REPLACE_EXISTING);
		} catch (IOException e) {
			FemboyWare.LOGGER.error("Couldn't save sightings.json", e);
		}
	}
}
