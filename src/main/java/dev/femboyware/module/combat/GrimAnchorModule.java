package dev.femboyware.module.combat;

import dev.femboyware.arch.BlockInteractionController;
import dev.femboyware.arch.InventoryUtils;
import dev.femboyware.arch.Rotation;
import dev.femboyware.arch.RotationRaycast;
import dev.femboyware.arch.RotationUtils;
import dev.femboyware.arch.AnchorDamage;
import dev.femboyware.arch.TargetFinder;
import dev.femboyware.event.PacketEvent;
import dev.femboyware.module.Category;
import dev.femboyware.module.Module;
import dev.femboyware.setting.EnumSetting;
import dev.femboyware.setting.NumberSetting;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.function.Predicate;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.protocol.game.ServerboundClientTickEndPacket;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.attribute.EnvironmentAttributes;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ClipContext.Fluid;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.RespawnAnchorBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult.Type;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;

/**
 * Arch client's AnchorAura (by FamilyFunction, used with permission), as written, on femboyware's
 * rotation manager. Picks the weakest (or closest) player in reach, uses an anchor already by them
 * (charged first), otherwise places one by them, charges it with glowstone and sets it off from the
 * explode slot.
 *
 * <p>What's left out, all of it things femboyware doesn't have: yielding to Arch's CrystalAura,
 * Arch's SafeAnchor module (taken as off), and reporting the target to Arch's target HUD.
 */
public class GrimAnchorModule extends Module {
	public enum Targeting { HEALTH, DISTANCE }

	public enum Raycast { NORMAL, TARGET }

	private static final double NEXT_TO_ENEMY = 2.0;
	private static final double PLAYER_MARGIN = 0.3;
	private static final int PREDICT_TICKS = 3;
	private static final double ANCHOR_SEARCH = 3.0;
	private static final float MIN_BLAST = 1.0F;
	private final NumberSetting explodeSlot = add(new NumberSetting("Explode slot", "Hotbar slot used to detonate", 1, 1, 9, 1));
	private final NumberSetting explodeDelay = add(new NumberSetting("Explode delay", "Ticks to wait before detonating a charged anchor", 1, 0, 20, 1));
	private final EnumSetting<Targeting> targeting = add(new EnumSetting<>("Target", "Health picks the weakest player in range, Distance the closest", Targeting.HEALTH));
	private final EnumSetting<Raycast> raycast = add(new EnumSetting<>("Raycast", "Normal traces line of sight, Target pins one block", Raycast.NORMAL));
	private final dev.femboyware.setting.BoolSetting render = add(new dev.femboyware.setting.BoolSetting("Render", "Show the anchor it's placing, charging or setting off", true));
	private final dev.femboyware.setting.ColorSetting placeColor = add(new dev.femboyware.setting.ColorSetting("Place color", "Box on an anchor being placed", 0xFF8A5CFF)).visibleWhen(render::get);
	private final dev.femboyware.setting.ColorSetting chargeColor = add(new dev.femboyware.setting.ColorSetting("Charge color", "Box on an anchor being charged", 0xFFFFC23A)).visibleWhen(render::get);
	private final dev.femboyware.setting.ColorSetting explodeColor = add(new dev.femboyware.setting.ColorSetting("Explode color", "Box on an anchor being set off", 0xFFFF3A4A)).visibleWhen(render::get);
	private final dev.femboyware.setting.BoolSetting damageText = add(new dev.femboyware.setting.BoolSetting("Damage text", "The blast's damage to the enemy (after armour)", true)).visibleWhen(render::get);
	private final BlockInteractionController<Target> interaction = new BlockInteractionController<Target>(this, this::isEnabled, this::add, true) {
		@Override
		protected Target findTarget(Minecraft client) {
			return GrimAnchorModule.this.findTarget(client);
		}

		@Override
		protected boolean validTarget(Minecraft client, Target target) {
			return GrimAnchorModule.this.validTarget(client, target);
		}

		@Override
		protected boolean matches(Target target, BlockHitResult hit) {
			return GrimAnchorModule.matches(target, hit);
		}

		@Override
		protected BlockHitResult traceTarget(Minecraft client, Target target, Rotation rotation) {
			return RotationRaycast.blocks(rotation, client.player.blockInteractionRange(), Fluid.NONE, GrimAnchorModule.this.only(target.hit().getBlockPos()));
		}

		@Override
		protected int rotationPriority() {
			return 4;
		}

		@Override
		protected boolean keepAimingBetweenInteractions() {
			return true;
		}
	};
	private BlockPos detonating;
	private Player planEnemy;
	private BlockPos shownPos;
	private int shownStage;
	private float shownDamage;
	private long shownTime;
	private BlockPos charged;
	private int chargedAt;

	public GrimAnchorModule() {
		super("GrimAnchor", "Anchors close to players (Arch's AnchorAura)", Category.ATTACK);
	}

	public BlockPos detonating() {
		return this.isEnabled() ? this.detonating : null;
	}

	private boolean throughWalls() {
		return this.raycast.is(Raycast.TARGET);
	}

	private Target findTarget(Minecraft client) {
		return this.plan(client);
	}

	/** Arch's plan, plus noting what it picked for the render. */
	private Target plan(Minecraft client) {
		Target target = this.planArch(client);
		if (target != null && this.planEnemy != null) {
			this.shownPos = target.position();
			this.shownStage = target.placing() ? 0 : target.item() == Items.GLOWSTONE ? 1 : 2;
			this.shownDamage = dev.femboyware.util.DamageCalculator.explosionDamage(this.planEnemy, this.planEnemy.getBoundingBox(), Vec3.atCenterOf(target.position()), 5.0F, false, false, null, target.position());
			this.shownTime = System.currentTimeMillis();
		}
		return target;
	}

	private Target planArch(Minecraft client) {
		LocalPlayer player = client.player;
		this.detonating = null;
		Player enemy = this.planEnemy = pickEnemy(client, this.throughWalls(), this.targeting.is(Targeting.HEALTH));
		if (enemy == null) {
			return null;
		} else if (client.level.environmentAttributes().getValue(EnvironmentAttributes.RESPAWN_ANCHOR_WORKS, enemy.blockPosition())) {
			return null;
		} else {
			for (BlockPos anchor : nearbyAnchors(client, enemy)) {
				BlockHitResult hit = blockHit(client, anchor, this.only(anchor) != null);
				if (hit != null) {
					return this.anchorTarget(client, enemy, anchor, hit);
				}
			}
			if (InventoryUtils.findHotbar(player.getInventory(), Items.RESPAWN_ANCHOR) < 0) {
				return null;
			} else {
				for (BlockPos spot : spots(enemy)) {
					Target target = this.placement(client, spot);
					if (target != null) {
						return target;
					}
				}
				return null;
			}
		}
	}

	private Target anchorTarget(Minecraft client, Player enemy, BlockPos anchor, BlockHitResult hit) {
		LocalPlayer player = client.player;
		int charge = client.level.getBlockState(anchor).getValue(RespawnAnchorBlock.CHARGE);
		if (charge == 0) {
			this.charged = null;
			if (InventoryUtils.findHotbar(player.getInventory(), Items.GLOWSTONE) < 0) {
				return null;
			} else {
				return new Target(anchor, hit, hit.getLocation(), Items.GLOWSTONE, false);
			}
		} else {
			if (!anchor.equals(this.charged)) {
				this.charged = anchor;
				this.chargedAt = player.tickCount;
			}
			Item item = player.getInventory().getItem(this.explodeSlot.getInt() - 1).getItem();
			if (item != Items.GLOWSTONE && (!player.getOffhandItem().is(Items.GLOWSTONE) || charge >= 4)) {
				this.detonating = anchor;
				return player.tickCount - this.chargedAt < this.explodeDelay.getInt() ? null : new Target(anchor, hit, hit.getLocation(), item, false, this.explodeSlot.getInt() - 1);
			} else {
				return null;
			}
		}
	}

	static Player pickEnemy(Minecraft client, boolean throughWalls, boolean lowestHealth) {
		if (!lowestHealth) {
			return closestEnemy(client, throughWalls);
		} else {
			double reach = client.player.blockInteractionRange() + NEXT_TO_ENEMY;
			double limit = reach * reach;
			Predicate<Player> inReach = (player) -> client.player.distanceToSqr(player) <= limit;
			List<Player> candidates = TargetFinder.sorted(client, throughWalls, inReach, client.player::distanceToSqr);
			Player best = null;
			float bestHealth = Float.MAX_VALUE;
			for (Player candidate : candidates) {
				float health = candidate.getHealth() + candidate.getAbsorptionAmount();
				if (health < bestHealth - 0.01F) {
					best = candidate;
					bestHealth = health;
				}
			}
			return best;
		}
	}

	static Player closestEnemy(Minecraft client, boolean throughWalls) {
		double reach = client.player.blockInteractionRange() + NEXT_TO_ENEMY;
		double limit = reach * reach;
		Predicate<Player> inReach = (player) -> client.player.distanceToSqr(player) <= limit;
		return TargetFinder.nearest(client, throughWalls, inReach, client.player::distanceToSqr);
	}

	private static List<BlockPos> spots(Player enemy) {
		AABB box = enemy.getBoundingBox();
		AABB area = occupied(enemy);
		Vec3 center = box.getCenter();
		ArrayList<BlockPos> spots = new ArrayList<>();
		BlockPos minimum = BlockPos.containing(area.minX - 1.0, area.minY - 1.0, area.minZ - 1.0);
		BlockPos maximum = BlockPos.containing(area.maxX + 1.0, area.maxY + 1.0, area.maxZ + 1.0);
		for (BlockPos pos : BlockPos.betweenClosed(minimum, maximum)) {
			if (!(new AABB(pos)).intersects(box)) {
				spots.add(pos.immutable());
			}
		}
		spots.sort(Comparator.comparingDouble((posx) -> Vec3.atCenterOf(posx).distanceToSqr(center)));
		return spots;
	}

	private static List<BlockPos> nearbyAnchors(Minecraft client, Player enemy) {
		AABB box = enemy.getBoundingBox();
		Vec3 center = box.getCenter();
		AABB area = box.inflate(ANCHOR_SEARCH);
		ArrayList<BlockPos> anchors = new ArrayList<>();
		for (BlockPos pos : BlockPos.betweenClosed(BlockPos.containing(area.minX, area.minY, area.minZ), BlockPos.containing(area.maxX, area.maxY, area.maxZ))) {
			if (client.level.getBlockState(pos).is(Blocks.RESPAWN_ANCHOR) && AnchorDamage.blastDamage(enemy, pos, null) > MIN_BLAST) {
				anchors.add(pos.immutable());
			}
		}
		anchors.sort(Comparator.comparing((BlockPos posx) -> client.level.getBlockState(posx).getValue(RespawnAnchorBlock.CHARGE) == 0).thenComparingDouble((posx) -> Vec3.atCenterOf(posx).distanceToSqr(center)));
		return anchors;
	}

	private static AABB occupied(Player player) {
		Vec3 motion = player.position().subtract(player.xo, player.yo, player.zo);
		return player.getBoundingBox().expandTowards(motion.scale(PREDICT_TICKS)).inflate(PLAYER_MARGIN);
	}

	private BlockPos only(BlockPos pos) {
		return this.throughWalls() ? pos : null;
	}

	static boolean clearOfPlayers(Minecraft client, BlockPos spot) {
		AABB block = new AABB(spot);
		for (AbstractClientPlayer player : client.level.players()) {
			if (player != client.player && !player.isSpectator() && block.intersects(occupied(player))) {
				return false;
			}
		}
		return true;
	}

	static BlockHitResult blockHit(Minecraft client, BlockPos anchor, boolean enemy) {
		Vec3 eyes = client.player.getEyePosition();
		BlockHitResult best = null;
		double bestDistance = Double.POSITIVE_INFINITY;
		for (Direction direction : Direction.values()) {
			Vec3 aim = Vec3.atCenterOf(anchor).add(direction.getStepX() * 0.5, direction.getStepY() * 0.5, direction.getStepZ() * 0.5);
			BlockHitResult hit = RotationRaycast.blocks(RotationUtils.lookAt(eyes, aim), client.player.blockInteractionRange(), Fluid.NONE, enemy ? anchor : null);
			if (hit != null && hit.getType() == Type.BLOCK && hit.getBlockPos().equals(anchor)) {
				double distance = eyes.distanceToSqr(hit.getLocation());
				if (distance < bestDistance) {
					best = hit;
					bestDistance = distance;
				}
			}
		}
		return best;
	}

	private Target placement(Minecraft client, BlockPos spot) {
		BlockHitResult hit = placementHit(client, spot, Blocks.RESPAWN_ANCHOR.defaultBlockState(), this.only(spot) != null);
		return hit == null ? null : new Target(spot, hit, hit.getLocation(), Items.RESPAWN_ANCHOR, true);
	}

	static BlockHitResult placementHit(Minecraft client, BlockPos spot, BlockState placed, boolean enemy) {
		ClientLevel level = client.level;
		if (level.getBlockState(spot).canBeReplaced() && clearOfPlayers(client, spot) && level.isUnobstructed(placed, spot, CollisionContext.empty())) {
			Vec3 eyes = client.player.getEyePosition();
			for (Direction direction : Direction.values()) {
				BlockPos support = spot.relative(direction);
				BlockState state = level.getBlockState(support);
				if (!state.canBeReplaced() && !state.getShape(level, support).isEmpty() && !usable(state)) {
					Vec3 aim = Vec3.atCenterOf(spot).add(direction.getStepX() * 0.5, direction.getStepY() * 0.5, direction.getStepZ() * 0.5);
					BlockHitResult hit = RotationRaycast.blocks(RotationUtils.lookAt(eyes, aim), client.player.blockInteractionRange(), Fluid.NONE, enemy ? support : null);
					if (hit != null && hit.getType() == Type.BLOCK && hit.getBlockPos().equals(support) && hit.getBlockPos().relative(hit.getDirection()).equals(spot)) {
						return hit;
					}
				}
			}
			return null;
		} else {
			return null;
		}
	}

	/** Arch's SafeAnchorModule.usable: blocks a right click would use instead of placing against. */
	static boolean usable(BlockState state) {
		return state.getBlock() instanceof RespawnAnchorBlock || state.is(BlockTags.DOORS) || state.is(BlockTags.TRAPDOORS) || state.is(BlockTags.BUTTONS) || state.is(BlockTags.FENCE_GATES) || state.is(BlockTags.BEDS) || state.is(BlockTags.SHULKER_BOXES) || state.is(Blocks.CHEST) || state.is(Blocks.TRAPPED_CHEST) || state.is(Blocks.ENDER_CHEST) || state.is(Blocks.BARREL) || state.is(Blocks.CRAFTING_TABLE) || state.is(Blocks.FURNACE) || state.is(Blocks.LEVER) || state.is(Blocks.ANVIL) || state.is(Blocks.ENCHANTING_TABLE) || state.is(Blocks.NOTE_BLOCK) || state.is(Blocks.LECTERN);
	}

	private boolean validTarget(Minecraft client, Target target) {
		BlockState state = client.level.getBlockState(target.position());
		if (target.placing()) {
			if (!state.canBeReplaced() || !clearOfPlayers(client, target.position())) {
				return false;
			}
		} else if (!state.is(Blocks.RESPAWN_ANCHOR)) {
			return false;
		}
		Vec3 eyes = client.player.getEyePosition();
		return matches(target, RotationRaycast.blocks(RotationUtils.lookAt(eyes, target.aim()), client.player.blockInteractionRange(), Fluid.NONE, this.only(target.hit().getBlockPos())));
	}

	private static boolean matches(Target target, BlockHitResult hit) {
		if (hit != null && hit.getType() == Type.BLOCK && hit.getBlockPos().equals(target.hit().getBlockPos())) {
			return !target.placing() || hit.getDirection() == target.hit().getDirection();
		} else {
			return false;
		}
	}

	/** Arch runs onTick and then onInputTick at the start of the tick; so does this, in that order. */
	@Override
	public void onTick() {
		Minecraft client = mc;
		if (client.player != null && client.level != null) {
			this.interaction.tickSwap(client);
			this.interaction.tick(client);
			this.interaction.tickInput(client);
		}
	}

	public boolean allowManualUse(Minecraft client) {
		return this.interaction.allowManualUse(client);
	}

	/** Arch's tick boundary: the tick-end packet going out. */
	@Override
	public void onPacketSend(PacketEvent event) {
		if (event.getPacket() instanceof ServerboundClientTickEndPacket) this.interaction.afterTickBoundary();
	}

	@Override
	protected void onDisable() {
		this.interaction.disable();
		this.detonating = null;
		this.charged = null;
		this.shownPos = null;
		this.planEnemy = null;
	}

	@Override
	public void onRender3D(dev.femboyware.event.Render3DEvent event) {
		if (!this.render.get() || this.shownPos == null) return;
		long age = System.currentTimeMillis() - this.shownTime;
		if (age > 1000) {
			this.shownPos = null;
			return;
		}
		float fade = 1.0F - Math.max(0.0F, (age - 400) / 600.0F);
		dev.femboyware.setting.ColorSetting color = this.shownStage == 0 ? this.placeColor : this.shownStage == 1 ? this.chargeColor : this.explodeColor;
		dev.femboyware.util.RenderUtil.drawBox(event, new AABB(this.shownPos), color.withAlpha((int) (80 * fade)), color.withAlpha((int) (255 * fade)), 2.0F);
		if (this.damageText.get() && fade > 0.05F) {
			String stage = this.shownStage == 0 ? "Place" : this.shownStage == 1 ? "Charge" : "Boom";
			dev.femboyware.util.RenderUtil.drawText(event, stage + String.format(" %.1f", this.shownDamage), Vec3.atCenterOf(this.shownPos), 0xFFFFFFFF, 0.4F);
		}
	}

	private record Target(BlockPos position, BlockHitResult hit, Vec3 aim, Item item, boolean placing, int slot) implements BlockInteractionController.BlockTarget {
		Target(BlockPos position, BlockHitResult hit, Vec3 aim, Item item, boolean placing) {
			this(position, hit, aim, item, placing, -1);
		}
	}
}
