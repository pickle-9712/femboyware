package dev.femboyware.module.donut;

import dev.femboyware.event.PacketEvent;
import dev.femboyware.module.Category;
import dev.femboyware.module.Module;
import dev.femboyware.setting.NumberSetting;
import dev.femboyware.setting.StringSetting;
import dev.femboyware.util.InventoryUtil;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.protocol.game.ClientboundSystemChatPacket;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * DonutSMP redstone torch flip: buys full stacks of sticks and redstone dust off the auction house
 * under your prices, crafts them into redstone torches in your inventory's crafting grid, and sells
 * the torches with /sell. Then again.
 * <p>
 * Every inventory click is paced like a hand on a mouse: a pause between each one, longer for
 * slots further apart, never two at once. Nothing touches your real cursor or camera, so you can
 * tab out while it runs. Buying opens {@code /ah <item> stack} once and clicks listings straight
 * off that page, for Donut's Quick Buy (no confirm menu), refreshing the page rather than reopening it.
 */
public final class TorchFlipModule extends Module {
	private static final Logger LOGGER = LoggerFactory.getLogger("femboyware");
	/** The inventory crafting grid: result, then top-left and bottom-left (redstone over stick). */
	private static final int RESULT = 0, GRID_TOP = 1, GRID_BOTTOM = 3;
	private static final int SELL_CONFIRM = 53;

	private final StringSetting stickPrice = add(new StringSetting("Stick Stack Max", "Most to pay for a stack of 64 sticks", "2.2k"));
	private final StringSetting redstonePrice = add(new StringSetting("Redstone Stack Max", "Most to pay for a stack of 64 redstone dust", "15k"));
	private final NumberSetting maxStacks = add(new NumberSetting("Max Stacks", "Most stacks of each to buy a round (0 = as many as fit: fills your inventory half sticks, half redstone)", 0, 0, 18, 1));
	private final NumberSetting rounds = add(new NumberSetting("Rounds", "How many buy, craft and sell rounds (0 = keep going)", 0, 0, 100, 1));
	private final NumberSetting clickMin = add(new NumberSetting("Click Delay Min", "Shortest pause between clicks, ms", 160, 50, 1000, 10));
	private final NumberSetting clickMax = add(new NumberSetting("Click Delay Max", "Longest pause between clicks, ms", 340, 50, 1500, 10));

	private final MacroWorker worker = new MacroWorker("femboyware Torch Flip");
	private final Random random = new Random();
	/** The server said you can't afford a buy. */
	private volatile boolean broke;
	private int roundsDone, torchesSold;

	public TorchFlipModule() {
		super("Torch Flip", "Buys stick and redstone stacks off the AH, crafts redstone torches and /sells them, at a hand's pace", Category.MISC);
	}

	@Override
	public boolean persistsEnabled() {
		return false;
	}

	@Override
	public String getInfo() {
		return roundsDone + " rounds";
	}

	@Override
	protected void onEnable() {
		if (mc.player == null || mc.getConnection() == null) {
			say(ModuleChat.body().warn("Join a server first."));
			mc.execute(() -> setEnabled(false));
			return;
		}
		long sticks = ServerText.parseMoney(stickPrice.get()), redstone = ServerText.parseMoney(redstonePrice.get());
		if (sticks <= 0 || redstone <= 0) {
			say(ModuleChat.body().warn("Set both stack prices, like 2.2k and 15k."));
			mc.execute(() -> setEnabled(false));
			return;
		}
		roundsDone = 0;
		torchesSold = 0;
		broke = false;
		worker.start(() -> loop(sticks, redstone), failure -> {
			LOGGER.error("Torch Flip stopped", failure);
			say(ModuleChat.body().danger("Stopped").text(": " + failure));
			mc.execute(() -> setEnabled(false));
		});
	}

	@Override
	protected void onDisable() {
		worker.stop();
		LocalPlayer player = mc.player;
		if (player != null && player.containerMenu != player.inventoryMenu) player.closeContainer();
		say(ModuleChat.body().text("Done " + roundsDone + " rounds, sold " + torchesSold + " torches."));
	}

	@Override
	public void onPacketReceive(PacketEvent event) {
		if (!(event.getPacket() instanceof ClientboundSystemChatPacket chat) || chat.content() == null) return;
		String text = chat.content().getString().toLowerCase(java.util.Locale.ROOT);
		if (text.contains("enough money") || text.contains("cannot afford") || text.contains("can't afford") || text.contains("insufficient funds")) broke = true;
	}

	// ---------------------------------------------------------------- the loop (worker thread)

	private void loop(long stickMax, long redstoneMax) {
		Gui gui = new Gui(worker);
		while (true) {
			worker.check();
			int fit = worker.call(TorchFlipModule::stacksThatFit);
			int pairs = maxStacks.getInt() > 0 ? Math.min(fit, maxStacks.getInt()) : fit;
			if (pairs <= 0) {
				say(ModuleChat.body().warn("No room in your inventory").text(" for sticks and redstone, stopping."));
				stop();
			}
			int want = pairs * 64;
			say(ModuleChat.body().text("Buying ").value(pairs).text(" stacks each of redstone and sticks."));
			buyUpTo(gui, Items.REDSTONE, "redstone dust", "redstone dust stack", redstoneMax, want);
			buyUpTo(gui, Items.STICK, "stick", "stick stack", stickMax, want);
			gui.closeAll();
			pause(400, 700);
			int crafted = craft(gui);
			if (crafted == 0) {
				say(ModuleChat.body().warn("Couldn't craft any torches").text(", stopping."));
				stop();
			}
			sell(gui);
			roundsDone++;
			if (rounds.getInt() > 0 && roundsDone >= rounds.getInt()) {
				say(ModuleChat.body().text("Finished " + roundsDone + " rounds."));
				stop();
			}
			pause(800, 1500);
		}
	}

	/**
	 * Opens {@code /ah <search>} once and, with Quick Buy on, clicks every full stack at or under
	 * {@code max} on that page until you hold {@code want} (or run out of room). Nothing cheap
	 * enough showing: it clicks the page's refresh and looks again, never reopening the auction.
	 * Each listing is checked and clicked in the same moment on the game thread, and the next click
	 * waits for the page to update, so a pricier listing sliding into the slot never gets bought.
	 */
	private void buyUpTo(Gui gui, Item item, String name, String search, long max, int want) {
		if (worker.call(() -> count(item)) >= want) return;
		gui.closeAll();
		gui.command("ah " + search);
		if (!worker.waitFor(TorchFlipModule::auctionOpen, 10000L)) {
			say(ModuleChat.body().warn("The auction house didn't open").text(" for " + name + ", trying again next round."));
			return;
		}
		pause(350, 600);
		int bought = 0;
		while (true) {
			worker.check();
			if (broke) {
				say(ModuleChat.body().warn("Out of money").text(", stopping."));
				stop();
			}
			if (!worker.call(TorchFlipModule::auctionOpen)) {
				// Closed on us (lag, or the server): open it again and carry on
				gui.command("ah " + search);
				if (!worker.waitFor(TorchFlipModule::auctionOpen, 10000L)) return;
				pause(350, 600);
			}
			if (worker.call(() -> count(item)) >= want || worker.call(() -> !roomFor(item))) break;
			int state = worker.call(() -> mc.player.containerMenu.getStateId());
			// Find the cheapest full stack under the price and click it, in one go on the game thread
			boolean clicked = worker.call(() -> {
				List<ItemStack> stacks = Gui.containerNow();
				int pick = -1;
				double cheapest = Double.MAX_VALUE;
				for (int i = 0; i < 45 && i < stacks.size(); i++) {
					ItemStack stack = stacks.get(i);
					if (!stack.is(item) || stack.getCount() != 64) continue;
					double price = ServerText.askingPrice(stack);
					if (price > 0 && price <= max && price < cheapest) {
						cheapest = price;
						pick = i;
					}
				}
				if (pick < 0) return false;
				mc.gameMode.handleInventoryMouseClick(mc.player.containerMenu.containerId, pick, 0, ClickType.PICKUP, mc.player);
				return true;
			});
			if (clicked) {
				bought++;
				// Wait for the page to change (the stack gone) before the next click
				worker.waitFor(() -> mc.player.containerMenu.getStateId() != state, 1500L);
				pause(clickMin.get().longValue(), clickMax.get().longValue());
				continue;
			}
			// Nothing cheap enough on the page: refresh it and look again
			int refresh = worker.call(() -> refreshSlot(Gui.containerNow()));
			if (refresh < 0) {
				say(ModuleChat.body().warn("No " + name + " stacks under $" + ServerText.shortMoney(max)).text(" and no refresh button, trying again next round."));
				break;
			}
			pause(clickMin.get().longValue(), clickMax.get().longValue());
			String before = gui.fingerprint();
			gui.click(refresh, 0, ClickType.PICKUP);
			gui.waitChange(before, 3000L);
			pause(700, 1200);
		}
		gui.closeAll();
		if (bought > 0) say(ModuleChat.body().text("Clicked ").value(bought).text(" " + name + " stacks."));
	}

	private static boolean auctionOpen() {
		if (!Gui.containerOpenNow()) return false;
		String title = ServerText.normalize(dev.femboyware.util.Mc.screen().getTitle());
		return !title.contains("order") && (title.contains("auction") || refreshSlot(Gui.containerNow()) >= 0);
	}

	/** The auction page's refresh button (an anvil along the bottom row). */
	private static int refreshSlot(List<ItemStack> stacks) {
		for (int i = 45; i < stacks.size(); i++) if (stacks.get(i).is(Items.ANVIL)) return i;
		return -1;
	}

	/** Whether another full stack of {@code item} fits: an empty slot, or enough space across partial stacks. */
	private static boolean roomFor(Item item) {
		Inventory inventory = mc.player.getInventory();
		int space = 0;
		for (int i = 0; i < 36; i++) {
			ItemStack stack = inventory.getItem(i);
			if (stack.isEmpty()) return true;
			if (stack.is(item)) space += stack.getMaxStackSize() - stack.getCount();
		}
		return space >= 64;
	}

	/**
	 * Crafts torches in the inventory's 2x2 grid: a stack of redstone into the top-left, a stack of
	 * sticks under it, then a shift-click on the result takes as many as they make. Each click is
	 * its own mouse move. Returns how many torches came out.
	 */
	private int craft(Gui gui) {
		int before = worker.call(() -> count(Items.REDSTONE_TORCH));
		// Open the inventory like you'd press E, so the crafting happens with it on screen
		worker.run(() -> dev.femboyware.util.Mc.setScreen(new net.minecraft.client.gui.screens.inventory.InventoryScreen(mc.player)));
		if (!worker.waitFor(() -> dev.femboyware.util.Mc.screen() instanceof net.minecraft.client.gui.screens.inventory.InventoryScreen, 2000L)) return 0;
		pause(250, 450);
		clearGrid(gui);
		for (int batch = 0; batch < 20; batch++) {
			int redstone = worker.call(() -> stackSlot(Items.REDSTONE));
			int stick = worker.call(() -> stackSlot(Items.STICK));
			if (redstone < 0 || stick < 0) break;
			move(gui, redstone, GRID_TOP);
			move(gui, stick, GRID_BOTTOM);
			// The server works out the result; wait for it to show before taking it
			if (!worker.waitFor(() -> mc.player.inventoryMenu.getSlot(RESULT).getItem().is(Items.REDSTONE_TORCH), 3000L)) break;
			pause(distance(GRID_BOTTOM, RESULT));
			gui.clickInventory(RESULT, 0, ClickType.QUICK_MOVE);
			pause(250, 450);
			clearGrid(gui);
		}
		clearGrid(gui);
		int made = worker.call(() -> count(Items.REDSTONE_TORCH)) - before;
		pause(200, 400);
		gui.closeAll();
		return made;
	}

	/** Picks up the stack in {@code from} and puts it down in {@code to}; anything left on the cursor goes back. */
	private void move(Gui gui, int from, int to) {
		pause(clickMin.get().longValue(), clickMax.get().longValue());
		gui.clickInventory(from, 0, ClickType.PICKUP);
		pause(distance(from, to));
		gui.clickInventory(to, 0, ClickType.PICKUP);
		if (worker.call(() -> !mc.player.inventoryMenu.getCarried().isEmpty())) {
			pause(distance(to, from));
			gui.clickInventory(from, 0, ClickType.PICKUP);
		}
	}

	/** Shift-clicks anything left in the crafting grid back into the inventory. */
	private void clearGrid(Gui gui) {
		for (int slot = 1; slot <= 4; slot++) {
			int s = slot;
			if (worker.call(() -> mc.player.inventoryMenu.getSlot(s).hasItem())) {
				pause(clickMin.get().longValue(), clickMax.get().longValue());
				gui.clickInventory(s, 0, ClickType.QUICK_MOVE);
			}
		}
	}

	/** /sell, then each torch stack shift-clicked into it one at a time, then confirm. */
	private void sell(Gui gui) {
		if (worker.call(() -> count(Items.REDSTONE_TORCH)) == 0) return;
		gui.closeAll();
		gui.command("sell");
		if (!worker.waitFor(TorchFlipModule::sellMenuOpen, 10000L)) {
			say(ModuleChat.body().warn("The sell menu didn't open").text(", keeping the torches for next round."));
			return;
		}
		pause(400, 700);
		// Shift-double-click on a torch: every torch stack goes in at once, the way the game does it
		int sold = worker.call(() -> {
			AbstractContainerMenu menu = mc.player.containerMenu;
			int moved = 0;
			for (Slot slot : menu.slots) {
				if (!(slot.container instanceof Inventory) || !slot.getItem().is(Items.REDSTONE_TORCH)) continue;
				int stack = slot.getItem().getCount();
				mc.gameMode.handleInventoryMouseClick(menu.containerId, slot.index, 0, ClickType.QUICK_MOVE, mc.player);
				// Still there: the sell menu is full, so the rest stay for next time
				if (slot.getItem().is(Items.REDSTONE_TORCH)) break;
				moved += stack;
			}
			return moved;
		});
		for (int tries = 0; tries < 3 && worker.call(() -> sellMenuOpen() && waiting(mc.player.containerMenu)); tries++) {
			pause(350, 650);
			gui.click(SELL_CONFIRM, 0, ClickType.PICKUP);
			pause(800, 1100);
		}
		gui.closeAll();
		torchesSold += sold;
		say(ModuleChat.body().text("Sold ").value(sold).text(" redstone torches."));
	}

	// ---------------------------------------------------------------- helpers

	/** Pause before a click, as long as moving the mouse from one slot to the other would take. */
	private long distance(int from, int to) {
		int[] a = position(from), b = position(to);
		double far = Math.hypot(a[0] - b[0], a[1] - b[1]);
		return clickMin.get().longValue() + Math.round(far * 22) + random.nextInt(Math.max(1, (int) (clickMax.get() - clickMin.get())));
	}

	/** Roughly where a player inventory slot sits on screen, in slots. */
	private static int[] position(int slot) {
		if (slot == RESULT) return new int[] {8, 1};
		if (slot >= 1 && slot <= 4) return new int[] {5 + (slot - 1) % 2, (slot - 1) / 2};
		if (slot >= 36) return new int[] {slot - 36, 8};
		if (slot >= 9) return new int[] {(slot - 9) % 9, 4 + (slot - 9) / 9};
		return new int[] {0, 0};
	}

	private void pause(long ms) {
		// Now and then a longer hesitation, like looking at the screen
		worker.sleep(ms + (random.nextInt(8) == 0 ? 150 + random.nextInt(250) : 0));
	}

	private void pause(long min, long max) {
		pause(min + (max > min ? random.nextLong(max - min) : 0));
	}

	/** Player inventory menu slot of the fullest stack of {@code item}, or -1. */
	private static int stackSlot(Item item) {
		Inventory inventory = mc.player.getInventory();
		int best = -1, most = 0;
		for (int i = 0; i < 36; i++) {
			ItemStack stack = inventory.getItem(i);
			if (stack.is(item) && stack.getCount() > most) {
				most = stack.getCount();
				best = i;
			}
		}
		return best < 0 ? -1 : InventoryUtil.screenSlot(best);
	}

	/**
	 * How many stacks each of redstone and sticks fit: every empty slot, plus the slots already
	 * holding them, shared evenly. Crafting a pair frees two slots and the torches take one, so
	 * a full inventory still has room for what comes out.
	 */
	private static int stacksThatFit() {
		Inventory inventory = mc.player.getInventory();
		int usable = 0;
		for (int i = 0; i < 36; i++) {
			ItemStack stack = inventory.getItem(i);
			if (stack.isEmpty() || stack.is(Items.REDSTONE) || stack.is(Items.STICK)) usable++;
		}
		return usable / 2;
	}

	private static int count(Item item) {
		Inventory inventory = mc.player.getInventory();
		int total = 0;
		for (int i = 0; i < 36; i++) if (inventory.getItem(i).is(item)) total += inventory.getItem(i).getCount();
		return total;
	}

	private static boolean sellMenuOpen() {
		LocalPlayer player = mc.player;
		if (player == null || player.containerMenu == player.inventoryMenu || !(dev.femboyware.util.Mc.screen() instanceof AbstractContainerScreen<?> screen)) return false;
		int slots = 0;
		for (Slot slot : player.containerMenu.slots) if (!(slot.container instanceof Inventory)) slots++;
		String title = screen.getTitle().getString().toLowerCase(java.util.Locale.ROOT);
		// Never put items into a trade or gift menu
		return slots > SELL_CONFIRM && !title.contains("trade") && !title.contains("gift");
	}

	private static boolean waiting(AbstractContainerMenu menu) {
		for (Slot slot : menu.slots) if (!(slot.container instanceof Inventory) && slot.index != SELL_CONFIRM && slot.hasItem()) return true;
		return false;
	}

	private void stop() {
		mc.execute(() -> setEnabled(false));
		throw new MacroWorker.Cancelled();
	}

	private void say(ModuleChat.Body body) {
		ModuleChat.send(this, body);
	}
}
