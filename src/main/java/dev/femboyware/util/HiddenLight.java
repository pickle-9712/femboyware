package dev.femboyware.util;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.DataLayer;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.lighting.LayerLightEventListener;

/**
 * Lights behind anti-xray. A server can show a whole cave or base as solid deepslate and still send
 * its real light, so a light source sits where there's only rock to see. This finds the sources
 * themselves (the brightest spots, which are as bright as the block giving the light) and drops the
 * ones nature makes: lava, glow lichen, lit ores, amethyst, glow berries, ancient cities and trial
 * chambers. Main thread only.
 */
public final class HiddenLight {
	/** One light source: how bright it is, and how much it says that someone lives there. */
	public record Lamp(BlockPos pos, int light, String what, int weight) {
	}

	/** Glow lichen (7), lit redstone ore (9), sculk, magma and amethyst are all below this. */
	private static final int DIMMEST = 10;
	/** The game applies a chunk's light a moment after the chunk, and the chunks beside it come later still. */
	private static final long SETTLE = 750;
	private static final long BUDGET_NANOS = 1_000_000;

	private static final Minecraft mc = Minecraft.getInstance();
	private static final Map<Long, Long> QUEUE = new LinkedHashMap<>();
	/** Every source nature might not explain, by chunk; the copper bulbs' and vaults' too, which give a trial chamber away. */
	private static final Map<Long, List<Lamp>> FOUND = new HashMap<>();
	private static boolean active;

	private HiddenLight() {
	}

	public static void setActive(boolean on) {
		active = on;
		clear();
		if (!on || mc.level == null || mc.player == null) return;
		int radius = mc.options.getEffectiveRenderDistance() + 1;
		int px = mc.player.blockPosition().getX() >> 4, pz = mc.player.blockPosition().getZ() >> 4;
		for (int dx = -radius; dx <= radius; dx++) for (int dz = -radius; dz <= radius; dz++) if (mc.level.hasChunk(px + dx, pz + dz)) onChunk(px + dx, pz + dz);
	}

	public static void clear() {
		QUEUE.clear();
		FOUND.clear();
	}

	/** A chunk, or new light for one, has come in. */
	public static void onChunk(int x, int z) {
		if (active) QUEUE.put(Mc.chunkKey(x, z), System.currentTimeMillis() + SETTLE);
	}

	public static void tick() {
		if (!active || mc.level == null || QUEUE.isEmpty()) return;
		// The nether is full of lava and glowstone: nothing to learn there
		if (mc.level.dimension() == Level.NETHER) {
			clear();
			return;
		}
		long now = System.currentTimeMillis(), stop = System.nanoTime() + BUDGET_NANOS;
		for (Iterator<Map.Entry<Long, Long>> all = QUEUE.entrySet().iterator(); all.hasNext() && System.nanoTime() < stop; ) {
			Map.Entry<Long, Long> next = all.next();
			if (now < next.getValue()) continue;
			int x = (int) (long) next.getKey(), z = (int) (next.getKey() >> 32);
			if (!mc.level.hasChunk(x, z)) {
				FOUND.remove(next.getKey());
				all.remove();
				continue;
			}
			// Without the chunks around it, light coming in from one looks like a source at the edge
			if (!surrounded(x, z)) continue;
			all.remove();
			List<Lamp> lamps = scan(x, z);
			if (lamps.isEmpty()) FOUND.remove(next.getKey());
			else FOUND.put(next.getKey(), lamps);
		}
	}

	private static boolean surrounded(int x, int z) {
		for (int dx = -1; dx <= 1; dx++) for (int dz = -1; dz <= 1; dz++) if (!mc.level.hasChunk(x + dx, z + dz)) return false;
		return true;
	}

	/** What nature doesn't explain, in the chunks still loaded. */
	public static List<Lamp> lamps() {
		if (mc.level == null) return List.of();
		FOUND.keySet().removeIf(key -> !mc.level.hasChunk((int) (long) key, (int) (key >> 32)));
		List<Lamp> all = new ArrayList<>();
		FOUND.forEach((key, lamps) -> {
			for (Lamp lamp : lamps) if (lamp.weight > 0 && !trialChamber((int) (long) key, (int) (key >> 32), lamp.pos.getY())) all.add(lamp);
		});
		return all;
	}

	/** Copper bulbs that have started to turn, and vaults, give exactly 12, and a chamber has plenty. One alone can be anything. */
	private static boolean trialChamber(int x, int z, int y) {
		int count = 0;
		for (int dx = -2; dx <= 2; dx++) for (int dz = -2; dz <= 2; dz++) {
			for (Lamp lamp : FOUND.getOrDefault(Mc.chunkKey(x + dx, z + dz), List.of())) if (lamp.light == 12 && Math.abs(lamp.pos.getY() - y) < 32 && ++count >= 3) return true;
		}
		return false;
	}

	private static List<Lamp> scan(int chunkX, int chunkZ) {
		List<Lamp> lamps = new ArrayList<>();
		LevelChunk chunk = mc.level.getChunk(chunkX, chunkZ);
		LayerLightEventListener light = mc.level.getLightEngine().getLayerListener(LightLayer.BLOCK);
		Map<Long, Integer> around = new HashMap<>();
		for (int i = 0; i < chunk.getSections().length; i++) {
			if (chunk.getSection(i).hasOnlyAir()) continue;
			int sectionY = chunk.getSectionYFromSectionIndex(i);
			DataLayer data = light.getDataLayerData(SectionPos.of(chunkX, sectionY, chunkZ));
			if (data == null || data.isEmpty()) continue;
			byte[] raw = data.getData();
			for (int at = 0; at < raw.length; at++) {
				// Two blocks to a byte, x first, then z, then y
				int pair = raw[at] & 255;
				if ((pair & 15) < DIMMEST && pair >> 4 < DIMMEST) continue;
				for (int half = 0; half < 2; half++) {
					int value = half == 0 ? pair & 15 : pair >> 4;
					if (value < DIMMEST) continue;
					int index = at * 2 + half;
					int x = index & 15, z = index >> 4 & 15, y = index >> 8;
					BlockState shown = chunk.getSection(i).getBlockState(x, y, z);
					// Only where the block you're shown is solid and couldn't be what glows
					if (LightLeakScanner.lightBlock(shown) < 15 || shown.getLightEmission() >= value) continue;
					BlockPos pos = new BlockPos((chunkX << 4) + x, (sectionY << 4) + y, (chunkZ << 4) + z);
					Lamp lamp = lamp(light, pos, value, around);
					if (lamp != null) lamps.add(lamp);
				}
			}
		}
		return lamps;
	}

	private static Lamp lamp(LayerLightEventListener light, BlockPos pos, int value, Map<Long, Integer> around) {
		boolean same = false;
		for (net.minecraft.core.Direction side : net.minecraft.core.Direction.values()) {
			int next = light.getLightValue(pos.relative(side));
			// Lit by its neighbour, so not the source
			if (next > value) return null;
			same |= next == value;
		}
		// Lava lies in pools and runs, full light side by side; lamps stand apart
		if (value == 15 && same) return null;
		if (value == 12) return new Lamp(pos, value, "Light", 0);
		String biome = mc.level.getBiome(pos).unwrapKey().map(Object::toString).orElse("");
		// Glow berries, and an ancient city's lanterns and candles. The biome is real even where the blocks aren't
		if (value == 14 && biome.contains("lush_caves") || biome.contains("deep_dark")) return null;
		if (NaturalLight.explain(mc.level, light, pos, around) != null) return null;
		return switch (value) {
			case 11 -> new Lamp(pos, value, "Hidden light (nether portal)", 4);
			case 13 -> new Lamp(pos, value, "Hidden light (furnace running)", 5);
			case 14 -> new Lamp(pos, value, "Hidden light (torch)", 1);
			default -> new Lamp(pos, value, "Hidden light", 1);
		};
	}
}
