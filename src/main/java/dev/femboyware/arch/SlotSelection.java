package dev.femboyware.arch;

import dev.femboyware.mixin.ClientPlayerInteractionManagerAccessor;
import dev.femboyware.module.Module;
import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.player.Inventory;

/** Arch client's SlotSelection (FamilyFunction, used with permission), as written: one module owns hotbar switching at a time. */
public final class SlotSelection {
	private static Object owner;
	private static Inventory inventory;

	private SlotSelection() {
	}

	public static void resetForInventory(Inventory current) {
		if (inventory != current) {
			owner = null;
			inventory = null;
		}
	}

	private static void prune() {
		if (owner instanceof Module module) {
			if (!module.isEnabled()) {
				owner = null;
				inventory = null;
			}
		}
	}

	public static boolean begin(Object requestedOwner, Inventory requestedInventory) {
		prune();
		if (requestedOwner != null && requestedInventory != null) {
			if (inventory != requestedInventory) {
				owner = null;
				inventory = null;
			}
			if (owner != null && owner != requestedOwner) {
				return false;
			} else {
				owner = requestedOwner;
				inventory = requestedInventory;
				return true;
			}
		} else {
			return false;
		}
	}

	public static boolean owns(Object requestedOwner, Inventory requestedInventory) {
		prune();
		return owner == requestedOwner && inventory == requestedInventory;
	}

	public static boolean isOwned() {
		prune();
		return owner != null;
	}

	public static boolean select(Object requestedOwner, Inventory requestedInventory, int slot) {
		if (owns(requestedOwner, requestedInventory) && Inventory.isHotbarSlot(slot)) {
			requestedInventory.setSelectedSlot(slot);
			return true;
		} else {
			return false;
		}
	}

	public static void complete(Object requestedOwner, int restoreSlot) {
		if (owner == requestedOwner) {
			if (inventory != null && Inventory.isHotbarSlot(restoreSlot)) {
				inventory.setSelectedSlot(restoreSlot);
			}
			owner = null;
			inventory = null;
		}
	}

	public static void syncCarriedItem(Minecraft client) {
		if (TickActions.maySwapSlot()) {
			if (client.player != null && client.level != null && client.gameMode != null) {
				((ClientPlayerInteractionManagerAccessor) client.gameMode).femboyware$syncSelectedSlot();
			}
		}
	}
}
