package dev.femboyware.module.combat;

import dev.femboyware.FemboyWare;
import dev.femboyware.module.Category;
import dev.femboyware.module.Module;
import dev.femboyware.setting.BoolSetting;
import dev.femboyware.setting.EnumSetting;
import dev.femboyware.setting.NumberSetting;
import dev.femboyware.util.DamageCalculator;
import dev.femboyware.util.InventoryUtil;
import dev.femboyware.util.Mc;
import dev.femboyware.util.Rotation;
import dev.femboyware.util.TargetUtil;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.attribute.EnvironmentAttributes;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.BaseEntityBlock;
import net.minecraft.world.level.block.BedBlock;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.ButtonBlock;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.FenceGateBlock;
import net.minecraft.world.level.block.LeverBlock;
import net.minecraft.world.level.block.RespawnAnchorBlock;
import net.minecraft.world.level.block.TrapDoorBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;

/**
 * Anchors players the way Grim sees a real player do it: turns to a face it can actually see, and only
 * right clicks once the rotation the server already has lands on that very block and face, with the
 * hit worked out along that rotation. One click a tick, at the point in the tick the game handles
 * real clicks, real hotbar switches with a wait after each. Uses an anchor already by them if there
 * is one (charged first), otherwise places one beside them, charges it with glowstone and sets it off
 * from the explode slot.
 *
 * <p>Idea from Arch client's AnchorAura, written for femboyware.
 */
public class GrimAnchorModule extends Module {
	public enum Targeting { HEALTH, DISTANCE }

	private enum Action { PLACE, CHARGE, DETONATE }

	/** What it's doing next: the block to click, the face, where to look, and what with. */
	private record Plan(BlockPos block, Direction face, Vec3 aim, Action action, BlockPos anchor) {}

	private static final float ANCHOR_POWER = 5f;
	/** How far from them an anchor already down still counts. */
	private static final double ANCHOR_SEARCH = 3;
	/** An anchor that would do less than this to them isn't worth it. */
	private static final float MIN_BLAST = 1;
	/** Ticks of their movement to keep clear when placing beside them. */
	private static final int PREDICT_TICKS = 3;
	private static final int ROTATION_PRIORITY = 85;

	private final EnumSetting<Targeting> targeting = add(new EnumSetting<>("Target", "Health goes for the weakest player in reach, Distance the closest", Targeting.HEALTH));
	private final NumberSetting explodeSlot = add(new NumberSetting("Explode Slot", "Hotbar slot to set anchors off with (anything but glowstone); 0 picks one", 0, 0, 9, 1));
	private final NumberSetting explodeDelay = add(new NumberSetting("Explode Delay", "Ticks to wait after charging before setting it off", 1, 0, 20, 1));
	private final NumberSetting switchDelay = add(new NumberSetting("Switch Delay", "Ticks to wait after a hotbar switch before clicking", 1, 0, 20, 1));
	private final NumberSetting rotateSpeed = add(new NumberSetting("Rotate Speed", "Most degrees it turns in a tick", 180, 10, 180, 5));
	private final BoolSetting place = add(new BoolSetting("Place", "Place anchors beside them when there isn't one to use", true));
	private final BoolSetting antiSuicide = add(new BoolSetting("Anti Suicide", "Never set off an anchor that would kill or pop you", true));

	private Plan plan;
	private long ticks;
	private long switchTick;
	private int lastSlot = -1;
	private BlockPos charged;
	private long chargedAt;
	private Player enemy;
	private int bombs;

	public GrimAnchorModule() {
		super("GrimAnchor", "Places, charges and sets off respawn anchors by players, Grim-safe", Category.ATTACK);
	}

	@Override
	public String getInfo() {
		return enemy == null ? null : enemy.getName().getString();
	}

	@Override
	protected void onEnable() {
		plan = null;
		ticks = switchTick = 0;
		lastSlot = -1;
		charged = null;
		enemy = null;
	}

	@Override
	protected void onDisable() {
		plan = null;
		charged = null;
		enemy = null;
	}

	// ---------------------------------------------------------------- clicking

	/** Start of the tick, before its movement packet, where real clicks happen: click if the server's look is on the plan. */
	@Override
	public void onTick() {
		if (mc.player == null || mc.level == null || mc.gameMode == null || Mc.screen() != null) return;
		ticks++;
		int slot = mc.player.getInventory().getSelectedSlot();
		if (slot != lastSlot) {
			switchTick = lastSlot < 0 ? ticks - switchDelay.getInt() : ticks;
			lastSlot = slot;
		}
		Plan now = plan;
		if (now == null || mc.player.isUsingItem() || !stillGood(now)) return;
		// Along the rotation the server already has, from where it has us: the exact block and face
		BlockHitResult hit = trace(FemboyWare.getRotations().getServerRotation());
		if (hit == null || !hit.getBlockPos().equals(now.block) || now.action == Action.PLACE && hit.getDirection() != now.face) return;

		int itemSlot = slotFor(now.action);
		if (itemSlot < 0) return;
		if (itemSlot != slot) {
			InventoryUtil.select(itemSlot);
			lastSlot = itemSlot;
			switchTick = ticks;
			return;
		}
		if (ticks - switchTick < switchDelay.getInt()) return;
		var result = mc.gameMode.useItemOn(mc.player, InteractionHand.MAIN_HAND, hit);
		if (result.consumesAction()) mc.player.swing(InteractionHand.MAIN_HAND);
		if (now.action == Action.DETONATE) {
			bombs++;
			charged = null;
		}
		plan = null;
	}

	/** The plan still fits the world: nothing in the way of placing, the anchor still there and charged as planned. */
	private boolean stillGood(Plan plan) {
		BlockState state = mc.level.getBlockState(plan.anchor);
		return switch (plan.action) {
			case PLACE -> state.canBeReplaced() && clearOfPlayers(plan.anchor);
			case CHARGE -> state.is(Blocks.RESPAWN_ANCHOR) && state.getValue(RespawnAnchorBlock.CHARGE) == 0;
			case DETONATE -> state.is(Blocks.RESPAWN_ANCHOR) && state.getValue(RespawnAnchorBlock.CHARGE) > 0;
		};
	}

	/** Hotbar slot for the next click: an anchor, glowstone, or anything but glowstone. -1 if there isn't one. */
	private int slotFor(Action action) {
		return switch (action) {
			case PLACE -> InventoryUtil.findHotbar(stack -> stack.is(Items.RESPAWN_ANCHOR));
			case CHARGE -> InventoryUtil.findHotbar(stack -> stack.is(Items.GLOWSTONE));
			case DETONATE -> detonator();
		};
	}

	private int detonator() {
		int chosen = explodeSlot.getInt() - 1;
		if (chosen >= 0) return mc.player.getInventory().getItem(chosen).is(Items.GLOWSTONE) ? -1 : chosen;
		int held = mc.player.getInventory().getSelectedSlot();
		if (!mc.player.getMainHandItem().is(Items.GLOWSTONE)) return held;
		return InventoryUtil.findHotbar(stack -> !stack.is(Items.GLOWSTONE));
	}

	// ---------------------------------------------------------------- planning

	/** Before the movement packet goes: work out the next click and turn towards it, so the packet carries the look. */
	@Override
	public void onPreMotion() {
		plan = null;
		if (mc.player == null || mc.level == null || Mc.screen() != null) return;
		enemy = pickEnemy();
		if (enemy == null) return;
		// Where anchors work (the Nether) they set your spawn instead of going off
		if (mc.level.environmentAttributes().getValue(EnvironmentAttributes.RESPAWN_ANCHOR_WORKS, enemy.blockPosition())) return;
		plan = planExisting();
		if (plan == null && place.get() && InventoryUtil.findHotbar(stack -> stack.is(Items.RESPAWN_ANCHOR)) >= 0) plan = planPlacement();
		if (plan != null) {
			FemboyWare.getRotations().request(Rotation.between(mc.player.getEyePosition(), plan.aim), ROTATION_PRIORITY, rotateSpeed.getFloat(), false);
		}
	}

	private Player pickEnemy() {
		double reach = mc.player.blockInteractionRange() + 2;
		Player best = null;
		double bestScore = Double.MAX_VALUE;
		for (Player player : mc.level.players()) {
			if (!TargetUtil.isValid(player) || mc.player.distanceToSqr(player) > reach * reach) continue;
			double score = targeting.is(Targeting.HEALTH) ? player.getHealth() + player.getAbsorptionAmount() + mc.player.distanceToSqr(player) * 1e-4 : mc.player.distanceToSqr(player);
			if (score < bestScore) {
				bestScore = score;
				best = player;
			}
		}
		return best;
	}

	/** An anchor already by them that's worth it and can be clicked: charged ones first, then nearest. */
	private Plan planExisting() {
		AABB box = enemy.getBoundingBox();
		Vec3 center = box.getCenter();
		AABB area = box.inflate(ANCHOR_SEARCH);
		List<BlockPos> anchors = new ArrayList<>();
		for (BlockPos pos : BlockPos.betweenClosed(BlockPos.containing(area.minX, area.minY, area.minZ), BlockPos.containing(area.maxX, area.maxY, area.maxZ))) {
			if (mc.level.getBlockState(pos).is(Blocks.RESPAWN_ANCHOR) && blast(enemy, pos) > MIN_BLAST) anchors.add(pos.immutable());
		}
		anchors.sort(Comparator.comparing((BlockPos pos) -> charge(pos) == 0).thenComparingDouble(pos -> Vec3.atCenterOf(pos).distanceToSqr(center)));
		for (BlockPos anchor : anchors) {
			BlockHitResult hit = visibleFace(anchor);
			if (hit == null) continue;
			if (charge(anchor) == 0) {
				charged = null;
				if (InventoryUtil.findHotbar(stack -> stack.is(Items.GLOWSTONE)) < 0) return null;
				return new Plan(anchor, hit.getDirection(), hit.getLocation(), Action.CHARGE, anchor);
			}
			if (!anchor.equals(charged)) {
				charged = anchor;
				chargedAt = ticks;
			}
			// Glowstone in the offhand would charge it instead of setting it off, unless it's full
			if (mc.player.getOffhandItem().is(Items.GLOWSTONE) && charge(anchor) < 4) return null;
			if (detonator() < 0 || ticks - chargedAt < explodeDelay.getInt()) return null;
			if (antiSuicide.get() && blast(mc.player, anchor) >= mc.player.getHealth() + mc.player.getAbsorptionAmount() - 1) return null;
			return new Plan(anchor, hit.getDirection(), hit.getLocation(), Action.DETONATE, anchor);
		}
		return null;
	}

	/** A spot beside them (clear of where they're heading) with a face to place it on that can be seen. */
	private Plan planPlacement() {
		AABB box = enemy.getBoundingBox();
		Vec3 center = box.getCenter();
		AABB area = occupied(enemy);
		List<BlockPos> spots = new ArrayList<>();
		for (BlockPos pos : BlockPos.betweenClosed(BlockPos.containing(area.minX - 1, area.minY - 1, area.minZ - 1), BlockPos.containing(area.maxX + 1, area.maxY + 1, area.maxZ + 1))) {
			if (!new AABB(pos).intersects(box)) spots.add(pos.immutable());
		}
		spots.sort(Comparator.comparingDouble(pos -> Vec3.atCenterOf(pos).distanceToSqr(center)));
		for (BlockPos spot : spots) {
			BlockHitResult hit = placementFace(spot);
			if (hit != null && blast(enemy, spot) > MIN_BLAST) return new Plan(hit.getBlockPos(), hit.getDirection(), hit.getLocation(), Action.PLACE, spot);
		}
		return null;
	}

	/** The nearest face of the anchor a look from here actually lands on. */
	private BlockHitResult visibleFace(BlockPos anchor) {
		Vec3 eyes = mc.player.getEyePosition();
		BlockHitResult best = null;
		double bestDistance = Double.MAX_VALUE;
		for (Direction direction : Direction.values()) {
			Vec3 aim = Vec3.atCenterOf(anchor).add(direction.getStepX() * 0.5, direction.getStepY() * 0.5, direction.getStepZ() * 0.5);
			BlockHitResult hit = trace(Rotation.between(eyes, aim));
			if (hit == null || !hit.getBlockPos().equals(anchor)) continue;
			double distance = eyes.distanceToSqr(hit.getLocation());
			if (distance < bestDistance) {
				bestDistance = distance;
				best = hit;
			}
		}
		return best;
	}

	/** A face of a solid neighbour of {@code spot} that a look from here lands on, so the anchor goes in {@code spot}. */
	private BlockHitResult placementFace(BlockPos spot) {
		BlockState placed = Blocks.RESPAWN_ANCHOR.defaultBlockState();
		if (!mc.level.getBlockState(spot).canBeReplaced() || !clearOfPlayers(spot) || !mc.level.isUnobstructed(placed, spot, CollisionContext.empty())) return null;
		Vec3 eyes = mc.player.getEyePosition();
		for (Direction direction : Direction.values()) {
			BlockPos support = spot.relative(direction);
			BlockState state = mc.level.getBlockState(support);
			if (state.canBeReplaced() || state.getShape(mc.level, support).isEmpty() || opensOrUses(state)) continue;
			Vec3 aim = Vec3.atCenterOf(spot).add(direction.getStepX() * 0.5, direction.getStepY() * 0.5, direction.getStepZ() * 0.5);
			BlockHitResult hit = trace(Rotation.between(eyes, aim));
			if (hit != null && hit.getBlockPos().equals(support) && support.relative(hit.getDirection()).equals(spot)) return hit;
		}
		return null;
	}

	/** Blocks a right click would open or use instead of placing against: chests and the like, doors, buttons, beds, anchors. */
	private static boolean opensOrUses(BlockState state) {
		var block = state.getBlock();
		return block instanceof BaseEntityBlock || block instanceof DoorBlock || block instanceof TrapDoorBlock || block instanceof FenceGateBlock
			|| block instanceof ButtonBlock || block instanceof LeverBlock || block instanceof BedBlock || block instanceof RespawnAnchorBlock
			|| state.is(Blocks.CRAFTING_TABLE) || state.is(Blocks.ANVIL) || state.is(Blocks.CHIPPED_ANVIL) || state.is(Blocks.DAMAGED_ANVIL)
			|| state.is(Blocks.GRINDSTONE) || state.is(Blocks.STONECUTTER) || state.is(Blocks.LOOM) || state.is(Blocks.CARTOGRAPHY_TABLE)
			|| state.is(Blocks.SMITHING_TABLE) || state.is(Blocks.NOTE_BLOCK) || state.is(Blocks.REPEATER) || state.is(Blocks.COMPARATOR);
	}

	/** No player but us in it, counting where they'll be in a few ticks. */
	private boolean clearOfPlayers(BlockPos spot) {
		AABB block = new AABB(spot);
		for (Player player : mc.level.players()) {
			if (player != mc.player && !player.isSpectator() && block.intersects(occupied(player))) return false;
		}
		return true;
	}

	/** Their box, stretched along where they're moving for a few ticks, with a little margin. */
	private static AABB occupied(Player player) {
		Vec3 motion = player.position().subtract(player.xo, player.yo, player.zo);
		return player.getBoundingBox().expandTowards(motion.scale(PREDICT_TICKS)).inflate(0.3);
	}

	/** Where a look along {@code rotation} from our eyes lands, within block reach; null if nothing. */
	private BlockHitResult trace(Rotation rotation) {
		Vec3 eyes = mc.player.getEyePosition();
		Vec3 end = eyes.add(rotation.toVector().scale(mc.player.blockInteractionRange()));
		BlockHitResult hit = mc.level.clip(new ClipContext(eyes, end, ClipContext.Block.OUTLINE, ClipContext.Fluid.NONE, mc.player));
		return hit.getType() == HitResult.Type.BLOCK ? hit : null;
	}

	private int charge(BlockPos anchor) {
		return mc.level.getBlockState(anchor).getValue(RespawnAnchorBlock.CHARGE);
	}

	/** What an anchor going off at {@code anchor} does to {@code player} (the anchor itself is gone by then). */
	private static float blast(Player player, BlockPos anchor) {
		return DamageCalculator.explosionDamage(player, player.getBoundingBox(), Vec3.atCenterOf(anchor), ANCHOR_POWER, false, false, null, anchor);
	}

	/** Anchors set off since it was turned on. */
	public int bombs() {
		return bombs;
	}
}
