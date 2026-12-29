package dev.femboyware.module.render;

import dev.femboyware.event.Render3DEvent;
import dev.femboyware.module.Category;
import dev.femboyware.module.Module;
import dev.femboyware.setting.BoolSetting;
import dev.femboyware.setting.ColorSetting;
import dev.femboyware.setting.NumberSetting;
import dev.femboyware.util.ChatUtil;
import dev.femboyware.util.ChunkScanner;
import dev.femboyware.util.NaturalStructures;
import dev.femboyware.util.RenderUtil;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.entity.BarrelBlockEntity;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.minecraft.world.level.block.entity.ShulkerBoxBlockEntity;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * Flags chunks packed with storage. Natural structures hold a handful of chests at most (a desert
 * temple has four), so a chunk with many chests, barrels or shulker boxes is a stash.
 */
public class StashEspModule extends Module {
	private static final int CHUNKS_PER_TICK = 4;
	private static final long RESCAN_MILLIS = 5_000;

	private record Stash(AABB bounds, int chests, int barrels, int shulkers) {
		int total() {
			return chests + barrels + shulkers;
		}

		String summary() {
			return chests + " chests, " + barrels + " barrels, " + shulkers + " shulkers";
		}
	}

	private final NumberSetting range = add(new NumberSetting("Range", "Scan radius in chunks", 8, 1, 16, 1));
	private final NumberSetting yLimit = add(new NumberSetting("Max Y", "Only flag things below this height (bases hide under y 0)", 0, -64, 320, 1));
	private final NumberSetting minStorage = add(new NumberSetting("Min Storage", "Storage blocks a chunk needs to count as a stash", 10, 2, 100, 1));
	private final BoolSetting throughWalls = add(new BoolSetting("Through Walls", "See stashes through terrain", true));
	private final BoolSetting tracers = add(new BoolSetting("Tracers", "Draw lines to stashes", false));
	private final BoolSetting notify = add(new BoolSetting("Notify", "Say in chat when a stash is found", true));
	private final ColorSetting color = add(new ColorSetting("Color", "Highlight colour", 0xFF33CCFF));

	private final ChunkScanner<Stash> scanner = new ChunkScanner<>(this::scan);
	private int judged = -1;
	private final Set<ChunkPos> notified = new HashSet<>();

	public StashEspModule() {
		super("Stash Esp", "Finds chunks packed with chests and shulkers", Category.ESP);
	}

	@Override
	public String getInfo() {
		return Integer.toString(stashCount());
	}

	@Override
	protected void onDisable() {
		scanner.clear();
		notified.clear();
	}

	@Override
	public void onTick() {
		if (!NaturalStructures.ready(range.getInt())) return;
		if (judged != NaturalStructures.version()) {
			judged = NaturalStructures.version();
			scanner.clear();
		}
		scanner.tick(range.getInt(), CHUNKS_PER_TICK, RESCAN_MILLIS);
		if (!notify.get()) return;
		for (Map.Entry<ChunkPos, Stash> entry : scanner.results().entrySet()) {
			Stash stash = entry.getValue();
			if (stash.total() < minStorage.getInt() || !notified.add(entry.getKey())) continue;
			ChatUtil.info("Stash at " + ChatUtil.coords(BlockPos.containing(stash.bounds.getCenter())) + " (" + stash.summary() + ")");
		}
	}

	private Stash scan(LevelChunk chunk) {
		int chests = 0, barrels = 0, shulkers = 0;
		AABB bounds = null;
		for (BlockEntity blockEntity : chunk.getBlockEntities().values()) {
			if (blockEntity.getBlockPos().getY() >= yLimit.getInt()) continue;
			if (NaturalStructures.natural(blockEntity.getBlockPos(), blockEntity.getBlockState().getBlock())) continue;
			if (blockEntity instanceof ChestBlockEntity) chests++;
			else if (blockEntity instanceof BarrelBlockEntity) barrels++;
			else if (blockEntity instanceof ShulkerBoxBlockEntity) shulkers++;
			else continue;
			AABB box = new AABB(blockEntity.getBlockPos());
			bounds = bounds == null ? box : bounds.minmax(box);
		}
		return bounds == null ? null : new Stash(bounds, chests, barrels, shulkers);
	}

	/** Chunks counted as stashes so far. */
	public int stashCount() {
		int count = 0;
		for (Stash stash : scanner.results().values()) {
			if (stash.total() >= minStorage.getInt()) count++;
		}
		return count;
	}

	@Override
	public void onRender3D(Render3DEvent event) {
		Vec3 tracerStart = RenderUtil.tracerOrigin(event);
		int fill = (color.get() & 0x00FFFFFF) | 0x20000000;
		for (Stash stash : scanner.results().values()) {
			if (stash.total() < minStorage.getInt()) continue;
			RenderUtil.drawBox(event, stash.bounds, fill, color.get(), 1.5f, throughWalls.get());
			Vec3 center = stash.bounds.getCenter();
			if (tracers.get()) RenderUtil.drawLine(event, tracerStart, center, color.get(), 1.5f, throughWalls.get());
			RenderUtil.drawText(event, "Stash: " + stash.summary(), new Vec3(center.x, stash.bounds.maxY + 1, center.z), color.get() | 0xFF000000, 0.5f);
		}
	}
}
