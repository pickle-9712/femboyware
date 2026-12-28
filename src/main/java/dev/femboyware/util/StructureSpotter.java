package dev.femboyware.util;

import dev.femboyware.FemboyWare;
import dev.femboyware.util.SeedSolver.Found;
import dev.femboyware.util.SeedSolver.Kind;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;

/**
 * Recognises naturally generated structures by their blocks, and which chunk each started in.
 *
 * <p>Temples and huts start at their chunk's corner, so their blocks are always at the same places
 * in the chunk. Shipwrecks and igloos are compared block by block with the game's own templates.
 */
public final class StructureSpotter {
	private static final Minecraft mc = Minecraft.getInstance();
	private static final Set<String> ANCHORS = Set.of("blue_terracotta", "chiseled_stone_bricks", "cauldron", "chest", "furnace");
	/** Endings that stand for any wood: a shipwreck comes in eight of them. */
	private static final String[] WOODEN = {"_planks", "_stairs", "_slab", "_fence", "_log", "_wood", "_trapdoor", "_door"};
	private static final String[] SHIPWRECKS = {"with_mast", "upsidedown_full", "upsidedown_fronthalf", "upsidedown_backhalf",
		"sideways_full", "sideways_fronthalf", "sideways_backhalf", "rightsideup_full", "rightsideup_fronthalf", "rightsideup_backhalf"};
	/** How much of a template has to be there, for ones players have taken a few blocks from. */
	private static final double MATCH = 0.8;

	private record Part(int x, int y, int z, String what) {
	}

	private record Template(Kind kind, String anchor, int pivotX, int pivotZ, List<Part> parts) {
	}

	private static final Map<Block, String> IDS = new IdentityHashMap<>();
	private static List<Template> templates;

	private StructureSpotter() {
	}

	/** Every structure that starts in or shows its telltale block in {@code chunk}. Main thread only. */
	public static Set<Found> scan(LevelChunk chunk) {
		Set<Found> found = new HashSet<>();
		boolean[] triedJungle = {false};
		ChunkScanner.forEachBlock(chunk, state -> ANCHORS.contains(id(state)), (pos, state) -> {
			switch (id(state)) {
				case "blue_terracotta" -> {
					if (desertTemple(pos)) add(found, Kind.DESERT_TEMPLE, pos);
				}
				case "chiseled_stone_bricks" -> {
					if (triedJungle[0]) return;
					triedJungle[0] = true;
					if (jungleTemple(chunk, pos.getY())) add(found, Kind.JUNGLE_TEMPLE, pos);
				}
				case "cauldron" -> {
					if (swampHut(pos)) add(found, Kind.SWAMP_HUT, pos);
				}
				default -> {
					Found match = template(pos, id(state));
					if (match != null) found.add(match);
				}
			}
		});
		return found;
	}

	private static void add(Set<Found> found, Kind kind, BlockPos pos) {
		if (kind.fits(pos.getX() >> 4, pos.getZ() >> 4)) found.add(new Found(kind, pos.getX() >> 4, pos.getZ() >> 4));
	}

	/** The blue block in the middle of the floor, 10 in from the corner, with its orange pattern round it. */
	private static boolean desertTemple(BlockPos pos) {
		if ((pos.getX() & 15) != 10 || (pos.getZ() & 15) != 10) return false;
		int orange = 0;
		for (int[] d : new int[][] {{1, 1}, {1, -1}, {-1, 1}, {-1, -1}, {2, 0}, {3, 0}, {-2, 0}, {-3, 0}, {0, 2}, {0, 3}, {0, -2}, {0, -3}}) {
			if (id(pos.offset(d[0], 0, d[1])).equals("orange_terracotta")) orange++;
		}
		return orange >= 9;
	}

	/** Cobble walls 12 by 15 from the chunk's corner, round the lever puzzle's chiseled bricks. */
	private static boolean jungleTemple(LevelChunk chunk, int y) {
		int startX = chunk.getPos().getMinBlockX();
		int startZ = chunk.getPos().getMinBlockZ();
		int mossy = 0;
		int cobble = 0;
		int trap = 0;
		int[] sides = new int[4];
		for (BlockPos pos : BlockPos.betweenClosed(startX, y - 3, startZ, startX + 15, y + 13, startZ + 15)) {
			String id = id(pos);
			boolean isMossy = id.equals("mossy_cobblestone");
			if (isMossy || id.equals("cobblestone")) {
				if (isMossy) mossy++;
				else cobble++;
				int x = pos.getX() - startX;
				int z = pos.getZ() - startZ;
				if (x == 0) sides[0]++;
				if (z == 0) sides[1]++;
				if (x == 11 || x == 14) sides[2]++;
				if (z == 11 || z == 14) sides[3]++;
			} else if (id.equals("dispenser") || id.equals("tripwire_hook") || id.equals("sticky_piston") || id.equals("lever")) {
				trap++;
			}
		}
		if (mossy < 80 || cobble < 50 || trap < 2) return false;
		for (int side : sides) if (side < 15) return false;
		return true;
	}

	/** The cauldron beside its crafting table, where one of the hut's four ways round puts them. */
	private static boolean swampHut(BlockPos pos) {
		int x = pos.getX() & 15;
		int z = pos.getZ() & 15;
		BlockPos table;
		if (x == 4 && (z == 6 || z == 2)) table = pos.west();
		else if (z == 4 && (x == 6 || x == 2)) table = pos.north();
		else return false;
		if (!id(table).equals("crafting_table")) return false;
		int planks = 0;
		BlockPos corner = pos.offset(-x, -1, -z);
		for (BlockPos at : BlockPos.betweenClosed(corner, corner.offset(8, 3, 8))) {
			if (id(at).equals("spruce_planks")) planks++;
		}
		return planks >= 40;
	}

	/** The shipwreck or igloo that puts {@code anchor} here with its own corner on a chunk's corner. */
	private static Found template(BlockPos pos, String anchor) {
		Found best = null;
		double bestScore = MATCH;
		for (Template template : templates()) {
			if (!template.anchor.equals(anchor)) continue;
			for (Part part : template.parts) {
				if (!part.what.equals(anchor)) continue;
				for (int turn = 0; turn < 4; turn++) {
					int x = pos.getX() - turnedX(template, part, turn);
					int z = pos.getZ() - turnedZ(template, part, turn);
					if ((x & 15) != 0 || (z & 15) != 0 || !template.kind.fits(x >> 4, z >> 4)) continue;
					double score = score(template, x, pos.getY() - part.y, z, turn);
					if (score < bestScore) continue;
					bestScore = score;
					best = new Found(template.kind, x >> 4, z >> 4);
				}
			}
		}
		return best;
	}

	private static double score(Template template, int x, int y, int z, int turn) {
		int seen = 0;
		int same = 0;
		BlockPos.MutableBlockPos at = new BlockPos.MutableBlockPos();
		for (Part part : template.parts) {
			at.set(x + turnedX(template, part, turn), y + part.y, z + turnedZ(template, part, turn));
			if (!mc.level.getChunkSource().hasChunk(at.getX() >> 4, at.getZ() >> 4)) continue;
			seen++;
			if (wood(id(at)).equals(part.what)) same++;
		}
		return seen < template.parts.size() / 2 ? 0 : same / (double) seen;
	}

	// The same turns as StructureTemplate.transform: none, clockwise, half, counterclockwise
	private static int turnedX(Template t, Part part, int turn) {
		return switch (turn) {
			case 1 -> t.pivotX + t.pivotZ - part.z;
			case 2 -> 2 * t.pivotX - part.x;
			case 3 -> t.pivotX - t.pivotZ + part.z;
			default -> part.x;
		};
	}

	private static int turnedZ(Template t, Part part, int turn) {
		return switch (turn) {
			case 1 -> t.pivotZ - t.pivotX + part.x;
			case 2 -> 2 * t.pivotZ - part.z;
			case 3 -> t.pivotX + t.pivotZ - part.x;
			default -> part.z;
		};
	}

	private static String id(BlockPos pos) {
		return id(mc.level.getBlockState(pos));
	}

	private static String id(BlockState state) {
		return IDS.computeIfAbsent(state.getBlock(), block -> BuiltInRegistries.BLOCK.getKey(block).getPath());
	}

	private static String wood(String id) {
		for (String ending : WOODEN) if (id.endsWith(ending)) return ending;
		return id;
	}

	private static List<Template> templates() {
		if (templates != null) return templates;
		List<Template> loaded = new ArrayList<>();
		try {
			for (String name : SHIPWRECKS) {
				loaded.add(load(Kind.SHIPWRECK, "shipwreck/" + name, "chest", 4, 15));
				loaded.add(load(Kind.SHIPWRECK, "shipwreck/" + name + "_degraded", "chest", 4, 15));
			}
			loaded.add(load(Kind.IGLOO, "igloo/top", "furnace", 3, 5));
		} catch (IOException | RuntimeException e) {
			FemboyWare.LOGGER.error("Seed Cracker couldn't read the game's structure templates", e);
		}
		templates = loaded;
		return loaded;
	}

	private static Template load(Kind kind, String name, String anchor, int pivotX, int pivotZ) throws IOException {
		try (InputStream in = Minecraft.class.getResourceAsStream("/data/minecraft/structure/" + name + ".nbt")) {
			if (in == null) throw new IOException("No template " + name);
			CompoundTag tag = NbtIo.readCompressed(in, NbtAccounter.unlimitedHeap());
			ListTag palettes = tag.getListOrEmpty("palettes");
			ListTag palette = palettes.isEmpty() ? tag.getListOrEmpty("palette") : palettes.getListOrEmpty(0);
			List<Part> parts = new ArrayList<>();
			ListTag blocks = tag.getListOrEmpty("blocks");
			for (int i = 0; i < blocks.size(); i++) {
				CompoundTag block = blocks.getCompoundOrEmpty(i);
				String id = palette.getCompoundOrEmpty(block.getIntOr("state", 0)).getStringOr("Name", "").replace("minecraft:", "");
				if (id.equals("air") || id.startsWith("structure_") || id.equals("jigsaw")) continue;
				ListTag pos = block.getListOrEmpty("pos");
				parts.add(new Part(pos.getIntOr(0, 0), pos.getIntOr(1, 0), pos.getIntOr(2, 0), wood(id)));
			}
			return new Template(kind, anchor, pivotX, pivotZ, parts);
		}
	}
}
