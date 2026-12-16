package dev.femboyware.util;

import net.minecraft.network.Connection;
import net.minecraft.network.protocol.Packet;

/**
 * 26.3 servers kick you ("Invalid move player packet received") for a second position packet
 * before your client's tick-end packet: one position a client tick. Fake falls (up, then back
 * down), Bypass Totems follow-ups, the offset nudge and Anti Suffocate's flush all send several in
 * one tick. So on 26.3, right before a second position packet goes out, a tick-end packet goes
 * first and the server takes the next position as a new client tick. Nothing changes on older
 * versions, whose servers don't have the check.
 */
public final class TickSplit {
	private static boolean position;
	private static boolean sending;

	private TickSplit() {
	}

	/** From the send hook, for every packet that's going out (not cancelled). */
	public static void beforeSend(Connection connection, Packet<?> packet) {
		//? if >=26.3 {
		/*if (sending) return;
		if (packet instanceof net.minecraft.network.protocol.game.ServerboundClientTickEndPacket) {
			position = false;
			return;
		}
		if (!(packet instanceof net.minecraft.network.protocol.game.ServerboundMovePlayerPacket move) || !move.hasPosition()) return;
		if (position) {
			sending = true;
			try {
				connection.send(net.minecraft.network.protocol.game.ServerboundClientTickEndPacket.INSTANCE);
			} finally {
				sending = false;
			}
		}
		position = true;
		*///?}
	}
}
