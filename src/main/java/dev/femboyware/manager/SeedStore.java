package dev.femboyware.manager;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.femboyware.FemboyWare;
import dev.femboyware.util.SeedSolver;
import dev.femboyware.util.SeedSolver.Found;
import dev.femboyware.util.SeedSolver.Kind;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import net.fabricmc.loader.api.FabricLoader;

/**
 * Seed Cracker's structures and seeds, saved to {@code .minecraft/femboyware/seeds.json}: one entry
 * per server and seed hash, and on DonutSMP one per goliath. Only ever kept on this PC.
 */
public class SeedStore {
	public static final class World {
		public final String server;
		/** The goliath on DonutSMP, otherwise empty. */
		public final String place;
		public final long hash;
		public final Set<Found> found = new LinkedHashSet<>();
		/** Null until it's cracked. */
		public Long seed;
		/** False when only the lower 48 bits are known: structures, but not biomes. */
		public boolean full;
		public long crackedAt;

		private World(String server, String place, long hash) {
			this.server = server;
			this.place = place;
			this.hash = hash;
		}

		public String label() {
			return place.isEmpty() ? server.replace("singleplayer:", "") : server + " " + place;
		}
	}

	private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
	private final Path file = FabricLoader.getInstance().getGameDir().resolve("femboyware").resolve("seeds.json");
	private final List<World> worlds = new ArrayList<>();
	/** The file couldn't be read: it's put aside, not written over. */
	private boolean unreadable;

	public SeedStore() {
		load();
	}

	/** Null if there's nothing about it yet. */
	public World find(String server, String place, long hash) {
		for (World world : worlds) {
			if (world.hash == hash && world.server.equals(server) && world.place.equals(place)) return world;
		}
		return null;
	}

	public World get(String server, String place, long hash) {
		World world = find(server, place, hash);
		if (world == null) worlds.add(world = new World(server, place, hash));
		return world;
	}

	/** A seed already cracked for this hash, wherever it was. Not when the hash is made up: that says nothing about other places. */
	public Long known(long hash) {
		for (World world : worlds) if (world.hash == hash && world.seed != null && SeedSolver.hash(world.seed) == hash) return world.seed;
		return null;
	}

	/**
	 * The newest seed cracked on a server that makes its hashes up, which may be another one every time
	 * you join. Null where the hash was real: a different one there means a different seed.
	 */
	public World lastHidden(String server) {
		if (server.equals("unknown")) return null;
		return cracked().stream().filter(world -> world.server.equals(server)).findFirst()
			.filter(world -> SeedSolver.hash(world.seed) != world.hash).orElse(null);
	}

	/** Everything cracked, newest first. */
	public List<World> cracked() {
		return worlds.stream().filter(world -> world.seed != null)
			.sorted((a, b) -> Long.compare(b.crackedAt, a.crackedAt)).toList();
	}

	public void crack(World world, long seed, boolean full) {
		world.seed = seed;
		world.full = full;
		world.crackedAt = System.currentTimeMillis();
		save();
	}

	public void forget(World world) {
		worlds.remove(world);
		save();
	}

	private void load() {
		if (!Files.exists(file)) return;
		try {
			for (JsonElement element : JsonParser.parseString(Files.readString(file)).getAsJsonArray()) {
				JsonObject json = element.getAsJsonObject();
				World world = new World(json.get("server").getAsString(), json.get("place").getAsString(), json.get("hash").getAsLong());
				if (json.has("seed")) {
					world.seed = json.get("seed").getAsLong();
					world.full = json.get("full").getAsBoolean();
					world.crackedAt = json.get("crackedAt").getAsLong();
				}
				for (JsonElement entry : json.getAsJsonArray("structures")) {
					JsonObject found = entry.getAsJsonObject();
					world.found.add(new Found(Kind.valueOf(found.get("kind").getAsString()), found.get("chunkX").getAsInt(), found.get("chunkZ").getAsInt()));
				}
				worlds.add(world);
			}
		} catch (IOException | RuntimeException e) {
			unreadable = true;
			FemboyWare.LOGGER.error("Failed to load seeds", e);
		}
	}

	public void save() {
		JsonArray array = new JsonArray();
		for (World world : worlds) {
			JsonObject json = new JsonObject();
			json.addProperty("server", world.server);
			json.addProperty("place", world.place);
			json.addProperty("hash", world.hash);
			if (world.seed != null) {
				json.addProperty("seed", world.seed);
				json.addProperty("full", world.full);
				json.addProperty("crackedAt", world.crackedAt);
			}
			JsonArray structures = new JsonArray();
			for (Found found : world.found) {
				JsonObject entry = new JsonObject();
				entry.addProperty("kind", found.kind().name());
				entry.addProperty("chunkX", found.chunkX());
				entry.addProperty("chunkZ", found.chunkZ());
				structures.add(entry);
			}
			json.add("structures", structures);
			array.add(json);
		}
		try {
			Files.createDirectories(file.getParent());
			if (unreadable) {
				Files.move(file, file.resolveSibling("seeds-unreadable-" + System.currentTimeMillis() + ".json"));
				unreadable = false;
			}
			// Written beside it first, so a crash halfway can't lose the seeds
			Path fresh = file.resolveSibling("seeds.json.tmp");
			Files.writeString(fresh, GSON.toJson(array));
			Files.move(fresh, file, StandardCopyOption.REPLACE_EXISTING);
		} catch (IOException e) {
			FemboyWare.LOGGER.error("Failed to save seeds", e);
		}
	}
}
