package dev.femboyware.arch;

import java.util.function.Predicate;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;

/** Arch client's InventoryUtils (FamilyFunction, used with permission): the hotbar searches the copied modules use. */
public final class InventoryUtils {
	private InventoryUtils() {
	}

	public static int findHotbar(Inventory inventory, Item item) {
		return findHotbar(inventory, (Predicate<ItemStack>) (stack) -> stack.is(item));
	}

	public static int findHotbar(Inventory inventory, Predicate<ItemStack> matches) {
		return find(inventory, Inventory.getSelectionSize(), matches);
	}

	public static int findInventory(Inventory inventory, Item item) {
		return findInventory(inventory, (Predicate<ItemStack>) (stack) -> stack.is(item));
	}

	public static int findInventory(Inventory inventory, Predicate<ItemStack> matches) {
		return find(inventory, inventory.getNonEquipmentItems().size(), matches);
	}

	private static int find(Inventory inventory, int size, Predicate<ItemStack> matches) {
		for (int slot = 0; slot < size; ++slot) {
			if (matches.test(inventory.getItem(slot))) {
				return slot;
			}
		}
		return -1;
	}
}
