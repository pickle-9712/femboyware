package dev.femboyware.module.donut;

import dev.femboyware.event.Render3DEvent;
import dev.femboyware.module.Category;
import dev.femboyware.module.Module;
import dev.femboyware.setting.BoolSetting;
import dev.femboyware.setting.NumberSetting;
import dev.femboyware.util.Mc;
import dev.femboyware.util.RenderUtil;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.entity.decoration.ItemFrame;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.phys.Vec3;

/**
 * Beacon beams over valuable loot: armor stands and item frames holding something good (elytras,
 * dragon heads, netherite and the like, never just any gear), placed netherite blocks and dragon
 * heads, and good items lying on the ground. Each beam is coloured by what's there and labelled
 * with it and how far it is.
 */
public class LootBeamsModule extends Module {
	/** Worth a beam: other netherite and up on the value table (elytra, dragon head, netherite blocks and armour, spawners, netherite). */
	private static final int MIN_VALUE = LootDropModule.BEAM_VALUE;
	private static final int BEAM_HEIGHT = 160;
	private static final int NETHERITE_COLOR = 0xFFFF5A46;
	private static final int DRAGON_COLOR = 0xFFB040FF;
	/** Ticks between looks through the loaded chunks for netherite blocks and dragon heads. */
	private static final int SCAN_EVERY_TICKS = 20;
	/** Most block beams drawn, the nearest first, so a whole netherite wall doesn't light up. */
	private static final int MAX_BLOCK_BEAMS = 48;

	private final BoolSetting armorStands = add(new BoolSetting("Armor Stands", "Beams on armor stands holding something good (elytras, dragon heads, netherite)", true));
	private final BoolSetting itemFrames = add(new BoolSetting("Item Frames", "Beams on item frames holding something good", true));
	private final BoolSetting droppedItems = add(new BoolSetting("Dropped Items", "Beams on good items lying on the ground", true));
	private final BoolSetting netheriteBlocks = add(new BoolSetting("Netherite Blocks", "Beams on placed netherite blocks (one per column)", true));
	private final BoolSetting dragonHeads = add(new BoolSetting("Dragon Heads", "Beams on placed dragon heads", true));
	private final NumberSetting range = add(new NumberSetting("Range", "Furthest loot to beam, in blocks", 96, 16, 256, 8));
	private final BoolSetting labels = add(new BoolSetting("Labels", "A big picture of what's there and its name, up each beam", true));

	private record Beam(Vec3 base, int color, String label, ItemStack icon) {}

	@Override
	public void onRender2D(net.minecraft.client.gui.GuiGraphics context, float tickDelta) {
		BeamLabels.flush(context);
	}

	/** Placed netherite blocks and dragon heads found in the last scan: the top one of each column. */
	private List<BlockPos> blocks = List.of();
	private int scanTimer;

	public LootBeamsModule() {
		super("Loot Beams", "Beacon beams over armor stands with good loot, netherite blocks, dragon heads and good dropped items", Category.ESP);
	}

	@Override
	protected void onEnable() {
		scanTimer = SCAN_EVERY_TICKS;
		blocks = List.of();
	}

	@Override
	public void onTick() {
		if (mc.level == null || mc.player == null) return;
		if (++scanTimer < SCAN_EVERY_TICKS) return;
		scanTimer = 0;
		blocks = (netheriteBlocks.get() || dragonHeads.get()) ? scanBlocks() : List.of();
	}

	@Override
	public void onBlockChange(BlockPos pos, BlockState previous, BlockState state) {
		// A block placed or broken shows at once instead of at the next scan
		if (wanted(previous.getBlock()) || wanted(state.getBlock())) scanTimer = SCAN_EVERY_TICKS;
	}

	private boolean wanted(Block block) {
		return netheriteBlocks.get() && block == Blocks.NETHERITE_BLOCK
			|| dragonHeads.get() && (block == Blocks.DRAGON_HEAD || block == Blocks.DRAGON_WALL_HEAD);
	}

	private List<BlockPos> scanBlocks() {
		Map<Long, BlockPos> columns = new HashMap<>();
		double max = range.get();
		int chunks = (int) Math.ceil(max / 16) + 1;
		int cx = Mc.chunkX(mc.player.chunkPosition()), cz = Mc.chunkZ(mc.player.chunkPosition());
		Vec3 player = mc.player.position();
		for (int dx = -chunks; dx <= chunks; dx++) {
			for (int dz = -chunks; dz <= chunks; dz++) {
				if (!mc.level.getChunkSource().hasChunk(cx + dx, cz + dz)) continue;
				LevelChunk chunk = mc.level.getChunk(cx + dx, cz + dz);
				LevelChunkSection[] sections = chunk.getSections();
				int startX = chunk.getPos().getMinBlockX();
				int startZ = chunk.getPos().getMinBlockZ();
				for (int i = 0; i < sections.length; i++) {
					LevelChunkSection section = sections[i];
					// Most sections hold neither, and this check reads only the palette
					if (section.hasOnlyAir() || !section.maybeHas(state -> wanted(state.getBlock()))) continue;
					int startY = mc.level.getSectionYFromSectionIndex(i) << 4;
					for (int y = 0; y < 16; y++) {
						for (int z = 0; z < 16; z++) {
							for (int x = 0; x < 16; x++) {
								if (!wanted(section.getBlockState(x, y, z).getBlock())) continue;
								BlockPos pos = new BlockPos(startX + x, startY + y, startZ + z);
								if (player.distanceToSqr(Vec3.atCenterOf(pos)) > max * max) continue;
								long column = (long) pos.getX() << 32 | (pos.getZ() & 0xFFFFFFFFL);
								BlockPos top = columns.get(column);
								// A dragon head beats netherite in its column; otherwise the highest goes
								boolean dragon = isDragon(pos);
								if (top == null || dragon && !isDragon(top) || dragon == isDragon(top) && pos.getY() > top.getY()) columns.put(column, pos);
							}
						}
					}
				}
			}
		}
		List<BlockPos> found = new ArrayList<>(columns.values());
		found.sort(Comparator.comparingDouble(pos -> player.distanceToSqr(Vec3.atCenterOf(pos))));
		return found.size() > MAX_BLOCK_BEAMS ? List.copyOf(found.subList(0, MAX_BLOCK_BEAMS)) : found;
	}

	private boolean isDragon(BlockPos pos) {
		Block block = mc.level.getBlockState(pos).getBlock();
		return block == Blocks.DRAGON_HEAD || block == Blocks.DRAGON_WALL_HEAD;
	}

	@Override
	public void onRender3D(Render3DEvent event) {
		if (mc.level == null || mc.player == null) return;
		float tickDelta = mc.getDeltaTracker().getGameTimeDeltaPartialTick(true);
		double max = range.get();
		List<Beam> beams = new ArrayList<>();
		for (Entity entity : mc.level.entitiesForRendering()) {
			if (entity.distanceToSqr(mc.player) > max * max) continue;
			ItemStack best = ItemStack.EMPTY;
			if (entity instanceof ArmorStand stand && armorStands.get() && !stand.isMarker()) {
				for (EquipmentSlot slot : EquipmentSlot.values()) {
					ItemStack stack = stand.getItemBySlot(slot);
					if (good(stack) && (best.isEmpty() || LootDropModule.value(stack) > LootDropModule.value(best))) best = stack;
				}
			} else if (entity instanceof ItemFrame frame && itemFrames.get()) {
				if (good(frame.getItem())) best = frame.getItem();
			} else if (entity instanceof ItemEntity item && droppedItems.get()) {
				if (good(item.getItem())) best = item.getItem();
			}
			if (best.isEmpty()) continue;
			String label = best.getHoverName().getString() + (best.getCount() > 1 ? " x" + best.getCount() : "");
			beams.add(new Beam(entity.getPosition(tickDelta), LootDropModule.beamColor(best), label, best));
		}
		for (BlockPos pos : blocks) {
			boolean dragon = isDragon(pos);
			if (!dragon && mc.level.getBlockState(pos).getBlock() != Blocks.NETHERITE_BLOCK) continue;
			beams.add(new Beam(Vec3.atBottomCenterOf(pos), dragon ? DRAGON_COLOR : NETHERITE_COLOR, dragon ? "Dragon Head" : "Netherite Block",
				new ItemStack(dragon ? Items.DRAGON_HEAD : Items.NETHERITE_BLOCK)));
		}
		for (Beam beam : beams) {
			RenderUtil.drawBeaconBeam(event, beam.base, beam.color, BEAM_HEIGHT);
			if (labels.get()) BeamLabels.add(new BeamLabels.Label(BeamLabels.anchor(event.camera().pos, beam.base, beam.base.y + BEAM_HEIGHT), beam.icon, beam.label, beam.color));
		}
	}

	/** Whether this module is beaming {@code item}, so Loot Drop's Valuable Beams leaves it be instead of drawing a second beam. */
	public boolean beams(ItemEntity item) {
		if (!isEnabled() || !droppedItems.get() || mc.player == null || !good(item.getItem())) return false;
		double max = range.get();
		return item.distanceToSqr(mc.player) <= max * max;
	}

	/** Good enough for a beam: elytras, dragon heads, netherite and the like; never totems. */
	private static boolean good(ItemStack stack) {
		return !stack.isEmpty() && !LootDropModule.skipped(stack) && LootDropModule.value(stack) >= MIN_VALUE;
	}
}
