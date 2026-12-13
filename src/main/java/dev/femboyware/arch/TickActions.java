package dev.femboyware.arch;

import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ServerboundClientTickEndPacket;
import net.minecraft.network.protocol.game.ServerboundContainerClickPacket;
import net.minecraft.network.protocol.game.ServerboundContainerClosePacket;
import net.minecraft.network.protocol.game.ServerboundPlayerActionPacket;
import net.minecraft.network.protocol.game.ServerboundPlayerActionPacket.Action;
import net.minecraft.network.protocol.game.ServerboundPlayerCommandPacket;
import net.minecraft.network.protocol.game.ServerboundSetCarriedItemPacket;
import net.minecraft.network.protocol.game.ServerboundUseItemOnPacket;
import net.minecraft.network.protocol.game.ServerboundUseItemPacket;

/**
 * Arch client's TickActions (FamilyFunction, used with permission), as written: what's been sent this
 * tick (up to the tick-end packet), so nothing goes out in a combination a vanilla client can't send.
 */
public final class TickActions {
	private static boolean attacked;
	private static int attackedEntity = -1;
	private static boolean rightClicked;
	private static boolean sprintToggled;
	private static boolean released;
	private static boolean stabbed;
	private static boolean closedWindow;
	private static boolean windowOpen;
	private static Object lastPlayer;
	private static int sentSlot = -1;

	private TickActions() {
	}

	public static void onSent(Object player, Packet<?> packet) {
		if (player != lastPlayer) {
			lastPlayer = player;
			reset();
		}
		int attack = ArchCompat.attackedEntity(packet);
		if (packet instanceof ServerboundClientTickEndPacket) {
			attacked = false;
			attackedEntity = -1;
			rightClicked = false;
			sprintToggled = false;
			released = false;
			stabbed = false;
			closedWindow = false;
		} else if (packet instanceof ServerboundSetCarriedItemPacket carried) {
			sentSlot = carried.getSlot();
		} else if (attack != -2) {
			attacked = true;
			attackedEntity = attack;
		} else if (!(packet instanceof ServerboundUseItemOnPacket) && !(packet instanceof ServerboundUseItemPacket)) {
			if (packet instanceof ServerboundPlayerActionPacket action) {
				if (action.getAction() == Action.RELEASE_USE_ITEM) {
					released = true;
					return;
				}
			}
			if (packet instanceof ServerboundPlayerActionPacket action) {
				if (action.getAction() == Action.STAB) {
					stabbed = true;
					return;
				}
			}
			if (packet instanceof ServerboundPlayerCommandPacket command) {
				ServerboundPlayerCommandPacket.Action action = command.getAction();
				if (action == ServerboundPlayerCommandPacket.Action.START_SPRINTING || action == ServerboundPlayerCommandPacket.Action.STOP_SPRINTING) {
					sprintToggled = true;
				}
			} else {
				if (packet instanceof ServerboundContainerClickPacket click) {
					if (click.containerId() == 0) {
						windowOpen = true;
						return;
					}
				}
				if (packet instanceof ServerboundContainerClosePacket) {
					windowOpen = false;
					closedWindow = true;
				}
			}
		} else {
			rightClicked = true;
		}
	}

	public static void reset() {
		attacked = false;
		attackedEntity = -1;
		rightClicked = false;
		sprintToggled = false;
		released = false;
		stabbed = false;
		closedWindow = false;
		windowOpen = false;
		sentSlot = -1;
	}

	public static boolean mayAttack(int entityId) {
		return slotFlushAllowed() && !rightClicked && !released && !closedWindow && !windowOpen && (!attacked || entityId >= 0 && entityId == attackedEntity);
	}

	public static boolean mayRightClick() {
		return slotFlushAllowed() && !attacked && !stabbed && !released && !windowOpen;
	}

	public static boolean maySwapSlot() {
		return !attacked && !stabbed && !rightClicked && !released && !sprintToggled && !windowOpen;
	}

	public static boolean mayClickWindow() {
		return !attacked && !rightClicked;
	}

	private static boolean slotFlushAllowed() {
		LocalPlayer player = Minecraft.getInstance().player;
		boolean pending = player != null && sentSlot >= 0 && player.getInventory().getSelectedSlot() != sentSlot;
		return !pending || maySwapSlot();
	}

	public static boolean windowOpen() {
		return windowOpen;
	}
}
