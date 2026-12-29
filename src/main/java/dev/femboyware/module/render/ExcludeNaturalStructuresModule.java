package dev.femboyware.module.render;

import dev.femboyware.FemboyWare;
import dev.femboyware.event.Render3DEvent;
import dev.femboyware.manager.CommandManager;
import dev.femboyware.module.Category;
import dev.femboyware.module.Module;
import dev.femboyware.module.utility.SeedCrackerModule;
import dev.femboyware.setting.BoolSetting;
import dev.femboyware.setting.ColorSetting;
import dev.femboyware.setting.EnumSetting;
import dev.femboyware.setting.NumberSetting;
import dev.femboyware.setting.StringSetting;
import dev.femboyware.util.BlockEntityLeakTracker;
import dev.femboyware.util.ChatUtil;
import dev.femboyware.util.NaturalStructures;
import dev.femboyware.util.NaturalStructures.Place;
import dev.femboyware.util.NaturalStructures.Room;
import dev.femboyware.util.RenderUtil;
import java.util.HashSet;
import java.util.List;
import java.util.OptionalLong;
import java.util.Set;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.SpawnerBlockEntity;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.levelgen.WorldOptions;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * While this is on, every base finder, block ESP and Loot Drop leave out what the world made itself:
 * all of the game's structures, and dungeons, worked out from the seed typed in here (see
 * {@link NaturalStructures}). It can also show them.
 */
public class ExcludeNaturalStructuresModule extends Module {
	/** Closer than this, a structure is drawn room by room. */
	private static final int ROOMS_WITHIN = 200;

	public enum Show { NOTHING, CHAMBERS_AND_DUNGEONS, EVERYTHING }

	private final StringSetting seed = add(new StringSetting("Seed", "The world's seed. " + CommandManager.PREFIX + "seed copies the ones Seed Cracker has found", "2110256472561097525"));
	private final EnumSetting<Show> show = add(new EnumSetting<>("Show", "Box what's being left out: nothing, only trial chambers and dungeons, or every structure. Dungeons show once their spawner loads", Show.NOTHING));
	private final NumberSetting range = add(new NumberSetting("Range", "How many blocks away to show them", 500, 100, 2000, 50)).visibleWhen(() -> !show.is(Show.NOTHING));
	private final BoolSetting tracers = add(new BoolSetting("Tracers", "Lines to each one", false)).visibleWhen(() -> !show.is(Show.NOTHING));
	private final ColorSetting structureColor = add(new ColorSetting("Structure Color", "Trial chambers and other structures", 0xFFFF9A3C)).visibleWhen(() -> !show.is(Show.NOTHING));
	private final ColorSetting dungeonColor = add(new ColorSetting("Dungeon Color", "Dungeons", 0xFF6BE36B)).visibleWhen(() -> !show.is(Show.NOTHING));

	private List<Place> places = List.of();
	private final Set<BlockPos> dungeons = new HashSet<>();
	private ClientLevel warnedIn;
	private String warnedSeed;

	public ExcludeNaturalStructuresModule() {
		super("Exclude Natural Structures", "Every base finder, Block Esp and Loot Drop skip what the world made itself: natural spawners, trial chambers, ancient cities and all other structures. Put the world's seed in it", Category.ESP);
	}

	/** The seed to leave structures out by, or empty when this is off or has none in it. */
	public OptionalLong activeSeed() {
		return isEnabled() ? WorldOptions.parseSeed(seed.get()) : OptionalLong.empty();
	}

	@Override
	public String getInfo() {
		return NaturalStructures.broken() ? "failed" : WorldOptions.parseSeed(seed.get()).isEmpty() ? "no seed" : null;
	}

	@Override
	protected void onDisable() {
		places = List.of();
		dungeons.clear();
		warnedIn = null;
	}

	@Override
	public void onTick() {
		if (mc.player.tickCount % 10 != 0) return;
		checkSeed();
		dungeons.clear();
		places = show.is(Show.NOTHING) ? List.of() : NaturalStructures.around(range.getInt()).stream()
			.filter(place -> show.is(Show.EVERYTHING) || place.name().equals("trial_chambers")).toList();
		if (show.is(Show.NOTHING)) return;
		// Ones the server sent but hid, then ones in the chunks themselves
		BlockEntityLeakTracker.view().forEach((pos, entry) -> {
			if (entry.block() == Blocks.SPAWNER) dungeon(pos);
		});
		int radius = mc.options.getEffectiveRenderDistance(), x = mc.player.getBlockX() >> 4, z = mc.player.getBlockZ() >> 4;
		for (int cx = x - radius; cx <= x + radius; cx++) {
			for (int cz = z - radius; cz <= z + radius; cz++) {
				LevelChunk chunk = mc.level.getChunkSource().getChunkNow(cx, cz);
				if (chunk != null) chunk.getBlockEntities().forEach((pos, entity) -> {
					if (entity instanceof SpawnerBlockEntity) dungeon(pos);
				});
			}
		}
	}

	private void dungeon(BlockPos pos) {
		if (pos.closerThan(mc.player.blockPosition(), range.get()) && NaturalStructures.isDungeonSpot(pos)) dungeons.add(pos.immutable());
	}

	/** With another world's seed it would leave out the wrong places, so say so once. */
	private void checkSeed() {
		if (mc.level == warnedIn && seed.get().equals(warnedSeed)) return;
		OptionalLong typed = activeSeed();
		Long here = FemboyWare.getModules().get(SeedCrackerModule.class).seedHere();
		if (typed.isEmpty() || here == null) return;
		warnedIn = mc.level;
		warnedSeed = seed.get();
		// Only the lower 48 bits decide where structures go, and sometimes they're all Seed Cracker knows
		if ((here ^ typed.getAsLong()) << 16 != 0) ChatUtil.chat("Exclude Natural Structures has another world's seed in it. Seed Cracker says this one's is " + here);
	}

	@Override
	public void onRender3D(Render3DEvent event) {
		Vec3 eye = mc.player.getEyePosition();
		int color = structureColor.get();
		for (Place place : places) {
			AABB bounds = box(place.bounds());
			if (Math.sqrt(bounds.distanceToSqr(eye)) < ROOMS_WITHIN) {
				for (Room room : place.rooms()) RenderUtil.drawBox(event, box(room.box()), color & 0xFFFFFF | 0x10000000, color, 1.5f, true);
			} else {
				RenderUtil.drawBox(event, bounds, color & 0xFFFFFF | 0x18000000, color, 1.5f, true);
			}
			mark(event, eye, title(place.name()), bounds, color);
		}
		for (BlockPos pos : dungeons) {
			AABB room = new AABB(pos).inflate(3, 0, 3).expandTowards(0, 3, 0);
			RenderUtil.drawBox(event, room, dungeonColor.get() & 0xFFFFFF | 0x18000000, dungeonColor.get(), 1.5f, true);
			mark(event, eye, "Dungeon", room, dungeonColor.get());
		}
	}

	/** ancient_city as Ancient City. */
	private static String title(String id) {
		StringBuilder title = new StringBuilder();
		for (String word : id.split("_")) title.append(title.isEmpty() ? "" : " ").append(Character.toUpperCase(word.charAt(0))).append(word.substring(1));
		return title.toString();
	}

	private void mark(Render3DEvent event, Vec3 eye, String name, AABB box, int color) {
		Vec3 middle = box.getCenter();
		double distance = eye.distanceTo(middle);
		if (tracers.get()) RenderUtil.drawLine(event, RenderUtil.tracerOrigin(event), middle, color, 1.5f, true);
		// Bigger further off, so it can still be read
		float scale = (float) Math.clamp(distance / 13, 0.5, 60);
		RenderUtil.drawText(event, name + "  " + (int) distance + "m  Y " + (int) Math.floor(middle.y), middle, color | 0xFF000000, scale);
	}

	private static AABB box(BoundingBox box) {
		return new AABB(box.minX(), box.minY(), box.minZ(), box.maxX() + 1, box.maxY() + 1, box.maxZ() + 1);
	}
}
