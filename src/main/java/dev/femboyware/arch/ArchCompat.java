package dev.femboyware.arch;

import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.MultiPlayerGameMode;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.protocol.Packet;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.PiercingWeapon;

/**
 * The few calls in the Arch code that differ between game versions. Arch is written for 26.3; on
 * 26.3 these are exactly its calls, and on older versions the same thing in that version's terms.
 */
public final class ArchCompat {
	private ArchCompat() {
	}

	/** Arch: {@code client.getWindow().isFocused()}; before 26.2 the game asks {@code isWindowActive()}. */
	public static boolean windowFocused(Minecraft client) {
		//? if >=26.2 {
		/*return client.getWindow().isFocused();
		*///?} else {
		return client.isWindowActive();
		//?}
	}

	/** Arch: {@code player.swing(MAIN_HAND, stack.getAttackAnimation(), false)}. */
	public static void swingAttack(LocalPlayer player) {
		//? if >=26.3 {
		/*player.swing(InteractionHand.MAIN_HAND, player.getMainHandItem().getAttackAnimation(), false);
		*///?} else {
		player.swing(InteractionHand.MAIN_HAND);
		//?}
	}

	/** Arch: {@code player.swing(hand, stack.getInteractAnimation(), false)}. */
	public static void swingInteract(LocalPlayer player, InteractionHand hand) {
		//? if >=26.3 {
		/*player.swing(hand, player.getMainHandItem().getInteractAnimation(), false);
		*///?} else {
		player.swing(hand);
		//?}
	}

	/** Arch: the use went through and the client is the one to swing ({@code SwingSource.PREDICTED}). */
	public static boolean clientSwings(InteractionResult result) {
		//? if >=26.3 {
		/*return result instanceof InteractionResult.Success success && success.swingSource() == InteractionResult.SwingSource.PREDICTED;
		*///?} else {
		return result instanceof InteractionResult.Success success && success.swingSource() == InteractionResult.SwingSource.CLIENT;
		//?}
	}

	/** Arch: {@code connection.send(ServerboundPunchPacket.INSTANCE)}; that packet only exists from 26.3. */
	public static void sendPunch(Minecraft client) {
		//? if >=26.3 {
		/*if (client.getConnection() != null) client.getConnection().send(net.minecraft.network.protocol.game.ServerboundPunchPacket.INSTANCE);
		*///?}
	}

	public static void piercingAttack(MultiPlayerGameMode gameMode, ItemStack stack, PiercingWeapon piercing) {
		//? if >=26.3 {
		/*gameMode.piercingAttack(stack.getAttackAnimation(), piercing);
		*///?} else {
		gameMode.piercingAttack(piercing);
		//?}
	}

	/**
	 * For an attack packet, the entity it hits (-1 where the packet doesn't say), or -2 for any other
	 * packet. Arch reads {@code ServerboundAttackPacket}; before 26.2 attacks went as interact packets.
	 */
	public static int attackedEntity(Packet<?> packet) {
		//? if >=26.2 {
		/*return packet instanceof net.minecraft.network.protocol.game.ServerboundAttackPacket attack ? attack.entityId() : -2;
		*///?} else {
		if (!(packet instanceof net.minecraft.network.protocol.game.ServerboundInteractPacket interact)) return -2;
		boolean[] attack = {false};
		interact.dispatch(new net.minecraft.network.protocol.game.ServerboundInteractPacket.Handler() {
			@Override
			public void onInteraction(InteractionHand hand) {
			}

			@Override
			public void onInteraction(InteractionHand hand, net.minecraft.world.phys.Vec3 pos) {
			}

			@Override
			public void onAttack() {
				attack[0] = true;
			}
		});
		return attack[0] ? -1 : -2;
		//?}
	}
}
