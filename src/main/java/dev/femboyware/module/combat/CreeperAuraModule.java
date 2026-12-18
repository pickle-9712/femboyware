package dev.femboyware.module.combat;

import dev.femboyware.FemboyWare;
import dev.femboyware.module.Category;
import dev.femboyware.module.Module;
import dev.femboyware.setting.BoolSetting;
import dev.femboyware.setting.EnumSetting;
import dev.femboyware.setting.NumberSetting;
import dev.femboyware.util.BlockUtil;
import dev.femboyware.util.DamageCalculator;
import dev.femboyware.util.InventoryUtil;
import dev.femboyware.util.InventoryUtil.SwitchMode;
import dev.femboyware.util.PlaceUtil;
import dev.femboyware.util.Rotation;
import dev.femboyware.util.TargetUtil;
import dev.femboyware.util.Timer;
import java.util.HashMap;
import java.util.Map;
import java.util.function.Predicate;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.protocol.game.ServerboundPlayerCommandPacket;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.monster.Creeper;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

/**
 * Creeper Aura: blows your target up with creeper spawn eggs.
 * <ul>
 * <li>Spawn On Enemy: webs their feet, then spawns a creeper in the web. They're the nearest player, so
 * it locks onto them and swells (30 ticks), and the web keeps them in the blast.</li>
 * <li>Launch: spawns a creeper on the block in front of you towards them and sprint-hits it at them.
 * A sprint hit pushes along your look direction, so the hit is sent looking from the creeper to them.</li>
 * <li>Knock To Enemy: any creeper in reach that's lined up between you and them gets hit towards them.
 * A creeper already swelling at them keeps swelling at them after the hit (the fuse remembers its target
 * while they're within 7 blocks).</li>
 * <li>Ignite: with flint and steel or a fire charge, lights creepers near them (an ignited creeper
 * explodes after 30 ticks whatever it targets).</li>
 * <li>TNT Chain: while a creeper by them is swelling, puts TNT next to them. The creeper's blast primes
 * it with a short fuse (10-29 ticks), so a second blast lands after their totem pops.</li>
 * </ul>
 */
public class CreeperAuraModule extends Module {
	private static final Predicate<ItemStack> EGG = stack -> stack.is(Items.CREEPER_SPAWN_EGG);
	private static final Predicate<ItemStack> WEB = stack -> stack.is(Items.COBWEB);
	private static final Predicate<ItemStack> TNT = stack -> stack.is(Items.TNT);
	private static final Predicate<ItemStack> IGNITER = stack -> stack.is(Items.FLINT_AND_STEEL) || stack.is(Items.FIRE_CHARGE);
	private static final float CREEPER_POWER = 3f;
	private static final Direction[] SIDES = {Direction.NORTH, Direction.SOUTH, Direction.EAST, Direction.WEST};

	private final NumberSetting targetRange = add(new NumberSetting("Target Range", "How far away targets can be", 7, 3, 12, 0.5));
	private final BoolSetting teamCheck = add(new BoolSetting("Team Check", "Leave players on your team alone (same scoreboard team, name colour or helmet colour)", false));
	private final NumberSetting placeRange = add(new NumberSetting("Place Range", "How far you reach to spawn creepers and place webs and TNT", 4.5, 2, 6, 0.1));
	private final BoolSetting spawnOnEnemy = add(new BoolSetting("Spawn On Enemy", "Spawns creepers at their feet. They lock onto the nearest player (them) and swell", true));
	private final BoolSetting webFirst = add(new BoolSetting("Web First", "Webs their feet before spawning a creeper there, so they can't walk out of the blast. The creeper spawns inside the web", true).visibleWhen(spawnOnEnemy::get));
	private final BoolSetting launch = add(new BoolSetting("Launch", "Spawns a creeper on the block in front of you towards them and sprint-hits it at them", true));
	private final NumberSetting launchMin = add(new NumberSetting("Launch Min", "Closest they can be for a launch (blocks)", 2.5, 1, 6, 0.5).visibleWhen(launch::get));
	private final NumberSetting launchMax = add(new NumberSetting("Launch Max", "Farthest they can be for a launch (blocks)", 7, 3, 12, 0.5).visibleWhen(launch::get));
	private final BoolSetting knock = add(new BoolSetting("Knock To Enemy", "Hits creepers in reach towards them when they're lined up between you and them", true));
	private final NumberSetting knockAngle = add(new NumberSetting("Knock Angle", "How far off the line you -> creeper -> them a creeper can be and still get hit (degrees)", 60, 10, 180, 5).visibleWhen(knock::get));
	private final NumberSetting maxHits = add(new NumberSetting("Max Hits", "Hits per creeper (each one takes health off it)", 2, 1, 5, 1).visibleWhen(knock::get));
	private final BoolSetting sprintHit = add(new BoolSetting("Sprint Hit", "Sends sprinting before a knock hit, so the hit pushes along your look (towards them) and much further", true).visibleWhen(knock::get));
	private final BoolSetting ignite = add(new BoolSetting("Ignite", "Lights creepers near them with flint and steel or a fire charge from your hotbar: they explode in 30 ticks whoever they target", true));
	private final BoolSetting tntChain = add(new BoolSetting("TNT Chain", "Puts TNT next to them while a creeper by them swells; the blast primes it for a second blast after their totem pops", true));
	private final NumberSetting maxCreepers = add(new NumberSetting("Max Creepers", "Stops spawning while this many creepers are near them", 2, 1, 8, 1));
	private final NumberSetting spawnDelay = add(new NumberSetting("Spawn Delay", "Milliseconds between creepers", 400, 0, 3000, 50));
	private final NumberSetting maxSelfDamage = add(new NumberSetting("Max Self Damage", "Won't spawn, launch or light a creeper whose blast would hit you for more than this (health points, after your armor)", 8, 0, 36, 0.5));
	private final BoolSetting rotate = add(new BoolSetting("Rotate", "Send a rotation packet before placing", true));
	private final BoolSetting grim = addGrim();
	private final EnumSetting<SwitchMode> switchMode = add(new EnumSetting<>("Switch", "How to switch to eggs, webs, TNT and igniters", SwitchMode.SILENT));

	private final Timer spawnTimer = new Timer();
	private final Timer placeTimer = new Timer();
	/** Creeper id to hits we gave it, and the tick of the last one (a creeper can't be hurt again for 10 ticks). */
	private final Map<Integer, Integer> hits = new HashMap<>();
	private final Map<Integer, Integer> lastHit = new HashMap<>();
	private final Map<Integer, Integer> lit = new HashMap<>();
	private final Map<Integer, Integer> chained = new HashMap<>();
	private int ticks;

	public CreeperAuraModule() {
		super("Creeper Aura", "Spawns creepers on your target, sprint-hits creepers at them, lights them and chains TNT", Category.ATTACK);
	}

	@Override
	protected void onEnable() {
		hits.clear();
		lastHit.clear();
		lit.clear();
		chained.clear();
	}

	@Override
	public void onTick() {
		if (mc.player == null || mc.level == null || mc.gameMode == null) return;
		ticks++;
		if (ticks % 200 == 0) forgetGone();
		Player target = TargetUtil.closestPlayer(targetRange.get(), teamCheck.get());
		if (target == null) return;

		// One action a tick, the time-critical ones first
		if (knock.get() && knockCreeper(target)) return;
		if (ignite.get() && igniteCreeper(target)) return;
		if (tntChain.get() && chainTnt(target)) return;
		if (!spawnTimer.passed(spawnDelay.get()) || nearCreepers(target) >= maxCreepers.get()) return;
		if (spawnOnEnemy.get() && spawnOn(target)) return;
		if (launch.get()) launchAt(target);
	}

	// ---- spawning ----

	private boolean spawnOn(Player target) {
		BlockPos feet = target.blockPosition();
		var state = mc.level.getBlockState(feet);
		boolean web = state.is(Blocks.COBWEB);
		if (!web && webFirst.get() && state.canBeReplaced() && InventoryUtil.findHotbar(WEB) >= 0 && placeTimer.passed(100)) {
			if (inPlaceRange(Vec3.atCenterOf(feet)) && PlaceUtil.placeInside(feet, WEB, switchMode.get(), rotate.get(), grim.get())) {
				placeTimer.reset();
				return true;
			}
		}
		BlockHitResult click;
		if (web || state.getCollisionShape(mc.level, feet).isEmpty() && !state.liquid()) {
			// The egg spawns inside a block with no collision (web, air, grass) when that block is clicked
			click = web ? new BlockHitResult(Vec3.atCenterOf(feet), Direction.UP, feet, false) : groundClick(feet);
		} else {
			return false;
		}
		if (click == null) return false;
		return spawn(click, Vec3.atBottomCenterOf(feet), target);
	}

	private void launchAt(Player target) {
		double dist = mc.player.distanceTo(target);
		if (dist < launchMin.get() || dist > launchMax.get() || mc.player.getAttackStrengthScale(0.5f) < 0.9f) return;
		Vec3 dir = target.position().subtract(mc.player.position()).multiply(1, 0, 1).normalize();
		BlockPos front = BlockPos.containing(mc.player.position().add(dir.scale(1.2)));
		if (!mc.level.getBlockState(front).getCollisionShape(mc.level, front).isEmpty()
			|| !mc.level.getBlockState(front.above()).getCollisionShape(mc.level, front.above()).isEmpty()) return;
		BlockHitResult click = groundClick(front);
		if (click == null) return;
		// After the knock it goes off by them, so that's where the blast is worked out
		spawn(click, target.position(), target);
	}

	/** Clicks the top of the block under {@code pos}, which spawns the creeper at {@code pos}. */
	private BlockHitResult groundClick(BlockPos pos) {
		BlockPos below = pos.below();
		if (mc.level.getBlockState(below).getCollisionShape(mc.level, below).isEmpty()) return null;
		return new BlockHitResult(new Vec3(pos.getX() + 0.5, pos.getY(), pos.getZ() + 0.5), Direction.UP, below, false);
	}

	private boolean spawn(BlockHitResult click, Vec3 blast, Player target) {
		if (!inPlaceRange(click.getLocation()) || !selfSafe(blast)) return false;
		if (InventoryUtil.findHotbar(EGG) < 0 && !EGG.test(mc.player.getOffhandItem())) return false;
		if (!PlaceUtil.interact(click, EGG, switchMode.get(), rotate.get())) return false;
		spawnTimer.reset();
		return true;
	}

	// ---- hitting ----

	private boolean knockCreeper(Player target) {
		double reach = dev.femboyware.util.Grim.reach(dev.femboyware.module.utility.ReachModule.entity(3));
		Vec3 eyes = mc.player.getEyePosition();
		for (Creeper creeper : creepers(eyes, reach + 2)) {
			int id = creeper.getId();
			if (hits.getOrDefault(id, 0) >= maxHits.get() || ticks - lastHit.getOrDefault(id, -100) < 11) continue;
			AABB box = creeper.getBoundingBox();
			Vec3 closest = new Vec3(
				Math.max(box.minX, Math.min(eyes.x, box.maxX)),
				Math.max(box.minY, Math.min(eyes.y, box.maxY)),
				Math.max(box.minZ, Math.min(eyes.z, box.maxZ)));
			if (eyes.distanceTo(closest) > reach) continue;
			Vec3 toTarget = target.position().subtract(creeper.position()).multiply(1, 0, 1);
			if (toTarget.length() < 1.5 || toTarget.length() > 12) continue;
			Vec3 toCreeper = creeper.position().subtract(mc.player.position()).multiply(1, 0, 1);
			if (toCreeper.lengthSqr() > 1e-4) {
				double cos = toCreeper.normalize().dot(toTarget.normalize());
				if (Math.toDegrees(Math.acos(Math.max(-1, Math.min(1, cos)))) > knockAngle.get()) continue;
			}
			// A swelling creeper knocked over to them goes off on them: check what we'd take there
			if (!selfSafe(target.position())) continue;
			if (mc.player.getAttackStrengthScale(0.5f) < 0.9f) return false;

			// Yaw from the creeper to them (that's where the sprint knock pushes), pitch at the creeper
			float yaw = Rotation.between(creeper.position(), target.position()).yaw();
			float pitch = Rotation.between(eyes, box.getCenter()).pitch();
			FemboyWare.getRotations().sendPacketRotation(new Rotation(yaw, pitch));
			boolean wasSprinting = mc.player.isSprinting();
			if (sprintHit.get()) {
				if (wasSprinting) send(ServerboundPlayerCommandPacket.Action.STOP_SPRINTING);
				send(ServerboundPlayerCommandPacket.Action.START_SPRINTING);
			}
			mc.gameMode.attack(mc.player, creeper);
			mc.player.swing(InteractionHand.MAIN_HAND);
			// The server drops your sprint after a sprint hit; put it back how the client has it
			if (sprintHit.get() && wasSprinting) send(ServerboundPlayerCommandPacket.Action.START_SPRINTING);
			hits.merge(id, 1, Integer::sum);
			lastHit.put(id, ticks);
			return true;
		}
		return false;
	}

	private void send(ServerboundPlayerCommandPacket.Action action) {
		mc.getConnection().send(new ServerboundPlayerCommandPacket(mc.player, action));
	}

	private boolean igniteCreeper(Player target) {
		int slot = InventoryUtil.findHotbar(IGNITER);
		boolean offhand = IGNITER.test(mc.player.getOffhandItem());
		if (slot < 0 && !offhand) return false;
		Vec3 eyes = mc.player.getEyePosition();
		double reach = dev.femboyware.util.Grim.reach(dev.femboyware.module.utility.ReachModule.entity(3));
		for (Creeper creeper : creepers(eyes, reach + 2)) {
			if (creeper.isIgnited() || lit.containsKey(creeper.getId())) continue;
			if (creeper.distanceTo(target) > 3 || eyes.distanceTo(creeper.getBoundingBox().getCenter()) > reach) continue;
			if (!selfSafe(creeper.position())) continue;
			InteractionHand hand = offhand ? InteractionHand.OFF_HAND : InteractionHand.MAIN_HAND;
			Runnable action = () -> {
				if (rotate.get()) PlaceUtil.lookAt(creeper.getBoundingBox().getCenter());
				//? if >=26.1 {
				/*mc.gameMode.interact(mc.player, creeper, new net.minecraft.world.phys.EntityHitResult(creeper), hand);
				*///?} else {
				mc.gameMode.interact(mc.player, creeper, hand);
				//?}
				mc.player.swing(hand);
			};
			if (offhand) action.run();
			else if (!InventoryUtil.withSlot(slot, switchMode.get(), action)) return false;
			lit.put(creeper.getId(), ticks);
			return true;
		}
		return false;
	}

	private boolean chainTnt(Player target) {
		if (!placeTimer.passed(100) || InventoryUtil.findHotbar(TNT) < 0 && !TNT.test(mc.player.getOffhandItem())) return false;
		for (Creeper creeper : creepers(target.position(), 4)) {
			boolean fusing = creeper.isIgnited() || creeper.getSwellDir() > 0;
			if (!fusing || creeper.getSwelling(1f) < 0.3f || chained.getOrDefault(creeper.getId(), 0) >= 2) continue;
			BlockPos feet = target.blockPosition();
			BlockPos best = null;
			double bestDist = Double.MAX_VALUE;
			for (BlockPos pos : new BlockPos[] {feet.relative(SIDES[0]), feet.relative(SIDES[1]), feet.relative(SIDES[2]), feet.relative(SIDES[3]), feet.above(2)}) {
				// Close enough to the creeper that its blast reaches the TNT through the air
				double toCreeper = Vec3.atCenterOf(pos).distanceTo(creeper.position());
				if (toCreeper > 3 || !inPlaceRange(Vec3.atCenterOf(pos)) || !PlaceUtil.canPlace(pos, true)) continue;
				if (BlockUtil.getPlacement(pos, grim.get() || dev.femboyware.util.Grim.on()) == null) continue;
				if (toCreeper < bestDist) {
					bestDist = toCreeper;
					best = pos;
				}
			}
			if (best != null && PlaceUtil.place(best, TNT, switchMode.get(), rotate.get(), grim.get())) {
				chained.merge(creeper.getId(), 1, Integer::sum);
				placeTimer.reset();
				return true;
			}
		}
		return false;
	}

	// ---- helpers ----

	private java.util.List<Creeper> creepers(Vec3 around, double range) {
		return mc.level.getEntitiesOfClass(Creeper.class, new AABB(around, around).inflate(range), Entity::isAlive);
	}

	private int nearCreepers(Player target) {
		return creepers(target.position(), 4).size();
	}

	private boolean inPlaceRange(Vec3 point) {
		return mc.player.getEyePosition().distanceTo(point) <= placeRange.get();
	}

	/** Whether a creeper blast at {@code at} would hit you for at most Max Self Damage. */
	private boolean selfSafe(Vec3 at) {
		float damage = DamageCalculator.explosionDamage(mc.player, mc.player.getBoundingBox(), at, CREEPER_POWER, false, false);
		return damage <= maxSelfDamage.get() && damage < mc.player.getHealth() + mc.player.getAbsorptionAmount();
	}

	private void forgetGone() {
		hits.keySet().removeIf(id -> mc.level.getEntity(id) == null);
		lastHit.keySet().removeIf(id -> mc.level.getEntity(id) == null);
		lit.keySet().removeIf(id -> mc.level.getEntity(id) == null);
		chained.keySet().removeIf(id -> mc.level.getEntity(id) == null);
	}
}
