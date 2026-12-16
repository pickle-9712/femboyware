package dev.femboyware.module.movement;

import dev.femboyware.FemboyWare;
import dev.femboyware.event.PacketEvent;
import dev.femboyware.module.Category;
import dev.femboyware.module.Module;
import dev.femboyware.setting.BoolSetting;
import dev.femboyware.setting.NumberSetting;
import dev.femboyware.util.ChatUtil;
import net.minecraft.network.protocol.game.ClientboundPlayerPositionPacket;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;

/**
 * Fly straight through blocks, like spectator mode: no collisions, no being pushed out of walls,
 * no gravity. WASD moves you where you're looking (flat), jump goes up, sneak goes down. Works
 * where the server doesn't check moves against blocks; vanilla and most anticheats pull you
 * back, which is what Disable On Setback is for. The same idea as LiquidBounce's NoClip, written
 * fresh for femboyware.
 */
public class NoClipModule extends Module {
	private final NumberSetting speed = add(new NumberSetting("Speed", "Blocks a tick sideways", 0.5, 0.05, 5, 0.05));
	private final NumberSetting verticalSpeed = add(new NumberSetting("Vertical Speed", "Blocks a tick up (jump) and down (sneak)", 0.5, 0.05, 5, 0.05));
	private final BoolSetting disableOnSetback = add(new BoolSetting("Disable On Setback", "Turn off when the server teleports you back", false));
	private final BoolSetting antiSuffocate = add(new BoolSetting("Anti Suffocate", "No suffocation damage inside blocks: your movement is held back from the server while your head's in a wall and sent all at once when it's out, so the server never sees a tick end with you in the blocks", true));

	public NoClipModule() {
		super("NoClip", "Fly through blocks like spectator mode", Category.RAGE);
	}

	@Override
	protected void onDisable() {
		if (!antiSuffocating()) AntiSuffocate.flush();
		if (mc.player != null) {
			mc.player.noPhysics = false;
			mc.player.setDeltaMovement(Vec3.ZERO);
		}
	}

	/** Whether movement packets should be held while your head's in a wall right now: NoClip's, NoClip Aura's or NoClip Mace's Anti Suffocate. */
	public static boolean antiSuffocating() {
		if (FemboyWare.getModules() == null) return false;
		NoClipModule module = FemboyWare.getModules().get(NoClipModule.class);
		return module.isEnabled() && module.antiSuffocate.get() || FemboyWare.getModules().get(dev.femboyware.module.combat.NoClipAuraModule.class).antiSuffocating()
			|| FemboyWare.getModules().get(dev.femboyware.module.combat.NoClipMaceModule.class).antiSuffocating();
	}

	@Override
	public void onPacketSend(PacketEvent event) {
		AntiSuffocate.onSend(event, antiSuffocating());
	}

	/** Whether {@code player} (only ever you) should go through blocks this tick. */
	public static boolean clips(Player player) {
		if (FemboyWare.getModules() == null || player != mc.player) return false;
		NoClipModule module = FemboyWare.getModules().get(NoClipModule.class);
		return module != null && module.isEnabled() || FemboyWare.getModules().get(dev.femboyware.module.combat.NoClipAuraModule.class).flying()
			|| FemboyWare.getModules().get(dev.femboyware.module.combat.NoClipMaceModule.class).flying();
	}

	/** This tick's flight: NoClip Aura's or NoClip Mace's while one is flying you about, else NoClip's own keys. */
	public static void steerFor(Player player) {
		dev.femboyware.module.combat.NoClipAuraModule aura = FemboyWare.getModules().get(dev.femboyware.module.combat.NoClipAuraModule.class);
		dev.femboyware.module.combat.NoClipMaceModule mace = FemboyWare.getModules().get(dev.femboyware.module.combat.NoClipMaceModule.class);
		if (aura.flying()) aura.steer(player);
		else if (mace.flying()) mace.steer(player);
		else FemboyWare.getModules().get(NoClipModule.class).steer(player);
	}

	/**
	 * Called at the start of your player's tick, right where the game decides whether you collide:
	 * sets this tick's movement from your keys, before the game moves you.
	 */
	public void steer(Player player) {
		player.fallDistance = 0;
		player.setOnGround(false);
		double forward = (mc.options.keyUp.isDown() ? 1 : 0) - (mc.options.keyDown.isDown() ? 1 : 0);
		double strafe = (mc.options.keyLeft.isDown() ? 1 : 0) - (mc.options.keyRight.isDown() ? 1 : 0);
		double x = 0, z = 0;
		if (forward != 0 || strafe != 0) {
			double length = Math.hypot(forward, strafe);
			forward /= length;
			strafe /= length;
			double yaw = Math.toRadians(player.getYRot());
			double sin = Math.sin(yaw), cos = Math.cos(yaw);
			x = (strafe * cos - forward * sin) * speed.get();
			z = (forward * cos + strafe * sin) * speed.get();
		}
		double y = (mc.options.keyJump.isDown() ? verticalSpeed.get() : 0) - (mc.options.keyShift.isDown() ? verticalSpeed.get() : 0);
		player.setDeltaMovement(x, y, z);
	}

	@Override
	public void onPacketReceive(PacketEvent event) {
		if (!(event.getPacket() instanceof ClientboundPlayerPositionPacket)) return;
		// Set back: whatever path was held is no good now
		mc.execute(AntiSuffocate::reset);
		if (!disableOnSetback.get()) return;
		mc.execute(() -> {
			if (!isEnabled()) return;
			ChatUtil.info("NoClip: the server pulled you back, turning off");
			setEnabled(false);
		});
	}
}
