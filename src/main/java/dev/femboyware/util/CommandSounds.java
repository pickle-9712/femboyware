package dev.femboyware.util;

import net.minecraft.client.Minecraft;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientboundSoundEntityPacket;
import net.minecraft.network.protocol.game.ClientboundSoundPacket;

/**
 * The sound a server plays back when you send a command or message (DonutSMP's ding on /tpa and
 * the like): a sound packet at your own spot, or on you, just after you sent it. Modules that send
 * over and over use this to keep it quiet.
 */
public final class CommandSounds {
	/** How long after sending a reply sound is still counted as one. */
	private static final long WINDOW_MILLIS = 3000;
	/** How near you a sound must be played to be yours: the server plays these right where you stand. */
	private static final double NEAR = 2.5;

	private CommandSounds() {
	}

	/** Whether {@code packet} is the server's sound for something sent at {@code sentAt}. */
	public static boolean isReply(Packet<?> packet, long sentAt) {
		if (sentAt <= 0 || System.currentTimeMillis() - sentAt > WINDOW_MILLIS) return false;
		var player = Minecraft.getInstance().player;
		if (player == null) return false;
		if (packet instanceof ClientboundSoundEntityPacket sound) return sound.getId() == player.getId();
		if (!(packet instanceof ClientboundSoundPacket sound)) return false;
		double dx = sound.getX() - player.getX(), dy = sound.getY() - (player.getY() + 1), dz = sound.getZ() - player.getZ();
		return dx * dx + dy * dy + dz * dz <= NEAR * NEAR;
	}
}
