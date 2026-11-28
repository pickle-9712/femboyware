package dev.femboyware.module.combat;

import dev.femboyware.module.Category;
import dev.femboyware.module.Module;
import dev.femboyware.setting.ButtonSetting;
import dev.femboyware.setting.EnumSetting;
import dev.femboyware.setting.NumberSetting;
import dev.femboyware.setting.StringSetting;
import dev.femboyware.util.ChatUtil;
import dev.femboyware.util.InventoryUtil;
import dev.femboyware.util.Mc;
import java.util.Arrays;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;

/**
 * Sorts your inventory into your PvP kit: every slot holds the item the kit says, pulled from
 * wherever it is. Lay your inventory out how you like it and press Save Current As Kit to change it.
 */
public class PvpInventoryModule extends Module {
	public enum Mode {
		/** Only while your own inventory screen is open. */
		INVENTORY_OPEN,
		/** Any time no other container is open. */
		ALWAYS
	}

	/** Slots 0-35 of the inventory (0-8 the hotbar), then the offhand. */
	private static final int SLOTS = Inventory.INVENTORY_SIZE + 1;
	private static final int OFFHAND = Inventory.INVENTORY_SIZE;

	private static final String DEFAULT_KIT = String.join(",",
		// Hotbar
		"netherite_sword", "obsidian", "end_crystal", "golden_apple", "totem_of_undying", "respawn_anchor", "glowstone", "ender_pearl", "netherite_pickaxe",
		// Top row
		"shulker_box", "totem_of_undying", "totem_of_undying", "totem_of_undying", "totem_of_undying", "totem_of_undying", "totem_of_undying", "totem_of_undying", "experience_bottle",
		// Middle row
		"shulker_box", "totem_of_undying", "totem_of_undying", "totem_of_undying", "totem_of_undying", "totem_of_undying", "totem_of_undying", "experience_bottle", "experience_bottle",
		// Bottom row
		"shulker_box", "obsidian", "end_crystal", "totem_of_undying", "totem_of_undying", "totem_of_undying", "totem_of_undying", "ender_pearl", "ender_pearl",
		// Offhand
		"totem_of_undying");

	private final EnumSetting<Mode> mode = add(new EnumSetting<>("Mode", "When to sort: only with your inventory open, or any time", Mode.INVENTORY_OPEN));
	private final NumberSetting delay = add(new NumberSetting("Delay", "Milliseconds between moves", 80, 0, 500, 10));
	private final StringSetting kit = add(new StringSetting("Kit", "Item id for each slot: hotbar, top row, middle row, bottom row, offhand (blank = anything)", DEFAULT_KIT));
	private final ButtonSetting save = add(new ButtonSetting("Save Current As Kit", "Makes your inventory as it is right now the kit", this::saveCurrent));
	private final ButtonSetting reset = add(new ButtonSetting("Reset To Default Kit", "Goes back to the default crystal PvP kit", () -> {
		kit.set(DEFAULT_KIT);
		ChatUtil.info("PvP Inventory: kit reset to default");
	}));

	private long lastMove;
	private boolean warnedMainhand;

	public PvpInventoryModule() {
		super("PvP Inventory", "Moves your items into your PvP kit layout", Category.EQUIP);
	}

	private void saveCurrent() {
		if (nullCheck()) return;
		String[] ids = new String[SLOTS];
		for (int i = 0; i < SLOTS; i++) {
			ItemStack stack = stackAt(i);
			ids[i] = stack.isEmpty() ? "" : BuiltInRegistries.ITEM.getKey(stack.getItem()).getPath();
		}
		kit.set(String.join(",", ids));
		ChatUtil.info("PvP Inventory: saved your current inventory as the kit");
	}

	private String[] kitIds() {
		String[] ids = Arrays.copyOf(kit.get().split(",", -1), SLOTS);
		for (int i = 0; i < SLOTS; i++) {
			ids[i] = ids[i] == null ? "" : ids[i].trim().replace("minecraft:", "");
		}
		// Mainhand Totem keeps its slot stocked with a totem; going along with it stops the two
		// swapping that slot back and forth forever
		int kept = dev.femboyware.FemboyWare.getModules().get(MainhandTotemModule.class).keptSlot();
		if (kept >= 0 && !ids[kept].equals("totem_of_undying")) {
			if (!warnedMainhand) {
				ChatUtil.info("PvP Inventory: Mainhand Totem keeps a totem in hotbar slot " + (kept + 1) + ", so that slot stays a totem. Set its slot to one your kit already has a totem in to keep your kit as it is");
				warnedMainhand = true;
			}
			ids[kept] = "totem_of_undying";
		}
		return ids;
	}

	private ItemStack stackAt(int slot) {
		return slot == OFFHAND ? mc.player.getOffhandItem() : mc.player.getInventory().getItem(slot);
	}

	/** Any colour of shulker box counts as a shulker box; everything else matches by id. */
	private static boolean matches(ItemStack stack, String id) {
		if (id.isEmpty() || stack.isEmpty()) return false;
		String have = BuiltInRegistries.ITEM.getKey(stack.getItem()).getPath();
		if (id.equals("shulker_box")) return have.endsWith("shulker_box");
		return have.equals(id);
	}

	@Override
	public void onTick() {
		if (nullCheck() || mc.player.containerMenu != mc.player.inventoryMenu) return;
		boolean open = Mc.screen() instanceof InventoryScreen;
		if (!open && (mode.is(Mode.INVENTORY_OPEN) || Mc.screen() != null)) return;
		if (!mc.player.inventoryMenu.getCarried().isEmpty()) return;
		long now = System.currentTimeMillis();
		if (now - lastMove < delay.getInt()) return;

		String[] ids = kitIds();
		// Hotbar and offhand first, they matter most in a fight
		int[] order = new int[SLOTS];
		int n = 0;
		for (int i = 0; i < Inventory.SELECTION_SIZE; i++) order[n++] = i;
		order[n++] = OFFHAND;
		for (int i = Inventory.SELECTION_SIZE; i < Inventory.INVENTORY_SIZE; i++) order[n++] = i;

		for (int target : order) {
			String want = ids[target];
			if (want.isEmpty() || matches(stackAt(target), want)) continue;
			int source = findSource(ids, want, target);
			if (source < 0) continue;
			move(source, target);
			lastMove = now;
			return;
		}
	}

	/** The biggest stack of {@code want} sitting somewhere the kit doesn't already want it. */
	private int findSource(String[] ids, String want, int target) {
		int best = -1;
		int bestCount = 0;
		for (int i = 0; i < SLOTS; i++) {
			if (i == target) continue;
			ItemStack stack = stackAt(i);
			if (!matches(stack, want) || matches(stack, ids[i])) continue;
			if (stack.getCount() > bestCount) {
				best = i;
				bestCount = stack.getCount();
			}
		}
		return best;
	}

	private void move(int source, int target) {
		if (target == OFFHAND) {
			InventoryUtil.swapWithOffhand(source);
		} else if (source == OFFHAND) {
			InventoryUtil.swapWithOffhand(target);
		} else if (target < Inventory.SELECTION_SIZE) {
			InventoryUtil.swapWithHotbar(source, target);
		} else if (source < Inventory.SELECTION_SIZE) {
			InventoryUtil.swapWithHotbar(target, source);
		} else {
			InventoryUtil.swapSlots(InventoryUtil.screenSlot(source), InventoryUtil.screenSlot(target));
		}
	}
}
