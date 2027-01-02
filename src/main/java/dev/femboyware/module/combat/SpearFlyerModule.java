package dev.femboyware.module.combat;

import dev.femboyware.FemboyWare;
import dev.femboyware.event.PacketEvent;
import dev.femboyware.event.Render3DEvent;
import dev.femboyware.mixin.FireworkRocketEntityAccessor;
import dev.femboyware.module.Category;
import dev.femboyware.module.Module;
import dev.femboyware.setting.BoolSetting;
import dev.femboyware.setting.ColorSetting;
import dev.femboyware.setting.NumberSetting;
import dev.femboyware.util.ChatUtil;
import dev.femboyware.util.ElytraSim;
import dev.femboyware.util.FlightGrid;
import dev.femboyware.util.FlightPilot;
import dev.femboyware.util.FreeLook;
import dev.femboyware.util.HotbarRefill;
import dev.femboyware.util.InventoryUtil;
import dev.femboyware.util.InventoryUtil.SwitchMode;
import dev.femboyware.util.KeyUtil;
import dev.femboyware.util.RenderUtil;
import dev.femboyware.util.Rotation;
import dev.femboyware.util.TargetUtil;
import dev.femboyware.util.TickRate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.protocol.game.ClientboundDamageEventPacket;
import net.minecraft.network.protocol.game.ClientboundPlayerPositionPacket;
import net.minecraft.network.protocol.game.ServerboundPlayerCommandPacket;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.FireworkRocketEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.Fireworks;
import net.minecraft.world.item.component.KineticWeapon;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * Flies an elytra on rockets and spears people on the way past, again and again.
 *
 * <p>A charged spear hurts by how fast you close in along your look (about 1.2 times your speed in metres a
 * second for netherite), to anyone from 2 to 4.5 blocks ahead plus however far you fly that tick. So a run is
 * long and straight, just over their head, with the spear down well before; in reach, the look dips to their
 * chest for a tick or two and comes back up. Then out the other side, round, and in again.
 *
 * <p>The flying is {@link FlightPilot}'s: it never takes a look that hasn't got a way out, so everything
 * here only says where it would like to be.
 */
public class SpearFlyerModule extends Module {
	private static final int PRIORITY = 10_000;
	private static final long SECOND = 1_000_000_000L;
	/** What a spear reaches from and to, before what you fly in a tick is added. */
	private static final double NEAR = 2.15, FAR = 4.25;
	/** Heights to pass over somebody at, over the one set, when there's something in the way. */
	private static final double[] RAISES = {0, 0.6, 1.2, 1.8};

	private final NumberSetting range = add(new NumberSetting("Range", "How far away a target can be", 80, 16, 200, 1));
	private final NumberSetting height = add(new NumberSetting("Height", "How far over their feet to pass. Lower hits a little harder, higher keeps further from the ground", 2.8, 1.8, 4, 0.1));
	private final NumberSetting runLength = add(new NumberSetting("Run Length", "How far out to go before coming back at them: shorter hits more often, longer is steadier", 17, 12, 40, 1));
	private final NumberSetting turnSpeed = add(new NumberSetting("Turn Speed", "Degrees the head turns a tick at most", 45, 10, 180, 1));
	private final BoolSetting teamCheck = add(new BoolSetting("Team Check", "Leave players on your team alone", false));
	private final BoolSetting heal = add(new BoolSetting("Eat Gapples", "When you're low, go up out of reach and eat a golden apple before going on", true));
	private final NumberSetting healAt = add(new NumberSetting("Eat Below", "Health and absorption to go and eat at", 12, 2, 30, 0.5)).visibleWhen(heal::get);
	private final BoolSetting mace = add(new BoolSetting("Mace If Falling", "If you're ever knocked out of the glide over somebody, smash them with the mace on the way down. A mace can't smash while you glide", true));
	private final NumberSetting reserve = add(new NumberSetting("Keep Rockets", "With this few rockets left, stop attacking and stay up high", 6, 0, 64, 1));
	private final BoolSetting swapElytra = add(new BoolSetting("Swap Elytra", "Put an elytra on to take off, and a fresh one when it's nearly broken", true));
	private final BoolSetting pauseOthers = add(new BoolSetting("Pause Others", "While flying, keep other fighting modules and Timer from using your hands, head and speed. They carry on after", true));
	private final BoolSetting freeLook = add(new BoolSetting("Free Look", "Your mouse moves the camera while it flies", true));
	private final BoolSetting thirdPerson = add(new BoolSetting("Third Person", "Watch from behind while it flies", true)).visibleWhen(freeLook::get);
	private final BoolSetting render = add(new BoolSetting("Render", "Show where it's flying and who it's after", true));
	private final ColorSetting color = add(new ColorSetting("Color", "Colour of the path and target", 0xFFFF77C8)).visibleWhen(render::get);

	private final FlightGrid grid = new FlightGrid();
	private final FlightPilot pilot = new FlightPilot(grid);
	private final ElytraSim now = new ElytraSim(), ahead = new ElytraSim();
	private final Random random = new Random();

	private Player target;
	private Vec3 targetLast, targetVelocity = Vec3.ZERO;
	/** How fast the way they walk is turning, in radians a tick. */
	private double targetTurn;
	/** People with no clear run at them, until when to leave them be. */
	private final Map<Integer, Long> noWayIn = new HashMap<>();
	/** On a run: where over them it passes, and which way it goes. */
	private boolean running;
	private Vec3 pass = Vec3.ZERO, runWay = Vec3.ZERO;
	private int runTicks;
	/** Where the next run starts from. */
	private Vec3 start;
	private int startTicks;
	private Vec3 home = Vec3.ZERO;
	private double homeHeight;
	private Vec3 goal = Vec3.ZERO;

	/** When the spear went down, by the clock; 0 while it's up. */
	private long chargedSince;
	private boolean pressingUse, pressingJump;
	private boolean eating;
	private long lastRocket;
	private int rocketTicks;
	private boolean awaitingRocket;
	/** Ticks from using something to seeing it happen. */
	private double roundTrip = 3;
	private final Map<Integer, Integer> rocketAge = new HashMap<>();
	private int airTicks, glideTry;
	private boolean saidRockets, saidSpear, saidElytra, saidStuck;

	/** What it's done since it was turned on, for the module list and for finding out what went wrong. */
	private int strikes, landings, setbacks, noWays;
	private volatile int hits;
	private volatile long lastHit;
	private boolean wasFlying;

	public SpearFlyerModule() {
		super("Spear Flyer", "Flies your elytra on rockets and spears people at full speed, flat over their heads, turning round for another go each time. Never lands or hits anything", Category.ATTACK);
	}

	@Override
	public boolean persistsEnabled() {
		return false;
	}

	@Override
	public String getInfo() {
		String what = eating ? "eating" : target == null ? "looking" : target.getName().getString();
		return hits == 0 ? what : what + " " + hits + (hits == 1 ? " hit" : " hits");
	}

	@Override
	protected void onEnable() {
		target = null;
		targetLast = null;
		running = eating = awaitingRocket = wasFlying = false;
		saidRockets = saidSpear = saidElytra = saidStuck = false;
		start = null;
		strikes = landings = setbacks = hits = missed = noWays = 0;
		worstMiss = 0;
		expected = null;
		lastRocket = chargedSince = 0;
		noWayIn.clear();
		rocketAge.clear();
		if (nullCheck()) return;
		home = mc.player.position();
		if (bestSpear() < 0) ChatUtil.info("Spear Flyer: put a spear in your hotbar");
	}

	@Override
	protected void onDisable() {
		if (!nullCheck()) {
			lowerSpear();
			FemboyWare.LOGGER.info("Spear Flyer: {} passes, {} hits, {} landings, {} setbacks, {} times no way in; off course {} times, by {} at most", strikes, hits, landings, setbacks, noWays, missed, String.format("%.2f", worstMiss));
		}
		release();
		target = null;
	}

	private void release() {
		if (pressingUse) KeyUtil.sync(mc.options.keyUse);
		if (pressingJump) KeyUtil.sync(mc.options.keyJump);
		pressingUse = pressingJump = false;
	}

	/** Whether another module has to keep still: your hands and head are this one's while it flies. */
	public boolean silences(Module module) {
		if (!isEnabled() || !pauseOthers.get() || module == this) return false;
		if (module instanceof AutoTotemModule || module instanceof OffhandModule) return false;
		return switch (module.getCategory()) {
			case ATTACK, LEGIT, PROTECT, RAGE -> true;
			default -> module instanceof dev.femboyware.module.movement.InfiniteElytraModule || module instanceof dev.femboyware.module.movement.AutoElytraSwapModule
				|| module instanceof dev.femboyware.module.movement.AutoElytraPilotModule || module instanceof dev.femboyware.module.utility.AutoEatModule
				|| module instanceof dev.femboyware.module.utility.AutoLandModule;
		};
	}

	/** Whether Timer should leave the game at its normal speed: the flight is worked out for that. */
	public boolean holdsTimer() {
		return isEnabled() && pauseOthers.get();
	}

	// ---------------------------------------------------------------- the loop

	@Override
	public void onPacketReceive(PacketEvent event) {
		if (event.getPacket() instanceof ClientboundDamageEventPacket damage && mc.player != null && damage.sourceCauseId() == mc.player.getId() && damage.entityId() != mc.player.getId()) {
			hits++;
			lastHit = System.nanoTime();
		} else if (event.getPacket() instanceof ClientboundPlayerPositionPacket) setbacks++;
	}

	@Override
	public void onTick() {
		if (mc.player.isDeadOrDying()) {
			setEnabled(false);
			return;
		}
		if (pressingJump) {
			KeyUtil.sync(mc.options.keyJump);
			pressingJump = false;
		}
		HotbarRefill.tick(Items.FIREWORK_ROCKET);
		grid.begin(mc.player.getX(), mc.player.getY(), mc.player.getZ());
		trackRockets();
		pickTarget();
		if (swapElytra.get()) wearElytra();
		if (freeLook.get()) FreeLook.hold(thirdPerson.get(), true);
		if (mc.player.isFallFlying()) {
			wasFlying = true;
			airTicks = 0;
			fly();
			return;
		}
		if (wasFlying && mc.player.onGround()) {
			landings++;
			wasFlying = false;
			FemboyWare.LOGGER.info("Spear Flyer: touched the ground at {}", mc.player.blockPosition().toShortString());
		}
		running = false;
		start = null;
		lowerSpear();
		takeOff();
	}

	/** Who to go for: the one it's on while there's a way at them, otherwise the nearest with one. */
	private void pickTarget() {
		long time = System.nanoTime();
		noWayIn.values().removeIf(until -> time > until);
		Player next = target;
		if (next == null || !TargetUtil.isValid(next, teamCheck.get()) || next.distanceTo(mc.player) > range.get() + 24 || noWayIn.containsKey(next.getId())) {
			List<Player> players = new ArrayList<>();
			for (Player player : mc.level.players()) {
				if (TargetUtil.isValid(player, teamCheck.get()) && player.distanceTo(mc.player) <= range.get() && !noWayIn.containsKey(player.getId())) players.add(player);
			}
			players.sort(Comparator.comparingDouble(player -> player.distanceToSqr(mc.player)));
			next = players.isEmpty() ? null : players.get(0);
		}
		if (next != target) {
			target = next;
			targetLast = null;
			targetVelocity = Vec3.ZERO;
			targetTurn = 0;
			running = false;
			start = null;
		}
		if (target == null) return;
		Vec3 at = target.position();
		if (targetLast != null) {
			Vec3 step = at.subtract(targetLast);
			// A pearl or a teleport isn't walking
			Vec3 before = targetVelocity;
			targetVelocity = step.length() > 4 ? Vec3.ZERO : before.scale(0.4).add(step.scale(0.6));
			double turned = 0;
			if (before.horizontalDistance() > 0.08 && targetVelocity.horizontalDistance() > 0.08) {
				turned = Math.atan2(targetVelocity.z, targetVelocity.x) - Math.atan2(before.z, before.x);
				if (turned > Math.PI) turned -= Math.PI * 2;
				else if (turned < -Math.PI) turned += Math.PI * 2;
				// Turning on the spot isn't going round in a circle
				if (Math.abs(turned) > 0.6) turned = 0;
			}
			targetTurn = targetTurn * 0.7 + turned * 0.3;
		}
		targetLast = at;
		home = at;
	}

	/**
	 * Where they'll be for the server in {@code ticks}, when what we see is already behind: on the way they're
	 * going, curving if they curve, though less and less sure of it.
	 */
	private Vec3 targetIn(double ticks) {
		double x = 0, z = 0, turn = targetTurn, way = Math.atan2(targetVelocity.z, targetVelocity.x), speed = targetVelocity.horizontalDistance();
		double left = ticks + roundTrip + 2;
		double y = targetVelocity.y * Math.min(left, 6);
		for (; left > 0; left--) {
			double part = Math.min(1, left);
			way += turn * part;
			turn *= 0.97;
			x += Math.cos(way) * speed * part;
			z += Math.sin(way) * speed * part;
		}
		Vec3 move = new Vec3(x, y, z);
		if (move.length() > 8) move = move.normalize().scale(8);
		return target.position().add(move);
	}

	private void fly() {
		Player me = mc.player;
		now.x = me.getX();
		now.y = me.getY();
		now.z = me.getZ();
		Vec3 motion = me.getDeltaMovement();
		now.vx = motion.x;
		now.vy = motion.y;
		now.vz = motion.z;
		now.yaw = me.getYRot();
		now.pitch = me.getXRot();
		now.boost = Math.max(0, rocketTicks);
		// Past its shortest, it may go on for up to 11 ticks more; one that's on its way may turn up any moment
		pilot.otherBoost = rocketAge.isEmpty() ? awaitingRocket && rocketOnItsWay() ? 15 : -1 : rocketTicks < 8 ? Math.max(1, rocketTicks + 11) : -1;
		checkModel();
		now.gravity = me.getGravity();

		boolean supplied = rockets() > reserve.getInt();
		if (!supplied && !saidRockets) {
			saidRockets = true;
			ChatUtil.info("Spear Flyer: nearly out of rockets, so it's staying up high. Get more or turn it off");
		} else if (supplied) saidRockets = false;
		boolean spear = bestSpear() >= 0;
		if (!spear && !saidSpear) {
			saidSpear = true;
			ChatUtil.info("Spear Flyer: no spear in your hotbar");
		} else if (spear) saidSpear = false;
		eating = heal.get() && hungry();

		Rotation strike = null;
		if (target == null || !supplied || !spear || eating) {
			running = false;
			start = null;
			goal = circle(eating || !supplied ? 24 : 8, eating ? 30 : 18);
		} else strike = hunt();

		float turn = turnSpeed.getFloat();
		if (strike != null) look(strike.yaw(), strike.pitch(), turn);
		else {
			pilot.steer(now, goal.x, goal.y, goal.z, turn, rocketIn(), running ? 0.35 : 1);
			// It had to turn off: no use carrying on with a run that's bent
			if (running && Math.abs(Mth.wrapDegrees(pilot.yaw - (float) Math.toDegrees(Math.atan2(-runWay.x, runWay.z)))) > 60) running = false;
			look(pilot.yaw, pilot.pitch, turn);
		}
		// Before the spear: lighting one takes the spear down
		if (strike == null && wantsRocket()) lightRocket();
		else if (eating) eat();
		else if (spear && target != null) holdSpear();
		else lowerSpear();
	}

	private void look(float yaw, float pitch, float turn) {
		Rotation from = new Rotation(mc.player.getYRot(), mc.player.getXRot());
		FemboyWare.getRotations().request(from.stepTowards(new Rotation(yaw, pitch), turn, turn), PRIORITY, 180, true);
		if (!mc.player.isFallFlying()) return;
		ahead.copy(now).fly(yaw, pitch, turn);
		expected = new Vec3(ahead.x, ahead.y, ahead.z);
	}

	/** Where this tick should have got it to, to hold the sums to what really happens. */
	private Vec3 expected;
	private double worstMiss;
	private int missed;

	/** Something pushed it, or the server moved it: that, or the flight isn't worked out right. */
	private void checkModel() {
		if (expected == null) return;
		double miss = expected.distanceTo(mc.player.position());
		expected = null;
		if (miss < 0.05) return;
		missed++;
		worstMiss = Math.max(worstMiss, miss);
	}

	// ---------------------------------------------------------------- hunting

	/** Works out where to go next to hit them; a look when this is the moment for it. */
	private Rotation hunt() {
		if (running) {
			runTicks++;
			Vec3 to = pass.subtract(now.x, now.y, now.z);
			double left = to.x * runWay.x + to.z * runWay.z;
			if (left < 0.5 || runTicks > 80) {
				running = false;
				start = null;
			} else {
				// They move: keep it over where they'll be when it gets there, until there's no time to
				double ticks = left / Math.max(0.8, now.speed());
				Vec3 at = targetIn(Math.min(ticks, 15));
				Vec3 moved = new Vec3(at.x, at.y + pass.y - lastFeet, at.z);
				if (left > 3 && grid.fits(moved.x, moved.y, moved.z, 0.35)) {
					pass = moved;
					lastFeet = at.y;
					if (left > 6) runWay = flat(pass.subtract(now.x, now.y, now.z));
				}
				double over = Math.max(0, 9 - left);
				goal = new Vec3(pass.x + runWay.x * over, pass.y, pass.z + runWay.z * over);
				return strike();
			}
		}
		if (beginRun(now.x, now.y, now.z, true)) {
			running = true;
			runTicks = 0;
			goal = pass;
			return strike();
		}
		startTicks++;
		if (start == null || startTicks > 50 || start.distanceTo(new Vec3(now.x, now.y, now.z)) < 3.5) {
			startTicks = 0;
			start = nextStart();
			if (start == null) {
				// Boxed in, or under a roof: somebody else, or wait over them till that changes
				noWayIn.put(target.getId(), System.nanoTime() + SECOND / 2);
				noWays++;
				goal = circle(height.get() + 2, runLength.get());
				return null;
			}
		}
		goal = start;
		return null;
	}

	/** Their feet when the pass was last worked out. */
	private double lastFeet;

	private static Vec3 flat(Vec3 way) {
		double length = Math.hypot(way.x, way.z);
		return length < 1e-4 ? new Vec3(0, 0, 1) : new Vec3(way.x / length, 0, way.z / length);
	}

	/**
	 * Whether a run at them from a point is clear: in, over them, and on the other side, with a clear line to
	 * their body on the way. Sets {@link #pass} and {@link #runWay} if it is.
	 *
	 * @param here it would start right now, so there has to be time to get the spear down
	 */
	private boolean beginRun(double x, double y, double z, boolean here) {
		double speed = Math.max(1.3, now.speed());
		// Heading the other way, it's turning round first, and that takes it a bit further on
		double turning = here && now.speed() > 0.3 ? 2.5 * (1 - ((target.getX() - x) * now.vx + (target.getZ() - z) * now.vz) / Math.max(0.1, Math.hypot(target.getX() - x, target.getZ() - z) * now.speed())) : 0;
		if (turning > 1) {
			if (!grid.clear(x, y, z, x + now.vx * turning, y, z + now.vz * turning, 0.6)) return false;
			x += now.vx * turning;
			z += now.vz * turning;
		}
		double flat = Math.hypot(target.getX() - x, target.getZ() - z);
		if (here && (flat < Math.max(runLength.get() * 0.75, (chargeLeft() + 2 - turning * 2) * speed + 5) || flat > runLength.get() * 2.2)) return false;
		Vec3 at = targetIn(here ? Math.min(15, flat / speed) : 0);
		Vec3 way = flat(at.subtract(x, y, z));
		for (double raise : RAISES) {
			Vec3 over = new Vec3(at.x, at.y + height.get() + raise, at.z);
			if (Math.abs(over.y - y) > flat * 0.3) continue;
			if (!grid.clear(x, y, z, over.x, over.y, over.z, 0.6)) continue;
			if (!grid.clear(over.x, over.y, over.z, over.x + way.x * 7, over.y + 0.8, over.z + way.z * 7, 0.6)) continue;
			if (!open(over, way, at)) continue;
			pass = over;
			runWay = way;
			lastFeet = at.y;
			return true;
		}
		return false;
	}

	/** Whether the spear would get to them from where it strikes on a run. */
	private boolean open(Vec3 over, Vec3 way, Vec3 at) {
		for (double back : new double[] {4.5, 3.5}) {
			for (double part : BODY) {
				if (grid.sees(over.x - way.x * back, over.y + 0.4, over.z - way.z * back, at.x, at.y + target.getBbHeight() * part, at.z)) return true;
			}
		}
		return false;
	}

	/** Where on their body to aim, best first: the chest, the head, the middle. */
	private static final double[] BODY = {0.72, 0.9, 0.5};

	/** The best place round them to start the next run from: one with a clear way in, and not far off the way it's going. */
	private Vec3 nextStart() {
		Vec3 keepPass = pass, keepWay = runWay;
		double keepFeet = lastFeet;
		Vec3 best = null;
		double least = Double.MAX_VALUE;
		double speed = Math.max(0.1, Math.hypot(now.vx, now.vz));
		Vec3 at = targetIn(10);
		for (int i = 0; i < 24; i++) {
			double angle = i * Math.PI / 12 + random.nextDouble() * 0.2;
			for (double up : new double[] {0, 1.5, 3}) {
				double x = at.x + Math.cos(angle) * runLength.get(), z = at.z + Math.sin(angle) * runLength.get(), y = at.y + height.get() + up;
				double dx = x - now.x, dz = z - now.z, far = Math.hypot(dx, dz);
				double cost = far * 0.35 + up * 1.2 + random.nextDouble() * 2;
				if (far > 0.1) cost += 6 * (1 - (dx * now.vx + dz * now.vz) / far / speed);
				if (cost >= least || !grid.fits(x, y, z, 0.9) || !beginRun(x, y, z, false)) continue;
				if (!grid.clear(now.x, now.y, now.z, x, y, z, 0.5)) cost += 10;
				if (cost >= least) continue;
				least = cost;
				best = new Vec3(x, y, z);
			}
		}
		pass = keepPass;
		runWay = keepWay;
		lastFeet = keepFeet;
		return best;
	}

	/** The look that puts the spear into them this tick, if they're in reach, in sight, and it can be got out of. */
	private Rotation strike() {
		if (chargeLeft() > 2) return null;
		Vec3 at = targetIn(0);
		double eye = mc.player.getEyeHeight();
		float turn = turnSpeed.getFloat();
		// The server turns your head sideways a tick after the rest of you, so line that up before they're in reach
		double away = at.add(0, target.getBbHeight() * BODY[0], 0).distanceTo(new Vec3(now.x, now.y + eye, now.z)), speed = now.speed();
		if (away > FAR + speed * 1.9 && away < FAR + speed * 4.2 || chargeLeft() > 0) {
			float yaw = (float) Math.toDegrees(Math.atan2(-(at.x - now.x), at.z - now.z));
			double level = goal.y - now.y;
			float pitch = (float) -Math.toDegrees(Math.atan2(level, Math.max(4, Math.hypot(goal.x - now.x, goal.z - now.z))));
			return away < FAR + speed * 4.2 && pilot.safe(now, yaw, pitch, turn, 0.35, rocketIn()) ? new Rotation(yaw, pitch) : null;
		}
		for (double part : BODY) {
			double tx = at.x, ty = at.y + target.getBbHeight() * part, tz = at.z;
			// The server looks from where this tick's flying ends, which the look changes a little
			float yaw = now.yaw, pitch = now.pitch;
			for (int i = 0; i < 2; i++) {
				ahead.copy(now).fly(yaw, pitch, turn);
				double dx = tx - ahead.x, dy = ty - ahead.y - eye, dz = tz - ahead.z;
				yaw = (float) Math.toDegrees(Math.atan2(-dx, dz));
				pitch = (float) -Math.toDegrees(Math.atan2(dy, Math.hypot(dx, dz)));
			}
			ahead.copy(now).fly(yaw, pitch, turn);
			double dx = tx - ahead.x, dy = ty - ahead.y - eye, dz = tz - ahead.z, distance = Math.sqrt(dx * dx + dy * dy + dz * dz);
			double closing = (dx * ahead.vx + dy * ahead.vy + dz * ahead.vz) / Math.max(0.01, distance);
			if (distance < NEAR || distance > FAR + Math.max(0, closing) * 0.9 || closing < 0.3) continue;
			if (!grid.sees(ahead.x, ahead.y + eye, ahead.z, tx, ty, tz)) continue;
			if (!pilot.safe(now, yaw, pitch, turn, 0.3, rocketIn())) continue;
			if (lastStrike != runTicks - 1 || runTicks == 0) strikes++;
			aimedAt = new Vec3(tx, ty, tz);
			lastStrike = runTicks;
			return new Rotation(yaw, pitch);
		}
		return null;
	}

	private int lastStrike = -5;
	private Vec3 aimedAt;

	/** A point to fly to that goes round and round over where it was last needed, clear of everything. */
	private Vec3 circle(double over, double radius) {
		double angle = Math.atan2(now.z - home.z, now.x - home.x) + 0.7;
		double x = home.x + Math.cos(angle) * radius, z = home.z + Math.sin(angle) * radius;
		homeHeight = home.y + over;
		// Over whatever's in the way there, and no higher
		for (int i = 0; i < 20 && !grid.fits(x, homeHeight, z, 1); i++) homeHeight += 1.5;
		return new Vec3(x, homeHeight, z);
	}

	// ---------------------------------------------------------------- the spear

	private static KineticWeapon kinetic(ItemStack stack) {
		return stack.get(DataComponents.KINETIC_WEAPON);
	}

	/** The hotbar slot with the spear that hits hardest, or -1. */
	private static int bestSpear() {
		int best = -1;
		float most = 0;
		for (int slot = 0; slot < 9; slot++) {
			KineticWeapon spear = kinetic(mc.player.getInventory().getItem(slot));
			if (spear == null || spear.damageMultiplier() <= most) continue;
			most = spear.damageMultiplier();
			best = slot;
		}
		return best;
	}

	private static double serverTicks(long since) {
		return (System.nanoTime() - since) * 20.0 / SECOND * TickRate.getTps() / 20;
	}

	/** Ticks until the spear is down far enough to hurt; 0 when it is. */
	private double chargeLeft() {
		int slot = bestSpear();
		if (slot < 0) return 1000;
		double needed = kinetic(mc.player.getInventory().getItem(slot)).delayTicks() + 2;
		return chargedSince == 0 ? needed + 1 : Math.max(0, needed - serverTicks(chargedSince));
	}

	private void holdSpear() {
		int slot = bestSpear();
		if (slot < 0) return;
		if (mc.player.getInventory().getSelectedSlot() != slot) {
			lowerSpear();
			InventoryUtil.select(slot);
		}
		KineticWeapon spear = kinetic(mc.player.getMainHandItem());
		if (spear == null) return;
		boolean down = mc.player.isUsingItem() && mc.player.getUsedItemHand() == InteractionHand.MAIN_HAND && chargedSince != 0;
		if (down && !running) {
			// It tires after a while: a fresh go between runs
			int lasts = spear.delayTicks() + spear.damageConditions().map(KineticWeapon.Condition::maxDurationTicks).orElse(100);
			if (serverTicks(chargedSince) > lasts - 50) {
				lowerSpear();
				down = false;
			}
		}
		// The game lets go of anything used without its key held
		mc.options.keyUse.setDown(true);
		pressingUse = true;
		if (down) return;
		mc.gameMode.useItem(mc.player, InteractionHand.MAIN_HAND);
		chargedSince = System.nanoTime();
	}

	private void lowerSpear() {
		if (pressingUse) {
			KeyUtil.sync(mc.options.keyUse);
			pressingUse = false;
			if (mc.player.isUsingItem()) mc.gameMode.releaseUsingItem(mc.player);
		}
		chargedSince = 0;
	}

	// ---------------------------------------------------------------- rockets

	private static boolean isRocket(ItemStack stack) {
		if (!stack.is(Items.FIREWORK_ROCKET)) return false;
		// One with stars in it goes off in your face
		Fireworks fireworks = stack.get(DataComponents.FIREWORKS);
		return fireworks == null || fireworks.explosions().isEmpty();
	}

	private static int rockets() {
		return InventoryUtil.count(SpearFlyerModule::isRocket);
	}

	private static int rocketSlot() {
		int best = -1, longest = -1;
		for (int slot = 0; slot < 9; slot++) {
			ItemStack stack = mc.player.getInventory().getItem(slot);
			if (!isRocket(stack) || flight(stack) <= longest) continue;
			longest = flight(stack);
			best = slot;
		}
		return best;
	}

	private static int flight(ItemStack stack) {
		Fireworks fireworks = stack.get(DataComponents.FIREWORKS);
		return fireworks == null ? 1 : fireworks.flightDuration();
	}

	/** Which rockets are pushing us, and for how long at least. */
	private void trackRockets() {
		Map<Integer, Integer> seen = new HashMap<>();
		rocketTicks = 0;
		for (Entity entity : mc.level.entitiesForRendering()) {
			if (!(entity instanceof FireworkRocketEntity rocket) || rocket.isRemoved() || ((FireworkRocketEntityAccessor) rocket).femboyware$attachedTo() != mc.player) continue;
			Integer age = rocketAge.get(rocket.getId());
			if (age == null && awaitingRocket) {
				awaitingRocket = false;
				roundTrip = Mth.clamp(roundTrip * 0.6 + 0.4 * (System.nanoTime() - lastRocket) * 20.0 / SECOND, 0, 15);
			}
			int old = age == null ? 0 : age + 1;
			seen.put(rocket.getId(), old);
			// They burn for 10 ticks a level and one more, and up to 11 on top of that
			rocketTicks = rocketTicks == 0 ? 10 * (1 + flight(rocket.getItem())) - old : Math.max(rocketTicks, 10 * (1 + flight(rocket.getItem())) - old);
		}
		rocketAge.clear();
		rocketAge.putAll(seen);
	}

	private boolean rocketOnItsWay() {
		return (System.nanoTime() - lastRocket) * 20.0 / SECOND < (awaitingRocket ? Math.max(12, roundTrip * 2 + 4) : 4);
	}

	/** Ticks until a rocket lit now would push, or -1 with none left. */
	private int rocketIn() {
		return rocketSlot() < 0 && !isRocket(mc.player.getOffhandItem()) ? -1 : Mth.ceil(roundTrip) + 2;
	}

	private boolean wantsRocket() {
		if (rocketTicks > 1 || !rocketAge.isEmpty() || rocketOnItsWay()) return false;
		double speed = now.speed();
		if (!pilot.safe || speed < 0.9) return true;
		if (target == null || eating || rockets() <= reserve.getInt()) return speed < 1 && now.y < homeHeight + 4;
		// Lighting one takes the spear down, so never with too little time left to get it back up to them
		if (running) return speed < 1.45 && Math.hypot(pass.x - now.x, pass.z - now.z) > (chargeTime() + 5) * 1.67 + 6;
		return speed < 1.6;
	}

	private double chargeTime() {
		int slot = bestSpear();
		return slot < 0 ? 0 : kinetic(mc.player.getInventory().getItem(slot)).delayTicks() + 2;
	}

	private void lightRocket() {
		if (isRocket(mc.player.getOffhandItem())) {
			// The other hand: the spear can stay down
			mc.gameMode.useItem(mc.player, InteractionHand.OFF_HAND);
		} else {
			int slot = rocketSlot();
			if (slot < 0) return;
			lowerSpear();
			InventoryUtil.withSlot(slot, SwitchMode.SILENT, () -> mc.gameMode.useItem(mc.player, InteractionHand.MAIN_HAND));
		}
		lastRocket = System.nanoTime();
		awaitingRocket = true;
	}

	// ---------------------------------------------------------------- staying alive

	private static boolean isApple(ItemStack stack) {
		return stack.is(Items.GOLDEN_APPLE) || stack.is(Items.ENCHANTED_GOLDEN_APPLE);
	}

	/** Low, with an apple to eat; once started, until it's had some effect. */
	private boolean hungry() {
		if (InventoryUtil.findHotbar(SpearFlyerModule::isApple) < 0) return false;
		float health = mc.player.getHealth() + mc.player.getAbsorptionAmount();
		return health < healAt.get() + (eating ? 4 : 0);
	}

	private void eat() {
		boolean away = target == null || mc.player.distanceTo(target) > 14;
		if (!away) {
			lowerSpear();
			return;
		}
		int slot = InventoryUtil.findHotbar(SpearFlyerModule::isApple);
		if (chargedSince != 0) lowerSpear();
		if (mc.player.getInventory().getSelectedSlot() != slot) InventoryUtil.select(slot);
		mc.options.keyUse.setDown(true);
		pressingUse = true;
		if (!mc.player.isUsingItem()) mc.gameMode.useItem(mc.player, InteractionHand.MAIN_HAND);
	}

	private static int left(ItemStack stack) {
		return stack.getMaxDamage() - stack.getDamageValue();
	}

	/** Puts the best spare elytra on when there's none on, or the one that is is nearly gone. In one go, so the glide goes on. */
	private void wearElytra() {
		ItemStack worn = mc.player.getItemBySlot(EquipmentSlot.CHEST);
		if (worn.is(Items.ELYTRA) && left(worn) > 12) {
			saidElytra = false;
			return;
		}
		if (mc.player.containerMenu != mc.player.inventoryMenu || !mc.player.inventoryMenu.getCarried().isEmpty()) return;
		int best = -1;
		for (int slot = 0; slot < 36; slot++) {
			ItemStack stack = mc.player.getInventory().getItem(slot);
			if (stack.is(Items.ELYTRA) && left(stack) > 12 && (best == -1 || left(stack) > left(mc.player.getInventory().getItem(best)))) best = slot;
		}
		if (best >= 0) {
			InventoryUtil.swapSlots(InventoryUtil.screenSlot(best), InventoryUtil.armorScreenSlot(EquipmentSlot.CHEST));
			return;
		}
		if (!saidElytra) {
			saidElytra = true;
			ChatUtil.info(worn.is(Items.ELYTRA) ? "Spear Flyer: your elytra is nearly broken and there's no spare" : "Spear Flyer: no elytra to fly with");
		}
	}

	// ---------------------------------------------------------------- getting up

	/** On foot or falling: into the glide, and up. */
	private void takeOff() {
		Player me = mc.player;
		if (!me.getItemBySlot(EquipmentSlot.CHEST).is(Items.ELYTRA) || me.isInWater() || me.isInLava() || me.isPassenger()) return;
		if (me.onGround()) {
			airTicks = 0;
			glideTry = 0;
			if (rockets() == 0) return;
			wayUp = wayUp();
			if (wayUp == null) {
				if (!saidStuck) {
					saidStuck = true;
					ChatUtil.info("Spear Flyer: no room to take off here, walk somewhere more open");
				}
				return;
			}
			saidStuck = false;
			mc.options.keyJump.setDown(true);
			pressingJump = true;
			return;
		}
		if (mace.get() && me.fallDistance > 1.6 && smash()) return;
		airTicks++;
		// At the top of the jump, or at once when falling
		if (airTicks < 3 && me.fallDistance < 0.5 || me.getDeltaMovement().y > 0.15 || glideTry-- > 0) return;
		glideTry = 3;
		if (me.tryToStartFallFlying()) {
			mc.getConnection().send(new ServerboundPlayerCommandPacket(me, ServerboundPlayerCommandPacket.Action.START_FALL_FLYING));
			if (wayUp == null) wayUp = new Rotation(me.getYRot(), -60);
			look(wayUp.yaw(), wayUp.pitch(), 180);
			lightRocket();
		}
	}

	/** The way to go off the ground: whichever has the most room, up if there's a choice. Null with none. */
	private Rotation wayUp;

	private Rotation wayUp() {
		double x = mc.player.getX(), y = mc.player.getY() + 1, z = mc.player.getZ();
		if (!grid.fits(x, y + 0.6, z, 0)) return null;
		Rotation best = null;
		double most = 0;
		for (float up : new float[] {-60, -85, -40, -20, -5}) {
			for (int i = 0; i < 16; i++) {
				Rotation way = new Rotation(mc.player.getYRot() + i * 22.5f, up);
				Vec3 to = way.toVector();
				double far = 0;
				for (double d = 1; d <= 14 && grid.clear(x + to.x * (d - 1), y + to.y * (d - 1), z + to.z * (d - 1), x + to.x * d, y + to.y * d, z + to.z * d, d < 2 ? 0 : 0.4); d++) far = d;
				if (far < 8) continue;
				double good = far + (up <= -40 ? 3 : 0) - Math.min(i, 16 - i) * 0.1;
				if (good <= most) continue;
				most = good;
				best = way;
			}
		}
		return best;
	}

	private boolean smash() {
		int slot = InventoryUtil.findHotbar(stack -> stack.is(Items.MACE));
		if (slot < 0) return false;
		for (Player player : mc.level.players()) {
			if (!TargetUtil.isValid(player, teamCheck.get())) continue;
			AABB box = player.getBoundingBox();
			Vec3 eyes = mc.player.getEyePosition();
			if (eyes.distanceTo(dev.femboyware.util.BlockUtil.closestPoint(box, eyes)) > 3) continue;
			FemboyWare.getRotations().sendPacketRotation(Rotation.between(eyes, box.getCenter()));
			InventoryUtil.withSlot(slot, SwitchMode.SILENT, () -> {
				mc.gameMode.attack(mc.player, player);
				mc.player.swing(InteractionHand.MAIN_HAND);
			});
			return true;
		}
		return false;
	}

	// ---------------------------------------------------------------- drawing

	@Override
	public void onRender3D(Render3DEvent event) {
		if (!render.get() || !mc.player.isFallFlying()) return;
		if (target != null) RenderUtil.drawBox(event, target.getBoundingBox(), color.withAlpha(40), color.withAlpha(255), 2, true);
		Vec3 from = mc.player.position();
		if (running) {
			RenderUtil.drawLine(event, from, pass, color.withAlpha(255), 2, true);
			RenderUtil.drawLine(event, pass, pass.add(runWay.scale(7)), color.withAlpha(120), 2, true);
		} else RenderUtil.drawLine(event, from, goal, color.withAlpha(150), 1.5f, true);
	}
}
