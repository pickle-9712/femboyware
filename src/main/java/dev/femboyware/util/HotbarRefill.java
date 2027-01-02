package dev.femboyware.util;

import dev.femboyware.FemboyWare;
import dev.femboyware.module.combat.QuiverModule;
import java.util.HashMap;
import java.util.Map;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/** Tops up what you fight with in the hotbar from the rest of your inventory, before it runs out. */
public final class HotbarRefill {
	private static final Minecraft mc = Minecraft.getInstance();
	/** Refill once the hotbar is down to this many: at ten crystals a second the last few go in no time. */
	private static final int LOW = 32;
	private static final long GAP = 100;

	/** The hotbar slot each item was last in, so it goes back where your hand expects it. */
	private static final Map<Item, Integer> slots = new HashMap<>();
	private static long lastRefill;

	private HotbarRefill() {
	}

	/** Call every tick with what should stay stocked, most important first. */
	public static void tick(Item... items) {
		Inventory inventory = mc.player.getInventory();
		for (Item item : items) {
			int slot = InventoryUtil.findHotbar(stack -> stack.is(item));
			if (slot != -1) slots.put(item, slot);
		}
		if (System.currentTimeMillis() - lastRefill < GAP || !canClick()) return;
		for (Item item : items) {
			int from = fullest(item);
			if (from == -1) continue;
			int slot = -1;
			int held = 0;
			for (int i = 0; i < Inventory.SELECTION_SIZE; i++) {
				ItemStack stack = inventory.getItem(i);
				if (!stack.is(item)) continue;
				if (slot == -1) slot = i;
				held += stack.getCount();
			}
			if (held > LOW) continue;
			if (slot == -1) slot = emptySlot(item);
			// Changing what's in your hand would stop you eating it
			if (slot == -1 || mc.player.isUsingItem() && slot == inventory.getSelectedSlot()) continue;
			if (inventory.getItem(slot).is(item)) InventoryUtil.swapSlots(InventoryUtil.screenSlot(from), InventoryUtil.screenSlot(slot));
			else InventoryUtil.swapWithHotbar(from, slot);
			slots.put(item, slot);
			lastRefill = System.currentTimeMillis();
			return;
		}
	}

	/** Not while you're moving items about yourself, or have a chest open. */
	private static boolean canClick() {
		return !(Mc.screen() instanceof AbstractContainerScreen<?>) && mc.player.containerMenu == mc.player.inventoryMenu
			&& mc.player.inventoryMenu.getCarried().isEmpty() && !FemboyWare.getModules().get(QuiverModule.class).isBusy();
	}

	/** The biggest stack of it outside the hotbar, or -1. */
	private static int fullest(Item item) {
		Inventory inventory = mc.player.getInventory();
		int best = -1;
		for (int i = Inventory.SELECTION_SIZE; i < Inventory.INVENTORY_SIZE; i++) {
			ItemStack stack = inventory.getItem(i);
			if (stack.is(item) && (best == -1 || stack.getCount() > inventory.getItem(best).getCount())) best = i;
		}
		return best;
	}

	/** Where to put it when the hotbar has none: where it was, else an empty slot, else one taken by spare obsidian or crystals. */
	private static int emptySlot(Item item) {
		Inventory inventory = mc.player.getInventory();
		int last = slots.getOrDefault(item, -1);
		if (last != -1 && (inventory.getItem(last).isEmpty() || isSpare(last))) return last;
		int empty = InventoryUtil.findHotbar(ItemStack::isEmpty);
		if (empty != -1) return empty;
		for (int i = 0; i < Inventory.SELECTION_SIZE; i++) if (isSpare(i)) return i;
		return -1;
	}

	/** Obsidian or crystals the hotbar has another stack of. Mined blocks land in any slot that's free. */
	private static boolean isSpare(int slot) {
		Inventory inventory = mc.player.getInventory();
		ItemStack stack = inventory.getItem(slot);
		if (!stack.is(Items.OBSIDIAN) && !stack.is(Items.END_CRYSTAL)) return false;
		for (int i = 0; i < Inventory.SELECTION_SIZE; i++) if (i != slot && inventory.getItem(i).is(stack.getItem())) return true;
		return false;
	}
}
