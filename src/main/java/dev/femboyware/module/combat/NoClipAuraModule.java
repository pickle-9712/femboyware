package dev.femboyware.module.combat;

import dev.femboyware.FemboyWare;
import dev.femboyware.module.Category;
import dev.femboyware.module.Module;
import dev.femboyware.setting.BoolSetting;
import dev.femboyware.setting.NumberSetting;
import dev.femboyware.util.Rotation;
import dev.femboyware.util.TargetUtil;
import net.minecraft.core.BlockPos;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * Hit-and-run through walls: flies you through blocks (no collisions, like NoClip) into reach of
 * the closest player, hits them, and flies straight back out to a spot out of their reach, then
 * does it again as soon as the hit is ready. Real flying every tick at Speed, never a teleport, so
 * the server sees ordinary (if quick) movement. Made for someone stuck in a hole: they can't
 * get to you, you come through the ground at them.
 */
public class NoClipAuraModule extends Module {
	private enum Phase { IN, OUT, HOME }

	private final NumberSetting range = add(new NumberSetting("Range", "How far away a target can be", 32, 6, 128, 1));
	private final NumberSetting speed = add(new NumberSetting("Speed", "Blocks a tick flying (vanilla pulls you back above about 10)", 3, 0.5, 9.5, 0.5));
	private final NumberSetting hitRange = add(new NumberSetting("Hit Range", "How close it goes before hitting", 3, 1, 6, 0.1));
	private final NumberSetting retreat = add(new NumberSetting("Retreat", "How far from the target it waits between hits, out of their reach", 8, 4, 32, 0.5));
	private final NumberSetting hideHeight = add(new NumberSetting("Hide Height", "How far above the target it waits", 3, -8, 16, 1));
	private final BoolSetting waitCooldown = add(new BoolSetting("Wait Cooldown", "Wait out of reach until your weapon is fully charged, for full hits", true));
	private final BoolSetting rotate = add(new BoolSetting("Rotate", "Look at them for the hit (packet only, your camera doesn't move)", true));
	private final BoolSetting teamCheck = add(new BoolSetting("Team Check", "Leave players on your team alone", false));
	private final BoolSetting antiSuffocate = add(new BoolSetting("Anti Suffocate", "No suffocation damage: holds your movement back from the server while your head's in a wall, and hits from a spot where your head's in the open (like the target's own hole)", true));
	private final BoolSetting bestWeapon = add(new BoolSetting("Best Weapon", "Switches to an axe when they're holding up a shield towards you, and to a mace when you're coming down on them from above; otherwise leaves your slot alone", true));
	private final BoolSetting preferMace = add(new BoolSetting("Prefer Mace", "Hit with a mace from your hotbar every time there's one (an axe still goes first against a raised shield), and don't wait out the attack cooldown for mace hits", true));
	private final BreachSwap breach = new BreachSwap(s -> add(s), () -> true, true);
	private final PopSnipe popSnipe = new PopSnipe(s -> add(s), () -> true);

	private Phase phase = Phase.IN;
	private Player target;
	/** Where you were when it started, flown back to when there's nobody left. */
	private Vec3 home;
	private boolean engaged;
	private int hits;

	public NoClipAuraModule() {
		super("NoClip Aura", "Flies through blocks into reach, hits, and flies back out, over and over", Category.RAGE);
	}

	@Override
	public String getInfo() {
		return target == null ? null : target.getName().getString() + " " + hits;
	}

	@Override
	protected void onEnable() {
		if (nullCheck()) return;
		home = mc.player.position();
		phase = Phase.IN;
		target = null;
		hits = 0;
		engaged = false;
	}

	@Override
	protected void onDisable() {
		if (!dev.femboyware.module.movement.NoClipModule.antiSuffocating()) dev.femboyware.module.movement.AntiSuffocate.flush();
		engaged = false;
		target = null;
		if (mc.player != null) mc.player.setDeltaMovement(Vec3.ZERO);
	}

	@Override
	public void onTick() {
		if (nullCheck()) return;
		// Pop Snipe: someone who just popped and has no totem in hand goes first
		Player snipe = popSnipe.find(range.get(), teamCheck.get());
		Player found = snipe != null ? snipe : TargetUtil.closestPlayer(range.get(), teamCheck.get());
		if (found != target) {
			target = found;
			if (found != null) phase = Phase.IN;
		}
		if (target == null && engaged) phase = Phase.HOME;
		if (target != null) engaged = true;
	}

	/** Whether its Anti Suffocate is holding packets back right now (only while it's flying you). */
	public boolean antiSuffocating() {
		return flying() && antiSuffocate.get();
	}

	@Override
	public void onPacketSend(dev.femboyware.event.PacketEvent event) {
		dev.femboyware.module.movement.AntiSuffocate.onSend(event, dev.femboyware.module.movement.NoClipModule.antiSuffocating());
	}

	@Override
	public void onPacketReceive(dev.femboyware.event.PacketEvent event) {
		if (event.getPacket() instanceof net.minecraft.network.protocol.game.ClientboundPlayerPositionPacket) mc.execute(dev.femboyware.module.movement.AntiSuffocate::reset);
	}

	/** Whether it's flying you right now: NoClip's no-collision hook asks this. */
	public boolean flying() {
		return isEnabled() && engaged;
	}

	/** Runs at the start of your tick, before the game moves you: sets this tick's flight. */
	public void steer(Player player) {
		player.fallDistance = 0;
		player.setOnGround(false);
		if (phase == Phase.HOME || target == null || !target.isAlive()) {
			// Nobody left: back to where it started, then hand control back
			if (home == null || fly(player, home)) {
				player.setDeltaMovement(Vec3.ZERO);
				engaged = false;
			}
			return;
		}
		Vec3 eyes = player.getEyePosition();
		AABB box = target.getBoundingBox();
		if (phase == Phase.IN) {
			// With Anti Suffocate, hit from somewhere your head's in the open (and the server knows you're there)
			Vec3 spot = antiSuffocate.get() ? hitSpot(player) : null;
			boolean placed = spot == null || dev.femboyware.module.movement.AntiSuffocate.serverClear() && player.position().distanceTo(spot) < 0.75;
			if (eyes.distanceTo(closest(box, eyes)) <= dev.femboyware.module.utility.ReachModule.entity(hitRange.get()) && placed) {
				attack(player);
				phase = Phase.OUT;
				fly(player, hideSpot());
				return;
			}
			if (spot != null) {
				fly(player, spot);
				return;
			}
			// Straight at them, stopping just inside reach
			Vec3 centre = box.getCenter();
			Vec3 away = flat(player.position().subtract(centre));
			fly(player, centre.add(away.scale(Math.max(0.5, dev.femboyware.module.utility.ReachModule.entity(hitRange.get()) - 1))).subtract(0, player.getEyeHeight() - target.getBbHeight() / 2, 0));
			return;
		}
		// OUT: back out of their reach, and in again once the next hit is ready
		boolean there = fly(player, hideSpot());
		// Mace hits don't wait for the cooldown
		boolean ready = !waitCooldown.get() || macing() || player.getAttackStrengthScale(0.5f) >= 0.95f;
		if (there && ready) phase = Phase.IN;
	}

	/** Flies towards {@code goal} at up to Speed; true once there. */
	private boolean fly(Player player, Vec3 goal) {
		Vec3 diff = goal.subtract(player.position());
		double length = diff.length();
		if (length < 0.05) {
			player.setDeltaMovement(Vec3.ZERO);
			return true;
		}
		player.setDeltaMovement(diff.scale(Math.min(1, speed.get() / length)));
		return length <= speed.get();
	}

	/**
	 * Where to wait between hits: Retreat blocks out from the target on your side, Hide Height up,
	 * turned round to the first spot your body fits in (so you're not stuck suffocating in a wall).
	 */
	private Vec3 hideSpot() {
		Vec3 base = target.position();
		Vec3 out = flat(mc.player.position().subtract(base));
		double start = Math.atan2(out.z, out.x);
		Vec3 fallback = null;
		for (int i = 0; i < 16; i++) {
			// Your side first, then fanning out either way
			double angle = start + Math.PI / 8 * ((i + 1) / 2) * (i % 2 == 0 ? 1 : -1);
			Vec3 spot = base.add(Math.cos(angle) * retreat.get(), hideHeight.get(), Math.sin(angle) * retreat.get());
			if (fallback == null) fallback = spot;
			if (fits(spot)) return spot;
		}
		return fallback;
	}

	/**
	 * The nearest spot within reach of the target where the server would see your head out of any
	 * wall: their own spot first (they're in the open, so you fit there too; players don't collide),
	 * then round them. Null if there's none.
	 */
	private Vec3 hitSpot(Player player) {
		Vec3 base = target.position();
		AABB box = target.getBoundingBox();
		Vec3 best = null;
		double bestDistance = Double.MAX_VALUE;
		double reach = dev.femboyware.module.utility.ReachModule.entity(hitRange.get()) - 0.25;
		for (int ring = 0; ring <= 3; ring++) {
			double radius = ring == 0 ? 0 : Math.min(reach, ring);
			int around = ring == 0 ? 1 : 8;
			for (int i = 0; i < around; i++) {
				double angle = Math.PI * 2 * i / around;
				for (int dy = -1; dy <= 1; dy++) {
					Vec3 spot = base.add(Math.cos(angle) * radius, dy, Math.sin(angle) * radius);
					Vec3 eye = spot.add(0, player.getEyeHeight(), 0);
					if (eye.distanceTo(closest(box, eye)) > reach || !mc.level.hasChunkAt(BlockPos.containing(spot))) continue;
					if (!dev.femboyware.module.movement.AntiSuffocate.clear(spot)) continue;
					double distance = spot.distanceToSqr(player.position());
					if (distance < bestDistance) {
						bestDistance = distance;
						best = spot;
					}
				}
			}
		}
		return best;
	}

	private boolean fits(Vec3 feet) {
		AABB body = mc.player.getDimensions(mc.player.getPose()).makeBoundingBox(feet);
		return mc.level.noCollision(mc.player, body) && mc.level.hasChunkAt(BlockPos.containing(feet));
	}

	@Override
	public void onPreAttack(Entity target) {
		if (pickWeapon(target)) return;
		breach.onPreAttack(target);
	}

	/**
	 * Best Weapon: an axe against a raised shield (it disables it), a mace when you're above them
	 * (the smash). Only in those two cases; true when it switched to an axe, so Breach Swap doesn't
	 * swap that hit to a mace.
	 */
	/** The next hit will be with a mace: you're holding one, or Prefer Mace will swap to one from the hotbar. */
	private boolean macing() {
		if (mc.player.getMainHandItem().is(net.minecraft.world.item.Items.MACE)) return true;
		return preferMace.get() && dev.femboyware.util.InventoryUtil.findHotbar(stack -> stack.is(net.minecraft.world.item.Items.MACE)) >= 0;
	}

	private boolean pickWeapon(Entity target) {
		if (!(bestWeapon.get() || preferMace.get()) || !flying() || mc.player == null || !(target instanceof Player player)) return false;
		if (bestWeapon.get() && player.isBlocking() && TargetUtil.isFacing(player, mc.player.getEyePosition())) {
			if (mc.player.getMainHandItem().is(net.minecraft.tags.ItemTags.AXES)) return true;
			int axe = dev.femboyware.util.InventoryUtil.findHotbar(stack -> stack.is(net.minecraft.tags.ItemTags.AXES));
			if (axe >= 0) {
				dev.femboyware.util.InventoryUtil.select(axe);
				return true;
			}
			return false;
		}
		if ((preferMace.get() || bestWeapon.get() && mc.player.getY() >= player.getBoundingBox().maxY - 0.2) &&!mc.player.getMainHandItem().is(net.minecraft.world.item.Items.MACE)) {
			int mace = dev.femboyware.util.InventoryUtil.findHotbar(stack -> stack.is(net.minecraft.world.item.Items.MACE));
			if (mace >= 0) dev.femboyware.util.InventoryUtil.select(mace);
		}
		return false;
	}

	@Override
	public void onPostAttack(Entity target) {
		breach.onPostAttack(target);
	}

	private void attack(Player player) {
		// The hit has to come from where you really are
		dev.femboyware.module.movement.AntiSuffocate.flush();
		if (rotate.get()) FemboyWare.getRotations().sendPacketRotation(Rotation.between(player.getEyePosition(), target.getBoundingBox().getCenter()));
		mc.gameMode.attack(player, target);
		player.swing(InteractionHand.MAIN_HAND);
		hits++;
	}

	/** Horizontal direction, defaulting to +x when right on top of them. */
	private static Vec3 flat(Vec3 v) {
		Vec3 h = new Vec3(v.x, 0, v.z);
		return h.lengthSqr() < 1e-4 ? new Vec3(1, 0, 0) : h.normalize();
	}

	private static Vec3 closest(AABB box, Vec3 p) {
		return new Vec3(Math.clamp(p.x, box.minX, box.maxX), Math.clamp(p.y, box.minY, box.maxY), Math.clamp(p.z, box.minZ, box.maxZ));
	}
}
