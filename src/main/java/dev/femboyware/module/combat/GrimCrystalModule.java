package dev.femboyware.module.combat;

import dev.femboyware.mixin.MinecraftClientAccessor;
import dev.femboyware.module.Category;
import dev.femboyware.module.Module;
import dev.femboyware.setting.BoolSetting;
import dev.femboyware.setting.NumberSetting;
import dev.femboyware.util.InventoryUtil;
import dev.femboyware.util.Mc;
import java.util.Optional;
import net.minecraft.core.BlockPos;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.boss.enderdragon.EndCrystal;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

/**
 * Crystals on your own crosshair, the way Grim can't tell from a fast hand: a crystal under it gets
 * hit, obsidian or bedrock under it gets a crystal. Nothing is aimed for you and nothing is clicked
 * off your crosshair; it only clicks, at the point in the tick where the game handles real clicks,
 * one click a tick, waiting after hotbar switches.
 *
 * <p>Idea from Arch client's AutoCrystal, written for femboyware.
 */
public class GrimCrystalModule extends Module {
	private final NumberSetting switchDelay = add(new NumberSetting("Switch Delay", "Ticks to wait after a hotbar switch before clicking", 1, 0, 20, 1));
	private final NumberSetting placeDelay = add(new NumberSetting("Place Delay", "Ticks between placing crystals", 1, 1, 20, 1));
	private final NumberSetting breakDelay = add(new NumberSetting("Break Delay", "Ticks between hitting crystals", 1, 1, 20, 1));
	private final BoolSetting autoSwitch = add(new BoolSetting("Auto Switch", "Switch to crystals (and obsidian) in the hotbar to place; off only places with them already in hand", true));
	private final BoolSetting obby = add(new BoolSetting("Obby", "On turning it on, place one obsidian where you look if it isn't a crystal base yet", false));
	private final BoolSetting rayThrough = add(new BoolSetting("Ray Through", "Look past players and other things in front of your crosshair for a crystal or base on the same line", false));

	private long ticks;
	private long switchTick;
	private long nextPlace;
	private long nextBreak;
	private int lastSlot = -1;
	private boolean pendingObby;

	public GrimCrystalModule() {
		super("GrimCrystal", "Hits crystals and places them on obsidian under your crosshair, Grim-safe", Category.ATTACK);
	}

	@Override
	protected void onEnable() {
		ticks = switchTick = nextPlace = nextBreak = 0;
		lastSlot = -1;
		pendingObby = obby.get();
	}

	@Override
	public void onTick() {
		if (mc.player == null || mc.level == null || mc.gameMode == null || Mc.screen() != null) return;
		if (mc.player.isUsingItem() || mc.player.isSpectator()) return;
		ticks++;
		// A switch by hand counts too: the click waits the same delay after it
		int slot = mc.player.getInventory().getSelectedSlot();
		if (slot != lastSlot) {
			switchTick = lastSlot < 0 ? ticks - switchDelay.getInt() : ticks;
			lastSlot = slot;
		}

		HitResult hit = rayThrough.get() ? lookThrough() : mc.hitResult;
		if (hit instanceof EntityHitResult entityHit && entityHit.getEntity() instanceof EndCrystal crystal) {
			if (ticks >= nextBreak && crystal.isAlive() && inReach(crystal)) hitCrystal(crystal, hit == mc.hitResult);
			return;
		}
		if (!(hit instanceof BlockHitResult blockHit) || blockHit.getType() != HitResult.Type.BLOCK) return;
		BlockPos pos = blockHit.getBlockPos();
		if (!mc.player.isWithinBlockInteractionRange(pos, 0)) return;
		if (isBase(mc.level.getBlockState(pos))) {
			pendingObby = false;
			if (ticks < nextPlace || !roomForCrystal(pos)) return;
			InteractionHand hand = ready(Items.END_CRYSTAL);
			if (hand != null) place(blockHit, hand, hit == mc.hitResult);
		} else if (pendingObby && obby.get() && ticks >= nextPlace) {
			placeObsidian(blockHit, hit == mc.hitResult);
		}
	}

	public static boolean isBase(BlockState state) {
		return state.is(Blocks.OBSIDIAN) || state.is(Blocks.BEDROCK);
	}

	/** Air above the base, and nothing standing in the two blocks a crystal takes. */
	private boolean roomForCrystal(BlockPos base) {
		BlockPos above = base.above();
		if (!mc.level.isEmptyBlock(above)) return false;
		return mc.level.getEntities((Entity) null, new AABB(above).expandTowards(0, 1, 0)).isEmpty();
	}

	private boolean inReach(Entity entity) {
		double reach = mc.player.entityInteractionRange();
		return entity.getBoundingBox().distanceToSqr(mc.player.getEyePosition()) <= reach * reach;
	}

	private void hitCrystal(EndCrystal crystal, boolean underCrosshair) {
		if (mc.player.isHandsBusy()) return;
		if (underCrosshair) {
			// Exactly a left click
			((MinecraftClientAccessor) mc).femboyware$leftClick();
		} else {
			mc.gameMode.attack(mc.player, crystal);
			mc.player.swing(InteractionHand.MAIN_HAND);
		}
		nextBreak = ticks + breakDelay.getInt();
	}

	private void placeObsidian(BlockHitResult hit, boolean underCrosshair) {
		BlockState clicked = mc.level.getBlockState(hit.getBlockPos());
		BlockPos at = clicked.canBeReplaced() ? hit.getBlockPos() : hit.getBlockPos().relative(hit.getDirection());
		if (!mc.level.getBlockState(at).canBeReplaced()) return;
		if (!has(Items.OBSIDIAN)) {
			pendingObby = false;
			return;
		}
		InteractionHand hand = ready(Items.OBSIDIAN);
		if (hand == null) return;
		pendingObby = false;
		place(hit, hand, underCrosshair);
	}

	private void place(BlockHitResult hit, InteractionHand hand, boolean underCrosshair) {
		if (underCrosshair && hand == InteractionHand.MAIN_HAND) {
			// Exactly a right click
			((MinecraftClientAccessor) mc).femboyware$rightClick();
		} else {
			var result = mc.gameMode.useItemOn(mc.player, hand, hit);
			if (result.consumesAction()) mc.player.swing(hand);
		}
		nextPlace = ticks + placeDelay.getInt();
	}

	/**
	 * The hand holding {@code item}, switching to it in the hotbar first if need be; null until the
	 * switch delay since the last switch has gone by.
	 */
	private InteractionHand ready(Item item) {
		if (!mc.player.getMainHandItem().is(item)) {
			if (mc.player.getOffhandItem().is(item)) return InteractionHand.OFF_HAND;
			if (!autoSwitch.get()) return null;
			int slot = InventoryUtil.findHotbar(stack -> stack.is(item));
			if (slot < 0) return null;
			InventoryUtil.select(slot);
			lastSlot = slot;
			switchTick = ticks;
		}
		return ticks - switchTick >= switchDelay.getInt() ? InteractionHand.MAIN_HAND : null;
	}

	private boolean has(Item item) {
		return mc.player.getOffhandItem().is(item) || InventoryUtil.findHotbar(stack -> stack.is(item)) >= 0;
	}

	/**
	 * Along your own crosshair line: the first live crystal in reach, past anything else in front, or
	 * else the first block if it's a base, or else whatever the crosshair is on.
	 */
	private HitResult lookThrough() {
		Vec3 eyes = mc.player.getEyePosition();
		Vec3 look = mc.player.getViewVector(1);
		double entityReach = mc.player.entityInteractionRange();
		Vec3 end = eyes.add(look.scale(entityReach));
		EndCrystal best = null;
		Vec3 bestAt = null;
		double bestDistance = Double.MAX_VALUE;
		for (EndCrystal crystal : mc.level.getEntitiesOfClass(EndCrystal.class, mc.player.getBoundingBox().expandTowards(look.scale(entityReach)).inflate(1), Entity::isAlive)) {
			AABB box = crystal.getBoundingBox().inflate(crystal.getPickRadius());
			Optional<Vec3> at = box.contains(eyes) ? Optional.of(eyes) : box.clip(eyes, end);
			if (at.isEmpty()) continue;
			double distance = eyes.distanceToSqr(at.get());
			if (distance < bestDistance) {
				bestDistance = distance;
				best = crystal;
				bestAt = at.get();
			}
		}
		if (best != null) {
			// Not through a wall: a block before it on the line stops it, as it would a real click
			BlockHitResult wall = mc.level.clip(new ClipContext(eyes, bestAt, ClipContext.Block.OUTLINE, ClipContext.Fluid.NONE, mc.player));
			if (wall.getType() == HitResult.Type.MISS) return new EntityHitResult(best, bestAt);
		}
		BlockHitResult block = mc.level.clip(new ClipContext(eyes, eyes.add(look.scale(mc.player.blockInteractionRange())), ClipContext.Block.OUTLINE, ClipContext.Fluid.NONE, mc.player));
		if (block.getType() == HitResult.Type.BLOCK && isBase(mc.level.getBlockState(block.getBlockPos()))) return block;
		return mc.hitResult;
	}
}
