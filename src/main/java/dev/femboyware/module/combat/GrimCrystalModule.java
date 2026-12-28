package dev.femboyware.module.combat;

import dev.femboyware.arch.AnchorDamage;
import dev.femboyware.arch.AttackUtils;
import dev.femboyware.arch.BlockInteractionController;
import dev.femboyware.arch.Gameplay;
import dev.femboyware.arch.InventoryUtils;
import dev.femboyware.arch.Rotation;
import dev.femboyware.arch.RotationRaycast;
import dev.femboyware.arch.RotationUtils;
import dev.femboyware.arch.SlotSelection;
import dev.femboyware.arch.TargetFinder;
import dev.femboyware.event.PacketEvent;
import dev.femboyware.event.Render3DEvent;
import dev.femboyware.module.Category;
import dev.femboyware.module.Module;
import dev.femboyware.setting.BoolSetting;
import dev.femboyware.setting.ColorSetting;
import dev.femboyware.setting.EnumSetting;
import dev.femboyware.setting.NumberSetting;
import dev.femboyware.util.DamageCalculator;
import dev.femboyware.util.RenderUtil;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.tags.ItemTags;
import net.minecraft.util.Mth;
import net.minecraft.network.protocol.game.ServerboundClientTickEndPacket;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.boss.enderdragon.EndCrystal;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ClipContext.Fluid;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.HitResult.Type;
import net.minecraft.world.phys.Vec3;

/**
 * Started as Arch client's AutoCrystal (by FamilyFunction, used with permission): a crystal under
 * your crosshair gets hit, obsidian or bedrock under it gets a crystal, switching to crystals (offhand
 * first) with a wait after the switch.
 *
 * <p>On top of that, every crystal it places or breaks has to hurt an enemy (Min damage, after armour)
 * and hurt them more than you, and never kill or pop you. Auto turns to the best spot by itself through
 * Arch's block interaction controller (the aiming GrimAnchor uses), and Obby places obsidian wherever a
 * crystal would be worth it and there's no base, like beside a player flying or standing above you.
 */
public class GrimCrystalModule extends Module {
	public enum Raycast { NORMAL, TARGET }

	/** How far from an enemy a crystal can be and still be worth looking at. */
	private static final double NEAR_ENEMY = 6.0;
	private static final double ENEMY_RANGE = 16.0;
	/** A new obsidian spot has to beat the best existing base by this much to be worth placing. */
	private static final float OBBY_MARGIN = 2.0F;

	private final NumberSetting switchDelay = add(new NumberSetting("Switch delay", "Ticks to wait after switching hotbar slots", 1, 0, 20, 1));
	private final NumberSetting placeDelay = add(new NumberSetting("Place delay", "Ticks between placements", 1, 1, 20, 1));
	private final NumberSetting breakDelay = add(new NumberSetting("Break delay", "Ticks between breaks", 1, 1, 20, 1));
	private final NumberSetting minDamage = add(new NumberSetting("Min damage", "Least damage (after armour) a crystal has to do to an enemy; it always has to do more to them than to you", 4, 0, 20, 0.5));
	private final NumberSetting maxSelf = add(new NumberSetting("Max self damage", "Most damage (after armour) a crystal can do to you", 8, 0, 36, 0.5));
	private final BoolSetting antiSuicide = add(new BoolSetting("Anti suicide", "Never place or break a crystal that would kill or pop you", true));
	private final BoolSetting auto = add(new BoolSetting("Auto", "Turn to the best crystal spot and crystals worth breaking by itself; off works only off your crosshair", true));
	private final BoolSetting obby = add(new BoolSetting("Auto obby", "Place obsidian where a crystal would hurt an enemy more than you and there's no base, like beside a player above you", true));
	private final EnumSetting<Raycast> raycast = add(new EnumSetting<>("Raycast", "Normal traces line of sight, Target pins one block", Raycast.NORMAL));
	private final BoolSetting dtap = add(new BoolSetting("DTap", "When you and your enemy both stand on flat ground (at least 4x4, nothing to crystal off), sword-hit them first, then place obsidian and a crystal by them while the hit knocks them back, and blow it up as their hit cooldown ends", true));
	private final BoolSetting dtapHold = add(new BoolSetting("DTap cooldown", "Hold the crystal break until their damage cooldown from the sword hit is over (10 ticks), so the blast does its full damage instead of only what it beats the sword hit by", true)).visibleWhen(dtap::get);
	private final NumberSetting dtapWindow = add(new NumberSetting("DTap window", "Ticks after the sword hit to obsidian and crystal them before hitting again", 20, 10, 60, 1)).visibleWhen(dtap::get);
	private final BoolSetting render = add(new BoolSetting("Render", "Show where it's crystalling and placing obsidian", true));
	private final ColorSetting crystalColor = add(new ColorSetting("Crystal color", "Box on the crystal spot", 0xFFFF77C8)).visibleWhen(render::get);
	private final ColorSetting obbyColor = add(new ColorSetting("Obby color", "Box on the obsidian spot", 0xFF8A5CFF)).visibleWhen(render::get);
	private final BoolSetting damageText = add(new BoolSetting("Damage text", "Damage to the enemy, and to you in brackets", true)).visibleWhen(render::get);
	private final BlockInteractionController<Spot> interaction = new BlockInteractionController<Spot>(this, () -> this.isEnabled() && (this.auto.get() || this.obby.get()),
		setting -> {
			// GrimCrystal has its own Place and Switch delay; only the rotation settings are shown
			if (!setting.getName().equals("Place delay") && !setting.getName().equals("Switch delay")) this.add(setting);
		}, true) {
		@Override
		protected Spot findTarget(Minecraft client) {
			return GrimCrystalModule.this.plan(client);
		}

		@Override
		protected boolean validTarget(Minecraft client, Spot target) {
			return GrimCrystalModule.this.validTarget(client, target);
		}

		@Override
		protected boolean matches(Spot target, BlockHitResult hit) {
			return GrimCrystalModule.matches(target, hit);
		}

		@Override
		protected BlockHitResult traceTarget(Minecraft client, Spot target, Rotation rotation) {
			return RotationRaycast.blocks(rotation, client.player.blockInteractionRange(), Fluid.NONE, GrimCrystalModule.this.only(target.hit().getBlockPos()));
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
	private long ticks;
	private long switchTick;
	private long nextPlace;
	private long nextBreak;
	private int selectedSlot = -1;
	/** The plan worked out this tick, so the controller's two asks don't search twice. */
	private int plannedTick = -1;
	private Spot planned;
	private List<Player> enemies = List.of();
	private int enemiesTick = -1;
	/** What's drawn: the spot, whether it's obsidian, the damage, and when it was last current. */
	private BlockPos shownPos;
	private boolean shownObby;
	private float shownDamage, shownSelf;
	private long shownTime;
	/** The tick of the last DTap sword hit. */
	private long dtapHit = -1000L;
	private static final int DTAP_COOLDOWN = 10;
	private static final int DTAP_IDLE = 0, DTAP_HIT = 1, DTAP_WAIT = 2;

	public GrimCrystalModule() {
		super("GrimCrystal", "Places and breaks crystals that hurt enemies more than you (from Arch's AutoCrystal)", Category.ATTACK);
	}

	@Override
	protected void onEnable() {
		this.ticks = 0L;
		this.switchTick = 0L;
		this.nextPlace = 0L;
		this.nextBreak = 0L;
		this.selectedSlot = -1;
		this.plannedTick = -1;
		this.enemiesTick = -1;
		this.shownPos = null;
		this.dtapHit = -1000L;
	}

	@Override
	protected void onDisable() {
		this.interaction.disable();
		this.planned = null;
		this.shownPos = null;
	}

	@Override
	public void onTick() {
		Minecraft client = mc;
		LocalPlayer player = client.player;
		if (player == null || client.level == null) return;
		this.interaction.setDefaultDelays(this.placeDelay.getInt(), this.switchDelay.getInt());
		this.interaction.tickSwap(client);
		++this.ticks;
		// DTap: the sword hit goes first; while it's lining up nothing else happens
		int dtapState = this.dtap.get() ? this.dtapTick(client) : DTAP_IDLE;
		if (dtapState != DTAP_IDLE) return;
		boolean acted = this.crosshair(client);
		if (!acted && this.auto.get()) acted = this.autoBreak(client);
		this.interaction.tick(client);
		if (!acted) this.interaction.tickInput(client);
	}

	/** Arch's onInputTick, with the damage check: at the start of the tick, before the game handles clicks. */
	private boolean crosshair(Minecraft client) {
		LocalPlayer player = client.player;
		if (Gameplay.canAct(client) && client.gameMode != null && !player.isUsingItem() && !SlotSelection.isOwned()) {
			int currentSlot = player.getInventory().getSelectedSlot();
			if (this.selectedSlot != currentSlot) {
				this.switchTick = this.selectedSlot < 0 ? this.ticks - (long) this.switchDelay.getInt() : this.ticks;
				this.selectedSlot = currentSlot;
			}
			HitResult inputHit = this.raycast.is(Raycast.TARGET) ? targetHit(client) : client.hitResult;
			if (inputHit instanceof EntityHitResult hit) {
				Entity entity = hit.getEntity();
				if (entity instanceof EndCrystal crystal) {
					if (this.ticks >= this.nextBreak && crystal.isAlive() && AttackUtils.isInRange(player, hit) && this.worth(client, crystal.position(), null) != null) {
						return this.breakCrystal(client, crystal);
					}
					return false;
				}
			}
			if (inputHit instanceof BlockHitResult hit) {
				if (hit.getType() == Type.BLOCK && player.isWithinBlockInteractionRange(hit.getBlockPos(), 0.0) && isBase(client.level.getBlockState(hit.getBlockPos()))) {
					if (this.ticks < this.nextPlace || !canPlaceCrystal(client, hit.getBlockPos())) return false;
					float[] score = this.worth(client, crystalAt(hit.getBlockPos()), null);
					if (score == null) return false;
					InteractionHand hand = this.prepareItem(client, Items.END_CRYSTAL);
					if (hand != null) {
						client.gameMode.useItemOn(client.player, hand, hit);
						this.nextPlace = this.ticks + (long) this.placeDelay.getInt();
						this.show(hit.getBlockPos(), false, score);
						return true;
					}
				}
			}
		}
		return false;
	}

	private boolean breakCrystal(Minecraft client, EndCrystal crystal) {
		LocalPlayer player = client.player;
		ItemStack stack = player.getMainHandItem();
		if (this.holdBreak()) return false;
		if (player.isHandsBusy() || !stack.isItemEnabled(client.level.enabledFeatures()) || player.cannotAttackWithItem(stack, 0)) return false;
		if (AttackUtils.attack(client, crystal)) {
			this.nextBreak = this.ticks + (long) this.breakDelay.getInt();
			return true;
		}
		return false;
	}

	/** Auto: turns to the crystal most worth breaking in reach, and hits it once the server's rotation is on it. */
	private boolean autoBreak(Minecraft client) {
		LocalPlayer player = client.player;
		if (!BlockInteractionController.active(client) || !Gameplay.canAct(client) || this.holdBreak()) return false;
		double range = player.entityInteractionRange();
		Vec3 eyes = player.getEyePosition();
		EndCrystal best = null;
		float bestDamage = Float.NEGATIVE_INFINITY;
		for (EndCrystal crystal : client.level.getEntitiesOfClass(EndCrystal.class, player.getBoundingBox().inflate(range + 1))) {
			if (!crystal.isAlive() || eyes.distanceToSqr(RotationUtils.nearestPoint(eyes, crystal.getBoundingBox())) > range * range) continue;
			if (!this.throughWalls() && !player.hasLineOfSight(crystal)) continue;
			float[] score = this.worth(client, crystal.position(), null);
			if (score != null && score[2] > bestDamage) {
				best = crystal;
				bestDamage = score[2];
			}
		}
		if (best == null) return false;
		EndCrystal target = best;
		this.interaction.rotations().request(client, RotationUtils.lookAt(eyes, target.getBoundingBox().getCenter()), 5);
		if (this.ticks < this.nextBreak) return false;
		EntityHitResult hit = RotationRaycast.entities(this.interaction.rotations().current(client), range, entity -> entity == target);
		if (hit == null || !AttackUtils.isInRange(player, hit)) return false;
		return this.breakCrystal(client, target);
	}

	// ---------------------------------------------------------------- DTap

	/**
	 * Sword-hits the nearest enemy when you're both on flat ground and the last DTap is over. Turns to
	 * them and switches to the sword first (WAIT while that's going on), then hits (HIT). IDLE when
	 * there's nothing to DTap, so the normal crystalling runs; after a hit it's IDLE for DTap window
	 * ticks, and the normal plan obsidians and crystals them.
	 */
	private int dtapTick(Minecraft client) {
		LocalPlayer player = client.player;
		if (this.ticks - this.dtapHit <= this.dtapWindow.getInt()) return DTAP_IDLE;
		if (!Gameplay.canAct(client) || client.gameMode == null || player.isUsingItem()) return DTAP_IDLE;
		// Another module holding the hotbar: leave it be. Our own placer holds it whenever it has a spot
		// lined up (nearly always with an enemy close), so that one is taken back below for the hit.
		boolean ours = SlotSelection.owns(this, player.getInventory());
		if (SlotSelection.isOwned() && !ours) return DTAP_IDLE;
		List<Player> enemies = this.enemies(client);
		if (enemies.isEmpty() || InventoryUtils.findHotbar(player.getInventory(), Items.END_CRYSTAL) < 0) return DTAP_IDLE;
		Player target = enemies.get(0);
		if (Math.abs(player.getY() - target.getY()) > 0.6 || !flatAround(client, player) || !flatAround(client, target)) return DTAP_IDLE;
		double reach = player.entityInteractionRange();
		Vec3 eyes = player.getEyePosition();
		if (eyes.distanceToSqr(RotationUtils.nearestPoint(eyes, target.getBoundingBox())) > reach * reach) return DTAP_IDLE;
		int sword = InventoryUtils.findHotbar(player.getInventory(), stack -> stack.is(ItemTags.SWORDS));
		if (sword < 0) return DTAP_IDLE;

		// Stop the placer (it gives the hotbar back), then turn to them with the sword out
		if (ours) this.interaction.disable();
		this.interaction.rotations().request(client, RotationUtils.lookAt(eyes, AttackUtils.aimPoint(target, eyes, false, 0.1)), 5);
		if (player.getInventory().getSelectedSlot() != sword) {
			player.getInventory().setSelectedSlot(sword);
			SlotSelection.syncCarriedItem(client);
			this.selectedSlot = sword;
			this.switchTick = this.ticks;
			return DTAP_WAIT;
		}
		if (this.ticks - this.switchTick < this.switchDelay.getInt() || player.getAttackStrengthScale(0.5F) < 0.9F) return DTAP_WAIT;
		EntityHitResult hit = RotationRaycast.entities(this.interaction.rotations().current(client), reach, entity -> entity == target);
		if (hit == null || !AttackUtils.isInRange(player, hit) || !AttackUtils.attack(client, target)) return DTAP_WAIT;
		this.dtapHit = this.ticks;
		return DTAP_HIT;
	}

	/** While their damage cooldown from the DTap hit runs, a crystal would only do what it beats the hit by. */
	private boolean holdBreak() {
		return this.dtap.get() && this.dtapHold.get() && this.ticks - this.dtapHit < DTAP_COOLDOWN;
	}

	/**
	 * Whether {@code p} stands on flat ground: the 4x4 round them solid underneath with room to stand
	 * (obsidian or bedrock at their feet counts as room, so a crystal base doesn't stop the next DTap).
	 */
	private static boolean flatAround(Minecraft client, Player p) {
		if (!p.onGround()) return false;
		int x0 = Mth.floor(p.getX() + 0.5) - 2, z0 = Mth.floor(p.getZ() + 0.5) - 2, y = p.blockPosition().getY();
		for (int dx = 0; dx < 4; dx++) {
			for (int dz = 0; dz < 4; dz++) {
				BlockPos ground = new BlockPos(x0 + dx, y - 1, z0 + dz);
				if (!client.level.getBlockState(ground).isFaceSturdy(client.level, ground, Direction.UP)) return false;
				for (int dy = 0; dy < 2; dy++) {
					BlockPos at = ground.above(dy + 1);
					BlockState state = client.level.getBlockState(at);
					if (!state.getCollisionShape(client.level, at).isEmpty() && !(dy == 0 && isBase(state))) return false;
				}
			}
		}
		return true;
	}

	/**
	 * Where a crystal would do the most to an enemy: on a base already there, or (Obby) on obsidian
	 * placed for it, or the block under that first if it'd be floating.
	 */
	private Spot plan(Minecraft client) {
		LocalPlayer player = client.player;
		if (player.tickCount == this.plannedTick) return this.planned;
		this.plannedTick = player.tickCount;
		this.planned = null;
		if (this.enemies(client).isEmpty() || InventoryUtils.findHotbar(player.getInventory(), Items.END_CRYSTAL) < 0) return null;
		boolean obsidian = this.obby.get() && InventoryUtils.findHotbar(player.getInventory(), Items.OBSIDIAN) >= 0;
		double reach = player.blockInteractionRange();
		Vec3 eyes = player.getEyePosition();
		int r = (int) Math.ceil(reach);
		BlockPos feet = BlockPos.containing(eyes);
		Spot bestBase = null, bestObby = null;
		float[] baseScore = null, obbyScore = null;
		for (BlockPos mutable : dev.femboyware.util.BlockUtil.near(feet.offset(-r, -r, -r), feet.offset(r, r, r), this.enemies.stream().map(Player::position).toList(), NEAR_ENEMY + 2)) {
			if (eyes.distanceToSqr(Vec3.atCenterOf(mutable)) > (reach + 0.5) * (reach + 0.5)) continue;
			Vec3 crystal = crystalAt(mutable);
			if (!this.nearEnemy(crystal)) continue;
			BlockState state = client.level.getBlockState(mutable);
			if (isBase(state)) {
				if (!this.auto.get() || !canPlaceCrystal(client, mutable)) continue;
				float[] score = this.worth(client, crystal, null);
				if (score == null || baseScore != null && score[2] <= baseScore[2]) continue;
				BlockPos pos = mutable.immutable();
				BlockHitResult hit = GrimAnchorModule.blockHit(client, pos, this.only(pos) != null);
				if (hit == null) continue;
				bestBase = new Spot(pos, hit, hit.getLocation(), Items.END_CRYSTAL, false);
				baseScore = score;
			} else if (obsidian && state.canBeReplaced() && roomForCrystal(client, mutable)) {
				BlockPos pos = mutable.immutable();
				float[] score = this.worth(client, crystal, pos);
				if (score == null || obbyScore != null && score[2] <= obbyScore[2]) continue;
				Spot spot = this.obsidianAt(client, pos);
				// Nothing to place it against: put one under it first
				if (spot == null && client.level.getBlockState(pos.below()).canBeReplaced()) spot = this.obsidianAt(client, pos.below());
				if (spot == null) continue;
				bestObby = spot;
				obbyScore = score;
			}
		}
		if (bestBase != null && (bestObby == null || obbyScore[2] < baseScore[2] + OBBY_MARGIN)) {
			this.planned = bestBase;
			this.show(bestBase.position(), false, baseScore);
		} else if (bestObby != null) {
			this.planned = bestObby;
			this.show(bestObby.position(), true, obbyScore);
		}
		return this.planned;
	}

	private Spot obsidianAt(Minecraft client, BlockPos pos) {
		BlockHitResult hit = GrimAnchorModule.placementHit(client, pos, Blocks.OBSIDIAN.defaultBlockState(), this.only(pos) != null);
		return hit == null ? null : new Spot(pos, hit, hit.getLocation(), Items.OBSIDIAN, true);
	}

	private boolean nearEnemy(Vec3 crystal) {
		for (Player enemy : this.enemies) {
			if (enemy.position().distanceToSqr(crystal) <= NEAR_ENEMY * NEAR_ENEMY) return true;
		}
		return false;
	}

	/**
	 * Damage a crystal at {@code crystal} would do: {enemy, you}, or null when it isn't worth it (under
	 * Min damage to every enemy, no more to them than to you, or it'd kill or pop you).
	 * {@code assumedSolid} is obsidian not placed yet.
	 */
	private float[] worth(Minecraft client, Vec3 crystal, BlockPos assumedSolid) {
		LocalPlayer player = client.player;
		float self = AnchorDamage.harmless(player) ? 0.0F
			: DamageCalculator.explosionDamage(player, player.getBoundingBox(), crystal, DamageCalculator.CRYSTAL_POWER, false, false, assumedSolid);
		if (self > this.maxSelf.get()) return null;
		if (this.antiSuicide.get() && !AnchorDamage.harmless(player) && self >= player.getHealth() + player.getAbsorptionAmount() - 0.5F) return null;
		float best = -1.0F, bestScore = Float.NEGATIVE_INFINITY;
		for (Player enemy : this.enemies(client)) {
			if (enemy.position().distanceToSqr(crystal) > 144.0) continue;
			float damage = DamageCalculator.explosionDamage(enemy, enemy.getBoundingBox(), crystal, DamageCalculator.CRYSTAL_POWER, false, false, assumedSolid);
			if (damage < this.minDamage.get() || damage <= self) continue;
			// Anything that takes all their health is as good as more; past that, less to you is better
			float score = Math.min(damage, enemy.getHealth() + enemy.getAbsorptionAmount() + 1.0F) - self;
			if (score > bestScore) {
				best = damage;
				bestScore = score;
			}
		}
		return best < 0.0F ? null : new float[] {best, self, bestScore};
	}

	/** The enemies in range: worked out with the plan, or now when the crosshair needs them first. */
	private List<Player> enemies(Minecraft client) {
		if (client.player.tickCount != this.enemiesTick) {
			this.enemiesTick = client.player.tickCount;
			LocalPlayer player = client.player;
			this.enemies = TargetFinder.sorted(client, true, p -> !AnchorDamage.harmless(p) && player.distanceToSqr(p) <= ENEMY_RANGE * ENEMY_RANGE, player::distanceToSqr);
		}
		return this.enemies;
	}

	private boolean validTarget(Minecraft client, Spot target) {
		BlockState state = client.level.getBlockState(target.position());
		if (target.placing()) {
			if (!state.canBeReplaced() || !GrimAnchorModule.clearOfPlayers(client, target.position())) return false;
		} else if (!isBase(state) || !canPlaceCrystal(client, target.position())) {
			return false;
		}
		Vec3 eyes = client.player.getEyePosition();
		return matches(target, RotationRaycast.blocks(RotationUtils.lookAt(eyes, target.aim()), client.player.blockInteractionRange(), Fluid.NONE, this.only(target.hit().getBlockPos())));
	}

	private static boolean matches(Spot target, BlockHitResult hit) {
		if (hit != null && hit.getType() == Type.BLOCK && hit.getBlockPos().equals(target.hit().getBlockPos())) {
			return !target.placing() || hit.getDirection() == target.hit().getDirection();
		}
		return false;
	}

	private boolean throughWalls() {
		return this.raycast.is(Raycast.TARGET);
	}

	private BlockPos only(BlockPos pos) {
		return this.throughWalls() ? pos : null;
	}

	public static boolean isBase(BlockState state) {
		return state.is(Blocks.OBSIDIAN) || state.is(Blocks.BEDROCK);
	}

	private static Vec3 crystalAt(BlockPos base) {
		return Vec3.atBottomCenterOf(base.above());
	}

	private static HitResult targetHit(Minecraft client) {
		LocalPlayer player = client.player;
		Rotation rotation = RotationRaycast.interactionRotation(client, 1.0F);
		HitResult crystal = RotationRaycast.entities(rotation, player.entityInteractionRange(), (entity) -> entity instanceof EndCrystal && entity.isAlive());
		if (crystal != null) {
			return crystal;
		} else {
			BlockHitResult base = RotationRaycast.blocks(rotation, player.blockInteractionRange(), Fluid.NONE);
			return base != null && base.getType() == Type.BLOCK && isBase(client.level.getBlockState(base.getBlockPos())) ? base : client.hitResult;
		}
	}

	static boolean canPlaceCrystal(Minecraft client, BlockPos base) {
		return roomForCrystal(client, base);
	}

	/** Air above {@code base} and nothing standing in the two blocks a crystal there would take. */
	private static boolean roomForCrystal(Minecraft client, BlockPos base) {
		BlockPos above = base.above();
		if (!client.level.isEmptyBlock(above)) return false;
		AABB space = (new AABB(above)).expandTowards(0.0, 1.0, 0.0);
		return client.level.getEntities((Entity) null, space).isEmpty();
	}

	private InteractionHand prepareItem(Minecraft client, Item item) {
		LocalPlayer player = client.player;
		if (!player.getMainHandItem().is(item)) {
			if (player.getOffhandItem().is(item)) {
				return InteractionHand.OFF_HAND;
			}
			int slot = InventoryUtils.findHotbar(client.player.getInventory(), item);
			if (slot < 0) {
				return null;
			}
			player.getInventory().setSelectedSlot(slot);
			SlotSelection.syncCarriedItem(client);
			this.selectedSlot = slot;
			this.switchTick = this.ticks;
		}
		return this.ticks - this.switchTick >= (long) this.switchDelay.getInt() ? InteractionHand.MAIN_HAND : null;
	}

	public boolean allowManualUse(Minecraft client) {
		return this.interaction.allowManualUse(client);
	}

	@Override
	public void onPacketSend(PacketEvent event) {
		if (event.getPacket() instanceof ServerboundClientTickEndPacket) this.interaction.afterTickBoundary();
	}

	private void show(BlockPos pos, boolean obsidian, float[] score) {
		this.shownPos = pos;
		this.shownObby = obsidian;
		this.shownDamage = score[0];
		this.shownSelf = score[1];
		this.shownTime = System.currentTimeMillis();
	}

	@Override
	public void onRender3D(Render3DEvent event) {
		if (!this.render.get() || this.shownPos == null) return;
		long age = System.currentTimeMillis() - this.shownTime;
		if (age > 1000) {
			this.shownPos = null;
			return;
		}
		float fade = 1.0F - Math.max(0.0F, (age - 400) / 600.0F);
		ColorSetting color = this.shownObby ? this.obbyColor : this.crystalColor;
		RenderUtil.drawBox(event, new AABB(this.shownPos), color.withAlpha((int) (80 * fade)), color.withAlpha((int) (255 * fade)), 2.0F);
		if (this.damageText.get() && fade > 0.05F) {
			String text = (this.shownObby ? "Obby " : "") + String.format("%.1f (%.1f)", this.shownDamage, this.shownSelf);
			RenderUtil.drawText(event, text, Vec3.atCenterOf(this.shownPos), 0xFFFFFFFF, 0.4F);
		}
	}

	private record Spot(BlockPos position, BlockHitResult hit, Vec3 aim, Item item, boolean placing) implements BlockInteractionController.BlockTarget {
	}
}
