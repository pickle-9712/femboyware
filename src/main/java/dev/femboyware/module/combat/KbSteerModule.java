package dev.femboyware.module.combat;

import dev.femboyware.event.Render3DEvent;
import dev.femboyware.setting.BoolSetting;
import dev.femboyware.setting.EnumSetting;
import dev.femboyware.setting.NumberSetting;
import dev.femboyware.util.RenderUtil;
import net.minecraft.core.BlockPos;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * Reverse KB Displace's trick, aimed: your sprint hits send them where you choose instead of
 * straight back. The server works out the sprint push from the way it thinks you face, so facing the
 * right way for that one hit (worked out with the push away from where you stand) sends them along
 * any line you like: off the nearest edge, into lava or fire, or into a wall to keep a combo going.
 * Same Flick and Packet ways as Reverse KB Displace; when it's on it's used instead of it.
 */
public class KbSteerModule extends ReverseKbDisplaceModule {
	public enum Goal { AUTO, DROP, HAZARD, COBWEB, WALL }
	public enum Fallback { TOWARDS_YOU, NORMAL }

	private static final int DIRECTIONS = 32;
	/** A sprint hit carries them about 1.5 to 2 blocks, so a cobweb further off than this gets missed. */
	private static final double WEB_REACH = 2.2;
	private static final java.util.function.Predicate<net.minecraft.world.item.ItemStack> WEB = s -> s.is(net.minecraft.world.item.Items.COBWEB);
	private static final java.util.function.Predicate<net.minecraft.world.item.ItemStack> EGG = s -> s.is(net.minecraft.world.item.Items.CREEPER_SPAWN_EGG);

	private final EnumSetting<Goal> goal = add(new EnumSetting<>("Steer To",
		"Auto: off an edge, into a cobweb, or into lava, fire and the like if there's one near, else into a wall. Drop: only edges. Hazard: only lava, fire, cactus and the like. Cobweb: only cobwebs, so they're stuck for your next hits. Wall: pin them on the nearest wall for combos", Goal.AUTO));
	private final NumberSetting search = add(new NumberSetting("Search", "How far from them to look for an edge, hazard or wall", 6, 2, 12, 0.5));
	private final NumberSetting minDrop = add(new NumberSetting("Min Drop", "An edge counts when the fall past it is at least this many blocks (into the void always counts)", 4, 2, 30, 1));
	private final EnumSetting<Fallback> fallback = add(new EnumSetting<>("Fallback", "With nothing to steer them into: Towards You (as Reverse KB Displace) or a Normal hit", Fallback.TOWARDS_YOU));
	private final BoolSetting placeWebs = add(new BoolSetting("Place Webs", "Puts a cobweb from your hotbar next to the player you're fighting (on the side your hits push them), then your hits steer them into it", true));
	private final BoolSetting creepers = add(new BoolSetting("Creepers", "With Creeper Aura on, spawns a creeper (spawn egg from your hotbar) in the cobweb before they're hit into it; Creeper Aura's Max Self Damage still counts", true)).visibleWhen(placeWebs::get);
	private final NumberSetting placeDelay = add(new NumberSetting("Place Delay", "Milliseconds between placing cobwebs and creepers", 300, 0, 2000, 50)).visibleWhen(placeWebs::get);
	private final BoolSetting show = add(new BoolSetting("Show", "Draw where the player you're looking at would be sent", true));

	/** Where a player was last found to be steered: their id, the spot and what it is. */
	private int shownId = -1;
	private Vec3 shownSpot;
	private String shownWhat;
	private long shownAt;

	public KbSteerModule() {
		super("KB Steer", "Your hits knock people where you choose: off edges, into cobwebs, lava or walls");
	}

	@Override
	public String getInfo() {
		return goal.getDisplayName();
	}

	private record Spot(Vec3 pos, String what, double score) {}

	@Override
	protected float pushYaw(Entity target) {
		Spot spot = find(target);
		if (spot == null) {
			if (fallback.is(Fallback.NORMAL)) {
				say("normal hit: nothing to steer them into");
				return Float.NaN;
			}
			say("nothing to steer them into, so towards you");
			return super.pushYaw(target);
		}
		say("steering " + target.getName().getString() + " to the " + spot.what + " " + round(Math.sqrt(spot.pos.distanceToSqr(target.getX(), spot.pos.y, target.getZ()))) + " blocks off");
		return yawToSend(target, spot.pos.x - target.getX(), spot.pos.z - target.getZ());
	}

	/** The best place round {@code target} to send them, or null. */
	private Spot find(Entity target) {
		Spot best = null;
		Vec3 from = target.position();
		double reach = search.get();
		for (int i = 0; i < DIRECTIONS; i++) {
			double angle = Math.PI * 2 * i / DIRECTIONS;
			double dx = Math.cos(angle), dz = Math.sin(angle);
			for (double r = 0.6; r <= reach; r += 0.4) {
				Vec3 at = from.add(dx * r, 0, dz * r);
				BlockPos feet = BlockPos.containing(at.x, from.y + 0.1, at.z);
				// A wall: they'd stop here
				if (solid(feet) || solid(feet.above())) {
					if (goal.is(Goal.AUTO) || goal.is(Goal.WALL)) best = better(best, new Spot(at, "wall", r + (goal.is(Goal.AUTO) ? 100 : 0)));
					break;
				}
				if ((goal.is(Goal.AUTO) || goal.is(Goal.HAZARD)) && (hazard(feet) || hazard(feet.below()))) {
					best = better(best, new Spot(at, "hazard", r));
					break;
				}
				if (goal.is(Goal.AUTO) || goal.is(Goal.DROP)) {
					int drop = drop(feet);
					if (drop >= minDrop.getInt()) {
						// Just past the edge, so they're sent over it rather than to it
						best = better(best, new Spot(from.add(dx * (r + 0.6), 0, dz * (r + 0.6)), drop == Integer.MAX_VALUE ? "void" : "drop", r));
						break;
					}
				}
			}
		}
		// Cobwebs near enough to be hit into: in one they're stuck for the next hits. Aimed at the middle of the
		// block; with Place Webs they come before anything else, and one with a creeper in it before those
		if (goal.is(Goal.AUTO) || goal.is(Goal.COBWEB)) {
			for (BlockPos pos : BlockPos.betweenClosed(target.blockPosition().offset(-3, 0, -3), target.blockPosition().offset(3, 1, 3))) {
				if (!web(pos)) continue;
				Vec3 centre = new Vec3(pos.getX() + 0.5, from.y, pos.getZ() + 0.5);
				double r = Math.hypot(centre.x - from.x, centre.z - from.z);
				if (r < 0.4 || r > WEB_REACH || blocked(from, centre)) continue;
				double score = r - (placeWebs.get() ? 20 : 0) - (creeperIn(pos) ? 10 : 0);
				best = better(best, new Spot(centre, "cobweb", score));
			}
		}
		return best;
	}

	/** A wall between them and {@code to}. */
	private boolean blocked(Vec3 from, Vec3 to) {
		Vec3 mid = from.lerp(to, 0.5);
		BlockPos pos = BlockPos.containing(mid.x, from.y + 0.1, mid.z);
		return solid(pos) || solid(pos.above());
	}

	private boolean creeperIn(BlockPos pos) {
		return !mc.level.getEntitiesOfClass(net.minecraft.world.entity.monster.Creeper.class, new AABB(pos).inflate(0.3), Entity::isAlive).isEmpty();
	}

	private static Spot better(Spot a, Spot b) {
		return a == null || b.score < a.score ? b : a;
	}

	private boolean solid(BlockPos pos) {
		BlockState state = mc.level.getBlockState(pos);
		return !state.getCollisionShape(mc.level, pos).isEmpty() && !hazard(pos);
	}

	private boolean web(BlockPos pos) {
		return mc.level.getBlockState(pos).is(Blocks.COBWEB);
	}

	private boolean hazard(BlockPos pos) {
		BlockState state = mc.level.getBlockState(pos);
		return state.is(Blocks.LAVA) || state.is(BlockTags.FIRE) || state.is(Blocks.MAGMA_BLOCK) || state.is(Blocks.CACTUS)
			|| state.is(Blocks.SWEET_BERRY_BUSH) || state.is(Blocks.POWDER_SNOW) || state.is(Blocks.WITHER_ROSE)
			|| state.is(BlockTags.CAMPFIRES) || state.is(Blocks.POINTED_DRIPSTONE);
	}

	/** Blocks of air under {@code feet} before anything to stand on; MAX_VALUE into the void. */
	private int drop(BlockPos feet) {
		int fall = 0;
		for (BlockPos pos = feet.below(); fall < 64; pos = pos.below(), fall++) {
			if (pos.getY() < mc.level.getMinY()) return Integer.MAX_VALUE;
			if (!mc.level.getBlockState(pos).getCollisionShape(mc.level, pos).isEmpty() || !mc.level.getFluidState(pos).isEmpty()) return fall;
		}
		return fall;
	}

	// ---------------------------------------------------------------- Place Webs

	private final dev.femboyware.util.Timer placeTimer = new dev.femboyware.util.Timer();

	/** A cobweb (and a creeper in it with Creeper Aura) next to whoever you're fighting, one thing a tick. */
	private void prepare() {
		if (!placeWebs.get() || holding() || mc.gameMode == null || !placeTimer.passed(placeDelay.getInt())) return;
		if (!goal.is(Goal.AUTO) && !goal.is(Goal.COBWEB)) return;
		net.minecraft.world.entity.LivingEntity target = fighting();
		if (target == null || !target.onGround()) return;
		BlockPos web = usableWeb(target);
		if (web == null) {
			BlockPos spot = webSpot(target);
			if (spot == null || !webTimer.passed(1000) || !dev.femboyware.util.PlaceUtil.canPlace(spot, false)) return;
			var click = dev.femboyware.util.BlockUtil.getPlacement(spot, dev.femboyware.util.Grim.on());
			if (click != null && use(click, WEB)) {
				say("put a cobweb by " + target.getName().getString());
				placeTimer.reset();
				webTimer.reset();
			}
			return;
		}
		if (!creepers.get() || !dev.femboyware.FemboyWare.isEnabled(CreeperAuraModule.class) || creeperIn(web)) return;
		if (dev.femboyware.util.InventoryUtil.findHotbar(EGG) < 0 && !EGG.test(mc.player.getOffhandItem())) return;
		if (!dev.femboyware.FemboyWare.getModules().get(CreeperAuraModule.class).selfSafe(Vec3.atBottomCenterOf(web))) return;
		if (mc.player.getEyePosition().distanceTo(Vec3.atCenterOf(web)) > 4.5) return;
		// An egg used on a cobweb spawns the creeper inside it
		var click = new net.minecraft.world.phys.BlockHitResult(Vec3.atCenterOf(web), net.minecraft.core.Direction.UP, web, false);
		if (use(click, EGG)) {
			say("put a creeper in the cobweb");
			placeTimer.reset();
		}
	}

	/** Who you're fighting: the nearest player, or with Players Only off the nearest mob too (never a creeper). */
	private net.minecraft.world.entity.LivingEntity fighting() {
		net.minecraft.world.entity.LivingEntity best = dev.femboyware.util.TargetUtil.closestPlayer(5.5);
		if (playersOnly()) return best;
		double bestDistance = best == null ? 5.5 * 5.5 : mc.player.distanceToSqr(best);
		for (var mob : mc.level.getEntitiesOfClass(net.minecraft.world.entity.Mob.class, mc.player.getBoundingBox().inflate(5.5), Entity::isAlive)) {
			if (mob instanceof net.minecraft.world.entity.monster.Creeper) continue;
			double distance = mc.player.distanceToSqr(mob);
			if (distance < bestDistance) {
				bestDistance = distance;
				best = mob;
			}
		}
		return best;
	}

	private final dev.femboyware.util.Timer webTimer = new dev.femboyware.util.Timer();

	/**
	 * Right clicks {@code click} with {@code item} from the hotbar or offhand, without swinging: a swing
	 * resets your attack charge on the server, and the next hit would land weak, with no sprint push.
	 */
	private boolean use(net.minecraft.world.phys.BlockHitResult click, java.util.function.Predicate<net.minecraft.world.item.ItemStack> item) {
		if (dev.femboyware.util.Grim.on()) {
			// Grim: only where the rotation the server already has looks, no look packet of its own
			click = dev.femboyware.util.Grim.placement(click);
			if (click == null) return false;
		}
		var target = click;
		boolean look = !dev.femboyware.util.Grim.on();
		if (item.test(mc.player.getOffhandItem())) {
			if (look) dev.femboyware.util.PlaceUtil.lookAt(target.getLocation());
			mc.gameMode.useItemOn(mc.player, net.minecraft.world.InteractionHand.OFF_HAND, target);
			return true;
		}
		int slot = dev.femboyware.util.InventoryUtil.findHotbar(item);
		if (slot < 0) return false;
		return dev.femboyware.util.InventoryUtil.withSlot(slot, dev.femboyware.util.InventoryUtil.SwitchMode.SILENT, () -> {
			if (look) dev.femboyware.util.PlaceUtil.lookAt(target.getLocation());
			mc.gameMode.useItemOn(mc.player, net.minecraft.world.InteractionHand.MAIN_HAND, target);
		});
	}

	/** A cobweb by them near enough to hit them into, or null. */
	private BlockPos usableWeb(Entity target) {
		Vec3 from = target.position();
		for (BlockPos pos : BlockPos.betweenClosed(target.blockPosition().offset(-3, 0, -3), target.blockPosition().offset(3, 1, 3))) {
			if (!web(pos)) continue;
			double r = Math.hypot(pos.getX() + 0.5 - from.x, pos.getZ() + 0.5 - from.z);
			if (r >= 0.4 && r <= WEB_REACH && !blocked(from, new Vec3(pos.getX() + 0.5, from.y, pos.getZ() + 0.5))) return pos.immutable();
		}
		return null;
	}

	/** Where to put a cobweb: 1-2 blocks from them, as near as can be to straight away from you (where hits push them anyway). */
	private BlockPos webSpot(Entity target) {
		Vec3 from = target.position();
		Vec3 away = new Vec3(from.x - mc.player.getX(), 0, from.z - mc.player.getZ());
		away = away.lengthSqr() < 1e-4 ? new Vec3(1, 0, 0) : away.normalize();
		BlockPos best = null;
		double bestScore = Double.MAX_VALUE;
		for (int i = 0; i < 16; i++) {
			double angle = Math.PI * 2 * i / 16;
			Vec3 dir = new Vec3(Math.cos(angle), 0, Math.sin(angle));
			for (double d : new double[] {1.4, 1.8}) {
				Vec3 at = from.add(dir.scale(d));
				BlockPos pos = BlockPos.containing(at.x, from.y + 0.1, at.z);
				if (pos.equals(target.blockPosition())) continue;
				Vec3 centre = new Vec3(pos.getX() + 0.5, from.y, pos.getZ() + 0.5);
				double r = Math.hypot(centre.x - from.x, centre.z - from.z);
				if (r < 1 || r > 2) continue;
				BlockState state = mc.level.getBlockState(pos);
				if (!state.canBeReplaced() || !state.getFluidState().isEmpty()) continue;
				if (mc.level.getBlockState(pos.below()).getCollisionShape(mc.level, pos.below()).isEmpty()) continue;
				if (blocked(from, centre) || mc.player.getBoundingBox().intersects(new AABB(pos))) continue;
				if (mc.player.getEyePosition().distanceTo(Vec3.atCenterOf(pos)) > 4.5) continue;
				double score = Math.acos(Math.max(-1, Math.min(1, dir.dot(away)))) + Math.abs(r - 1.5);
				if (score < bestScore) {
					bestScore = score;
					best = pos;
				}
			}
		}
		return best;
	}

	@Override
	public void onTick() {
		super.onTick();
		if (mc.player != null && mc.level != null) prepare();
		if (!show.get() || mc.player == null) return;
		// Whoever's under your crosshair, or failing that the nearest player in reach
		Player player = mc.crosshairPickEntity instanceof Player under && under != mc.player ? under : dev.femboyware.util.TargetUtil.closestPlayer(4.5);
		if (player == null) {
			shownId = -1;
			return;
		}
		Spot spot = find(player);
		shownId = player.getId();
		shownSpot = spot == null ? null : spot.pos;
		shownWhat = spot == null ? null : spot.what;
		shownAt = System.currentTimeMillis();
	}

	@Override
	public void onRender3D(Render3DEvent event) {
		if (!show.get() || shownId < 0 || shownSpot == null || System.currentTimeMillis() - shownAt > 500) return;
		Entity target = mc.level.getEntity(shownId);
		if (target == null) return;
		Vec3 from = target.position().add(0, 0.1, 0);
		Vec3 to = new Vec3(shownSpot.x, from.y, shownSpot.z);
		int color = switch (shownWhat) {
			case "wall" -> 0xFF66CCFF;
			case "hazard" -> 0xFFFF8844;
			case "cobweb" -> 0xFFEEEEEE;
			default -> 0xFFFF4466;
		};
		RenderUtil.drawLine(event, from, to, color, 2f, true);
		RenderUtil.drawBox(event, new AABB(to.x - 0.25, to.y, to.z - 0.25, to.x + 0.25, to.y + 0.05, to.z + 0.25), color & 0x55FFFFFF, color, 1.5f, true);
	}
}
