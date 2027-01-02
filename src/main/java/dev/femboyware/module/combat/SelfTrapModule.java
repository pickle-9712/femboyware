package dev.femboyware.module.combat;

import dev.femboyware.event.PacketEvent;
import dev.femboyware.event.Render3DEvent;
import dev.femboyware.module.Category;
import dev.femboyware.module.Module;
import dev.femboyware.setting.BoolSetting;
import dev.femboyware.setting.ColorSetting;
import dev.femboyware.setting.EnumSetting;
import dev.femboyware.setting.NumberSetting;
import dev.femboyware.util.HotbarRefill;
import dev.femboyware.util.InventoryUtil.SwitchMode;
import dev.femboyware.util.PlaceUtil;
import dev.femboyware.util.RenderUtil;
import dev.femboyware.util.ShellGuard;
import java.util.LinkedHashSet;
import java.util.Set;
import net.minecraft.core.BlockPos;
import net.minecraft.util.Mth;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.AABB;

/** Covers your head ring and roof with obsidian, so you can't be face placed or jumped out of a hole. */
public class SelfTrapModule extends Module {
	private final BoolSetting feet = add(new BoolSetting("Feet", "Also place the feet ring (leave off if Surround runs)", false));
	private final BoolSetting roof = add(new BoolSetting("Roof", "Place a block above your head", true));
	private final NumberSetting blocksPerTick = add(new NumberSetting("Blocks Per Tick", "Max placements per tick", 4, 1, 12, 1));
	private final BoolSetting instantReplace = add(new BoolSetting("Instant Replace", "Put a block back the moment it's mined instead of waiting for the next tick", true));
	private final BoolSetting guard = add(new BoolSetting("Guard Dug Blocks", "While someone's mining one of your blocks: put it back the same tick it goes, fill the spots round it so there's nowhere to crystal you through the gap, and set off crystals put there ready", true));
	private final BoolSetting breakCrystals = add(new BoolSetting("Break Crystals", "Attack crystals standing where a block goes", true));
	private final BoolSetting refill = add(new BoolSetting("Refill Hotbar", "Top up the obsidian in your hotbar from your inventory before it runs out", true));
	private final BoolSetting rotate = add(new BoolSetting("Rotate", "Send a rotation packet before placing", true));
	private final BoolSetting strict = add(new BoolSetting("Strict", "Only click faces you can see", false));
	private final EnumSetting<SwitchMode> switchMode = add(new EnumSetting<>("Switch", "How to switch to obsidian", SwitchMode.SILENT));
	private final BoolSetting inAir = add(new BoolSetting("In Air", "Keep trapping while airborne, laying a floor under you first so the box forms mid-jump", false));
	private final BoolSetting airPlace = add(new BoolSetting("Air Place", "Place even with no block to click against (needs a lenient server)", false)).visibleWhen(inAir::get);
	private final BoolSetting disableOnMove = add(new BoolSetting("Disable On Y Change", "Turn off when you jump or fall", true)).visibleWhen(() -> !inAir.get());
	private final BoolSetting render = add(new BoolSetting("Render", "Highlight missing positions", true));
	private final ColorSetting color = add(new ColorSetting("Color", "Highlight colour", 0x4055FF99)).visibleWhen(render::get);
	private final dev.femboyware.setting.BoolSetting grim = addGrim();

	private Set<BlockPos> positions = Set.of();
	private final ShellGuard shell = new ShellGuard();
	private double startY;
	private long hurtAt;

	public SelfTrapModule() {
		super("Self Trap", "Traps yourself in obsidian", Category.PROTECT);
	}

	@Override
	protected void onEnable() {
		if (!nullCheck()) startY = mc.player.getY();
		shell.clear();
	}

	@Override
	public void onTick() {
		if (refill.get()) HotbarRefill.tick(Items.OBSIDIAN);
		// A blast throws you up a little: that's no reason to stop keeping you safe
		if (mc.player.hurtTime > 0) hurtAt = System.currentTimeMillis();
		if (disableOnMove.get() && !inAir.get() && Math.abs(mc.player.getY() - startY) > 0.5 && System.currentTimeMillis() - hurtAt > 1500) {
			setEnabled(false);
			return;
		}
		Set<BlockPos> trap = TrapModule.trapPositions(mc.player, feet.get(), roof.get());
		if (inAir.get()) {
			// Floor first so a platform forms under you before the walls and roof
			Set<BlockPos> withFloor = new LinkedHashSet<>(floorPositions());
			withFloor.addAll(trap);
			positions = withFloor;
		} else {
			positions = trap;
		}
		if (guard.get()) {
			shell.clearCrystals(positions);
			shell.hold(positions, PlaceUtil.OBSIDIAN, switchMode.get(), rotate.get(), strict.get());
			Set<BlockPos> covered = new LinkedHashSet<>(positions);
			covered.addAll(shell.cover(positions));
			positions = covered;
		}
		int placed = 0;
		for (BlockPos pos : positions) {
			if (placed >= blocksPerTick.getInt()) break;
			if (breakCrystals.get() && mc.level.getBlockState(pos).canBeReplaced()) shell.clearGap(pos);
			if (PlaceUtil.place(pos, PlaceUtil.OBSIDIAN, switchMode.get(), rotate.get(), strict.get())) {
				placed++;
			} else if (airPlace.get() && PlaceUtil.airPlace(pos, PlaceUtil.OBSIDIAN, switchMode.get(), rotate.get())) {
				// No neighbour to click: drop it in midair (lenient servers only)
				placed++;
			}
		}
	}

	@Override
	public void onPacketReceive(PacketEvent event) {
		shell.onPacket(event.getPacket());
	}

	@Override
	public void onBlockChange(BlockPos pos, BlockState previous, BlockState state) {
		if (state.canBeReplaced() && !previous.canBeReplaced() && positions.contains(pos)) shell.onBroken(pos);
	}

	@Override
	public void onBlockUpdate(BlockPos pos, BlockState state) {
		if (!instantReplace.get() || !state.canBeReplaced() || !positions.contains(pos)) return;
		if (breakCrystals.get()) shell.clearGap(pos);
		PlaceUtil.place(pos, PlaceUtil.OBSIDIAN, switchMode.get(), rotate.get(), strict.get());
	}

	/** The block columns directly under the player's feet — the floor for an air trap. */
	private Set<BlockPos> floorPositions() {
		AABB box = mc.player.getBoundingBox();
		int y = Mth.floor(mc.player.getY() + 0.2) - 1;
		Set<BlockPos> set = new LinkedHashSet<>();
		for (int x = Mth.floor(box.minX); x <= Mth.floor(box.maxX - 1e-4); x++) {
			for (int z = Mth.floor(box.minZ); z <= Mth.floor(box.maxZ - 1e-4); z++) {
				set.add(new BlockPos(x, y, z));
			}
		}
		return set;
	}

	@Override
	public void onRender3D(Render3DEvent event) {
		if (!render.get()) return;
		for (BlockPos pos : positions) {
			if (!mc.level.getBlockState(pos).canBeReplaced()) continue;
			RenderUtil.drawBox(event, new AABB(pos), color.get(), color.withAlpha(255), 1.5f);
		}
	}
}
