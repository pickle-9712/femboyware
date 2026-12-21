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
	public enum Goal { AUTO, DROP, HAZARD, WALL }
	public enum Fallback { TOWARDS_YOU, NORMAL }

	private static final int DIRECTIONS = 32;

	private final EnumSetting<Goal> goal = add(new EnumSetting<>("Steer To",
		"Auto: off an edge or into lava, fire and the like if there's one near, else into a wall. Drop: only edges. Hazard: only lava, fire, cactus and the like. Wall: pin them on the nearest wall for combos", Goal.AUTO));
	private final NumberSetting search = add(new NumberSetting("Search", "How far from them to look for an edge, hazard or wall", 6, 2, 12, 0.5));
	private final NumberSetting minDrop = add(new NumberSetting("Min Drop", "An edge counts when the fall past it is at least this many blocks (into the void always counts)", 4, 2, 30, 1));
	private final EnumSetting<Fallback> fallback = add(new EnumSetting<>("Fallback", "With nothing to steer them into: Towards You (as Reverse KB Displace) or a Normal hit", Fallback.TOWARDS_YOU));
	private final BoolSetting show = add(new BoolSetting("Show", "Draw where the player you're looking at would be sent", true));

	/** Where a player was last found to be steered: their id, the spot and what it is. */
	private int shownId = -1;
	private Vec3 shownSpot;
	private String shownWhat;
	private long shownAt;

	public KbSteerModule() {
		super("KB Steer", "Your hits knock people where you choose: off edges, into lava, into walls");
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
		return best;
	}

	private static Spot better(Spot a, Spot b) {
		return a == null || b.score < a.score ? b : a;
	}

	private boolean solid(BlockPos pos) {
		BlockState state = mc.level.getBlockState(pos);
		return !state.getCollisionShape(mc.level, pos).isEmpty() && !hazard(pos);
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

	@Override
	public void onTick() {
		super.onTick();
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
			default -> 0xFFFF4466;
		};
		RenderUtil.drawLine(event, from, to, color, 2f, true);
		RenderUtil.drawBox(event, new AABB(to.x - 0.25, to.y, to.z - 0.25, to.x + 0.25, to.y + 0.05, to.z + 0.25), color & 0x55FFFFFF, color, 1.5f, true);
	}
}
