package dev.femboyware.manager;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.femboyware.FemboyWare;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.util.Mth;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Saved spots, each tied to the server (or singleplayer world) and dimension it was made in, saved
 * to {@code .minecraft/femboyware/waypoints.json}. Overworld ones also have a matching spot in the
 * Nether and the other way round, eight blocks to one.
 */
public class WaypointManager {
	/** A saved spot. {@code death} marks the automatic one where you last died, {@code anyHeight} one typed as just x and z. */
	public record Waypoint(String name, BlockPos pos, String world, String dimension, boolean death, boolean anyHeight) {}

	/** The kinds of dimension. Servers name theirs what they like (Donut has a {@code worlds:smp_nether}), so it goes by kind. */
	public enum Kind {
		OVERWORLD("overworld", 8), NETHER("nether", 1), END("end", 0);

		/** What it's called, and what a waypoint typed in for it is saved under when you aren't there to see its real name. */
		public final String label;
		private final double size;

		Kind(String label, double size) {
			this.label = label;
			this.size = size;
		}

		/** What to multiply x and z by going from here to {@code to}, or 0 when the two don't line up (the End). */
		public double scaleTo(Kind to) {
			return this == to ? 1 : to.size == 0 || size == 0 ? 0 : to.size / size;
		}

		static Kind of(String dimension) {
			for (Kind kind : values()) if (kind.label.equals(dimension)) return kind;
			String path = dimension.substring(dimension.indexOf(':') + 1);
			return path.contains("nether") ? NETHER : path.equals("end") || path.endsWith("_end") ? END : OVERWORLD;
		}

		/** The kind you're in now. */
		public static Kind here() {
			Minecraft mc = Minecraft.getInstance();
			if (mc.level == null) return OVERWORLD;
			if (mc.level.dimension() == Level.NETHER || mc.level.dimensionType().coordinateScale() > 1) return NETHER;
			return of(currentDimension());
		}
	}

	/** A waypoint where it is in the dimension you're in. {@code from} is the kind it was made in when that's another one, otherwise null. */
	public record Spot(Waypoint waypoint, Vec3 at, Kind from) {
		/** Whether its height means anything here: heights don't carry over between dimensions. */
		public boolean hasHeight() {
			return from == null && !waypoint.anyHeight;
		}
	}

	/** A coordinate: a number, ~ for where you are, or ~ and a number. */
	private static final String COORD = "(~?-?\\d{1,8}(?:\\.\\d+)?|~)";
	/** An optional name, x z or x y z, and optionally which dimension they're for. */
	private static final Pattern TYPED = Pattern.compile("(?:(.*?)\\s+)??" + COORD + "[,\\s]+" + COORD + "(?:[,\\s]+" + COORD + ")?(?:\\s+(?:the[ _])?(overworld|ow|nether|end))?",
		Pattern.CASE_INSENSITIVE);
	private static final int WORLD_EDGE = 30_000_000;
	/** Two things in a row with digits and no letters: coordinates, even if they aren't written in a way that can be read. */
	private static final Pattern NUMBERS = Pattern.compile("(?:^|\\s)[^\\s\\p{L}]*\\d[^\\s\\p{L}]*k?[,\\s]+[^\\s,\\p{L}]*\\d[^\\s\\p{L}]*k?(?=\\s|$)", Pattern.CASE_INSENSITIVE);
	/** A number with commas in its thousands, like 22,899: on its own it could as well be x and z. */
	private static final Pattern THOUSANDS = Pattern.compile("(?<!\\S)-?\\d{1,3}(?:,\\d{3})+(?!\\S)");
	private static final Pattern NUMBER = Pattern.compile("(?<!\\S)~?-?\\d+(?:\\.\\d+)?(?!\\S)");

	private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
	private final Path file = FabricLoader.getInstance().getGameDir().resolve("femboyware").resolve("waypoints.json");
	private final List<Waypoint> waypoints = new ArrayList<>();

	/** Waypoints to show in the server and dimension we're in right now: its own and, with {@code translate}, the overworld's or Nether's at the matching spot. */
	public List<Spot> here(boolean translate) {
		String world = currentWorld();
		String dimension = currentDimension();
		Kind now = Kind.here();
		List<Spot> here = new ArrayList<>();
		for (Waypoint waypoint : waypoints) {
			if (!waypoint.world.equals(world)) continue;
			Vec3 at = Vec3.atBottomCenterOf(waypoint.pos);
			if (waypoint.dimension.equals(dimension) || waypoint.dimension.equals(now.label)) {
				here.add(new Spot(waypoint, at, null));
				continue;
			}
			Kind from = Kind.of(waypoint.dimension);
			double scale = from.scaleTo(now);
			if (translate && from != now && scale != 0) here.add(new Spot(waypoint, new Vec3(at.x * scale, at.y, at.z * scale), from));
		}
		return here;
	}

	/** Where a waypoint is, in words, with its matching spot in the Nether or overworld. */
	public static String describe(Waypoint waypoint) {
		Kind kind = Kind.of(waypoint.dimension);
		String where = waypoint.pos.getX() + ", " + (waypoint.anyHeight ? "" : waypoint.pos.getY() + ", ") + waypoint.pos.getZ() + " in the " + kind.label;
		Kind other = kind == Kind.OVERWORLD ? Kind.NETHER : Kind.OVERWORLD;
		double scale = kind.scaleTo(other);
		if (scale == 0) return where;
		return where + " (" + Mth.floor(waypoint.pos.getX() * scale) + ", " + Mth.floor(waypoint.pos.getZ() * scale) + " in the " + other.label + ")";
	}

	/**
	 * Saves a waypoint from typed text: a name, then x z or x y z, then which dimension those are for
	 * (the one you're in if it doesn't say). Null if there are no coordinates in it.
	 */
	public Waypoint addTyped(String text) {
		Matcher typed = TYPED.matcher(plain(text));
		return !unclear(plain(text)) && typed.matches() ? addTyped(typed.group(1), typed) : null;
	}

	/** The same with the name on its own (empty for the next number), so {@code coords} must be only coordinates. */
	public Waypoint addTyped(String name, String coords) {
		Matcher typed = TYPED.matcher(plain(coords));
		return !unclear(plain(coords)) && typed.matches() && typed.group(1) == null ? addTyped(name, typed) : null;
	}

	private Waypoint addTyped(String typedName, Matcher typed) {
		Minecraft mc = Minecraft.getInstance();
		if (mc.player == null) return null;
		Kind now = Kind.here();
		String which = typed.group(5) == null ? now.label : typed.group(5).toLowerCase(Locale.ROOT);
		Kind kind = which.equals("ow") ? Kind.OVERWORLD : Kind.of(which);
		double scale = now.scaleTo(kind) == 0 ? 1 : now.scaleTo(kind);
		boolean height = typed.group(4) != null;
		int x = coord(typed.group(2), mc.player.getX() * scale), z = coord(typed.group(height ? 4 : 3), mc.player.getZ() * scale);
		int y = height ? coord(typed.group(3), mc.player.getY()) : 0;
		if (Math.abs((long) x) > WORLD_EDGE || Math.abs((long) z) > WORLD_EDGE) return null;
		String name = typedName == null || typedName.isBlank() ? freeName() : typedName.trim();
		return add(name, new BlockPos(x, Mth.clamp(y, -2000, 2000), z), kind == now ? currentDimension() : kind.label, false, !height);
	}

	/**
	 * Typed or pasted coordinates the way a keyboard writes them: web pages, Discord and chatbots use
	 * a longer minus sign and spaces that aren't quite spaces, and some write x: in front.
	 */
	public static String plain(String text) {
		String plain = text.replaceAll("[\\u2010-\\u2015\\u2212\\uFE58\\uFE63\\uFF0D]", "-")
			.replaceAll("[\\p{Cf}]", "").replaceAll("[\\s\\p{Z}]+", " ")
			.replaceAll("(?i)(^|[\\s,])[xyz] ?[:=] ?(?=[~\\d-])", "$1").trim();
		// Two or more written like 22,899: those commas are thousands, not what's between x and z
		return THOUSANDS.matcher(plain).results().count() < 2 ? plain : THOUSANDS.matcher(plain).replaceAll(number -> number.group().replace(",", ""));
	}

	/** One number like 22,899 next to plain ones: no telling whether that's a number or two of them. */
	private static boolean unclear(String plain) {
		return THOUSANDS.matcher(plain).find() && NUMBER.matcher(plain).find();
	}

	/** Whether there are coordinates in this, readable or not, so it isn't just a name. */
	public static boolean hasNumbers(String text) {
		return NUMBERS.matcher(plain(text)).find();
	}

	private static int coord(String text, double here) {
		if (!text.startsWith("~")) return Mth.floor(Double.parseDouble(text));
		return Mth.floor(here + (text.length() > 1 ? Double.parseDouble(text.substring(1)) : 0));
	}

	/** "Waypoint 1", or the next number that isn't taken on this world. */
	public String freeName() {
		List<Waypoint> taken = onThisWorld();
		for (int i = 1; ; i++) {
			String name = "Waypoint " + i;
			if (taken.stream().noneMatch(waypoint -> waypoint.name.equalsIgnoreCase(name))) return name;
		}
	}

	/** Every waypoint on this server or world, in any dimension. */
	public List<Waypoint> onThisWorld() {
		String world = currentWorld();
		return waypoints.stream().filter(waypoint -> waypoint.world.equals(world)).toList();
	}

	/** Saves a waypoint here, replacing one with the same name on this world. */
	public Waypoint add(String name, BlockPos pos, boolean death) {
		return add(name, pos, currentDimension(), death, false);
	}

	private Waypoint add(String name, BlockPos pos, String dimension, boolean death, boolean anyHeight) {
		remove(name);
		Waypoint waypoint = new Waypoint(name, pos.immutable(), currentWorld(), dimension, death, anyHeight);
		waypoints.add(waypoint);
		save();
		return waypoint;
	}

	/** Removes the waypoint called {@code name} on this world; false if there's none. */
	public boolean remove(String name) {
		String world = currentWorld();
		boolean removed = waypoints.removeIf(waypoint -> waypoint.world.equals(world) && waypoint.name.equalsIgnoreCase(name));
		if (removed) save();
		return removed;
	}

	/** Removes every waypoint on this world. */
	public int clear() {
		String world = currentWorld();
		int before = waypoints.size();
		waypoints.removeIf(waypoint -> waypoint.world.equals(world));
		save();
		return before - waypoints.size();
	}

	/** The server address, or the singleplayer world's name, so waypoints don't mix between them. */
	public static String currentWorld() {
		Minecraft mc = Minecraft.getInstance();
		if (mc.isLocalServer() && mc.getSingleplayerServer() != null) return "singleplayer:" + mc.getSingleplayerServer().getWorldData().getLevelName();
		if (mc.getCurrentServer() != null) return mc.getCurrentServer().ip.toLowerCase(Locale.ROOT);
		return "unknown";
	}

	public static String currentDimension() {
		Minecraft mc = Minecraft.getInstance();
		return mc.level == null ? "" : mc.level.dimension().identifier().toString();
	}

	public void load() {
		if (!Files.exists(file)) return;
		try {
			for (JsonElement element : JsonParser.parseString(Files.readString(file)).getAsJsonArray()) {
				JsonObject json = element.getAsJsonObject();
				waypoints.add(new Waypoint(json.get("name").getAsString(),
					new BlockPos(json.get("x").getAsInt(), json.get("y").getAsInt(), json.get("z").getAsInt()),
					json.get("world").getAsString(), json.get("dimension").getAsString(),
					json.has("death") && json.get("death").getAsBoolean(),
					json.has("anyHeight") && json.get("anyHeight").getAsBoolean()));
			}
		} catch (IOException | RuntimeException e) {
			FemboyWare.LOGGER.error("Failed to load waypoints", e);
		}
	}

	private void save() {
		JsonArray array = new JsonArray();
		for (Waypoint waypoint : waypoints) {
			JsonObject json = new JsonObject();
			json.addProperty("name", waypoint.name);
			json.addProperty("x", waypoint.pos.getX());
			json.addProperty("y", waypoint.pos.getY());
			json.addProperty("z", waypoint.pos.getZ());
			json.addProperty("world", waypoint.world);
			json.addProperty("dimension", waypoint.dimension);
			json.addProperty("death", waypoint.death);
			json.addProperty("anyHeight", waypoint.anyHeight);
			array.add(json);
		}
		try {
			Files.createDirectories(file.getParent());
			Files.writeString(file, GSON.toJson(array));
		} catch (IOException e) {
			FemboyWare.LOGGER.error("Failed to save waypoints", e);
		}
	}
}
