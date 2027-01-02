package dev.femboyware.module.utility;

import dev.femboyware.FemboyWare;
import dev.femboyware.event.PacketEvent;
import dev.femboyware.event.Render3DEvent;
import dev.femboyware.module.Category;
import dev.femboyware.module.Module;
import dev.femboyware.setting.BoolSetting;
import dev.femboyware.setting.ColorSetting;
import dev.femboyware.setting.NumberSetting;
import dev.femboyware.util.FastBreak;
import dev.femboyware.util.InventoryUtil;
import dev.femboyware.util.InventoryUtil.SwitchMode;
import dev.femboyware.util.MineSpeed;
import dev.femboyware.util.RenderUtil;
import dev.femboyware.util.Rotation;
import dev.femboyware.util.TickRate;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.protocol.game.ServerboundPlayerActionPacket;
import net.minecraft.network.protocol.game.ServerboundSetCarriedItemPacket;
import net.minecraft.network.protocol.game.ServerboundUseItemOnPacket;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.VoxelShape;

/**
 * Mines blocks with packets: click once and the block breaks on its own, no holding needed.
 * Ported from Meteor Client's PacketMine (https://github.com/MeteorDevelopment/meteor-client), GPL-3.0.
 */
public class PacketMineModule extends Module {
	/** How long after a block should have broken before we give up on it. */
	private static final long TIMEOUT = 2_500_000_000L;
	private static final long TICK = 50_000_000L;
	/** How far along the server lets a dig be stopped and still breaks the block. */
	private static final float STOP_AT = 0.7f;

	private final NumberSetting delay = add(new NumberSetting("Delay", "Ticks before mining a queued block", 1, 0, 20, 1));
	private final BoolSetting fastBreak = add(new BoolSetting("Fast Break", "Break blocks at 70%, the way Psyop does for 9b9t. If the server refuses, they're mined at normal speed for a while instead", true));
	private final BoolSetting rebreak = add(new BoolSetting("Instant Rebreak", "Break whatever's put back where you last mined, at once, until you mine something else or place a block there yourself", true)).visibleWhen(fastBreak::get);
	private final BoolSetting rotate = add(new BoolSetting("Rotate", "Look at the block when mining starts", true));
	private final BoolSetting autoSwitch = add(new BoolSetting("Auto Switch", "Silently hold the best tool once the block is ready", false));
	private final BoolSetting notOnUse = add(new BoolSetting("Not On Use", "Don't switch while using an item", true)).visibleWhen(autoSwitch::get);
	private final BoolSetting obscure = add(new BoolSetting("Obscure Progress", "Spam abort packets to hide the crack animation from others", false));
	private final BoolSetting render = add(new BoolSetting("Render", "Highlight blocks being mined", true));
	private final ColorSetting fillColor = add(new ColorSetting("Fill", "Fill while mining", 0x1ACC0000)).visibleWhen(render::get);
	private final ColorSetting lineColor = add(new ColorSetting("Line", "Outline while mining", 0xFFCC0000)).visibleWhen(render::get);
	private final ColorSetting readyFillColor = add(new ColorSetting("Ready Fill", "Fill once the block can break", 0x1A00CC00)).visibleWhen(render::get);
	private final ColorSetting readyLineColor = add(new ColorSetting("Ready Line", "Outline once the block can break", 0xFF00CC00)).visibleWhen(render::get);

	private final List<MineBlock> blocks = new ArrayList<>();
	private boolean swapped;
	private boolean restoreSlot;
	/** The last block that broke, which the server still breaks on STOP. */
	private BlockPos open;
	private Direction openSide;
	private long lastStop;

	public PacketMineModule() {
		super("Packet Mine", "Click a block once to mine it with packets", Category.WORLD);
	}

	@Override
	protected void onEnable() {
		swapped = false;
		open = null;
	}

	@Override
	protected void onDisable() {
		blocks.clear();
		open = null;
		if (restoreSlot && !nullCheck()) mc.getConnection().send(new ServerboundSetCarriedItemPacket(mc.player.getInventory().getSelectedSlot()));
		restoreSlot = false;
	}

	@Override
	public boolean onStartBreaking(BlockPos pos, Direction side) {
		BlockState state = mc.level.getBlockState(pos);
		// A block round Auto Mine's target is its to dig: two diggers would throw each other's progress away
		if (FemboyWare.getModules().get(dev.femboyware.module.combat.AutoMineModule.class).takes(pos)) return false;
		if (mc.player.isCreative() || state.isAir() || state.getDestroySpeed(mc.level, pos) < 0) return false;
		swapped = false;
		if (blocks.stream().noneMatch(block -> block.pos.equals(pos))) blocks.add(new MineBlock(pos.immutable(), side, state));
		return true;
	}

	@Override
	public void onTick() {
		for (MineBlock block : blocks) {
			if (block.mining && mc.level.isEmptyBlock(block.pos)) {
				open = block.pos;
				openSide = block.side;
			}
		}
		blocks.removeIf(MineBlock::shouldRemove);
		if (restoreSlot) {
			mc.getConnection().send(new ServerboundSetCarriedItemPacket(mc.player.getInventory().getSelectedSlot()));
			restoreSlot = false;
			swapped = false;
		}
		if (blocks.isEmpty()) {
			rebreak();
			return;
		}

		MineBlock block = blocks.getFirst();
		block.mine();
		if (block.isReady() && !swapped && autoSwitch.get() && (!mc.player.isUsingItem() || !notOnUse.get())) {
			int slot = FemboyWare.getModules().get(AutoToolModule.class).bestSlot(block.state);
			if (slot == -1 || slot == mc.player.getInventory().getSelectedSlot()) return;
			// Server-side only: the server breaks with this tool, we keep our slot on screen
			mc.getConnection().send(new ServerboundSetCarriedItemPacket(slot));
			swapped = true;
			restoreSlot = true;
		}
	}

	/** Once a server tick, in case something was put back: a block back in the same tick it went is never seen. */
	private void rebreak() {
		if (open == null || !fastBreak.get() || !rebreak.get() || FastBreak.careful()) return;
		if (mc.player.getEyePosition().distanceTo(Vec3.atCenterOf(open)) > mc.player.blockInteractionRange() + 0.5) {
			open = null;
			return;
		}
		if (System.nanoTime() - lastStop < TICK * 9 / 10 || mc.player.isUsingItem()) return;
		lastStop = System.nanoTime();
		int slot = autoSwitch.get() && !mc.level.isEmptyBlock(open) ? MineSpeed.bestSlot(open) : -1;
		InventoryUtil.withSlot(slot == -1 ? mc.player.getInventory().getSelectedSlot() : slot, SwitchMode.SILENT, () -> FastBreak.stop(open, openSide, true));
	}

	/** A dig started anywhere else takes the server off the open block, and one you fill yourself should stay. */
	@Override
	public void onPacketSend(PacketEvent event) {
		if (open == null || !mc.isSameThread()) return;
		if (event.getPacket() instanceof ServerboundPlayerActionPacket dig && dig.getAction() == ServerboundPlayerActionPacket.Action.START_DESTROY_BLOCK) open = null;
		else if (event.getPacket() instanceof ServerboundUseItemOnPacket use && hit(use).getBlockPos().relative(hit(use).getDirection()).equals(open)) open = null;
	}

	private static BlockHitResult hit(ServerboundUseItemOnPacket packet) {
		//? if >=26.3 {
		/*return packet.hitResult();
		*///?} else {
		return packet.getHitResult();
		//?}
	}

	@Override
	public void onRender3D(Render3DEvent event) {
		if (!render.get()) return;
		if (open != null && blocks.isEmpty() && fastBreak.get() && rebreak.get()) RenderUtil.drawBox(event, new AABB(open), 0, readyLineColor.get(), 1.5f);
		for (MineBlock block : blocks) {
			VoxelShape shape = mc.level.getBlockState(block.pos).getShape(mc.level, block.pos);
			AABB box = shape.isEmpty() ? new AABB(block.pos) : shape.bounds().move(block.pos);
			boolean ready = block.isReady();
			RenderUtil.drawBox(event, box, ready ? readyFillColor.get() : fillColor.get(), ready ? readyLineColor.get() : lineColor.get(), 1.5f);
		}
	}

	private boolean fast() {
		return fastBreak.get() && !FastBreak.careful();
	}

	private class MineBlock {
		private final BlockPos pos;
		private final Direction side;
		private final BlockState state;
		private final Block block;
		private int timer;
		private long started;
		private boolean mining;
		private boolean startedFast;
		private int unanswered;

		private MineBlock(BlockPos pos, Direction side, BlockState state) {
			this.pos = pos;
			this.side = side;
			this.state = state;
			this.block = state.getBlock();
			this.timer = delay.getInt();
		}

		private boolean shouldRemove() {
			boolean broken = mc.level.getBlockState(pos).getBlock() != block;
			boolean timedOut = progress() > 1 && System.nanoTime() - started > TIMEOUT + (long) (TICK / Math.max(1e-4, speed()));
			Vec3 face = Vec3.atCenterOf(pos).add(side.getStepX() * 0.5, side.getStepY() * 0.5, side.getStepZ() * 0.5);
			boolean outOfRange = mc.player.getEyePosition().distanceTo(face) > mc.player.blockInteractionRange();
			return broken || timedOut || outOfRange;
		}

		private boolean isReady() {
			return progress() >= (fast() ? STOP_AT : 1);
		}

		/** Break progress so far, as if mining with the best tool we have. */
		private double progress() {
			// By the clock: Timer runs client ticks faster than the server's
			return mining ? speed() * ((System.nanoTime() - started) / (double) TICK * TickRate.getTps() / 20 + 1) : 0;
		}

		private double speed() {
			int slot = FemboyWare.getModules().get(AutoToolModule.class).bestSlot(state);
			Inventory inventory = mc.player.getInventory();
			int previous = inventory.getSelectedSlot();
			if (slot != -1) inventory.setSelectedSlot(slot);
			float delta = state.getDestroyProgress(mc.player, mc.level, pos);
			inventory.setSelectedSlot(previous);
			return delta;
		}

		private void mine() {
			if (timer > 0) {
				timer--;
			} else if (!mining) {
				if (rotate.get()) FemboyWare.getRotations().sendPacketRotation(Rotation.between(mc.player.getEyePosition(), Vec3.atCenterOf(pos)));
				if (!FastBreak.canStart()) return;
				startedFast = fast();
				// Without it, a dig stopped at once is still finished by the server on its own
				FastBreak.start(pos, side, startedFast);
				if (!fastBreak.get()) send(ServerboundPlayerActionPacket.Action.STOP_DESTROY_BLOCK);
				mining = true;
				started = System.nanoTime();
			} else if (startedFast && !fast()) {
				// Refused halfway: again from the start, at normal speed
				mining = false;
				return;
			} else if (fastBreak.get() && (startedFast ? progress() >= STOP_AT - 2 * speed() && System.nanoTime() - lastStop >= TICK * 9 / 10
				: progress() >= 1 && System.nanoTime() - Math.max(started, lastStop) >= FastBreak.fullTime((float) speed()))) {
				lastStop = System.nanoTime();
				// Only if you're holding what it was timed for: with anything else it just isn't dug yet
				if (startedFast && isReady() && MineSpeed.perTick(pos, mc.player.getMainHandItem(), true) >= speed() * 0.9 && ++unanswered > 20) FastBreak.refused();
				// With the tool in hand for it, or the server judges it by whatever you're holding
				int slot = autoSwitch.get() && (!mc.player.isUsingItem() || !notOnUse.get()) ? FemboyWare.getModules().get(AutoToolModule.class).bestSlot(state) : -1;
				InventoryUtil.withSlot(slot == -1 ? mc.player.getInventory().getSelectedSlot() : slot, SwitchMode.SILENT, () -> FastBreak.stop(pos, side, startedFast));
			}
			if (mining && obscure.get()) send(ServerboundPlayerActionPacket.Action.ABORT_DESTROY_BLOCK);
		}

		private void send(ServerboundPlayerActionPacket.Action action) {
			mc.getConnection().send(new ServerboundPlayerActionPacket(action, pos, side));
		}
	}
}
