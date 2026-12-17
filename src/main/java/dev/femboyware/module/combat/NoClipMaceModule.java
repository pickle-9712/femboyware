package dev.femboyware.module.combat;

import dev.femboyware.FemboyWare;
import dev.femboyware.module.Category;
import dev.femboyware.module.Module;
import dev.femboyware.module.movement.AntiSuffocate;
import dev.femboyware.setting.BoolSetting;
import dev.femboyware.setting.NumberSetting;
import dev.femboyware.util.InventoryUtil;
import dev.femboyware.util.Rotation;
import dev.femboyware.util.TargetUtil;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * Mace pogo through blocks: flies you (no collisions, like NoClip) to a spot Height blocks above
 * the closest player, then straight down onto them at Speed. On reaching their feet it hits them
 * with a mace and goes straight back up, over and over. The fall is real movement, so the server
 * counts every block of it and each hit lands as a smash (a smash resets your fall distance on the
 * server, so the bounces never add up to fall damage). Never a teleport: every move is at most
 * Speed blocks a tick.
 */
public class NoClipMaceModule extends Module {
	private enum Phase { UP, DOWN, HOME }

	private final NumberSetting range = add(new NumberSetting("Range", "How far away a target can be", 32, 6, 128, 1));
	private final NumberSetting speed = add(new NumberSetting("Speed", "Blocks a tick flying up and down (vanilla pulls you back above about 10)", 8, 0.5, 9.5, 0.5));
	private final NumberSetting height = add(new NumberSetting("Height", "How far above them it goes before dropping: every block is fall distance for the smash", 12, 2, 60, 1));
	private final NumberSetting hitDelay = add(new NumberSetting("Hit Delay", "Least ticks between hits: waits at the top until then (10 lets their hurt time run out, so every hit does full damage)", 10, 0, 20, 1));
	private final BoolSetting maceSwitch = add(new BoolSetting("Mace Switch", "Switch to a mace from your hotbar for each hit", true));
	private final BoolSetting rotate = add(new BoolSetting("Rotate", "Look at them for the hit (packet only, your camera doesn't move)", true));
	private final BoolSetting teamCheck = add(new BoolSetting("Team Check", "Leave players on your team alone", false));
	private final BoolSetting antiSuffocate = add(new BoolSetting("Anti Suffocate", "No suffocation damage: holds your movement back from the server while your head's in a wall (a roof over them, or the top spot underground)", true));

	private final PopSnipe popSnipe = new PopSnipe(s -> add(s), () -> true);

	private Phase phase = Phase.UP;
	private Player target;
	/** Where you were when it started, flown back to when there's nobody left. */
	private Vec3 home;
	private boolean engaged;
	private int hits;
	private int sinceHit;

	public NoClipMaceModule() {
		super("NoClip Mace", "Noclips up and down on the closest player, smashing them with a mace every time you hit the ground", Category.RAGE);
	}

	@Override
	public String getInfo() {
		return target == null ? null : target.getName().getString() + " " + hits;
	}

	@Override
	protected void onEnable() {
		if (nullCheck()) return;
		home = mc.player.position();
		phase = Phase.UP;
		target = null;
		hits = 0;
		sinceHit = 100;
		engaged = false;
	}

	@Override
	protected void onDisable() {
		if (!dev.femboyware.module.movement.NoClipModule.antiSuffocating()) AntiSuffocate.flush();
		engaged = false;
		target = null;
		if (mc.player != null) mc.player.setDeltaMovement(Vec3.ZERO);
	}

	@Override
	public void onTick() {
		if (nullCheck()) return;
		sinceHit++;
		// Pop Snipe: someone who just popped and has no totem in hand goes first
		Player snipe = popSnipe.find(range.get(), teamCheck.get());
		Player found = snipe != null ? snipe : TargetUtil.closestPlayer(range.get(), teamCheck.get());
		if (found != target) {
			target = found;
			if (found != null) phase = Phase.UP;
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
		AntiSuffocate.onSend(event, dev.femboyware.module.movement.NoClipModule.antiSuffocating());
	}

	@Override
	public void onPacketReceive(dev.femboyware.event.PacketEvent event) {
		if (event.getPacket() instanceof net.minecraft.network.protocol.game.ClientboundPlayerPositionPacket) mc.execute(AntiSuffocate::reset);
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
		Vec3 bottom = target.position();
		Vec3 top = bottom.add(0, height.get(), 0);
		if (phase == Phase.DOWN) {
			// On their feet (and the server knows it): smash, then straight back up
			boolean placed = !antiSuffocate.get() || AntiSuffocate.serverClear();
			if (player.position().distanceTo(bottom) < 0.75&& placed) {
				attack(player);
				phase = Phase.UP;
				fly(player, top);
				return;
			}
			fly(player, bottom);
			return;
		}
		// UP: to the top, and drop as soon as the next hit is due
		// A Pop Snipe gap doesn't wait out Hit Delay
		if (fly(player, top) && (sinceHit >= hitDelay.get() || popSnipe.open(target))) phase = Phase.DOWN;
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

	private void attack(Player player) {
		if (maceSwitch.get() && !player.getMainHandItem().is(Items.MACE)) {
			int mace = InventoryUtil.findHotbar(stack -> stack.is(Items.MACE));
			if (mace >= 0) InventoryUtil.select(mace);
		}
		// The hit has to come from where you really are
		AntiSuffocate.flush();
		AABB box = target.getBoundingBox();
		if (rotate.get()) FemboyWare.getRotations().sendPacketRotation(Rotation.between(player.getEyePosition(), box.getCenter()));
		mc.gameMode.attack(player, target);
		player.swing(InteractionHand.MAIN_HAND);
		hits++;
		sinceHit = 0;
	}
}
