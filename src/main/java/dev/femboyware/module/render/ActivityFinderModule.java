package dev.femboyware.module.render;

import dev.femboyware.event.Render3DEvent;
import dev.femboyware.manager.CommandManager;
import dev.femboyware.module.Category;
import dev.femboyware.module.Module;
import dev.femboyware.setting.BoolSetting;
import dev.femboyware.setting.ColorSetting;
import dev.femboyware.setting.NumberSetting;
import dev.femboyware.util.ChatUtil;
import dev.femboyware.util.EntityLeakTracker;
import dev.femboyware.util.EntityLeakTracker.Source;
import dev.femboyware.util.EntityLeakTracker.Trace;
import dev.femboyware.util.HiddenLight;
import dev.femboyware.util.Mc;
import dev.femboyware.util.NaturalStructures;
import dev.femboyware.util.RenderUtil;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.core.BlockPos;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * Points out where people are or live underground from entities: the ones the server sends in plain
 * sight behind solid ground, and the ones {@link EntityLeakTracker} caught it hiding. Anti-xray
 * only swaps blocks, so none of this goes through it.
 */
public class ActivityFinderModule extends Module {
	/** This many of one mob in a chunk is a farm or a spawner, not nature. */
	private static final int CROWD = 10;
	private static final int CROWD_WEIGHT = 5;
	private static final int MOST_LABELS = 60;
	private static final long NOTIFY_GAP = 5000;

	private final BoolSetting hidden = add(new BoolSetting("Hidden Entities", "Players and other entities the server shows and then hides, or mentions without showing: unseen miners, riders, throwers", true));
	private final BoolSetting everything = add(new BoolSetting("Show Every Hidden One", "Also show the hidden ones that prove nothing by themselves: ordinary mobs, and anything near the surface. They never mark a chunk", true));
	private final BoolSetting hiddenTracers = add(new BoolSetting("Hidden Tracers", "A line to every hidden one, not only to marked chunks", true));
	private final BoolSetting notifyHidden = add(new BoolSetting("Notify Every Hidden One", "Say what was hidden and where the nearest one is, every few seconds. Busy near mobs", false));
	private final BoolSetting underground = add(new BoolSetting("Buried Entities", "Players, villagers, item frames, minecarts, pets and farm animals underground, where they don't belong", true));
	private final BoolSetting crowds = add(new BoolSetting("Mob Crowds", CROWD + " or more of one mob in an underground chunk: a farm or a stacked spawner", true));
	private final BoolSetting sounds = add(new BoolSetting("Sounds", "Sounds of players and villagers where you see nobody", true));
	private final BoolSetting lights = add(new BoolSetting("Hidden Lights", "Torches, lamps, furnaces and portals glowing inside what's shown as solid rock. Lava, glow lichen, lit ores, amethyst, glow berries, trial chambers and ancient cities are left out", true));
	private final NumberSetting maxY = add(new NumberSetting("Max Y", "Only things at or below this height", 320, -64, 320, 1));
	private final NumberSetting minDepth = add(new NumberSetting("Min Depth", "Blocks below the ground's surface it has to be; 0 shows the surface too", 8, 0, 64, 1));
	private final NumberSetting minScore = add(new NumberSetting("Min Score", "How much a chunk needs before it's marked: a hidden player is 5 or 6, a villager 3, a minecart 2, a hidden torch 1", 5, 1, 30, 1));
	private final NumberSetting keep = add(new NumberSetting("Keep For (s)", "How long to remember what was hidden, heard or used", 180, 10, 1800, 10));
	private final BoolSetting labels = add(new BoolSetting("Labels", "Say what each thing is", true));
	private final BoolSetting tracers = add(new BoolSetting("Tracers", "Lines to marked chunks", true));
	private final BoolSetting notify = add(new BoolSetting("Notify", "Tell you when a chunk is marked", true));
	private final BoolSetting sound = add(new BoolSetting("Alert Sound", "Play a sound with it", true));
	private final ColorSetting hiddenColor = add(new ColorSetting("Hidden Color", "Things the server hides", 0xFFFF4466));
	private final ColorSetting plainColor = add(new ColorSetting("Every Hidden One Color", "Hidden ones that prove nothing by themselves", 0xFFFFE14D));
	private final ColorSetting color = add(new ColorSetting("Color", "Things the server shows", 0xFFFFB347));

	/** One thing to draw. {@code entity} is null for what's no longer there; a weight of 0 never marks a chunk. */
	private record Sign(Vec3 pos, String what, int weight, boolean secret, Entity entity, float width, float height) {
		private Sign(Vec3 pos, String what, int weight, boolean secret, Entity entity) {
			this(pos, what, weight, secret, entity, 0.6f, 0.9f);
		}
	}

	private record Spot(Vec3 pos, int score, String summary) {
	}

	private List<Sign> signs = new ArrayList<>();
	private Map<Long, Spot> spots = new HashMap<>();
	private final Set<Long> told = new HashSet<>();
	private Object level;
	private long hiddenTold;

	public ActivityFinderModule() {
		super("Activity Finder", "Finds bases and hidden players from entities: buried ones, ones the server hides, what they do, and their lights inside solid rock. " + CommandManager.PREFIX + "activity lists it", Category.ESP);
		sound.visibleWhen(() -> notify.get() || notifyHidden.get());
		everything.visibleWhen(hidden::get);
		hiddenTracers.visibleWhen(hidden::get);
		notifyHidden.visibleWhen(hidden::get);
		plainColor.visibleWhen(() -> hidden.get() && everything.get());
	}

	@Override
	protected void onEnable() {
		EntityLeakTracker.setActive(true);
		HiddenLight.setActive(true);
	}

	@Override
	protected void onDisable() {
		EntityLeakTracker.setActive(false);
		HiddenLight.setActive(false);
		signs = new ArrayList<>();
		spots = new HashMap<>();
		told.clear();
	}

	@Override
	public String getInfo() {
		return spots.isEmpty() ? null : Integer.toString(spots.size());
	}

	@Override
	public void onTick() {
		if (mc.level != level) {
			level = mc.level;
			told.clear();
		}
		EntityLeakTracker.tick(keep.getInt() * 1000L);
		if (lights.get()) HiddenLight.tick();
		if (mc.player.tickCount % 10 == 0 && NaturalStructures.ready(mc.options.getEffectiveRenderDistance())) look();
		if (hidden.get() && notifyHidden.get() && System.currentTimeMillis() - hiddenTold > NOTIFY_GAP) tellHidden();
	}

	private void look() {
		List<Sign> found = new ArrayList<>();
		Map<Long, Map<String, Integer>> mobs = new HashMap<>();
		for (Entity entity : mc.level.entitiesForRendering()) {
			// Negative ids are femboyware's own: fake players, pets, cars
			if (entity == mc.player || entity.getId() < 0 || entity.isRemoved() || !buried(entity.position())) continue;
			String name = EntityLeakTracker.name(entity.getType());
			if (entity instanceof net.minecraft.world.entity.Mob) mobs.computeIfAbsent(chunk(entity.position()), key -> new HashMap<>()).merge(name, 1, Integer::sum);
			int weight = EntityLeakTracker.weight(name, entity.getY());
			// What a player rides or wears goes with the player
			if (!underground.get() || weight == 0 || entity.getVehicle() != null) continue;
			String what = entity instanceof net.minecraft.world.entity.player.Player player ? player.getGameProfile().name() : EntityLeakTracker.pretty(name);
			found.add(new Sign(entity.position(), what, weight, false, entity));
		}
		List<Sign> minor = new ArrayList<>();
		for (Trace trace : EntityLeakTracker.traces()) {
			boolean wanted = trace.source == Source.SOUND ? sounds.get() : hidden.get();
			if (!wanted) continue;
			if (trace.weight > 0 && buried(trace.pos)) found.add(new Sign(trace.pos, trace.what, trace.weight, true, null, trace.width, trace.height));
			else if (everything.get() && trace.source != Source.SOUND) minor.add(new Sign(trace.pos, trace.what, 0, true, null, trace.width, trace.height));
		}
		if (lights.get()) {
			for (HiddenLight.Lamp lamp : HiddenLight.lamps()) {
				Vec3 pos = Vec3.atBottomCenterOf(lamp.pos());
				if (buried(pos) && !NaturalStructures.lit(lamp.pos())) found.add(new Sign(pos, lamp.what(), lamp.weight(), true, null));
			}
		}
		// Last, so what matters gets its labels first
		signs = new ArrayList<>(found);
		signs.addAll(minor);

		Map<Long, List<Sign>> byChunk = new HashMap<>();
		for (Sign sign : found) byChunk.computeIfAbsent(chunk(sign.pos), key -> new ArrayList<>()).add(sign);
		if (crowds.get()) {
			mobs.forEach((key, counts) -> counts.forEach((name, count) -> {
				if (count < CROWD) return;
				Vec3 middle = middle(key, name);
				if (NaturalStructures.spawnsNaturally(BlockPos.containing(middle))) return;
				String what = EntityLeakTracker.pretty(name);
				List<Sign> here = byChunk.computeIfAbsent(key, k -> new ArrayList<>());
				here.removeIf(sign -> !sign.secret && sign.what.equals(what));
				here.add(new Sign(middle, "Crowd of " + count + " " + what, CROWD_WEIGHT, false, null));
			}));
		}
		Map<Long, Spot> marked = new HashMap<>();
		byChunk.forEach((key, here) -> {
			// Ten of one thing say little more than three; lights only count for something in numbers
			Map<String, Integer> counts = new LinkedHashMap<>();
			int score = 0;
			here.sort(Comparator.comparingInt(sign -> -sign.weight));
			for (Sign sign : here) if (counts.merge(sign.what, 1, Integer::sum) <= (sign.weight == 1 ? 8 : 3)) score += sign.weight;
			if (score < minScore.getInt()) return;
			Vec3 at = here.get(0).pos;
			marked.put(key, new Spot(at, score, summary(counts)));
		});
		spots = marked;
		if (notify.get()) marked.forEach((key, spot) -> {
			// Bases spill over chunk borders: one message for each 3 by 3
			for (long near : around(key)) if (told.contains(near)) {
				told.add(key);
				return;
			}
			told.add(key);
			ChatUtil.info("Activity Finder: " + spot.summary + " at " + ChatUtil.coords(BlockPos.containing(spot.pos)));
			if (sound.get()) mc.getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.EXPERIENCE_ORB_PICKUP, 1.2f));
		});
	}

	private void tellHidden() {
		Map<String, Integer> what = new HashMap<>();
		Trace nearest = null;
		for (Trace trace : EntityLeakTracker.traces()) {
			if (trace.at <= hiddenTold || trace.source == Source.SOUND) continue;
			what.merge(trace.what, 1, Integer::sum);
			if (nearest == null || trace.pos.distanceToSqr(mc.player.position()) < nearest.pos.distanceToSqr(mc.player.position())) nearest = trace;
		}
		hiddenTold = System.currentTimeMillis();
		if (nearest == null) return;
		ChatUtil.info("Hidden: " + most(what) + ". Nearest is " + nearest.what + " at " + ChatUtil.coords(BlockPos.containing(nearest.pos)));
		if (sound.get()) mc.getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.EXPERIENCE_ORB_PICKUP, 0.9f));
	}

	private Vec3 middle(long chunk, String name) {
		Vec3 sum = Vec3.ZERO;
		int count = 0;
		for (Entity entity : mc.level.entitiesForRendering()) {
			if (chunk(entity.position()) != chunk || !EntityLeakTracker.name(entity.getType()).equals(name)) continue;
			sum = sum.add(entity.position());
			count++;
		}
		return count == 0 ? sum : sum.scale(1.0 / count);
	}

	private static String summary(Map<String, Integer> counts) {
		List<String> parts = new ArrayList<>();
		counts.forEach((what, count) -> {
			if (parts.size() < 4) parts.add(count > 1 ? what + " x" + count : what);
		});
		if (counts.size() > 4) parts.add((counts.size() - 4) + " more");
		return String.join(", ", parts);
	}

	private boolean buried(Vec3 pos) {
		if (pos.y > maxY.get()) return false;
		if (minDepth.getInt() == 0) return true;
		BlockPos block = BlockPos.containing(pos);
		if (!mc.level.getChunkSource().hasChunk(block.getX() >> 4, block.getZ() >> 4)) return true;
		// The nether's top is bedrock all over, so everything there counts
		return mc.level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, block.getX(), block.getZ()) - 1 - block.getY() >= minDepth.getInt();
	}

	private static long chunk(Vec3 pos) {
		return Mc.chunkKey((int) Math.floor(pos.x) >> 4, (int) Math.floor(pos.z) >> 4);
	}

	private static long[] around(long key) {
		int x = (int) key;
		int z = (int) (key >> 32);
		long[] near = new long[9];
		for (int i = 0; i < 9; i++) near[i] = Mc.chunkKey(x + i % 3 - 1, z + i / 3 - 1);
		return near;
	}

	@Override
	public void onRender3D(Render3DEvent event) {
		Vec3 eye = mc.player.getEyePosition();
		Vec3 from = RenderUtil.tracerOrigin(event);
		int drawn = 0;
		for (Sign sign : signs) {
			int c = sign.weight == 0 ? plainColor.get() & 0xFFFFFF : (sign.secret ? hiddenColor.get() : color.get()) & 0xFFFFFF;
			boolean there = sign.entity != null && !sign.entity.isRemoved();
			AABB box = there ? sign.entity.getBoundingBox()
				: new AABB(sign.pos.x - sign.width / 2, sign.pos.y, sign.pos.z - sign.width / 2, sign.pos.x + sign.width / 2, sign.pos.y + sign.height, sign.pos.z + sign.width / 2);
			RenderUtil.drawBox(event, box, c | 0x40000000, c | 0xFF000000, 1.5f, true);
			if (hiddenTracers.get() && sign.secret && !sign.what.startsWith("Hidden light") && !sign.what.startsWith("Sound")) RenderUtil.drawLine(event, from, box.getCenter(), c | 0xB0000000, 1f, true);
			if (!labels.get() || drawn++ >= MOST_LABELS) continue;
			// Bigger further off, so it can still be read
			float scale = (float) Math.clamp(eye.distanceTo(sign.pos) / 13, 0.5, 12);
			RenderUtil.drawText(event, sign.secret ? sign.what + "  " + (int) eye.distanceTo(sign.pos) + "m  Y " + (int) Math.floor(sign.pos.y) : sign.what, new Vec3(box.getCenter().x, box.maxY + 0.3 * scale + 0.2, box.getCenter().z), 0xFF000000 | c, scale);
		}
		for (Spot spot : spots.values()) {
			int c = hiddenColor.get() & 0xFFFFFF;
			RenderUtil.drawBox(event, new AABB(spot.pos.x - 0.15, spot.pos.y + 1, spot.pos.z - 0.15, spot.pos.x + 0.15, spot.pos.y + 200, spot.pos.z + 0.15), c | 0x30000000, c | 0x90000000, 1f, true);
			if (tracers.get()) RenderUtil.drawLine(event, from, spot.pos, c | 0xFF000000, 1.5f, true);
		}
	}

	/** {@code .activity}: the marked places, and which ways of finding things have worked on this server. */
	public void command() {
		if (!isEnabled()) {
			ChatUtil.info("Turn on Activity Finder first");
			return;
		}
		if (spots.isEmpty()) ChatUtil.info("Activity Finder: nothing marked around you");
		spots.values().stream().sorted(Comparator.comparingInt(spot -> -spot.score)).limit(8)
			.forEach(spot -> ChatUtil.info(spot.score + " points at " + ChatUtil.coords(BlockPos.containing(spot.pos)) + ": " + spot.summary));
		Map<Source, Map<String, Integer>> counts = EntityLeakTracker.counts();
		ChatUtil.info("What this server has given away since you turned it on:" + (counts.isEmpty() ? " nothing yet" : ""));
		counts.forEach((source, what) -> ChatUtil.info("  " + what.values().stream().mapToInt(Integer::intValue).sum() + "x " + source.label + ": " + most(what)));
		int plain = 0, shallow = 0, weak = 0;
		for (Trace trace : EntityLeakTracker.traces()) {
			if (trace.weight == 0) plain++;
			else if (!buried(trace.pos)) shallow++;
			else if (!spots.containsKey(chunk(trace.pos))) weak++;
		}
		if (plain + shallow + weak == 0) return;
		List<String> why = new ArrayList<>();
		if (plain > 0) why.add(plain + " ordinary mobs");
		if (shallow > 0) why.add(shallow + " less than " + minDepth.getInt() + " blocks underground or above Max Y");
		if (weak > 0) why.add(weak + " too little on their own (Min Score is " + minScore.getInt() + ")");
		ChatUtil.info("Not marked, of the ones from the last " + keep.getInt() + " s: " + String.join(", ", why));
	}

	/** The commonest first, six at most. */
	private static String most(Map<String, Integer> what) {
		List<Map.Entry<String, Integer>> sorted = new ArrayList<>(what.entrySet());
		sorted.sort(Map.Entry.<String, Integer>comparingByValue().reversed());
		List<String> parts = new ArrayList<>();
		for (Map.Entry<String, Integer> one : sorted.subList(0, Math.min(6, sorted.size()))) parts.add(one.getValue() + " " + one.getKey());
		if (sorted.size() > 6) parts.add((sorted.size() - 6) + " other kinds");
		return String.join("; ", parts);
	}
}
