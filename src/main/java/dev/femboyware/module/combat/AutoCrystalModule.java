package dev.femboyware.module.combat;

import dev.femboyware.util.TargetUtil;
import dev.femboyware.util.Teams;
import dev.femboyware.lb.RotationSettings;
import dev.femboyware.util.Mc;
import dev.femboyware.FemboyWare;
import dev.femboyware.event.PacketEvent;
import dev.femboyware.event.Render3DEvent;
import dev.femboyware.module.Category;
import dev.femboyware.module.Module;
import dev.femboyware.module.utility.FriendsModule;
import dev.femboyware.setting.BoolSetting;
import dev.femboyware.setting.ColorSetting;
import dev.femboyware.setting.EnumSetting;
import dev.femboyware.setting.NumberSetting;
import dev.femboyware.setting.StringSetting;
import dev.femboyware.util.BlockUtil;
import dev.femboyware.util.DamageCalculator;
import dev.femboyware.util.HotbarRefill;
import dev.femboyware.util.InventoryUtil;
import dev.femboyware.util.InventoryUtil.SwitchMode;
import dev.femboyware.util.PlaceUtil;
import dev.femboyware.util.RenderUtil;
import dev.femboyware.util.Rotation;
import dev.femboyware.util.Timer;
import io.netty.buffer.Unpooled;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientEntityEvents;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.protocol.game.ClientboundAddEntityPacket;
import net.minecraft.network.protocol.game.ClientboundRemoveEntitiesPacket;
import net.minecraft.network.protocol.game.ClientboundSoundPacket;
import net.minecraft.network.protocol.game.ServerboundInteractPacket;
import net.minecraft.network.protocol.game.ServerboundMovePlayerPacket;
//? if >=26.3 {
/*
*///?} else {
import net.minecraft.network.protocol.game.ServerboundSwingPacket;
//?}
import net.minecraft.sounds.SoundEvents;
import net.minecraft.tags.ItemTags;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.boss.enderdragon.EndCrystal;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.Shapes;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

public class AutoCrystalModule extends Module {
	private static final int ROTATION_PRIORITY = 100;
	/** Min damage used once face placing kicks in. */
	private static final float FACE_PLACE_DAMAGE = 1.5f;
	/** How far you can click a block and hit something by hand. */
	private static final double HAND_PLACE = 4.5, HAND_HIT = 3;
	private static final double TARGET_RANGE = 12.0;
	/** Milliseconds a fresh base gets to be crystalled before another one may be placed. */
	private static final long BASE_WAIT = 2000;

	public enum Page { MAIN, PLACE, BASE, BREAK, PAUSE, DAMAGES, SWAP, BYPASS, ID_PREDICT, RENDER }
	public enum SpawnAction { ATTACK_THEN_PLACE, ATTACK, NO_REACTION }
	public enum SpawnTiming { PACKET, ADD_TO_WORLD }
	public enum TargetSort { DISTANCE, HEALTH, DAMAGE }
	public enum Interact { DEFAULT, VANILLA, STRICT }
	/** Off never rotates, Tick turns with the movement packet, Packet sends the exact look right before each action. */
	public enum RotateMode { OFF, TICK, PACKET }

	private final EnumSetting<Page> page = add(new EnumSetting<>("Page", "Settings page", Page.MAIN));
	private final BoolSetting teamCheck = add(new BoolSetting("Team Check", "Leave players on your team alone (same scoreboard team, name colour or helmet colour)", false));

	// Main
	private final BoolSetting oneTickAction = add(new BoolSetting("One Tick Action", "Place and attack in the same tick", true)).visibleWhen(() -> page.is(Page.MAIN));
	private final EnumSetting<SpawnAction> onCrystalSpawn = add(new EnumSetting<>("On Crystal Spawn", "What to do as soon as a crystal appears", SpawnAction.ATTACK_THEN_PLACE)).visibleWhen(() -> page.is(Page.MAIN));
	private final EnumSetting<SpawnTiming> spawnTiming = add(new EnumSetting<>("Spawn Timing", "Packet reacts as soon as possible, Add To World is slower but consistent", SpawnTiming.PACKET)).visibleWhen(() -> page.is(Page.MAIN));
	private final BoolSetting instantPlace = add(new BoolSetting("Instant Place", "Place again the moment the server removes a crystal we hit", true)).visibleWhen(() -> page.is(Page.MAIN));
	private final BoolSetting soundSync = add(new BoolSetting("Sound Sync", "Treat crystals near an explosion sound as dead and place again immediately", true)).visibleWhen(() -> page.is(Page.MAIN));
	private final EnumSetting<RotateMode> rotate = add(new EnumSetting<>("Rotate Mode", "Look at what we place on and hit. Packet is instant, Tick waits for the movement packet and is slower", RotateMode.PACKET)).visibleWhen(() -> page.is(Page.MAIN));
	private final BoolSetting rayTrace = add(new BoolSetting("Ray Trace", "Don't place or break through walls", false)).visibleWhen(() -> page.is(Page.MAIN));
	private final RotationSettings rotations = new RotationSettings(s -> add(s), () -> page.is(Page.MAIN) && rotate.is(RotateMode.TICK), 180f);
	private final EnumSetting<TargetSort> targetSort = add(new EnumSetting<>("Target Sort", "How targets are prioritised", TargetSort.DAMAGE)).visibleWhen(() -> page.is(Page.MAIN));
	private final NumberSetting extrapolation = add(new NumberSetting("Extrapolation", "Ticks ahead to predict where moving targets will be", 0, 0, 20, 1)).visibleWhen(() -> page.is(Page.MAIN));

	// Place
	private final EnumSetting<Interact> interact = add(new EnumSetting<>("Interact", "Default, Vanilla, or Strict (visible sides only)", Interact.DEFAULT)).visibleWhen(() -> page.is(Page.PLACE));
	private final BoolSetting wallsBypass = add(new BoolSetting("Walls Bypass", "Confuses rotations to place through walls on some servers", false)).visibleWhen(() -> page.is(Page.PLACE));
	private final BoolSetting oldHitbox = add(new BoolSetting("1.12", "Use the old crystal hitbox (needs 2 air blocks)", false)).visibleWhen(() -> page.is(Page.PLACE));
	private final NumberSetting placeDelay = add(new NumberSetting("Place Delay", "Milliseconds between place attempts", 0, 0, 500, 5)).visibleWhen(() -> page.is(Page.PLACE));
	private final NumberSetting facePlaceDelay = add(new NumberSetting("Face Place Delay", "Milliseconds between face place attempts", 150, 0, 1000, 10)).visibleWhen(() -> page.is(Page.PLACE));
	private final NumberSetting placeRange = add(new NumberSetting("Place Range", "Max place distance", 5, 1, 6, 0.1)).visibleWhen(() -> page.is(Page.PLACE));
	private final NumberSetting placeWallRange = add(new NumberSetting("Place Wall Range", "Max place distance when the spot can't be seen", 5, 0, 6, 0.1)).visibleWhen(() -> page.is(Page.PLACE) && !rayTrace.get());

	// Base
	private final BoolSetting basePlace = add(new BoolSetting("Base Place", "Place obsidian where a crystal would hit hardest when there's no good spot", false)).visibleWhen(() -> page.is(Page.BASE));
	private final BoolSetting baseOverFacePlace = add(new BoolSetting("Over Face Place", "Also place a base when face placing is all that's left", true)).visibleWhen(() -> page.is(Page.BASE) && basePlace.get());
	private final NumberSetting baseRadius = add(new NumberSetting("Base Radius", "Blocks around the target's feet to look for base spots", 2, 1, 4, 1)).visibleWhen(() -> page.is(Page.BASE) && basePlace.get());
	private final NumberSetting baseDelay = add(new NumberSetting("Base Delay", "Milliseconds between obsidian places", 0, 0, 1000, 10)).visibleWhen(() -> page.is(Page.BASE) && basePlace.get());
	private final ColorSetting baseColor = add(new ColorSetting("Base Color", "Highlight on newly placed bases", 0x50B077FF)).visibleWhen(() -> page.is(Page.BASE) && basePlace.get());

	// Break
	private final NumberSetting breakDelay = add(new NumberSetting("Break Delay", "Milliseconds between break attempts", 0, 0, 500, 5)).visibleWhen(() -> page.is(Page.BREAK));
	private final NumberSetting breakRange = add(new NumberSetting("Break Range", "Max break distance", 5, 1, 6, 0.1)).visibleWhen(() -> page.is(Page.BREAK));
	private final NumberSetting breakWallRange = add(new NumberSetting("Break Wall Range", "Max break distance when the crystal can't be seen", 5, 0, 6, 0.1)).visibleWhen(() -> page.is(Page.BREAK) && !rayTrace.get());
	private final BoolSetting handRange = add(new BoolSetting("Hand Range", "Never place over 4.5 blocks away or hit over 3, whatever the ranges say. 9b9t refuses those, and each one it refuses takes the crystals out of your hand for a moment", true)).visibleWhen(() -> page.is(Page.BREAK) || page.is(Page.PLACE));
	private final NumberSetting crystalAge = add(new NumberSetting("Crystal Age", "Ticks a crystal must exist before we hit it. Above 0 turns off instant spawn hits", 0, 0, 20, 1)).visibleWhen(() -> page.is(Page.BREAK));
	private final BoolSetting fastBreak = add(new BoolSetting("Fast Break", "Hit crystals we placed straight from the network thread, before the client even processes the spawn", true)).visibleWhen(() -> page.is(Page.BREAK));
	private final BoolSetting inhibit = add(new BoolSetting("Inhibit", "Crystals we already hit don't block placing and aren't re-hit every tick", true)).visibleWhen(() -> page.is(Page.BREAK));
	private final NumberSetting retryDelay = add(new NumberSetting("Retry Delay", "Milliseconds before re-hitting a crystal that didn't die", 100, 0, 500, 5)).visibleWhen(() -> page.is(Page.BREAK) && inhibit.get());

	// Pause
	private final BoolSetting pauseMining = add(new BoolSetting("Mining", "Pause while mining blocks", true)).visibleWhen(() -> page.is(Page.PAUSE));
	private final BoolSetting pauseEating = add(new BoolSetting("Eating", "Pause while eating", true)).visibleWhen(() -> page.is(Page.PAUSE));
	private final BoolSetting pauseInventory = add(new BoolSetting("Inventory", "Pause while an inventory is open", true)).visibleWhen(() -> page.is(Page.PAUSE));
	private final NumberSetting pauseHealth = add(new NumberSetting("Health", "Pause below this health plus absorption, 0 never pauses", 0, 0, 20, 0.5)).visibleWhen(() -> page.is(Page.PAUSE));

	// Damages
	private final BoolSetting assumeBestArmor = add(new BoolSetting("Assume Best Armor", "Treat enemy armor as Blast Protection IV", false)).visibleWhen(() -> page.is(Page.DAMAGES));
	private final NumberSetting minDamage = add(new NumberSetting("Min Damage", "Ignore positions dealing less than this", 6, 0, 20, 0.5)).visibleWhen(() -> page.is(Page.DAMAGES));
	private final NumberSetting chipDamage = add(new NumberSetting("Chip Damage", "When nowhere does Min Damage (they're phased into a corner, or boxed in), take anything that does at least this, so they never get a rest. 0 waits for Min Damage instead", 2, 0, 10, 0.5)).visibleWhen(() -> page.is(Page.DAMAGES));
	private final NumberSetting maxSelfDamage = add(new NumberSetting("Max Self Damage", "Ignore positions hurting you more than this", 8, 0, 20, 0.5)).visibleWhen(() -> page.is(Page.DAMAGES));
	private final NumberSetting minDamageFactor = add(new NumberSetting("Min Damage Factor", "Minimum enemy damage / self damage ratio", 1.5, 0, 10, 0.1)).visibleWhen(() -> page.is(Page.DAMAGES));
	private final BoolSetting overrideSelfDamage = add(new BoolSetting("Override Self Damage", "Exceed Max Self Damage when the hit is lethal", true)).visibleWhen(() -> page.is(Page.DAMAGES));
	private final BoolSetting sacrificeTotem = add(new BoolSetting("Sacrifice Totem", "Pop your own totem if it kills a target without one", false)).visibleWhen(() -> page.is(Page.DAMAGES));
	private final NumberSetting armorPercent = add(new NumberSetting("Armor Percent", "Face place when an enemy armor piece is below this durability %", 15, 0, 100, 1)).visibleWhen(() -> page.is(Page.DAMAGES));
	private final NumberSetting facePlaceHealth = add(new NumberSetting("Face Place Health", "Face place when enemy health is below this", 10, 0, 36, 0.5)).visibleWhen(() -> page.is(Page.DAMAGES));
	private final BoolSetting destructibleTerrain = add(new BoolSetting("Destructible Terrain", "Explosions break blocks on this server", false)).visibleWhen(() -> page.is(Page.DAMAGES));

	// Swap
	private final BoolSetting gappleSwitch = add(new BoolSetting("Gapple Switch", "Hold right click while main-handing crystals to swap to a gapple", true)).visibleWhen(() -> page.is(Page.SWAP));
	private final BoolSetting refill = add(new BoolSetting("Refill Hotbar", "Top up the crystals and obsidian in your hotbar from your inventory before they run out", true)).visibleWhen(() -> page.is(Page.SWAP));
	private final EnumSetting<SwitchMode> switchMode = add(new EnumSetting<>("Switch", "How to switch to crystals", SwitchMode.SILENT)).visibleWhen(() -> page.is(Page.SWAP));
	private final EnumSetting<SwitchMode> antiWeakness = add(new EnumSetting<>("Anti Weakness", "Switch to a weapon to break crystals while weakened", SwitchMode.SILENT)).visibleWhen(() -> page.is(Page.SWAP));

	// Bypass
	private final BoolSetting grim = addGrim(() -> page.is(Page.BYPASS));
	private final BoolSetting noMultiActions = add(new BoolSetting("No Multi Actions", "Don't place or break while using any item, which Grim flags", false)).visibleWhen(() -> page.is(Page.BYPASS));

	// ID predict
	private final BoolSetting idPredict = add(new BoolSetting("Id Predict", "Attack crystals before they spawn", false)).visibleWhen(() -> page.is(Page.ID_PREDICT));
	private final NumberSetting idAttacks = add(new NumberSetting("Id Attacks", "Predict attempts per place", 1, 1, 5, 1)).visibleWhen(() -> page.is(Page.ID_PREDICT) && idPredict.get());
	private final NumberSetting idDelay = add(new NumberSetting("Id Delay", "Milliseconds between predict attempts", 0, 0, 500, 5)).visibleWhen(() -> page.is(Page.ID_PREDICT) && idPredict.get());
	private final BoolSetting predictOnlyInDuels = add(new BoolSetting("Predict Only In Duels", "Only predict when you and one other player are in the world", false)).visibleWhen(() -> page.is(Page.ID_PREDICT) && idPredict.get());

	// Render
	private final BoolSetting render = add(new BoolSetting("Render", "Highlight the place position", true)).visibleWhen(() -> page.is(Page.RENDER));
	private final ColorSetting fillColor = add(new ColorSetting("Fill", "Box fill colour", 0x50FF77C8)).visibleWhen(() -> page.is(Page.RENDER) && render.get());
	private final ColorSetting lineColor = add(new ColorSetting("Line", "Box outline colour", 0xFFFF77C8)).visibleWhen(() -> page.is(Page.RENDER) && render.get());
	private final StringSetting textPattern = add(new StringSetting("Text Pattern", "{damage} and {self} are replaced by the damage numbers", "{damage} ({self})")).visibleWhen(() -> page.is(Page.RENDER) && render.get());

	private final Timer placeTimer = new Timer();
	private final Timer breakTimer = new Timer();
	private final Timer idTimer = new Timer();
	private final Timer baseTimer = new Timer();
	private final AtomicInteger highestEntityId = new AtomicInteger(-1);
	/** Crystal entity id to the time we last attacked it. */
	private final Map<Integer, Long> attacked = new ConcurrentHashMap<>();
	/** Block a crystal of ours should appear in, to the time we placed it. */
	private final Map<BlockPos, Long> placed = new ConcurrentHashMap<>();

	// Snapshot of main thread state for Fast Break, which runs on the network thread
	private volatile boolean fastBreakReady;
	private volatile Vec3 cachedEyes = Vec3.ZERO;
	private volatile boolean cachedSneaking;
	private volatile boolean cachedOnGround;
	private volatile boolean cachedCollision;
	private volatile float cachedServerYaw;

	/** Where each target is expected to be after Extrapolation ticks, refreshed with the target list. */
	private final Map<Player, AABB> predictedBoxes = new HashMap<>();
	/** Per target, this tick: whether face placing them is allowed (worked out once, not per spot). */
	private final Map<Player, Boolean> facePlaceable = new HashMap<>();
	/** When each recent place went out, for the crystals per second readout. */
	private final ArrayDeque<Long> placeTimes = new ArrayDeque<>();

	private Player target;
	/** The block Auto Mine can take out at will: it's gone by the time any crystal goes off, so the blast goes through it. */
	private BlockPos openBlock;
	/** More blocks to count as gone, while working out what opening one would do. */
	private Set<BlockPos> alsoOpen = Set.of();
	/** When the last search ended, and whether it found anything to place or hit. */
	private long planTime;
	private boolean hasPlan;
	private PlacePlan pendingPlace;
	/** This tick's targets, for placing a base after the movement packet. */
	private List<Player> baseTargets;
	private BasePlan pendingBase;
	private BlockPos basePos;
	private long baseTime;
	private BreakPlan pendingBreak;

	private BlockPos renderPos;
	private float renderDamage;
	private float renderSelf;
	private long renderTime;
	private int gappleReturnSlot = -1;

	private record PlacePlan(BlockPos base, Rotation rotation, float damage, float self, boolean facePlace) {}

	/** Obsidian to place at {@code base} by clicking the top of the ground block under it. */
	private record BasePlan(BlockPos base, BlockHitResult hit, Rotation rotation, float damage) {}

	private record BreakPlan(EndCrystal crystal, Rotation rotation, float damage, float self) {}

	private record Evaluation(float damage, float self, boolean facePlace) {}

	/** A spot to look at, with the most it could do (see {@link #bound}). */
	private record Candidate(BlockPos base, float bound) {}

	public AutoCrystalModule() {
		super("Auto Crystal", "Automatically places and breaks end crystals", Category.ATTACK);
		ClientEntityEvents.ENTITY_LOAD.register((entity, world) -> {
			if (isEnabled() && !nullCheck() && entity instanceof EndCrystal && spawnTiming.is(SpawnTiming.ADD_TO_WORLD)) {
				onCrystalSpawned(entity.getId(), entity.position());
			}
		});
	}

	private static AutoMineModule autoMine() {
		return FemboyWare.getModules().get(AutoMineModule.class);
	}

	/** Someone this never goes for: friends, and your team with Team Check. */
	public boolean spares(Player player) {
		return player == mc.player || !player.isAlive() || player.isSpectator() || player.isCreative() || FriendsModule.protects(player)
			|| teamCheck.get() && Teams.isTeammate(player);
	}

	/** Whether a crystal is ready or on its way for what Auto Mine is about to open; null until it's been looked for since {@code since}. */
	public Boolean strikesAfter(long since) {
		if (!isEnabled() || nullCheck() || shouldPause()) return false;
		return planTime <= since ? null : hasPlan;
	}

	// ---------------------------------------------------------------- items in the way

	/** Where a crystal went to clear items off a better spot, and when. */
	private BlockPos sweepAt;
	private long sweepTime;

	private boolean isSweep(int id) {
		Entity entity = mc.level.getEntity(id);
		return entity != null && isSweep(entity.position());
	}

	private boolean isSweep(Vec3 crystal) {
		return sweepAt != null && System.currentTimeMillis() - sweepTime < 1500 && BlockPos.containing(crystal).equals(sweepAt);
	}

	/**
	 * With Auto Mine holding a block open, a mined block lying on the only good spot stops every crystal there.
	 * A blast anywhere near it destroys it, so one crystal goes on the nearest spot that reaches it.
	 */
	private PlacePlan findSweep(List<Player> targets) {
		if (openBlock == null || sweepAt != null && System.currentTimeMillis() - sweepTime < 400) return null;
		Vec3 eyes = mc.player.getEyePosition();
		double reach = dev.femboyware.module.utility.ReachModule.block(placeRange.get());
		for (Entity item : mc.level.getEntities(null, new AABB(openBlock).inflate(3))) {
			if (!(item instanceof net.minecraft.world.entity.item.ItemEntity)) continue;
			for (BlockPos spot : BlockPos.betweenClosed(BlockPos.containing(item.position()).offset(-1, -2, -1), BlockPos.containing(item.position()).offset(1, 0, 1))) {
				BlockPos up = spot.above();
				AABB space = new AABB(up.getX(), up.getY(), up.getZ(), up.getX() + 1, up.getY() + 2, up.getZ() + 1);
				BlockState state = mc.level.getBlockState(spot);
				if (!state.is(Blocks.OBSIDIAN) && !state.is(Blocks.BEDROCK) || !mc.level.isEmptyBlock(up) || !space.intersects(item.getBoundingBox())) continue;
				if (eyes.distanceTo(Vec3.atBottomCenterOf(up)) > reach || evaluate(targets, Vec3.atBottomCenterOf(up)) == null) continue;
				// A good spot, but for what's lying on it
				PlacePlan best = null;
				double nearest = 25;
				for (BlockPos base : BlockPos.betweenClosed(up.offset(-4, -4, -4), up.offset(4, 2, 4))) {
					Vec3 crystal = Vec3.atBottomCenterOf(base.above());
					double distance = crystal.distanceToSqr(item.position());
					if (distance >= nearest || !canPlaceCrystal(base, null)) continue;
					if (DamageCalculator.getExposure(mc.level, crystal, item.getBoundingBox(), false) <= 0) continue;
					BlockHitResult hit = getPlaceHit(base);
					if (hit == null || eyes.distanceTo(hit.getLocation()) > reach) continue;
					float self = DamageCalculator.crystalDamage(mc.player, crystal, destructibleTerrain.get(), false);
					if (self > maxSelfDamage.get() || self >= mc.player.getHealth() + mc.player.getAbsorptionAmount() - 0.5f) continue;
					nearest = distance;
					best = new PlacePlan(base.immutable(), Rotation.between(eyes, hit.getLocation()), 0, self, false);
				}
				return best;
			}
		}
		return null;
	}

	/** Whether the only thing opening {@code open} would give is the gap itself, so it has to be opened ahead of the crystal. */
	public boolean onlyInGap(Player player, BlockPos open) {
		gapCounts = false;
		try {
			return damageWithout(player, open) <= 0;
		} finally {
			gapCounts = true;
		}
	}

	private boolean gapCounts = true;

	/** Whether a crystal standing at {@code pos} is one this placed. */
	public boolean placedAt(BlockPos pos) {
		return placed.containsKey(pos);
	}

	/**
	 * The most a crystal could do to {@code player} with {@code open} out of the way, by the same rules as
	 * any other; 0 if there'd be nowhere worth it. For Auto Mine to pick which block to dig.
	 */
	public float damageWithout(Player player, BlockPos open) {
		return damageWithout(player, open, Set.of());
	}

	/** {@link #damageWithout(Player, BlockPos)} with the blocks in {@code also} gone too. */
	public float damageWithout(Player player, BlockPos open, Set<BlockPos> also) {
		List<Player> targets = List.of(player);
		predictedBoxes.put(player, player.getBoundingBox());
		facePlaceable.put(player, shouldFacePlace(player));
		BlockPos before = openBlock;
		openBlock = open;
		alsoOpen = also;
		try {
			Vec3 eyes = mc.player.getEyePosition();
			double reach = dev.femboyware.module.utility.ReachModule.block(placeRange.get());
			List<Candidate> candidates = new ArrayList<>();
			BlockPos feet = BlockPos.containing(player.getX(), player.getY() + 0.2, player.getZ());
			for (BlockPos spot : BlockPos.betweenClosed(feet.offset(-3, -2, -3), feet.offset(3, 2, 3))) {
				BlockState state = mc.level.getBlockState(spot);
				if (!state.is(Blocks.OBSIDIAN) && !state.is(Blocks.BEDROCK)) continue;
				BlockPos up = spot.above();
				if (up.equals(open) ? !gapCounts : !mc.level.isEmptyBlock(up)) continue;
				if (eyes.distanceTo(Vec3.atBottomCenterOf(up)) > reach || !byHand(spot)) continue;
				if (oldHitbox.get() && !mc.level.isEmptyBlock(up.above())) continue;
				AABB space = new AABB(up.getX(), up.getY(), up.getZ(), up.getX() + 1, up.getY() + 2, up.getZ() + 1);
				if (player.getBoundingBox().intersects(space) || mc.player.getBoundingBox().intersects(space)) continue;
				float bound = bound(targets, Vec3.atBottomCenterOf(up));
				if (bound > 0) candidates.add(new Candidate(spot.immutable(), bound));
			}
			candidates.sort(Comparator.comparingDouble(c -> -c.bound));
			float best = 0;
			for (Candidate candidate : candidates) {
				if (candidate.bound < best) break;
				Evaluation evaluation = evaluate(targets, Vec3.atBottomCenterOf(candidate.base.above()));
				if (evaluation == null) continue;
				// The block drops as an item right where it stood, and nothing can be placed there till that's gone
				float worth = candidate.base.above().equals(open) ? evaluation.damage * 0.5f : evaluation.damage;
				best = Math.max(best, worth);
			}
			return best;
		} finally {
			openBlock = before;
			alsoOpen = Set.of();
		}
	}

	/**
	 * About how much a crystal could do to {@code player} with {@code open} gone, if it could be placed anywhere
	 * with room for it and didn't matter to you. Only for putting blocks in order when {@link #damageWithout} is 0 for all.
	 */
	public float roughDamage(Player player, BlockPos open) {
		float best = 0;
		for (Direction direction : Direction.values()) {
			for (BlockPos up : new BlockPos[]{open, open.relative(direction)}) {
				if (!up.equals(open) && !mc.level.getBlockState(up).canBeReplaced()) continue;
				if (player.getBoundingBox().intersects(new AABB(up))) continue;
				best = Math.max(best, DamageCalculator.explosionDamage(player, player.getBoundingBox(), Vec3.atBottomCenterOf(up), DamageCalculator.CRYSTAL_POWER,
					destructibleTerrain.get(), assumeBestArmor.get(), null, open));
			}
		}
		return best;
	}

	/** The player currently being crystalled, or null. */
	public Player getTarget() {
		return target;
	}

	@Override
	public String getInfo() {
		if (target == null) return null;
		long now = System.currentTimeMillis();
		while (!placeTimes.isEmpty() && now - placeTimes.peekFirst() > 1000) placeTimes.pollFirst();
		return target.getName().getString() + " " + placeTimes.size() + " c/s";
	}

	@Override
	protected void onDisable() {
		target = null;
		pendingPlace = null;
		pendingBreak = null;
		renderPos = null;
		attacked.clear();
		placed.clear();
		predictedBoxes.clear();
		placeTimes.clear();
		baseTargets = null;
		basePos = null;
		fastBreakReady = false;
		if (gappleReturnSlot != -1 && !nullCheck()) InventoryUtil.select(gappleReturnSlot);
		gappleReturnSlot = -1;
	}

	@Override
	public void onTick() {
		long now = System.currentTimeMillis();
		attacked.values().removeIf(time -> now - time > 1000);
		placed.values().removeIf(time -> now - time > 1000);
		handleGappleSwitch();
		if (refill.get()) HotbarRefill.tick(Items.END_CRYSTAL, Items.OBSIDIAN);
	}

	/**
	 * Snapshots the state the server now has for us, for Fast Break on the network thread. Taken after
	 * the movement packet rather than at the start of the tick, so it doesn't lag a tick behind while
	 * moving.
	 */
	private void snapshotForFastBreak() {
		cachedEyes = mc.player.getEyePosition();
		cachedSneaking = mc.player.isShiftKeyDown();
		cachedOnGround = mc.player.onGround();
		cachedCollision = mc.player.horizontalCollision;
		cachedServerYaw = FemboyWare.getRotations().getServerYaw();
		// A weakness swap or a tick rotation has to go through the main thread
		fastBreakReady = fastBreak.get() && !rotate.is(RotateMode.TICK) && !onCrystalSpawn.is(SpawnAction.NO_REACTION)
			&& crystalAge.getInt() == 0 && !shouldPause() && !isWeakened()
			// Opening Auto Mine's block first takes a tool switch, which has to go through the main thread too
			&& autoMine().opens() == null;
	}

	/**
	 * Runs a place attempt right now instead of waiting for the next tick. Used when a crystal dies
	 * or another module opens up a new spot.
	 */
	public void placeNow() {
		if (!isEnabled() || nullCheck() || shouldPause() || !hasCrystals()) return;
		List<Player> targets = findTargets();
		if (targets.isEmpty()) return;
		PlacePlan plan = findPlace(targets, null);
		if (plan != null) tryPlace(plan);
	}

	@Override
	public void onPreMotion() {
		pendingPlace = null;
		pendingBreak = null;
		pendingBase = null;
		if (shouldPause()) return;

		List<Player> targets = findTargets();
		if (targets.isEmpty()) {
			target = null;
			hasPlan = false;
			planTime = System.nanoTime();
			return;
		}

		pendingBreak = findBreak(targets);
		boolean canPlaceThisTick = pendingBreak == null || oneTickAction.get();
		if (canPlaceThisTick && hasCrystals()) pendingPlace = findPlace(targets, pendingBreak);
		baseTargets = targets;
		// No spot at all, or only a face place left: a proper base may do much better
		boolean wantBase = pendingBreak == null && (pendingPlace == null || (pendingPlace.facePlace && baseOverFacePlace.get()));
		if (wantBase && canBasePlace()) pendingBase = findBase(targets);
		if (pendingBreak == null && pendingPlace == null && pendingBase == null && hasCrystals()) {
			pendingPlace = findSweep(targets);
			if (pendingPlace != null) {
				sweepAt = pendingPlace.base.above();
				sweepTime = System.currentTimeMillis();
			}
		}
		// A crystal already hit and waiting to go counts too
		hasPlan = pendingBreak != null || pendingPlace != null || pendingBase != null;
		planTime = System.nanoTime();

		// Packet mode turns per action, but facing the plan already often saves the extra packet
		if (rotate.is(RotateMode.OFF)) return;
		Rotation wanted = pendingBreak != null ? pendingBreak.rotation : pendingBase != null ? pendingBase.rotation
			: pendingPlace != null ? pendingPlace.rotation : null;
		if (wanted != null) FemboyWare.getRotations().request(wanted, ROTATION_PRIORITY, rotations, false);
	}

	@Override
	public void onPostMotion() {
		if (pendingBreak != null && pendingBreak.crystal.isAlive() && breakTimer.passed(breakDelay.get())) {
			AABB box = pendingBreak.crystal.getBoundingBox();
			if (canHit(box, box.getCenter())) {
				breakCrystal(pendingBreak.crystal);
				breakTimer.reset();
			}
		}

		if (!(pendingBase != null && tryBasePlace(pendingBase)) && pendingPlace != null) tryPlace(pendingPlace);
		snapshotForFastBreak();
	}

	// ---------------------------------------------------------------- base place

	/** Base Place is on, there's obsidian and crystals to use, and no fresh base is still waiting for its crystal. */
	private boolean canBasePlace() {
		if (!basePlace.get() || !hasCrystals() || !hasObsidian() || !baseTimer.passed(baseDelay.get())) return false;
		// Give the last base a chance to be used before spending more obsidian
		return basePos == null || System.currentTimeMillis() - baseTime >= BASE_WAIT || !mc.level.getBlockState(basePos).is(Blocks.OBSIDIAN)
			|| !mc.level.isEmptyBlock(basePos.above());
	}

	/**
	 * Places obsidian for {@code plan} the same way crystals go down: the server rotation has to
	 * point at the click, Packet mode turns first if it doesn't, and the switch mode picks the slot.
	 * The client shows the obsidian as soon as the packet goes out, so the crystal follows in the
	 * same tick.
	 */
	private boolean tryBasePlace(BasePlan plan) {
		BlockPos ground = plan.hit.getBlockPos();
		if (!canHit(new AABB(ground), plan.hit.getLocation())) return false;
		if (!placeObsidian(plan.hit)) return false;
		baseTimer.reset();
		basePos = plan.base;
		baseTime = System.currentTimeMillis();

		PlacePlan crystal = planAt(plan.base, baseTargets, null);
		if (crystal != null) tryPlace(crystal);
		return true;
	}

	/**
	 * The ground spot where obsidian would give the crystal that hurts the target most, judged by
	 * the same damage rules as any other place, with the new obsidian counted in the blast.
	 */
	private BasePlan findBase(List<Player> targets) {
		BasePlan best = null;
		float bestSelf = Float.MAX_VALUE;
		Set<BlockPos> checked = new HashSet<>();
		List<Candidate> candidates = new ArrayList<>();
		int radius = baseRadius.getInt();
		for (Player player : targets) {
			// Search around where they're heading, not just where they stand
			AABB box = predictedBoxes.getOrDefault(player, player.getBoundingBox());
			BlockPos feet = BlockPos.containing(box.getCenter().x, box.minY, box.getCenter().z);
			for (BlockPos pos : BlockPos.betweenClosed(feet.offset(-radius, -2, -radius), feet.offset(radius, 0, radius))) {
				BlockPos base = pos.immutable();
				if (!checked.add(base)) continue;
				float bound = bound(targets, Vec3.atBottomCenterOf(base.above()));
				if (bound >= 0) candidates.add(new Candidate(base, bound));
			}
		}
		// Best spots first, stopping once nothing left could beat the best found
		candidates.sort(Comparator.comparingDouble(c -> -c.bound));
		for (Candidate candidate : candidates) {
			if (best != null && candidate.bound < best.damage) break;
			BlockPos base = candidate.base;
			BlockHitResult hit = baseHit(base, targets);
			if (hit == null) continue;
			Evaluation evaluation = evaluate(targets, Vec3.atBottomCenterOf(base.above()), base);
			// A base has to beat face placing to be worth the obsidian, unless there's nowhere to do even that
			if (evaluation == null || evaluation.facePlace && pendingPlace != null) continue;
			if (best == null || evaluation.damage > best.damage || (evaluation.damage == best.damage && evaluation.self < bestSelf)) {
				best = new BasePlan(base, hit, Rotation.between(mc.player.getEyePosition(), hit.getLocation()), evaluation.damage);
				bestSelf = evaluation.self;
			}
		}
		return best;
	}

	/**
	 * Where to click to put obsidian at {@code base}: the top of the ground block below it. Null if
	 * the spot isn't on solid ground, is taken, or the obsidian or its crystal would be out of reach.
	 */
	private BlockHitResult baseHit(BlockPos base, List<Player> targets) {
		if (!mc.level.getBlockState(base).canBeReplaced() || BlockUtil.hasBlockingEntity(base, false)) return null;
		for (Player player : targets) {
			if (predictedBoxes.getOrDefault(player, player.getBoundingBox()).intersects(new AABB(base))) return null;
		}
		BlockPos ground = base.below();
		if (!byHand(base) || !clickableByHand(ground)) return null;
		if (!mc.level.getBlockState(ground).isFaceSturdy(mc.level, ground, Direction.UP)) return null;

		BlockPos up = base.above();
		if (!mc.level.isEmptyBlock(up) || (oldHitbox.get() && !mc.level.isEmptyBlock(up.above()))) return null;
		AABB space = new AABB(up.getX(), up.getY(), up.getZ(), up.getX() + 1, up.getY() + 2, up.getZ() + 1);
		for (Entity entity : mc.level.getEntities(null, space)) {
			if (entity.isAlive()) return null;
		}

		Vec3 eyes = mc.player.getEyePosition();
		// Strict only clicks faces you could actually see
		if (interact.is(Interact.STRICT) && !BlockUtil.isFaceExposed(ground, Direction.UP, eyes)) return null;
		Vec3 click = Vec3.atBottomCenterOf(base);
		double distance = eyes.distanceTo(click);
		if (distance > dev.femboyware.module.utility.ReachModule.block(placeRange.get())) return null;
		if ((rayTrace.get() || distance > dev.femboyware.module.utility.ReachModule.block(placeWallRange.get())) && !isVisible(eyes, click, ground)) return null;
		return new BlockHitResult(click, Direction.UP, ground, false);
	}

	private boolean placeObsidian(BlockHitResult hit) {
		if (PlaceUtil.OBSIDIAN.test(mc.player.getOffhandItem())) {
			interactBlock(InteractionHand.OFF_HAND, hit);
			return true;
		}
		int slot = InventoryUtil.find(PlaceUtil.OBSIDIAN, switchMode.get());
		return InventoryUtil.withSlot(slot, switchMode.get(), () -> interactBlock(InteractionHand.MAIN_HAND, hit));
	}

	private boolean hasObsidian() {
		if (PlaceUtil.OBSIDIAN.test(mc.player.getOffhandItem()) || PlaceUtil.OBSIDIAN.test(mc.player.getMainHandItem())) return true;
		return !switchMode.is(SwitchMode.NONE) && InventoryUtil.find(PlaceUtil.OBSIDIAN, switchMode.get()) != -1;
	}

	/**
	 * Places {@code plan} if its delay is up. The player has moved since the plan was made, so the
	 * click and the look are worked out again from where the eyes are now.
	 */
	private void tryPlace(PlacePlan plan) {
		double delay = plan.facePlace ? facePlaceDelay.get() : placeDelay.get();
		if (!placeTimer.passed(delay)) return;
		BlockHitResult hit = getPlaceHit(plan.base);
		if (hit == null || !canHit(new AABB(plan.base), hit.getLocation())) return;
		doPlace(plan, hit);
	}

	private void doPlace(PlacePlan plan, BlockHitResult hit) {
		if (!placeCrystal(hit)) return;
		placeTimer.reset();
		placed.put(plan.base.above(), System.currentTimeMillis());
		placeTimes.addLast(System.currentTimeMillis());
		renderPos = plan.base;
		renderDamage = plan.damage;
		renderSelf = plan.self;
		renderTime = System.currentTimeMillis();
		if (idPredict.get()) predictIds(plan.base);
	}

	@Override
	public void onPacketReceive(PacketEvent event) {
		if (event.getPacket() instanceof ClientboundRemoveEntitiesPacket packet) {
			if (!instantPlace.get()) return;
			for (int id : packet.getEntityIds()) {
				if (attacked.containsKey(id)) {
					mc.execute(this::placeNow);
					return;
				}
			}
			return;
		}
		if (event.getPacket() instanceof ClientboundSoundPacket packet) {
			if (!soundSync.get() || packet.getSound().value() != SoundEvents.GENERIC_EXPLODE.value()) return;
			Vec3 pos = new Vec3(packet.getX(), packet.getY(), packet.getZ());
			mc.execute(() -> {
				if (!isEnabled() || nullCheck()) return;
				for (Entity entity : mc.level.entitiesForRendering()) {
					if (entity instanceof EndCrystal && entity.distanceToSqr(pos) < 36) attacked.put(entity.getId(), System.currentTimeMillis());
				}
				placeNow();
			});
			return;
		}
		if (!(event.getPacket() instanceof ClientboundAddEntityPacket packet)) return;
		highestEntityId.accumulateAndGet(packet.getId(), Math::max);
		if (packet.getType() == EntityType.END_CRYSTAL && spawnTiming.is(SpawnTiming.PACKET)) {
			int id = packet.getId();
			Vec3 pos = new Vec3(packet.getX(), packet.getY(), packet.getZ());
			boolean broken = fastBreak(id, pos);
			// Queued ahead of the spawn packet itself, so this still runs before the entity is added
			mc.execute(() -> {
				if (!isEnabled() || nullCheck()) return;
				if (!broken) {
					onCrystalSpawned(id, pos);
					return;
				}
				if (!onCrystalSpawn.is(SpawnAction.ATTACK_THEN_PLACE) || shouldPause()) return;
				List<Player> targets = findTargets();
				if (!targets.isEmpty()) replaceAfterBreak(pos, targets);
			});
		}
	}

	/**
	 * Hits a crystal we placed ourselves straight from the network thread, saving the wait until the
	 * main thread gets round to the spawn. Our own placements already passed the damage checks, so
	 * only cheap checks on state snapshotted each tick run here.
	 */
	private boolean fastBreak(int id, Vec3 pos) {
		if (!fastBreakReady || !breakTimer.passed(breakDelay.get())) return false;
		Long time = placed.get(BlockPos.containing(pos));
		if (time == null || System.currentTimeMillis() - time > 1000) return false;
		Vec3 eyes = cachedEyes;
		AABB box = crystalBox(pos);
		if (eyes.distanceTo(BlockUtil.closestPoint(box, eyes)) > hitReach(breakRange.get())) return false;

		Rotation look = null;
		if (rotate.is(RotateMode.PACKET)) {
			Rotation exact = Rotation.between(eyes, new Vec3(pos.x, pos.y + 1, pos.z));
			// Keep the yaw continuous with what the server last had, like real mouse movement
			float yaw = cachedServerYaw + Mth.wrapDegrees(exact.yaw() - cachedServerYaw);
			look = new Rotation(yaw, exact.pitch());
			mc.getConnection().send(new ServerboundMovePlayerPacket.Rot(look.yaw(), look.pitch(), cachedOnGround, cachedCollision));
			cachedServerYaw = yaw;
		}
		mc.getConnection().send(attackPacket(id, cachedSneaking));
		//? if >=26.3 {
		/*
		*///?} else {
		mc.getConnection().send(new ServerboundSwingPacket(InteractionHand.MAIN_HAND));
		//?}
		attacked.put(id, System.currentTimeMillis());
		breakTimer.reset();
		Rotation sent = look;
		mc.execute(() -> {
			if (nullCheck()) return;
			if (sent != null) FemboyWare.getRotations().notePacketRotation(sent);
			//? if >=26.3 {
			/*mc.player.swing(InteractionHand.MAIN_HAND, net.minecraft.world.item.component.SwingAnimation.DEFAULT, false);
			*///?} else {
			mc.player.swing(InteractionHand.MAIN_HAND, false);
			//?}
		});
		return true;
	}

	@Override
	public void onRender3D(Render3DEvent event) {
		if (basePos != null && System.currentTimeMillis() - baseTime <= 500) {
			RenderUtil.drawBox(event, new AABB(basePos), baseColor.get(), baseColor.withAlpha(255), 1.5f);
		}
		if (!render.get() || renderPos == null) return;
		long age = System.currentTimeMillis() - renderTime;
		if (age > 1000) {
			renderPos = null;
			return;
		}
		float fade = 1f - Math.max(0f, (age - 500) / 500f);
		int fill = fillColor.withAlpha((int) (fillColor.getAlpha() * fade));
		int line = lineColor.withAlpha((int) (lineColor.getAlpha() * fade));
		RenderUtil.drawBox(event, new AABB(renderPos), fill, line, 2f);

		String text = textPattern.get()
			.replace("{damage}", String.format("%.1f", renderDamage))
			.replace("{self}", String.format("%.1f", renderSelf));
		RenderUtil.drawText(event, text, Vec3.atCenterOf(renderPos), 0xFFFFFFFF, 0.4f);
	}

	// ---------------------------------------------------------------- spawn reaction

	private void onCrystalSpawned(int id, Vec3 pos) {
		if (onCrystalSpawn.is(SpawnAction.NO_REACTION) || crystalAge.getInt() > 0 || shouldPause() || !breakTimer.passed(breakDelay.get())) return;
		List<Player> targets = findTargets();
		if (targets.isEmpty()) return;

		Vec3 eyes = mc.player.getEyePosition();
		AABB box = crystalBox(pos);
		if (!inBreakRange(eyes, box)) return;
		if (evaluate(targets, pos) == null && !isSweep(pos)) return;

		// Tick mode can't turn mid-tick, so it only reacts instantly when already facing it
		if (!canHit(box, box.getCenter())) return;
		if (!attackById(id, pos)) return;
		breakTimer.reset();

		// The crystal we just hit counts as gone, so its own spot is a valid place target again
		if (onCrystalSpawn.is(SpawnAction.ATTACK_THEN_PLACE)) replaceAfterBreak(pos, targets);
	}

	/**
	 * Places back where the crystal we just hit stood. That spot is nearly always still good, and
	 * checking one position is far cheaper than searching the whole range, so the place goes out in
	 * the same burst as the attack. Falls back to a full search.
	 */
	private void replaceAfterBreak(Vec3 crystalPos, List<Player> targets) {
		if (!hasCrystals()) return;
		BlockPos same = BlockPos.containing(crystalPos).below();
		PlacePlan plan = planAt(same, targets, null);
		// Crystals are two blocks wide, so one that keeps going back in the same spot keeps a better one next to it taken
		PlacePlan better = pendingPlace == null || pendingPlace.base.equals(same) ? null : planAt(pendingPlace.base, targets, null);
		if (better != null && (plan == null || better.damage > plan.damage * 1.2f)) plan = better;
		if (plan == null) {
			placeNow();
			return;
		}
		tryPlace(plan);
	}

	// ---------------------------------------------------------------- planning

	private boolean shouldPause() {
		if (pauseMining.get() && mc.gameMode.isDestroying()) return true;
		if (pauseEating.get() && mc.player.isUsingItem() && mc.player.getUseItem().has(DataComponents.FOOD)) return true;
		if (noMultiActions.get() && mc.player.isUsingItem()) return true;
		if (pauseHealth.get() > 0 && mc.player.getHealth() + mc.player.getAbsorptionAmount() < pauseHealth.get()) return true;
		return pauseInventory.get() && Mc.screen() instanceof AbstractContainerScreen<?>;
	}

	/** Within Break Range, or Break Wall Range when the crystal is behind a wall. */
	private boolean inBreakRange(Vec3 eyes, AABB box) {
		double distance = eyes.distanceTo(BlockUtil.closestPoint(box, eyes));
		if (distance > hitReach(breakRange.get())) return false;
		// Only pay for the raycast when it can change the answer
		if (!rayTrace.get() && distance <= hitReach(breakWallRange.get())) return true;
		return BlockUtil.canSee(eyes, box.getCenter());
	}

	/**
	 * Where {@code player} will stand after Extrapolation ticks if they keep moving the same way.
	 * Horizontal only, stopping at walls, like ThunderHack's PredictUtility.
	 */
	private AABB predictBox(Player player) {
		AABB box = player.getBoundingBox();
		int ticks = extrapolation.getInt();
		if (ticks == 0) return box;
		Vec3 pos = player.position();
		Vec3 start = pos;
		double motionX = player.getDeltaMovement().x;
		double motionZ = player.getDeltaMovement().z;
		for (int i = 0; i < ticks; i++) {
			double edgeX = motionX > 0 ? 0.3 : -0.3;
			double edgeZ = motionZ > 0 ? 0.3 : -0.3;
			if (!mc.level.isEmptyBlock(BlockPos.containing(pos.add(motionX + edgeX, 0.1, motionZ + edgeZ)))
				|| !mc.level.isEmptyBlock(BlockPos.containing(pos.add(motionX + edgeX, 1, motionZ + edgeZ)))) break;
			pos = pos.add(motionX, 0, motionZ);
		}
		return box.move(pos.subtract(start));
	}

	private float targetDamage(Player player, Vec3 crystal) {
		return targetDamage(player, crystal, null);
	}

	private float targetDamage(Player player, Vec3 crystal, BlockPos assumedSolid) {
		AABB box = predictedBoxes.getOrDefault(player, player.getBoundingBox());
		return DamageCalculator.explosionDamage(player, box, crystal, DamageCalculator.CRYSTAL_POWER, destructibleTerrain.get(), assumeBestArmor.get(), assumedSolid, openBlocks());
	}

	private Set<BlockPos> openBlocks() {
		if (alsoOpen.isEmpty()) return openBlock == null ? Set.of() : Set.of(openBlock);
		Set<BlockPos> all = new HashSet<>(alsoOpen);
		if (openBlock != null) all.add(openBlock);
		return all;
	}

	private static boolean holdsTotem(Player player) {
		return player.getOffhandItem().is(Items.TOTEM_OF_UNDYING) || player.getMainHandItem().is(Items.TOTEM_OF_UNDYING);
	}

	private List<Player> findTargets() {
		List<Player> targets = new ArrayList<>();
		for (Player player : mc.level.players()) {
			if (spares(player)) continue;
			if (player.distanceToSqr(mc.player) > TARGET_RANGE * TARGET_RANGE) continue;
			targets.add(player);
		}
		switch (targetSort.get()) {
			case DISTANCE, DAMAGE -> targets.sort(Comparator.comparingDouble(p -> p.distanceToSqr(mc.player)));
			case HEALTH -> targets.sort(Comparator.comparingDouble(p -> p.getHealth() + p.getAbsorptionAmount()));
		}
		// Only DAMAGE sort weighs every target; the others commit to the first one
		if (!targetSort.is(TargetSort.DAMAGE) && targets.size() > 1) targets = targets.subList(0, 1);
		predictedBoxes.clear();
		facePlaceable.clear();
		openBlock = autoMine().opens();
		for (Player player : targets) {
			predictedBoxes.put(player, predictBox(player));
			facePlaceable.put(player, shouldFacePlace(player));
		}
		return targets;
	}

	private BreakPlan findBreak(List<Player> targets) {
		Vec3 eyes = mc.player.getEyePosition();
		BreakPlan best = null;
		for (Entity entity : mc.level.entitiesForRendering()) {
			if (!(entity instanceof EndCrystal crystal) || !crystal.isAlive()) continue;
			if (inhibit.get() && wasAttacked(crystal.getId(), retryDelay.get())) continue;
			if (crystal.tickCount < crystalAge.getInt()) continue;
			AABB box = crystal.getBoundingBox();
			if (!inBreakRange(eyes, box)) continue;
			if (isSweep(crystal.position())) {
				if (best == null) best = new BreakPlan(crystal, Rotation.between(eyes, box.getCenter()), 0, 0);
				continue;
			}
			float bound = bound(targets, crystal.position());
			if (bound < 0 || best != null && bound < best.damage) continue;
			Evaluation evaluation = evaluate(targets, crystal.position());
			if (evaluation == null) continue;
			if (best == null || evaluation.damage > best.damage) {
				best = new BreakPlan(crystal, Rotation.between(eyes, box.getCenter()), evaluation.damage, evaluation.self);
			}
		}
		if (best != null) target = bestTarget(targets, best.crystal.position());
		return best;
	}

	private PlacePlan findPlace(List<Player> targets, BreakPlan breaking) {
		BlockPos origin = BlockPos.containing(mc.player.getEyePosition());
		int radius = Mth.ceil(dev.femboyware.module.utility.ReachModule.block(placeRange.get()));
		PlacePlan best = null;

		// Cheap pass first: every spot a crystal fits on, with the most it could do. Then the raycasts,
		// best spots first, stopping once nothing left could beat the best found (same pick, far fewer rays)
		List<Candidate> candidates = new ArrayList<>();
		List<Vec3> feet = new ArrayList<>();
		for (Player player : targets) feet.add(predictedBoxes.getOrDefault(player, player.getBoundingBox()).getBottomCenter());
		// Only round the targets: a crystal further off than its blast does nothing to them
		for (BlockPos spot : BlockUtil.near(origin.offset(-radius, -radius, -radius), origin.offset(radius, radius, radius), feet, DamageCalculator.CRYSTAL_POWER * 2 + 2)) {
			if (!canPlaceCrystal(spot, breaking)) continue;
			BlockPos base = spot.immutable();
			float bound = bound(targets, Vec3.atBottomCenterOf(base.above()));
			if (bound >= 0) candidates.add(new Candidate(base, bound));
		}
		candidates.sort(Comparator.comparingDouble(c -> -c.bound));
		for (Candidate candidate : candidates) {
			if (best != null && candidate.bound < best.damage) break;
			PlacePlan plan = planAt(candidate.base, targets, breaking);
			if (plan == null) continue;
			if (best == null || plan.damage > best.damage || (plan.damage == best.damage && plan.self < best.self)) best = plan;
		}
		if (best != null) target = bestTarget(targets, Vec3.atBottomCenterOf(best.base.above()));
		return best;
	}

	/** A place on {@code base}, or null if it can't be placed on or fails the damage rules. */
	private PlacePlan planAt(BlockPos base, List<Player> targets, BreakPlan breaking) {
		if (!canPlaceCrystal(base, breaking)) return null;
		Vec3 eyes = mc.player.getEyePosition();
		BlockHitResult hit = getPlaceHit(base);
		if (hit == null) return null;
		double distance = eyes.distanceTo(hit.getLocation());
		if (distance > dev.femboyware.module.utility.ReachModule.block(placeRange.get())) return null;
		if (distance > dev.femboyware.module.utility.ReachModule.block(placeWallRange.get()) && !isVisible(eyes, hit.getLocation(), base)) return null;

		Evaluation evaluation = evaluate(targets, Vec3.atBottomCenterOf(base.above()));
		if (evaluation == null) return null;
		return new PlacePlan(base, Rotation.between(eyes, hit.getLocation()), evaluation.damage, evaluation.self, evaluation.facePlace);
	}

	/** Best damage this crystal position deals to any target, or null if it fails the damage rules. */
	private Evaluation evaluate(List<Player> targets, Vec3 crystal) {
		return evaluate(targets, crystal, null);
	}

	/** {@code assumedSolid} counts as a block in the blast, for an obsidian base not placed yet. */
	private Evaluation evaluate(List<Player> targets, Vec3 crystal, BlockPos assumedSolid) {
		float self = DamageCalculator.explosionDamage(mc.player, mc.player.getBoundingBox(), crystal, DamageCalculator.CRYSTAL_POWER,
			destructibleTerrain.get(), false, assumedSolid, openBlocks());
		float selfHealth = mc.player.getHealth() + mc.player.getAbsorptionAmount();
		boolean selfLethal = self >= selfHealth - 0.5f;
		if (selfLethal && !(sacrificeTotem.get() && holdsTotem(mc.player))) return null;

		Evaluation best = null;
		for (Player player : targets) {
			float damage = targetDamage(player, crystal, assumedSolid);
			float health = player.getHealth() + player.getAbsorptionAmount();
			boolean lethal = damage >= health;
			// Only trade our totem for an actual kill, not for popping theirs
			if (selfLethal && !(lethal && !holdsTotem(player))) continue;

			if (self > maxSelfDamage.get() && !(overrideSelfDamage.get() && lethal)) continue;
			if (self > 0 && damage / self < minDamageFactor.get() && !lethal) continue;

			boolean facePlace = false;
			if (damage < minDamage.get() && !lethal) {
				if (damage < leastDamage(shouldFacePlace(player))) continue;
				facePlace = true;
			}
			if (best == null || damage > best.damage) best = new Evaluation(damage, self, facePlace);
		}
		return best;
	}

	/**
	 * The most a crystal at {@code crystal} could do to any target that could pass the damage rules
	 * (Min Damage, a kill, or a face place), with nothing blocking the blast; -1 if none could. Never
	 * below what {@link #evaluate} finds, so a spot whose bound is under the best so far can be skipped.
	 */
	private float bound(List<Player> targets, Vec3 crystal) {
		float best = -1;
		for (Player player : targets) {
			AABB box = predictedBoxes.getOrDefault(player, player.getBoundingBox());
			float max = DamageCalculator.maxExplosionDamage(player, box, crystal, DamageCalculator.CRYSTAL_POWER, assumeBestArmor.get());
			boolean couldKill = max >= player.getHealth() + player.getAbsorptionAmount();
			if (max < minDamage.get() && !couldKill && max < leastDamage(facePlaceable.getOrDefault(player, Boolean.TRUE))) continue;
			best = Math.max(best, max);
		}
		return best;
	}

	/** The least worth doing to someone when nowhere does Min Damage. */
	private float leastDamage(boolean facePlace) {
		float chip = chipDamage.get() > 0 ? chipDamage.getFloat() : Float.MAX_VALUE;
		return facePlace ? Math.min(FACE_PLACE_DAMAGE, chip) : chip;
	}

	private boolean shouldFacePlace(Player player) {
		if (player.getHealth() + player.getAbsorptionAmount() <= facePlaceHealth.get()) return true;
		for (EquipmentSlot slot : new EquipmentSlot[]{EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET}) {
			ItemStack armor = player.getItemBySlot(slot);
			if (armor.isEmpty() || !armor.isDamageableItem()) continue;
			float percent = 100f * (armor.getMaxDamage() - armor.getDamageValue()) / armor.getMaxDamage();
			if (percent < armorPercent.get()) return true;
		}
		return false;
	}

	private Player bestTarget(List<Player> targets, Vec3 crystal) {
		Player best = null;
		float bestDamage = -1;
		for (Player player : targets) {
			float damage = targetDamage(player, crystal);
			if (damage > bestDamage) {
				bestDamage = damage;
				best = player;
			}
		}
		return best;
	}

	private double hitReach(double range) {
		double reach = dev.femboyware.module.utility.ReachModule.entity(range);
		return handRange.get() ? Math.min(reach, HAND_HIT) : reach;
	}

	/** Whether {@code base} could be clicked by hand, and the crystal on it hit. */
	private boolean byHand(BlockPos base) {
		if (!handRange.get()) return true;
		Vec3 eyes = mc.player.getEyePosition();
		return clickableByHand(base) && eyes.distanceTo(BlockUtil.closestPoint(crystalBox(Vec3.atBottomCenterOf(base.above())), eyes)) <= HAND_HIT;
	}

	private boolean clickableByHand(BlockPos pos) {
		Vec3 eyes = mc.player.getEyePosition();
		return !handRange.get() || eyes.distanceTo(BlockUtil.closestPoint(new AABB(pos), eyes)) <= HAND_PLACE;
	}

	private boolean canPlaceCrystal(BlockPos base, BreakPlan breaking) {
		if (!byHand(base)) return false;
		BlockState state = mc.level.getBlockState(base);
		if (!state.is(Blocks.OBSIDIAN) && !state.is(Blocks.BEDROCK)) return false;
		BlockPos up = base.above();
		if (!mc.level.isEmptyBlock(up)) return false;
		if (oldHitbox.get() && !mc.level.isEmptyBlock(up.above())) return false;

		AABB space = new AABB(up.getX(), up.getY(), up.getZ(), up.getX() + 1, up.getY() + 2, up.getZ() + 1);
		for (Entity entity : mc.level.getEntities(null, space)) {
			if (!entity.isAlive()) continue;
			// The crystal we're breaking this tick will be gone by the time the place packet lands
			if (oneTickAction.get() && breaking != null && entity == breaking.crystal) continue;
			if (inhibit.get() && entity instanceof EndCrystal && wasAttacked(entity.getId(), 1000)) continue;
			return false;
		}
		return true;
	}

	private boolean wasAttacked(int id, double withinMillis) {
		Long time = attacked.get(id);
		return time != null && System.currentTimeMillis() - time < withinMillis;
	}

	private BlockHitResult getPlaceHit(BlockPos base) {
		Vec3 eyes = mc.player.getEyePosition();
		BlockHitResult hit = switch (interact.get()) {
			// The top can't be seen from below it; a crystal goes on top whichever side you click
			case VANILLA -> eyes.y > base.getY() + 1 ? new BlockHitResult(Vec3.atCenterOf(base).add(0, 0.5, 0), Direction.UP, base, false) : aimedHit(base, eyes);
			case DEFAULT -> rotate.is(RotateMode.OFF) ? closestFace(base, eyes, false) : aimedHit(base, eyes);
			case STRICT -> closestFace(base, eyes, true);
		};

		boolean visible = hit != null && isVisible(eyes, hit.getLocation(), base);
		if ((hit == null || (rayTrace.get() && !visible)) && wallsBypass.get()) {
			// Click the underside: aim and face don't line up, which some ray checks don't verify
			return new BlockHitResult(Vec3.atCenterOf(base).add(0, -0.5, 0), Direction.DOWN, base, false);
		}
		if (hit == null || (rayTrace.get() && !visible)) return null;
		return hit;
	}

	/**
	 * Clicks where a look at the block's centre enters it. The server rotation, face and hit position
	 * then all agree, so look checks pass from any angle, whichever face that turns out to be.
	 */
	private BlockHitResult aimedHit(BlockPos base, Vec3 eyes) {
		Vec3 end = eyes.add(Vec3.atCenterOf(base).subtract(eyes).scale(2));
		BlockHitResult hit = Shapes.block().clip(eyes, end, base);
		return hit != null && hit.getType() == HitResult.Type.BLOCK ? hit : null;
	}

	private BlockHitResult closestFace(BlockPos base, Vec3 eyes, boolean strict) {
		BlockHitResult best = null;
		double bestDistance = Double.MAX_VALUE;
		for (Direction face : Direction.values()) {
			if (strict && !BlockUtil.isFaceExposed(base, face, eyes)) continue;
			Vec3 point = BlockUtil.faceCenter(base, face);
			double distance = eyes.distanceToSqr(point);
			if (distance < bestDistance) {
				bestDistance = distance;
				best = new BlockHitResult(point, face, base, false);
			}
		}
		return best;
	}

	private boolean isVisible(Vec3 eyes, Vec3 point, BlockPos pos) {
		BlockHitResult hit = mc.level.clip(new ClipContext(eyes, point, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, mc.player));
		return hit.getType() == HitResult.Type.MISS || hit.getBlockPos().equals(pos);
	}

	/**
	 * Whether the rotation the server has for us points into {@code box}. Packet mode turns to
	 * {@code aim} first when it doesn't, aiming from the current eyes rather than a rotation worked
	 * out earlier in the tick, which would miss once the player has moved.
	 */
	private boolean canHit(AABB box, Vec3 aim) {
		if (rotate.is(RotateMode.OFF) || isAimedAt(box)) return true;
		if (!rotate.is(RotateMode.PACKET)) return false;
		FemboyWare.getRotations().sendPacketRotation(Rotation.between(mc.player.getEyePosition(), aim));
		return isAimedAt(box);
	}

	/** Exact hitbox, no padding: a look that only grazes a padded box gets the hit rejected server side. */
	private boolean isAimedAt(AABB box) {
		Vec3 eyes = mc.player.getEyePosition();
		// Right on its edge counts as inside too: from the middle of a block that's where your eyes are for a crystal
		// diagonally next to you, and a look from there never enters it from outside
		if (box.inflate(0.001).contains(eyes)) return true;
		Vec3 look = FemboyWare.getRotations().getServerRotation().toVector().scale(dev.femboyware.module.utility.ReachModule.block(8));
		return box.clip(eyes, eyes.add(look)).isPresent();
	}

	private static AABB crystalBox(Vec3 pos) {
		return new AABB(pos.x - 1, pos.y, pos.z - 1, pos.x + 1, pos.y + 2, pos.z + 1);
	}

	// ---------------------------------------------------------------- actions

	private boolean hasCrystals() {
		if (mc.player.getOffhandItem().is(Items.END_CRYSTAL) || mc.player.getMainHandItem().is(Items.END_CRYSTAL)) return true;
		return !switchMode.is(SwitchMode.NONE) && InventoryUtil.find(stack -> stack.is(Items.END_CRYSTAL), switchMode.get()) != -1;
	}

	private boolean placeCrystal(BlockHitResult hit) {
		if (mc.player.getOffhandItem().is(Items.END_CRYSTAL)) {
			interactBlock(InteractionHand.OFF_HAND, hit);
			return true;
		}
		int slot = InventoryUtil.find(stack -> stack.is(Items.END_CRYSTAL), switchMode.get());
		return InventoryUtil.withSlot(slot, switchMode.get(), () -> interactBlock(InteractionHand.MAIN_HAND, hit));
	}

	private void interactBlock(InteractionHand hand, BlockHitResult hit) {
		mc.gameMode.useItemOn(mc.player, hand, hit);
		mc.player.swing(hand);
	}

	/**
	 * Auto Mine's block goes right before the blast. Only for a crystal's first hit: hitting one that's already
	 * gone again would just break the block for nothing, and the item it drops gets in the next crystal's way.
	 */
	private void openFor(int id) {
		if (!wasAttacked(id, 300) && !isSweep(id)) autoMine().openNow();
	}

	private void breakCrystal(EndCrystal crystal) {
		openFor(crystal.getId());
		boolean hit = withWeakness(() -> {
			mc.gameMode.attack(mc.player, crystal);
			mc.player.swing(InteractionHand.MAIN_HAND);
		});
		if (hit) attacked.put(crystal.getId(), System.currentTimeMillis());
	}

	/** Attacks an entity id directly, which works even before the client has added the entity. */
	private boolean attackById(int id, Vec3 pos) {
		openFor(id);
		boolean hit = withWeakness(() -> {
			mc.getConnection().send(attackPacket(id, mc.player.isShiftKeyDown()));
			mc.player.swing(InteractionHand.MAIN_HAND);
		});
		if (hit) attacked.put(id, System.currentTimeMillis());
		return hit;
	}

	/**
	 * Attack packet for a bare entity id. On 26.x attacks have a packet of their own; before, the
	 * interact packet's constructor is private, so it goes through the codec.
	 */
	static net.minecraft.network.protocol.Packet<?> attackPacket(int id, boolean sneaking) {
		//? if >=26.1 {
		/*return new net.minecraft.network.protocol.game.ServerboundAttackPacket(id);
		*///?} else {
		FriendlyByteBuf buf = new FriendlyByteBuf(Unpooled.buffer());
		try {
			buf.writeVarInt(id);
			buf.writeVarInt(1); // InteractType.ATTACK
			buf.writeBoolean(sneaking);
			return ServerboundInteractPacket.STREAM_CODEC.decode(buf);
		} finally {
			buf.release();
		}
		//?}
	}

	private void predictIds(BlockPos base) {
		if (!idTimer.passed(idDelay.get()) || highestEntityId.get() < 0) return;
		if (predictOnlyInDuels.get() && mc.level.players().size() != 2) return;
		Vec3 pos = Vec3.atBottomCenterOf(base.above());
		int start = highestEntityId.get() + 1;
		for (int i = 0; i < idAttacks.getInt(); i++) {
			attackById(start + i, pos);
		}
		idTimer.reset();
	}

	private boolean withWeakness(Runnable attack) {
		if (!isWeakened()) {
			attack.run();
			return true;
		}
		int slot = InventoryUtil.find(stack -> stack.is(ItemTags.SWORDS) || stack.is(ItemTags.AXES), antiWeakness.get());
		return InventoryUtil.withSlot(slot, antiWeakness.get(), attack);
	}

	private boolean isWeakened() {
		MobEffectInstance weakness = mc.player.getEffect(MobEffects.WEAKNESS);
		if (weakness == null) return false;
		MobEffectInstance strength = mc.player.getEffect(MobEffects.STRENGTH);
		// Strength II outdoes Weakness I
		return strength == null || strength.getAmplifier() <= weakness.getAmplifier();
	}

	private void handleGappleSwitch() {
		if (!gappleSwitch.get()) return;
		boolean using = mc.options.keyUse.isDown() && Mc.screen() == null;
		if (using && gappleReturnSlot == -1 && mc.player.getMainHandItem().is(Items.END_CRYSTAL)) {
			int slot = InventoryUtil.findHotbar(stack -> stack.is(Items.ENCHANTED_GOLDEN_APPLE) || stack.is(Items.GOLDEN_APPLE));
			if (slot != -1) {
				gappleReturnSlot = mc.player.getInventory().getSelectedSlot();
				InventoryUtil.select(slot);
			}
		} else if (!using && gappleReturnSlot != -1) {
			InventoryUtil.select(gappleReturnSlot);
			gappleReturnSlot = -1;
		}
	}
}
