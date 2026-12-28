package dev.femboyware.util;

import it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.ints.IntList;
import java.util.ArrayList;
import java.util.Collection;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.protocol.game.ClientboundAddEntityPacket;
import net.minecraft.network.protocol.game.ClientboundBlockDestructionPacket;
import net.minecraft.network.protocol.game.ClientboundDamageEventPacket;
import net.minecraft.network.protocol.game.ClientboundSetEntityLinkPacket;
import net.minecraft.network.protocol.game.ClientboundSetPassengersPacket;
import net.minecraft.network.protocol.game.ClientboundSoundPacket;
import net.minecraft.network.protocol.game.ClientboundTakeItemEntityPacket;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;

/**
 * Remembers entities the server gave away and then hid, and ones it only let slip: an unseen miner,
 * rider or thrower, or a sound a player makes where none can be seen. Entities only, no blocks. Activity Finder draws it. Main thread only, and it only reads what the
 * server already sent: an entity the server never mentions in any way can't be found by anyone.
 */
public final class EntityLeakTracker {
	public enum Source {
		FLASH("shown, then hidden at once"),
		HIDDEN("hidden while still in range"),
		MOVED("moved while hidden"),
		RIDER("riding something, unseen"),
		OWNER("threw or shot something, unseen"),
		LEASH("holding a lead, unseen"),
		HITTER("hit something, unseen"),
		PICKUP("picked something up, unseen"),
		MINING("mining, unseen"),
		SOUND("sounds of someone unseen");

		public final String label;

		Source(String label) {
			this.label = label;
		}
	}

	/** One thing in one place. */
	public static final class Trace {
		public final Source source;
		public final String what;
		/** How much it says that a player is or was here. */
		public final int weight;
		public Vec3 pos;
		public long at;
		/** How big it is, for its box. */
		public float width = 0.6f, height = 0.9f;

		private Trace(Source source, String what, int weight, Vec3 pos) {
			this.source = source;
			this.what = what;
			this.weight = weight;
			this.pos = pos;
			this.at = System.currentTimeMillis();
		}
	}

	private record Seen(EntityType<?> type, Vec3 pos, long at) {
	}

	/** An entity id something pointed to that wasn't there. It may only be a packet behind, so it's looked at again later. */
	private record Missing(int id, Vec3 pos, Source source, String what, int weight, long due) {
	}

	private static final Minecraft mc = Minecraft.getInstance();
	/** After joining or a teleport everything loads and unloads at once, which says nothing. */
	private static final long QUIET = 3000;
	private static final long FLASH = 500;
	private static final long WAIT = 750;
	private static final int MOST = 2000;
	/** Animals wander under ledges and into cave mouths, but not on their own below this. */
	private static final int ANIMAL_Y = 40;
	private static final Set<String> ANIMALS = Set.of("cat", "wolf", "parrot", "horse", "donkey", "mule", "llama", "camel", "cow", "pig", "sheep", "chicken", "rabbit", "mooshroom", "bee");
	/** Closer than this, it's you or something you can see for yourself. */
	private static final double OWN = 7;

	/** Come and go by themselves within seconds. */
	private static final Set<String> SHORT_LIVED = Set.of("item", "experience_orb", "arrow", "spectral_arrow", "trident", "snowball", "egg", "ender_pearl",
		"eye_of_ender", "splash_potion", "lingering_potion", "potion", "experience_bottle", "fishing_bobber", "firework_rocket", "wind_charge", "breeze_wind_charge",
		"lightning_bolt", "falling_block", "tnt", "area_effect_cloud", "fireball", "small_fireball", "shulker_bullet", "llama_spit", "evoker_fangs", "wither_skull", "dragon_fireball");
	/** What a thrower's id comes with, and how much an unseen one says: skeletons shoot arrows too. */
	private static final Map<String, Integer> THROWN = Map.ofEntries(Map.entry("ender_pearl", 4), Map.entry("fishing_bobber", 5), Map.entry("splash_potion", 3),
		Map.entry("lingering_potion", 4), Map.entry("experience_bottle", 5), Map.entry("wind_charge", 4), Map.entry("firework_rocket", 4), Map.entry("snowball", 2),
		Map.entry("egg", 4), Map.entry("trident", 2), Map.entry("arrow", 1), Map.entry("spectral_arrow", 3));

	private static final Int2ObjectOpenHashMap<Seen> SEEN = new Int2ObjectOpenHashMap<>();
	private static final Int2ObjectOpenHashMap<String> GONE = new Int2ObjectOpenHashMap<>();
	private static final Map<Object, Trace> TRACES = new HashMap<>();
	private static final List<Missing> MISSING = new ArrayList<>();
	private static final Map<Source, Map<String, Integer>> COUNTS = new EnumMap<>(Source.class);
	private static boolean active;
	private static long quietUntil;
	private static Vec3 lastPos;

	private EntityLeakTracker() {
	}

	public static void setActive(boolean on) {
		active = on;
		reset();
		COUNTS.clear();
	}

	public static Collection<Trace> traces() {
		return TRACES.values();
	}

	/** What was noticed in each way since it was turned on, and how often. */
	public static Map<Source, Map<String, Integer>> counts() {
		return COUNTS;
	}

	/** Another world, or everything around you just changed. */
	public static void reset() {
		SEEN.clear();
		GONE.clear();
		TRACES.clear();
		MISSING.clear();
		HiddenLight.clear();
		lastPos = null;
		quietUntil = System.currentTimeMillis() + QUIET;
	}

	private static boolean off() {
		return !active || mc.level == null || mc.player == null;
	}

	private static boolean quiet() {
		return System.currentTimeMillis() < quietUntil;
	}

	public static void tick(long keepMillis) {
		if (off()) return;
		Vec3 pos = mc.player.position();
		if (lastPos != null && lastPos.distanceToSqr(pos) > 64 * 64) {
			quietUntil = System.currentTimeMillis() + QUIET;
			MISSING.clear();
		}
		lastPos = pos;
		long now = System.currentTimeMillis();
		TRACES.values().removeIf(trace -> now - trace.at > keepMillis);
		for (Iterator<Missing> all = MISSING.iterator(); all.hasNext(); ) {
			Missing missing = all.next();
			if (now < missing.due) continue;
			all.remove();
			if (mc.level.getEntity(missing.id) == null) entity(missing.id, missing.source, missing.what, missing.weight, missing.pos);
		}
	}

	// ---------------------------------------------------------------- entities

	public static void onAdd(ClientboundAddEntityPacket packet) {
		if (off() || packet.getId() == mc.player.getId()) return;
		Vec3 pos = new Vec3(packet.getX(), packet.getY(), packet.getZ());
		if (SEEN.size() > 20_000) SEEN.clear();
		SEEN.put(packet.getId(), new Seen(packet.getType(), pos, System.currentTimeMillis()));
		TRACES.remove(packet.getId());
		String name = name(packet.getType());
		Integer weight = THROWN.get(name);
		// Their extra number is whoever threw them, 0 for nobody
		if (weight != null && packet.getData() != 0) missing(packet.getData(), pos, Source.OWNER, "threw " + pretty(name), weight);
	}

	/** Called before they're taken out, so they can still be looked at. */
	public static void onRemove(IntList ids) {
		if (off()) return;
		for (int i = 0; i < ids.size(); i++) {
			int id = ids.getInt(i);
			Seen seen = SEEN.remove(id);
			Entity entity = mc.level.getEntity(id);
			if (entity == null && seen == null || id == mc.player.getId()) continue;
			EntityType<?> type = entity != null ? entity.getType() : seen.type;
			String name = name(type);
			Vec3 pos = entity != null ? entity.position() : seen.pos;
			if (GONE.size() > 5000) GONE.clear();
			GONE.put(id, name);
			if (quiet() || SHORT_LIVED.contains(name) || entity instanceof LivingEntity living && living.isDeadOrDying()) continue;
			boolean player = type == EntityType.PLAYER;
			String who = player && entity instanceof Player someone ? someone.getGameProfile().name() : pretty(name);
			if (seen != null && System.currentTimeMillis() - seen.at < FLASH) {
				entity(id, Source.FLASH, who, player ? 6 : weight(name, pos.y), pos);
				size(id, type);
			} else if (wellInRange(pos, type)) {
				entity(id, Source.HIDDEN, who, player ? 5 : weight(name, pos.y), pos);
				size(id, type);
			}
		}
	}

	private static void size(int id, EntityType<?> type) {
		Trace trace = TRACES.get(id);
		if (trace == null) return;
		trace.width = Math.max(0.3f, type.getWidth());
		trace.height = Math.max(0.3f, type.getHeight());
	}

	/** The server gives a position for an entity: only worth something when it's one you can't see. */
	public static void onPosition(int id, Vec3 pos) {
		if (off() || id == mc.player.getId() || mc.level.getEntity(id) != null) return;
		String name = GONE.get(id);
		boolean player = "player".equals(name);
		entity(id, Source.MOVED, name == null ? "Something" : pretty(name), player ? 6 : name == null ? 3 : Math.max(1, weight(name, pos.y)), pos);
	}

	public static void onPassengers(ClientboundSetPassengersPacket packet) {
		if (off()) return;
		Entity vehicle = mc.level.getEntity(packet.getVehicle());
		if (vehicle == null) return;
		for (int id : packet.getPassengers()) {
			if (mc.level.getEntity(id) == null) missing(id, vehicle.position(), Source.RIDER, "riding " + pretty(name(vehicle.getType())), 4);
		}
	}

	public static void onLink(ClientboundSetEntityLinkPacket packet) {
		if (off() || packet.getDestId() == 0) return;
		Entity leashed = mc.level.getEntity(packet.getSourceId());
		if (leashed != null) missing(packet.getDestId(), leashed.position(), Source.LEASH, "leading " + pretty(name(leashed.getType())), 5);
	}

	public static void onDamage(ClientboundDamageEventPacket packet) {
		if (off() || packet.sourceCauseId() < 0) return;
		Entity victim = mc.level.getEntity(packet.entityId());
		if (victim == null || victim == mc.player) return;
		// Mobs fight each other too; only a player's hit is worth more
		boolean player = packet.sourceType().is(net.minecraft.world.damagesource.DamageTypes.PLAYER_ATTACK);
		missing(packet.sourceCauseId(), victim.position(), Source.HITTER, "hit " + pretty(name(victim.getType())), player ? 6 : 1);
	}

	public static void onPickup(ClientboundTakeItemEntityPacket packet) {
		if (off()) return;
		Entity item = mc.level.getEntity(packet.getItemId());
		if (item != null) missing(packet.getPlayerId(), item.position(), Source.PICKUP, "picked up " + pretty(name(item.getType())), 4);
	}

	public static void onMining(ClientboundBlockDestructionPacket packet) {
		if (off() || packet.getProgress() < 0 || packet.getProgress() > 9) return;
		Vec3 pos = Vec3.atCenterOf(packet.getPos());
		// Some servers draw cracks on your own blocks under a made-up id
		if (packet.getId() == mc.player.getId() || mc.level.getEntity(packet.getId()) != null || playerNear(pos, OWN)) return;
		entity(packet.getId(), Source.MINING, "Mining", 6, pos);
	}

	private static void missing(int id, Vec3 pos, Source source, String what, int weight) {
		if (id == mc.player.getId() || mc.level.getEntity(id) != null || quiet() || MISSING.size() > MOST) return;
		MISSING.add(new Missing(id, pos, source, what, weight, System.currentTimeMillis() + WAIT));
	}

	private static void entity(int id, Source source, String what, int weight, Vec3 pos) {
		if (source == Source.RIDER || source == Source.OWNER || source == Source.LEASH || source == Source.HITTER || source == Source.PICKUP) {
			String name = GONE.get(id);
			what = (name == null ? "Unseen, " : pretty(name) + ", ") + what;
		}
		put(id, new Trace(source, what, weight, pos));
	}

	// ---------------------------------------------------------------- sounds

	public static void onSound(ClientboundSoundPacket packet) {
		if (off() || quiet()) return;
		String sound = path(packet.getSound().value());
		int weight = soundWeight(sound);
		if (weight == 0) return;
		Vec3 pos = new Vec3(packet.getX(), packet.getY(), packet.getZ());
		if (playerNear(pos, OWN)) return;
		put("s" + sound + BlockPos.containing(pos).asLong(), new Trace(Source.SOUND, "Sound: " + pretty(sound.substring(sound.indexOf('.') + 1).replace('.', ' ')), weight, pos));
	}

	/** How much a sound says a player made it; 0 for what mobs and nature make. */
	private static int soundWeight(String sound) {
		if (sound.startsWith("entity.player.") || sound.startsWith("item.")) {
			// Any swimmer splashes with the player's sounds
			return sound.contains("splash") || sound.contains("swim") ? 0 : 5;
		}
		return switch (sound) {
			case "entity.experience_orb.pickup", "entity.ender_pearl.throw", "entity.experience_bottle.throw", "entity.fishing_bobber.throw", "entity.fishing_bobber.retrieve",
				"entity.firework_rocket.launch", "entity.villager.trade", "entity.villager.yes", "entity.item_frame.add_item", "entity.item_frame.place", "entity.armor_stand.place",
				"entity.painting.place", "entity.sheep.shear", "entity.cow.milk", "entity.tnt.primed" -> 4;
			case "entity.item.pickup", "entity.generic.eat", "entity.generic.drink", "entity.generic.explode" -> 3;
			case "entity.villager.work_farmer", "entity.villager.work_librarian", "entity.villager.ambient", "entity.villager.no", "entity.minecart.riding", "entity.iron_golem.hurt",
				"entity.iron_golem.death" -> 2;
			default -> 0;
		};
	}

	// ---------------------------------------------------------------- helpers

	private static void put(Object key, Trace trace) {
		Trace old = TRACES.put(key, trace);
		if (old == null || old.source != trace.source) COUNTS.computeIfAbsent(trace.source, source -> new HashMap<>()).merge(trace.what, 1, Integer::sum);
		if (TRACES.size() <= MOST) return;
		TRACES.entrySet().stream().min(Map.Entry.comparingByValue((a, b) -> Long.compare(a.at, b.at))).ifPresent(oldest -> TRACES.remove(oldest.getKey()));
	}

	/** You or anyone you can see: then it's no secret who did it. */
	private static boolean playerNear(Vec3 pos, double range) {
		for (Player player : mc.level.players()) if (player.distanceToSqr(pos) < range * range) return true;
		return false;
	}

	/** Far enough inside its range that walking off can't be why it went. Servers cut the ranges down, mobs' more than players'. */
	private static boolean wellInRange(Vec3 pos, EntityType<?> type) {
		double range = Math.min(type == EntityType.PLAYER ? 80 : 36, mc.options.getEffectiveRenderDistance() * 16 - 24);
		return Math.hypot(pos.x - mc.player.getX(), pos.z - mc.player.getZ()) < range;
	}

	/**
	 * How much one kind of entity underground says someone lives there: 0 for what's there anyway.
	 * Mineshafts have chest minecarts, so those say little.
	 */
	public static int weight(String name, double y) {
		if (ANIMALS.contains(name)) return y > ANIMAL_Y ? 0 : 2;
		if (name.endsWith("boat") || name.endsWith("raft")) return 2;
		return switch (name) {
			case "player" -> 5;
			case "villager", "item_frame", "glow_item_frame", "armor_stand", "leash_knot", "end_crystal", "hopper_minecart", "furnace_minecart", "ender_pearl", "wandering_trader",
				"copper_golem", "happy_ghast" -> 3;
			case "minecart", "tnt_minecart", "painting", "iron_golem", "snow_golem", "allay", "tnt" -> 2;
			case "chest_minecart", "text_display", "item_display", "block_display", "interaction" -> 1;
			default -> 0;
		};
	}

	public static String name(EntityType<?> type) {
		return BuiltInRegistries.ENTITY_TYPE.getKey(type).getPath();
	}

	private static String path(SoundEvent sound) {
		return sound.location().getPath();
	}

	public static String pretty(String id) {
		String words = id.replace('_', ' ');
		return words.isEmpty() ? words : Character.toUpperCase(words.charAt(0)) + words.substring(1);
	}
}
