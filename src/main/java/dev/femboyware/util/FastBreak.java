package dev.femboyware.util;

import dev.femboyware.FemboyWare;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.protocol.game.ServerboundPlayerActionPacket;
import net.minecraft.network.protocol.game.ServerboundPlayerActionPacket.Action;
import net.minecraft.world.InteractionHand;

/**
 * Digging packets, for every module that mines with them, in one of two ways:
 * <ul>
 *   <li><b>Fast</b>: the server breaks a block once it's 70% dug, and again at once if it's put back. Anticheats
 *   built on older versions of Grim time digs themselves, but forget the one they're timing when told that a dig
 *   far overhead was given up. Nothing else comes of that, other than the cracks everyone else sees going away.
 *   From Psyop's FastBreak (https://github.com/CunnyCorp/Psyop), GPL-3.0, which is made for 9b9t.</li>
 *   <li><b>Careful</b>: every break waits as long as it would by hand, with no more packets than by hand, which
 *   Grim's newer versions have nothing against. They throw away the fast kind.</li>
 * </ul>
 * Fast goes first. A server that refuses it gets the careful kind for a while, then is tried again.
 */
public final class FastBreak {
	private static final Minecraft mc = Minecraft.getInstance();
	/** Far out of anyone's reach, so the server does nothing else with it. */
	private static final int FAR = 1337;
	private static final long SECOND = 1_000_000_000L;
	/** Grim wants about this long between finishing one block and starting the next. */
	private static final long PAUSE = 300_000_000L;

	private static boolean sending;
	private static ClientPacketListener server;
	private static long carefulUntil;
	private static int refusals;
	/** Breaks refused since one last went through. */
	private static int strikes;
	private static long lastFinish;

	private FastBreak() {
	}

	/** Whether the packet going out is one of these, so nothing else adds to it. */
	public static boolean isSending() {
		return sending;
	}

	/** Whether this server has refused fast breaks lately. */
	public static boolean careful() {
		if (server != mc.getConnection()) {
			server = mc.getConnection();
			refusals = strikes = 0;
			carefulUntil = lastFinish = System.nanoTime() - SECOND;
		}
		return System.nanoTime() < carefulUntil;
	}

	/** A fast break that should have gone through didn't. One can be down to a pearl or lag; two in a row are the server's doing. */
	public static void refused() {
		if (careful() || ++strikes < 2 && refusals == 0) return;
		strikes = 0;
		refusals++;
		long wait = Math.min(600, 60L << Math.min(refusals - 1, 4));
		carefulUntil = System.nanoTime() + wait * SECOND;
		FemboyWare.LOGGER.info("Fast breaks refused by the server: timing them in full for {} s", wait);
		if (refusals == 1) ChatUtil.info("The server refused fast breaks, so blocks are being mined at normal speed for a while");
	}

	/** One went through before it could have by hand. */
	public static void worked() {
		if (!careful()) refusals = strikes = 0;
	}

	/** Whether a careful dig can be started yet. */
	public static boolean canStart() {
		return !careful() || System.nanoTime() - lastFinish >= PAUSE;
	}

	/** How long a careful break has to wait after the dig started, or after the last time it was stopped. */
	public static long fullTime(float perTick) {
		return perTick <= 0 ? Long.MAX_VALUE : (long) Math.ceil(1 / perTick) * SECOND / 20 + SECOND / 30;
	}

	/**
	 * Starts a dig. A fast one is stopped again at once, which leaves the server finishing it on its own
	 * unless it's already finishing another.
	 */
	public static void start(BlockPos pos, Direction face, boolean fast) {
		send(Action.START_DESTROY_BLOCK, pos, face);
		if (fast) stop(pos, face, true);
		else mc.player.swing(InteractionHand.MAIN_HAND);
	}

	/** Breaks the block last started, if it's far enough along by the server's count. */
	public static void stop(BlockPos pos, Direction face, boolean fast) {
		// Grim only looks at how fast your tool digs when you swing it
		if (fast) forget(pos, face);
		else mc.player.swing(InteractionHand.MAIN_HAND);
		send(Action.STOP_DESTROY_BLOCK, pos, face);
		lastFinish = System.nanoTime();
	}

	/** Makes an older Grim forget the dig it's timing. */
	public static void forget(BlockPos pos, Direction face) {
		send(Action.ABORT_DESTROY_BLOCK, pos.above(FAR), face);
	}

	private static void send(Action action, BlockPos pos, Direction face) {
		boolean before = sending;
		sending = true;
		try {
			mc.getConnection().send(new ServerboundPlayerActionPacket(action, pos, face));
		} finally {
			sending = before;
		}
	}
}
