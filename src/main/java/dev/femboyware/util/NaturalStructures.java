package dev.femboyware.util;

import dev.femboyware.FemboyWare;
import dev.femboyware.module.render.ExcludeNaturalStructuresModule;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.OptionalLong;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.PriorityBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.function.Predicate;
import java.util.stream.Stream;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.LayeredRegistryAccess;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.data.worldgen.placement.CavePlacements;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.RegistryDataLoader;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.RegistryLayer;
import net.minecraft.server.packs.PackType;
import net.minecraft.server.packs.repository.PackRepository;
import net.minecraft.server.packs.repository.ServerPacksSource;
import net.minecraft.server.packs.resources.MultiPackResourceManager;
import net.minecraft.tags.TagLoader;
import net.minecraft.util.datafix.DataFixers;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelHeightAccessor;
import net.minecraft.world.level.biome.FeatureSorter;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.chunk.ChunkGeneratorStructureState;
import net.minecraft.world.level.dimension.LevelStem;
import net.minecraft.world.level.levelgen.GenerationStep;
import net.minecraft.world.level.levelgen.LegacyRandomSource;
import net.minecraft.world.level.levelgen.NoiseBasedChunkGenerator;
import net.minecraft.world.level.levelgen.RandomState;
import net.minecraft.world.level.levelgen.WorldgenRandom;
import net.minecraft.world.level.levelgen.XoroshiroRandomSource;
import net.minecraft.world.level.levelgen.presets.WorldPresets;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.levelgen.structure.Structure;
import net.minecraft.world.level.levelgen.structure.StructurePiece;
import net.minecraft.world.level.levelgen.structure.StructureSet;
import net.minecraft.world.level.levelgen.structure.StructureStart;
import net.minecraft.world.level.levelgen.structure.pieces.StructurePieceSerializationContext;
import net.minecraft.world.level.levelgen.structure.structures.MineshaftPieces;
import net.minecraft.world.level.levelgen.structure.structures.NetherFortressPieces;
import net.minecraft.world.level.levelgen.structure.structures.StrongholdPieces;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplateManager;
import net.minecraft.world.level.storage.LevelStorageSource;

/**
 * Every structure the world made itself, room by room, and the dungeons, worked out from its seed
 * with the game's own generator, so finders can tell them from what players built. Only while
 * {@link ExcludeNaturalStructuresModule} is on.
 *
 * <p>A block counts as natural when it's inside a structure that's built with that kind of block, so
 * a shulker box in an ancient city is still somebody's. Dungeons aren't structures to the game: each
 * chunk tries 14 spots, and the spawner sits exactly on the spot. Which of them had room depends on
 * the caves, so one only counts once there's a spawner there.
 */
public final class NaturalStructures {
	/** One part of a structure, what it's built with, and whether it comes with lights. */
	public record Room(BoundingBox box, Set<Block> blocks, boolean lit) {
	}

	/** {@code name} is the game's id for it, like ancient_city; {@code bounds} holds all of {@code rooms}. */
	public record Place(String name, BoundingBox bounds, List<Room> rooms, boolean anyHeight) {
		/** Some are only given a height once their chunk exists, and all of those are on the surface or the sea floor. */
		boolean holds(BoundingBox box, BlockPos pos) {
			return pos.getX() >= box.minX() && pos.getX() <= box.maxX() && pos.getZ() >= box.minZ() && pos.getZ() <= box.maxZ()
				&& (anyHeight ? pos.getY() >= SEA_FLOOR : pos.getY() >= box.minY() && pos.getY() <= box.maxY());
		}
	}

	private static final Minecraft mc = Minecraft.getInstance();
	/** Chunks a structure can reach from the one it starts in. */
	private static final int REACH = 9;
	/** Chunks to a side worked out at a time. */
	private static final int CELL = 16;
	private static final int BOTTOM = -64, HEIGHT = 384, SEA_FLOOR = 5;
	/** Chests in a dungeon are at most this far from its spawner. */
	private static final int DUNGEON_ROOM = 3;
	/** How far from a spawner its mobs still count as its own. */
	private static final int MOBS_WANDER = 12;

	private static final Set<String> ANY_HEIGHT = Set.of("shipwreck", "shipwreck_beached", "ocean_ruin_cold", "ocean_ruin_warm", "buried_treasure", "igloo",
		"desert_pyramid", "jungle_pyramid", "swamp_hut");
	/** What the ones built by code instead of from files are made with, as far as any finder looks for it. */
	private static final Map<String, Set<Block>> BUILT = Map.of(
		"mineshaft", Set.of(Blocks.TORCH, Blocks.WALL_TORCH, Blocks.COBWEB, Blocks.RAIL),
		"stronghold", Set.of(Blocks.TORCH, Blocks.WALL_TORCH, Blocks.COBWEB, Blocks.CHEST, Blocks.LADDER, Blocks.IRON_BARS, Blocks.IRON_DOOR, Blocks.STONE_BUTTON,
			Blocks.BOOKSHELF, Blocks.END_PORTAL_FRAME, Blocks.END_PORTAL, Blocks.LAVA),
		"fortress", Set.of(Blocks.CHEST, Blocks.NETHER_WART, Blocks.LAVA),
		"monument", Set.of(Blocks.SEA_LANTERN, Blocks.GOLD_BLOCK, Blocks.WET_SPONGE, Blocks.PRISMARINE),
		"desert_pyramid", Set.of(Blocks.CHEST, Blocks.TNT, Blocks.STONE_PRESSURE_PLATE, Blocks.SUSPICIOUS_SAND),
		"jungle_pyramid", Set.of(Blocks.CHEST, Blocks.DISPENSER, Blocks.TRIPWIRE, Blocks.TRIPWIRE_HOOK, Blocks.REDSTONE_WIRE, Blocks.REPEATER, Blocks.STICKY_PISTON,
			Blocks.PISTON_HEAD, Blocks.LEVER),
		"swamp_hut", Set.of(Blocks.CAULDRON, Blocks.CRAFTING_TABLE, Blocks.POTTED_RED_MUSHROOM),
		"buried_treasure", Set.of(Blocks.CHEST),
		"trail_ruins", Set.of(Blocks.SUSPICIOUS_GRAVEL));

	private static NaturalStructures current;
	private static int version;
	private static long checkedAt;
	private static Level checkedLevel;
	private static volatile boolean failed;
	/** The place of each dungeon feature in the game's order, which its random numbers depend on. */
	private static volatile int[] dungeonOrder;

	private final long seed;
	private final ResourceKey<LevelStem> dimension;
	private final Map<Long, List<Place>> cells = new ConcurrentHashMap<>();
	/** Cells asked for, and whether they were wanted at once. */
	private final Map<Long, Boolean> asked = new HashMap<>();
	private final Long2ObjectOpenHashMap<long[]> dungeonSpots = new Long2ObjectOpenHashMap<>();
	private World world;

	private NaturalStructures(long seed, ResourceKey<LevelStem> dimension) {
		this.seed = seed;
		this.dimension = dimension;
	}

	// ---------------------------------------------------------------- asking, on the main thread

	/**
	 * Whether everything within {@code chunks} of you is worked out. Also true when it never will be:
	 * turned off, or no seed. Wait for this before judging blocks.
	 */
	public static boolean ready(int chunks) {
		refresh();
		if (current == null || failed) return true;
		boolean ready = current.load(chunks + REACH, true);
		// A little further than needed, so nothing has to wait while you fly
		current.load(chunks + REACH + CELL / 2, true);
		return ready;
	}

	/** Whether the game's generator couldn't be loaded, so nothing is left out. */
	public static boolean broken() {
		return failed;
	}

	/** Goes up when the seed or dimension changes, so what was judged before should be judged again. */
	public static int version() {
		refresh();
		return version;
	}

	/** Whether the world made this block. Air means one that's hidden, and only known from its light. */
	public static boolean natural(BlockPos pos, Block block) {
		if (current == null || failed) return false;
		if (block == Blocks.AIR) return lit(pos);
		if (block == Blocks.SPAWNER && current.dungeonSpot(pos) || block == Blocks.CHEST && current.dungeonChest(pos)) return true;
		return grows(pos, block) || current.anyRoom(pos, room -> room.blocks.contains(block));
	}

	/** Not from a structure, but nature's all the same: sculk spreads far past an ancient city's walls. */
	private static boolean grows(BlockPos pos, Block block) {
		if (block == Blocks.BEE_NEST) return true;
		String home = block == Blocks.SCULK_SENSOR || block == Blocks.SCULK_CATALYST || block == Blocks.SCULK_SHRIEKER ? "deep_dark"
			: BuiltInRegistries.BLOCK.getKey(block).getPath().equals("potent_sulfur") ? "sulfur_caves" : null;
		return home != null && mc.level.getBiome(pos).unwrapKey().map(key -> key.identifier().getPath().equals(home)).orElse(false);
	}

	/** Whether this is in a structure that comes with lights. */
	public static boolean lit(BlockPos pos) {
		if (current == null || failed) return false;
		return current.anyRoom(pos, Room::lit);
	}

	/** Whether this is in a structure whose lights switch on and off by themselves. */
	public static boolean flickers(BlockPos pos) {
		if (current == null || failed) return false;
		return current.anyRoom(pos, room -> room.blocks.contains(Blocks.TRIAL_SPAWNER) || room.blocks.contains(Blocks.REDSTONE_LAMP));
	}

	/** Whether mobs here most likely came out of a natural spawner, or with their structure. */
	public static boolean spawnsNaturally(BlockPos pos) {
		if (current == null || failed) return false;
		return current.nearSpawner(pos) || current.anyRoom(pos, room -> room.blocks.contains(Blocks.TRIAL_SPAWNER) || room.blocks.contains(Blocks.PRISMARINE));
	}

	/** Whether {@code pos} is where one of the chunk's dungeons would have its spawner. */
	public static boolean isDungeonSpot(BlockPos pos) {
		return current != null && !failed && current.dungeonSpot(pos);
	}

	/** Every structure worked out so far within {@code blocks}; asks for the rest. */
	public static List<Place> around(int blocks) {
		refresh();
		if (current == null || failed) return List.of();
		current.load((blocks >> 4) + REACH, false);
		List<Place> found = new ArrayList<>();
		BlockPos me = mc.player.blockPosition();
		for (List<Place> cell : current.cells.values()) {
			for (Place place : cell) {
				BlockPos middle = place.bounds.getCenter();
				if (Math.hypot(middle.getX() - me.getX(), middle.getZ() - me.getZ()) <= blocks) found.add(place);
			}
		}
		return found;
	}

	private static void refresh() {
		long now = System.currentTimeMillis();
		if (mc.level == checkedLevel && now - checkedAt < 500) return;
		checkedLevel = mc.level;
		checkedAt = now;
		ResourceKey<LevelStem> dimension = mc.level == null || mc.player == null ? null : dimension(mc.level);
		OptionalLong seed = dimension == null ? OptionalLong.empty() : FemboyWare.getModules().get(ExcludeNaturalStructuresModule.class).activeSeed();
		if (seed.isEmpty() ? current == null : current != null && current.seed == seed.getAsLong() && current.dimension == dimension) return;
		current = seed.isEmpty() ? null : new NaturalStructures(seed.getAsLong(), dimension);
		version++;
	}

	/** Servers have their own names for dimensions, like DonutSMP's worlds:smp_nether. */
	private static ResourceKey<LevelStem> dimension(Level level) {
		if (level.getMinY() == BOTTOM) return LevelStem.OVERWORLD;
		String name = level.dimension().identifier().getPath();
		return name.contains("nether") ? LevelStem.NETHER : name.endsWith("end") ? LevelStem.END : null;
	}

	private static long key(int x, int z) {
		return (long) x << 32 | z & 0xFFFFFFFFL;
	}

	private boolean load(int chunks, boolean now) {
		int x = mc.player.getBlockX() >> 4, z = mc.player.getBlockZ() >> 4;
		boolean all = true;
		for (int cx = Math.floorDiv(x - chunks, CELL); cx <= Math.floorDiv(x + chunks, CELL); cx++) {
			for (int cz = Math.floorDiv(z - chunks, CELL); cz <= Math.floorDiv(z + chunks, CELL); cz++) {
				long key = key(cx, cz);
				if (cells.containsKey(key)) continue;
				all = false;
				Boolean before = asked.get(key);
				if (before != null && (before || !now)) continue;
				asked.put(key, now);
				double far = Math.hypot((cx + 0.5) * CELL - x, (cz + 0.5) * CELL - z);
				WORKER.execute(new Job(this, cx, cz, now ? far : far + 10_000));
			}
		}
		return all;
	}

	private boolean anyRoom(BlockPos pos, Predicate<Room> test) {
		int x = pos.getX() >> 4, z = pos.getZ() >> 4;
		for (int cx = Math.floorDiv(x - REACH, CELL); cx <= Math.floorDiv(x + REACH, CELL); cx++) {
			for (int cz = Math.floorDiv(z - REACH, CELL); cz <= Math.floorDiv(z + REACH, CELL); cz++) {
				for (Place place : cells.getOrDefault(key(cx, cz), List.of())) {
					if (!place.holds(place.bounds, pos)) continue;
					for (Room room : place.rooms) if (place.holds(room.box, pos) && test.test(room)) return true;
				}
			}
		}
		return false;
	}

	// ---------------------------------------------------------------- dungeons

	private boolean dungeonSpot(BlockPos pos) {
		for (long spot : spots(pos.getX() >> 4, pos.getZ() >> 4)) if (spot == pos.asLong()) return true;
		return false;
	}

	private boolean dungeonChest(BlockPos pos) {
		for (int cx = pos.getX() - DUNGEON_ROOM >> 4; cx <= pos.getX() + DUNGEON_ROOM >> 4; cx++) {
			for (int cz = pos.getZ() - DUNGEON_ROOM >> 4; cz <= pos.getZ() + DUNGEON_ROOM >> 4; cz++) {
				for (long spot : spots(cx, cz)) {
					if (BlockPos.getY(spot) != pos.getY() || Math.abs(BlockPos.getX(spot) - pos.getX()) > DUNGEON_ROOM
						|| Math.abs(BlockPos.getZ(spot) - pos.getZ()) > DUNGEON_ROOM) continue;
					if (spawnerAt(BlockPos.of(spot))) return true;
				}
			}
		}
		return false;
	}

	private boolean nearSpawner(BlockPos pos) {
		for (int cx = pos.getX() - MOBS_WANDER >> 4; cx <= pos.getX() + MOBS_WANDER >> 4; cx++) {
			for (int cz = pos.getZ() - MOBS_WANDER >> 4; cz <= pos.getZ() + MOBS_WANDER >> 4; cz++) {
				for (long spot : spots(cx, cz)) {
					BlockPos at = BlockPos.of(spot);
					if (at.closerThan(pos, MOBS_WANDER) && spawnerAt(at)) return true;
				}
			}
		}
		for (List<Place> cell : cells.values()) {
			for (Place place : cell) {
				if (!place.bounds.inflatedBy(MOBS_WANDER).isInside(pos)) continue;
				for (Room room : place.rooms) if (room.blocks.contains(Blocks.SPAWNER) && room.box.inflatedBy(MOBS_WANDER).isInside(pos)) return true;
			}
		}
		return false;
	}

	/** Seen, or sent by the server while the block itself is hidden. */
	private static boolean spawnerAt(BlockPos pos) {
		if (mc.level != null && mc.level.getBlockState(pos).is(Blocks.SPAWNER)) return true;
		BlockEntityLeakTracker.Entry entry = BlockEntityLeakTracker.view().get(pos);
		return entry != null && entry.block() == Blocks.SPAWNER;
	}

	/** Where this chunk tries to put a dungeon. The game takes two more random numbers for each one that doesn't fit. */
	private long[] spots(int chunkX, int chunkZ) {
		int[] order = dungeonOrder;
		if (dimension != LevelStem.OVERWORLD || order == null) return new long[0];
		if (dungeonSpots.size() > 20_000) dungeonSpots.clear();
		return dungeonSpots.computeIfAbsent(key(chunkX, chunkZ), key -> {
			long[] spots = new long[14];
			WorldgenRandom random = new WorldgenRandom(new XoroshiroRandomSource(0L));
			long decoration = random.setDecorationSeed(seed, chunkX << 4, chunkZ << 4);
			for (int i = 0; i < spots.length; i++) {
				boolean deep = i >= 10;
				if (i == 0 || i == 10) random.setFeatureSeed(decoration, order[deep ? 1 : 0], GenerationStep.Decoration.UNDERGROUND_STRUCTURES.ordinal());
				int x = (chunkX << 4) + random.nextInt(16);
				int z = (chunkZ << 4) + random.nextInt(16);
				int y = deep ? BOTTOM + 6 + random.nextInt(-BOTTOM - 6) : random.nextInt(HEIGHT + BOTTOM);
				spots[i] = BlockPos.asLong(x, y, z);
				random.nextInt(2);
				random.nextInt(2);
			}
			return spots;
		});
	}

	// ---------------------------------------------------------------- generating, on the worker

	/** The nearest cells to where you are first. */
	private record Job(NaturalStructures where, int x, int z, double order) implements Runnable, Comparable<Job> {
		@Override
		public int compareTo(Job other) {
			return Double.compare(order, other.order);
		}

		@Override
		public void run() {
			long key = key(x, z);
			if (current != where || failed || where.cells.containsKey(key)) return;
			try {
				if (files == null) files = GameFiles.load();
				if (where.world == null) where.world = new World(files, where.dimension, where.seed);
				where.cells.put(key, where.world.structures(x, z));
			} catch (Exception | LinkageError e) {
				failed = true;
				FemboyWare.LOGGER.error("Couldn't work out structures from the seed", e);
			}
		}
	}

	/** Only one thread: the game's room files can't be shared between several. */
	private static final ThreadPoolExecutor WORKER = new ThreadPoolExecutor(1, 1, 0, TimeUnit.SECONDS, new PriorityBlockingQueue<>(), task -> {
		Thread thread = new Thread(task, "femboyware structures");
		thread.setDaemon(true);
		thread.setPriority(Thread.MIN_PRIORITY);
		return thread;
	});
	/** Loaded once. Worker thread only. */
	private static GameFiles files;

	/** One dimension of one seed. */
	private static final class World {
		private final GameFiles files;
		private final ResourceKey<Level> level;
		private final long seed;
		private final NoiseBasedChunkGenerator generator;
		private final RandomState random;
		private final ChunkGeneratorStructureState state;
		private final LevelHeightAccessor height;

		World(GameFiles files, ResourceKey<LevelStem> dimension, long seed) {
			long started = System.currentTimeMillis();
			this.files = files;
			this.seed = seed;
			level = Registries.levelStemToLevel(dimension);
			height = dimension == LevelStem.OVERWORLD ? LevelHeightAccessor.create(BOTTOM, HEIGHT) : LevelHeightAccessor.create(0, 256);
			generator = (NoiseBasedChunkGenerator) files.generators.get(dimension);
			var noise = files.registries.lookupOrThrow(Registries.NOISE);
			//? if >=26.3 {
			/*random = RandomState.create(noise, seed, generator.generatorSettings().value());
			*///?} else {
			random = RandomState.create(generator.generatorSettings().value(), noise, seed);
			//?}
			state = generator.createState(files.registries.lookupOrThrow(Registries.STRUCTURE_SET), random, seed);
			state.ensureStructuresGenerated();
			FemboyWare.LOGGER.info("Structures: ready for {} in {} ms", dimension.identifier().getPath(), System.currentTimeMillis() - started);
		}

		/** Every structure starting in one cell, picked the way the game does. */
		List<Place> structures(int cellX, int cellZ) {
			List<Place> places = new ArrayList<>();
			for (Holder<StructureSet> holder : state.possibleStructureSets()) {
				StructureSet set = holder.value();
				for (int x = cellX * CELL; x < (cellX + 1) * CELL; x++) {
					for (int z = cellZ * CELL; z < (cellZ + 1) * CELL; z++) {
						if (!set.placement().isStructureChunk(state, x, z)) continue;
						WorldgenRandom pick = new WorldgenRandom(new LegacyRandomSource(0L));
						pick.setLargeFeatureSeed(seed, x, z);
						List<StructureSet.StructureSelectionEntry> left = new ArrayList<>(set.structures());
						int weight = left.stream().mapToInt(StructureSet.StructureSelectionEntry::weight).sum();
						while (!left.isEmpty()) {
							int i = 0;
							if (set.structures().size() > 1) for (int roll = pick.nextInt(weight) - left.get(0).weight(); roll >= 0; roll -= left.get(i).weight()) i++;
							StructureSet.StructureSelectionEntry entry = left.remove(i);
							weight -= entry.weight();
							try {
								StructureStart start = start(entry.structure(), x, z);
								if (!start.isValid()) continue;
								places.add(files.place(entry.structure(), start));
							} catch (RuntimeException e) {
								FemboyWare.LOGGER.warn("Left out a structure at chunk {}, {}", x, z, e);
							}
							break;
						}
					}
				}
			}
			return places;
		}

		private StructureStart start(Holder<Structure> structure, int chunkX, int chunkZ) {
			return structure.value().generate(structure, level, files.registries, generator, generator.getBiomeSource(),
				//? if >=26.3
				//random.createClimateSampler(net.minecraft.world.level.levelgen.densityfunction.SamplerContext.EMPTY_UNCACHED),
				random, files.templates, seed, new ChunkPos(chunkX, chunkZ), 0, height, structure.value().biomes()::contains);
		}
	}

	/** What the game loads to make a world, read from its own files like the Create World screen does. */
	private record GameFiles(MultiPackResourceManager files, RegistryAccess registries, Map<ResourceKey<LevelStem>, ChunkGenerator> generators,
							 StructureTemplateManager templates, Map<String, Set<Block>> templateBlocks) {
		static GameFiles load() throws Exception {
			long started = System.currentTimeMillis();
			PackRepository packs = ServerPacksSource.createVanillaTrustedRepository();
			packs.reload();
			packs.setSelected(List.of("vanilla"));
			// Left open: rooms are read as they're needed
			MultiPackResourceManager files = new MultiPackResourceManager(PackType.SERVER_DATA, packs.openAllSelected());
			LayeredRegistryAccess<RegistryLayer> layers = RegistryLayer.createRegistryAccess();
			var tags = TagLoader.loadTagsForExistingRegistries(files, layers.getLayer(RegistryLayer.STATIC));
			//? if >=26.3 {
			/*var lookups = TagLoader.buildUpdatedLookups(layers.getAccessForLoading(RegistryLayer.WORLD), tags);
			RegistryAccess.Frozen world = RegistryDataLoader.load(files, lookups, RegistryDataLoader.WORLD_REGISTRIES, Runnable::run).join();
			RegistryAccess registries = layers.replaceFrom(RegistryLayer.WORLD, world).compositeAccess();
			*///?} else if >=26.1 {
			/*var lookups = TagLoader.buildUpdatedLookups(layers.getAccessForLoading(RegistryLayer.WORLDGEN), tags);
			RegistryAccess.Frozen world = RegistryDataLoader.load(files, lookups, RegistryDataLoader.WORLDGEN_REGISTRIES, Runnable::run).join();
			RegistryAccess registries = layers.replaceFrom(RegistryLayer.WORLDGEN, world).compositeAccess();
			*///?} else {
			var lookups = TagLoader.buildUpdatedLookups(layers.getAccessForLoading(RegistryLayer.WORLDGEN), tags);
			RegistryAccess.Frozen world = RegistryDataLoader.load(files, lookups, RegistryDataLoader.WORLDGEN_REGISTRIES);
			RegistryAccess registries = layers.replaceFrom(RegistryLayer.WORLDGEN, world).compositeAccess();
			//?}
			Map<ResourceKey<LevelStem>, ChunkGenerator> generators = new HashMap<>();
			for (ResourceKey<LevelStem> dimension : List.of(LevelStem.OVERWORLD, LevelStem.NETHER, LevelStem.END)) {
				generators.put(dimension, WorldPresets.createNormalWorldDimensions(registries).get(dimension).orElseThrow().generator());
			}

			ChunkGenerator overworld = generators.get(LevelStem.OVERWORLD);
			var steps = FeatureSorter.buildFeaturesPerStep(List.copyOf(overworld.getBiomeSource().possibleBiomes()), biome -> overworld.getBiomeGenerationSettings(biome).features(), true);
			var order = steps.get(GenerationStep.Decoration.UNDERGROUND_STRUCTURES.ordinal()).indexMapping();
			var features = registries.lookupOrThrow(Registries.PLACED_FEATURE);
			dungeonOrder = new int[]{order.applyAsInt(features.getOrThrow(CavePlacements.MONSTER_ROOM).value()), order.applyAsInt(features.getOrThrow(CavePlacements.MONSTER_ROOM_DEEP).value())};

			// The room loader wants a world folder to look in first; give it an empty one
			Path folder = Files.createTempDirectory("femboyware-structures");
			StructureTemplateManager templates;
			try (var access = LevelStorageSource.createDefault(folder).createAccess("none")) {
				templates = new StructureTemplateManager(files, access, DataFixers.getDataFixer(), BuiltInRegistries.BLOCK);
			}
			try (Stream<Path> made = Files.walk(folder)) {
				for (Path path : made.sorted(Comparator.reverseOrder()).toList()) Files.deleteIfExists(path);
			}
			FemboyWare.LOGGER.info("Structures: loaded the game's generator in {} ms", System.currentTimeMillis() - started);
			return new GameFiles(files, registries, generators, templates, new HashMap<>());
		}

		Place place(Holder<Structure> structure, StructureStart start) {
			String name = structure.unwrapKey().map(key -> key.identifier().getPath()).orElse("");
			Set<Block> blocks = new HashSet<>(BUILT.getOrDefault(name.startsWith("mineshaft") ? "mineshaft" : name, Set.of()));
			StructurePieceSerializationContext context = new StructurePieceSerializationContext(files, registries, templates);
			for (StructurePiece piece : start.getPieces()) {
				for (String template : templates(piece.createTag(context), new ArrayList<>())) {
					blocks.addAll(templateBlocks.computeIfAbsent(template, this::read));
					// Loot is often put in by code, over a marker
					blocks.add(Blocks.CHEST);
				}
			}
			boolean lit = lit(blocks);
			Set<Block> withSpawner = new HashSet<>(blocks);
			withSpawner.add(Blocks.SPAWNER);
			List<Room> all = start.getPieces().stream().map(piece -> new Room(piece.getBoundingBox(), spawner(piece) ? withSpawner : blocks, lit)).distinct().toList();
			// Beds, pots and the like are pieces of their own, inside a room
			List<Room> rooms = all.stream().filter(room -> all.stream().noneMatch(other -> other != room && other.blocks == room.blocks && inside(other.box, room.box))).toList();
			return new Place(name, BoundingBox.encapsulatingBoxes(rooms.stream().map(Room::box).toList()).orElseThrow(), rooms, ANY_HEIGHT.contains(name));
		}

		private static boolean lit(Set<Block> blocks) {
			return blocks.stream().anyMatch(block -> block.defaultBlockState().getLightEmission() >= 7 || block == Blocks.REDSTONE_LAMP || block == Blocks.TRIAL_SPAWNER);
		}

		/** The rooms that have a spawner, out of the structures built by code. */
		private static boolean spawner(StructurePiece piece) {
			return piece instanceof StrongholdPieces.PortalRoom || piece instanceof NetherFortressPieces.MonsterThrone
				|| piece instanceof MineshaftPieces.MineShaftCorridor && piece.createTag(null).getBooleanOr("sc", false);
		}

		private static boolean inside(BoundingBox outer, BoundingBox inner) {
			return !outer.equals(inner) && outer.minX() <= inner.minX() && outer.maxX() >= inner.maxX() && outer.minY() <= inner.minY() && outer.maxY() >= inner.maxY()
				&& outer.minZ() <= inner.minZ() && outer.maxZ() >= inner.maxZ();
		}

		/** The files a piece is made from, wherever its saved form names them. */
		private static List<String> templates(Tag tag, List<String> found) {
			if (tag instanceof CompoundTag compound) {
				for (String key : compound.keySet()) {
					Tag value = compound.get(key);
					if (key.equals("location") || key.equals("Template")) value.asString().ifPresent(found::add);
					else templates(value, found);
				}
			} else if (tag instanceof ListTag list) {
				for (Tag value : list) templates(value, found);
			}
			return found;
		}

		/** Every kind of block in one of the game's structure files. */
		private Set<Block> read(String template) {
			Set<Block> blocks = new HashSet<>();
			Identifier id = Identifier.tryParse(template);
			if (id == null) return blocks;
			// Mansions and end cities leave out their folder
			for (String folder : List.of("", "woodland_mansion/", "end_city/")) {
				var file = files.getResource(Identifier.fromNamespaceAndPath(id.getNamespace(), "structure/" + folder + id.getPath() + ".nbt"));
				if (file.isEmpty()) continue;
				try (InputStream in = file.get().open()) {
					kinds(NbtIo.readCompressed(in, NbtAccounter.unlimitedHeap()), blocks);
				} catch (Exception e) {
					FemboyWare.LOGGER.warn("Couldn't read the structure file {}", id, e);
				}
				break;
			}
			blocks.remove(Blocks.AIR);
			return blocks;
		}

		/** The kinds in its palettes, and what its jigsaw blocks turn into. */
		private static void kinds(CompoundTag file, Set<Block> blocks) {
			palette(file.get("palette"), blocks);
			palette(file.get("palettes"), blocks);
			if (!(file.get("blocks") instanceof ListTag list)) return;
			for (Tag entry : list) {
				if (entry instanceof CompoundTag block && block.get("nbt") instanceof CompoundTag data) kind(data.get("final_state"), blocks);
			}
		}

		private static void palette(Tag tag, Set<Block> blocks) {
			if (!(tag instanceof ListTag list)) return;
			for (Tag entry : list) {
				if (entry instanceof ListTag) palette(entry, blocks);
				else kind(entry, blocks);
			}
		}

		/** A block written as text or as a compound, which names it differently from 26.3 on. */
		private static void kind(Tag tag, Set<Block> blocks) {
			if (tag instanceof CompoundTag compound) kind(compound.contains("Name") ? compound.get("Name") : compound.get("id"), blocks);
			else if (tag != null) tag.asString().map(name -> Identifier.tryParse(name.split("\\[")[0])).flatMap(BuiltInRegistries.BLOCK::getOptional).ifPresent(blocks::add);
		}
	}
}
