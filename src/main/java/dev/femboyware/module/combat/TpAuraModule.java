package dev.femboyware.module.combat;

import dev.femboyware.module.Category;
import dev.femboyware.module.Module;
import dev.femboyware.setting.BoolSetting;
import dev.femboyware.setting.NumberSetting;
import dev.femboyware.util.Grim;
import dev.femboyware.util.TargetUtil;
import dev.femboyware.util.Timer;
import net.minecraft.network.protocol.game.ServerboundMovePlayerPacket;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * Teleports next to the closest player in range, hits them and teleports straight back, all with
 * packets in one tick, so on your screen you never move. Padding packets go first to raise the
 * server's move allowance (the same trick as Click TP and Aura's Mace Kill): vanilla lets you move
 * about 22 blocks a tick with 4 of them, Paper far more. The way there has to be clear, because the
 * server sweeps your hitbox along the straight line. Doesn't run with Grim mode on.
 */
public class TpAuraModule extends Module {
	private final NumberSetting range = add(new NumberSetting("Range", "How far away a target can be (vanilla rubberbands past about 22 blocks)", 20, 4, 150, 1));
	private final NumberSetting padding = add(new NumberSetting("Spam Packets", "Empty move packets sent first so the server allows the long move (vanilla counts up to 5 a tick, including the teleport)", 4, 0, 20, 1));
	private final NumberSetting cooldown = add(new NumberSetting("Cooldown", "Attack charge to wait for (1 = full hit)", 0.95, 0, 1, 0.05));
	private final NumberSetting delay = add(new NumberSetting("Delay", "Least milliseconds between teleport hits", 100, 0, 2000, 10));
	private final BoolSetting closeHits = add(new BoolSetting("Close Hits", "Hit targets already in reach without teleporting", true));
	private final BoolSetting teamCheck = add(new BoolSetting("Team Check", "Leave players on your team alone", false));

	private final Timer timer = new Timer();
	private Player target;

	public TpAuraModule() {
		super("TP Aura", "Teleports to the closest player, hits them and teleports back", Category.ATTACK);
	}

	@Override
	public String getInfo() {
		return target != null ? target.getName().getString() : null;
	}

	@Override
	protected void onDisable() {
		target = null;
	}

	@Override
	public void onTick() {
		target = null;
		if (nullCheck() || Grim.on() || mc.player.isUsingItem() || mc.player.isPassenger() || mc.getConnection() == null) return;
		Player found = TargetUtil.closestPlayer(range.get(), teamCheck.get());
		if (found == null) return;
		target = found;
		if (mc.player.getAttackStrengthScale(0.5f) < cooldown.get() || !timer.passed(delay.getInt())) return;

		Vec3 from = mc.player.position();
		if (closeHits.get() && mc.player.getEyePosition().distanceTo(closestPoint(found.getBoundingBox(), mc.player.getEyePosition())) <= mc.player.entityInteractionRange()) {
			hit(found);
			return;
		}

		Vec3 spot = standSpot(found, from);
		if (spot == null || !clearLine(from, spot)) return;

		for (int i = 0; i < padding.getInt(); i++) {
			mc.getConnection().send(new ServerboundMovePlayerPacket.StatusOnly(mc.player.onGround(), mc.player.horizontalCollision));
		}
		mc.getConnection().send(new ServerboundMovePlayerPacket.Pos(spot.x, spot.y, spot.z, false, false));
		hit(found);
		// Back to where the server last saw us at the start of the tick: no distance, so always allowed
		mc.getConnection().send(new ServerboundMovePlayerPacket.Pos(from.x, from.y, from.z, mc.player.onGround(), mc.player.horizontalCollision));
	}

	private void hit(Player player) {
		mc.gameMode.attack(mc.player, player);
		mc.player.swing(InteractionHand.MAIN_HAND);
		timer.reset();
	}

	/** A free spot 1.5-2.5 blocks from the target, preferring the side facing us. */
	private Vec3 standSpot(Player player, Vec3 from) {
		Vec3 center = player.position();
		Vec3 flat = new Vec3(from.x - center.x, 0, from.z - center.z);
		flat = flat.lengthSqr() < 1e-4 ? new Vec3(1, 0, 0) : flat.normalize();
		double[] angles = {0, 35, -35, 70, -70, 110, -110, 180};
		for (double distance : new double[] {2.5, 1.5}) {
			for (double angle : angles) {
				double radians = Math.toRadians(angle);
				Vec3 dir = new Vec3(flat.x * Math.cos(radians) - flat.z * Math.sin(radians), 0, flat.x * Math.sin(radians) + flat.z * Math.cos(radians));
				for (double dy : new double[] {0, 1, -1}) {
					Vec3 spot = center.add(dir.scale(distance)).add(0, dy, 0);
					if (fits(spot)) return spot;
				}
			}
		}
		return null;
	}

	/** Whether our hitbox can slide from {@code a} to {@code b} in a straight line, as the server checks. */
	private boolean clearLine(Vec3 a, Vec3 b) {
		int steps = Math.max(1, (int) Math.ceil(a.distanceTo(b) / 0.5));
		for (int i = 1; i <= steps; i++) {
			if (!fits(a.lerp(b, (double) i / steps))) return false;
		}
		return true;
	}

	private boolean fits(Vec3 feet) {
		AABB box = mc.player.getDimensions(mc.player.getPose()).makeBoundingBox(feet).deflate(0.01);
		return mc.level.noCollision(mc.player, box);
	}

	private static Vec3 closestPoint(AABB box, Vec3 point) {
		return new Vec3(Math.clamp(point.x, box.minX, box.maxX), Math.clamp(point.y, box.minY, box.maxY), Math.clamp(point.z, box.minZ, box.maxZ));
	}
}
