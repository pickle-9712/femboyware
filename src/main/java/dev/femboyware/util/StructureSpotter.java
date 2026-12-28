package dev.femboyware.util;

import dev.femboyware.FemboyWare;
import dev.femboyware.util.SeedSolver.Found;
import dev.femboyware.util.SeedSolver.Kind;
import it.unimi.dsi.fastutil.ints.Int2IntMap;
import it.unimi.dsi.fastutil.ints.Int2IntOpenHashMap;
import java.io.DataInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.GZIPInputStream;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;

/**
 * Recognises naturally generated structures by their blocks, and which chunk each started in.
 *
 * <p>{@code structures.bin} holds where each structure puts its blocks, measured from the corner of
 * its starting chunk, with everything nature makes too left out. A structure can only sit at one
 * place within a chunk, so each block in the world votes for the few layouts that could have put it
 * just there, and the ones with votes are compared in full. Much of one can be missing.
 */
public final class StructureSpotter {
	private static final Minecraft mc = Minecraft.getInstance();

	/** Votes in one chunk before a layout is compared in full, and how many are at most. */
	private static final int VOTES = 3;
	private static final int COMPARED = 24;
	/** Blocks of each layout that vote. */
	private static final int VOTERS = 90;
	/** Votes one kind of block gets in a chunk, so a huge build can't slow the game down. */
	private static final int MOST_VOTES = 300_000;
	/** How much of a layout has to be there. */
	private static final double LEAST = 0.3;
	/** Layouts are compared a little to each side as well: a plain wall fits those just as well, a real structure doesn't. */
	private static final int[][] BESIDE = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}, {2, 1}, {-1, 2}};

	private static final String[] WOODEN = {"_planks", "_stairs", "_slab", "_fence_gate", "_fence", "_log", "_wood", "_trapdoor", "_door", "_sign",
		"_hyphae", "_stem", "_button", "_pressure_plate"};
	private static final List<String> TREES = List.of("oak", "spruce", "birch", "jungle", "acacia", "dark_oak", "mangrove", "cherry", "bamboo", "pale_oak",
		"crimson", "warped", "poplar");
	private static final String[] WORN = {"waxed_", "exposed_", "weathered_", "oxidized_", "mossy_", "cracked_", "infested_", "stripped_", "crying_"};

	/** One structure, one way round. {@code x} and {@code z} are from its starting chunk's corner. */
	private record Layout(Kind kind, short[] id, byte[] x, byte[] y, byte[] z) {
	}

	private static final Map<Block, Integer> IDS = new IdentityHashMap<>();
	private static Map<String, Integer> names;
	private static List<Layout> layouts;
	/** By block and place in the chunk: the layouts with that block there, as layout << 16 | block. */
	private static int[][] voters;

	private StructureSpotter() {
	}

	/** Every structure with blocks in {@code chunk}, and how well each fits, 0 to 1. Main thread only. */
	public static Map<Found, Double> scan(LevelChunk chunk) {
		load();
		Map<Found, Double> found = new HashMap<>();
		int chunkX = chunk.getPos().getMinBlockX() >> 4;
		int chunkZ = chunk.getPos().getMinBlockZ() >> 4;
		Int2IntOpenHashMap votes = new Int2IntOpenHashMap();
		int[] cast = new int[names.size()];
		ChunkScanner.forEachBlock(chunk, state -> id(state) >= 0, (pos, state) -> {
			int id = id(state);
			if (state.is(Blocks.CHEST) && treasure(pos)) found.put(new Found(Kind.BURIED_TREASURE, chunkX, chunkZ), 1.0);
			int[] here = voters[id << 8 | (pos.getZ() & 15) << 4 | pos.getX() & 15];
			if (here == null || (cast[id] += here.length) > MOST_VOTES) return;
			for (int voter : here) {
				Layout layout = layouts.get(voter >>> 16);
				int part = voter & 0xFFFF;
				int y = pos.getY() - layout.y[part] + 128;
				if (y < 0 || y > 1023) continue;
				// How many chunks away the start is: at most 7
				int dx = (layout.x[part] >> 4) + 8;
				int dz = (layout.z[part] >> 4) + 8;
				votes.addTo((voter >>> 16) << 18 | dx << 14 | dz << 10 | y, 1);
			}
		});

		List<Int2IntMap.Entry> best = new ArrayList<>();
		for (Int2IntMap.Entry entry : votes.int2IntEntrySet()) if (entry.getIntValue() >= VOTES) best.add(entry);
		best.sort((a, b) -> b.getIntValue() - a.getIntValue());
		for (Int2IntMap.Entry entry : best.subList(0, Math.min(COMPARED, best.size()))) {
			int key = entry.getIntKey();
			Layout layout = layouts.get(key >>> 18);
			int startX = chunkX - ((key >> 14 & 15) - 8);
			int startZ = chunkZ - ((key >> 10 & 15) - 8);
			if (!layout.kind.fits(startX, startZ)) continue;
			double score = score(layout, startX << 4, (key & 1023) - 128, startZ << 4);
			if (score > 0) found.merge(new Found(layout.kind, startX, startZ), score, Math::max);
		}
		return found;
	}

	/** How much of a layout is there, or 0 when it's too little, or no better than beside it. */
	private static double score(Layout layout, int x, int y, int z) {
		int size = layout.id.length;
		int[] loaded = new int[1];
		int same = matches(layout, x, y, z, loaded);
		int seen = loaded[0];
		// A small one needs more of it left to tell it apart
		double least = Math.max(Math.min(14, Math.max(9, seen * 0.55)), seen * LEAST);
		if (seen < size * 0.4 || same < least) return 0;
		int beside = 0;
		for (int[] d : BESIDE) beside = Math.max(beside, matches(layout, x + d[0], y, z + d[1], loaded));
		if (same - beside < Math.max(8, same * 0.15)) return 0;
		return same / (double) seen;
	}

	private static int matches(Layout layout, int x, int y, int z, int[] loaded) {
		int same = 0;
		loaded[0] = 0;
		BlockPos.MutableBlockPos at = new BlockPos.MutableBlockPos();
		for (int i = 0; i < layout.id.length; i++) {
			at.set(x + layout.x[i], y + layout.y[i], z + layout.z[i]);
			if (!mc.level.getChunkSource().hasChunk(at.getX() >> 4, at.getZ() >> 4)) continue;
			loaded[0]++;
			if (id(mc.level.getBlockState(at)) == layout.id[i]) same++;
		}
		return same;
	}

	/** A chest still buried in a beach, 9 in from its chunk's corner, where the game always puts it. */
	private static boolean treasure(BlockPos pos) {
		if ((pos.getX() & 15) != 9 || (pos.getZ() & 15) != 9) return false;
		if (!mc.level.getBiome(pos).unwrapKey().map(key -> key.toString().contains("beach")).orElse(false)) return false;
		for (BlockPos beside : List.of(pos.above(), pos.below(), pos.north(), pos.south(), pos.east(), pos.west())) {
			String name = BuiltInRegistries.BLOCK.getKey(mc.level.getBlockState(beside).getBlock()).getPath();
			if (!name.endsWith("sand") && !name.endsWith("sandstone") && !name.endsWith("_ore")
				&& !List.of("stone", "dirt", "gravel", "granite", "diorite", "andesite", "grass_block", "snow_block", "clay").contains(name)) return false;
		}
		return true;
	}

	/** The ten pillars round the End's middle, once all their bedrock tops are loaded, or null. */
	public static Found endPillars() {
		int[] order = new int[10];
		for (int i = 0; i < 10; i++) {
			double angle = 2 * (-Math.PI + Math.PI / 10 * i);
			int x = (int) Math.floor(42 * Math.cos(angle));
			int z = (int) Math.floor(42 * Math.sin(angle));
			order[i] = -1;
			for (int step = 0; step < 10 && order[i] < 0; step++) {
				if (mc.level.getBlockState(new BlockPos(x, 76 + step * 3, z)).is(Blocks.BEDROCK)) order[i] = step;
			}
			if (order[i] < 0) return null;
		}
		return Arrays.stream(order).distinct().count() == 10 ? Found.pillars(order) : null;
	}

	/** Which of the layouts' blocks this is, or -1. */
	private static int id(BlockState state) {
		return IDS.computeIfAbsent(state.getBlock(), block -> names.getOrDefault(plain(BuiltInRegistries.BLOCK.getKey(block).getPath()), -1));
	}

	/** The same name for any wood and for worn, mossy or rusted versions, which the game swaps in at random. */
	private static String plain(String name) {
		for (String word : WORN) name = name.replace(word, "");
		for (String ending : WOODEN) {
			if (name.endsWith(ending) && TREES.contains(name.substring(0, name.length() - ending.length()))) return ending;
		}
		return name.equals("iron_chain") ? "chain" : name;
	}

	private static void load() {
		if (layouts != null) return;
		names = new HashMap<>();
		List<Layout> loaded = new ArrayList<>();
		try (InputStream file = FemboyWare.class.getResourceAsStream("/assets/femboyware/structures.bin");
			DataInputStream in = new DataInputStream(new GZIPInputStream(file))) {
			int count = in.readUnsignedShort();
			for (int i = 0; i < count; i++) names.put(in.readUTF(), i);
			count = in.readUnsignedShort();
			for (int i = 0; i < count; i++) {
				Kind kind = Kind.valueOf(in.readUTF());
				int baseX = in.readByte();
				int baseZ = in.readByte();
				int turns = in.readByte();
				int size = in.readUnsignedShort();
				short[] id = new short[size];
				byte[] x = new byte[size];
				byte[] y = new byte[size];
				byte[] z = new byte[size];
				for (int part = 0; part < size; part++) {
					id[part] = in.readShort();
					x[part] = in.readByte();
					y[part] = in.readByte();
					z[part] = in.readByte();
				}
				for (int turn = 0; turn < turns; turn++) {
					byte[] turnedX = new byte[size];
					byte[] turnedZ = new byte[size];
					for (int part = 0; part < size; part++) {
						// The same turns as StructureTemplate: none, clockwise, half, counterclockwise
						turnedX[part] = (byte) (baseX + switch (turn) { case 1 -> -z[part]; case 2 -> -x[part]; case 3 -> z[part]; default -> x[part]; });
						turnedZ[part] = (byte) (baseZ + switch (turn) { case 1 -> x[part]; case 2 -> -z[part]; case 3 -> -x[part]; default -> z[part]; });
					}
					loaded.add(new Layout(kind, id, turnedX, y, turnedZ));
				}
			}
		} catch (IOException | RuntimeException e) {
			FemboyWare.LOGGER.error("Seed Cracker couldn't read its structure layouts", e);
			loaded.clear();
		}
		voters = new int[Math.max(1, names.size()) << 8][];
		for (int i = 0; i < loaded.size(); i++) {
			Layout layout = loaded.get(i);
			int size = layout.id.length;
			// A monument covers 16 chunks, so it needs more of them
			int voting = Math.min(size, layout.kind == Kind.MONUMENT ? size : VOTERS);
			for (int v = 0; v < voting; v++) {
				int part = v * size / voting;
				int cell = layout.id[part] << 8 | (layout.z[part] & 15) << 4 | layout.x[part] & 15;
				int[] old = voters[cell];
				int[] more = old == null ? new int[1] : Arrays.copyOf(old, old.length + 1);
				more[more.length - 1] = i << 16 | part;
				voters[cell] = more;
			}
		}
		layouts = loaded;
	}
}
