package dev.femboyware.module.donut;

import dev.femboyware.event.PacketEvent;
import dev.femboyware.module.Category;
import dev.femboyware.module.Module;
import dev.femboyware.setting.BoolSetting;
import dev.femboyware.setting.NumberSetting;
import dev.femboyware.util.Mc;
import java.util.concurrent.ThreadLocalRandom;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ServerboundUseItemOnPacket;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ChestMenu;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.inventory.ShulkerBoxMenu;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.entity.BarrelBlockEntity;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.minecraft.world.level.block.entity.ShulkerBoxBlockEntity;

/**
 * Takes everything out of a barrel (and optionally chests and shulkers) when you open it, the most
 * valuable first. Ported as close to 1:1 as possible from a friend's Meteor addon, with their
 * permission. One addition: it only runs on a container block you just right-clicked, so a server
 * menu (shop, auction house, orders) can never be clicked by it, whatever its title.
 */
public class BarrelGrabModule extends Module {
	/** How long after right-clicking a container block its menu may open. */
	private static final long OPEN_WINDOW_MILLIS = 3000;

	private final BoolSetting grabChests = add(new BoolSetting("Grab Shulkers And Chests", "Also empty shulker boxes and chests (single and double), not just barrels", true));
	private final NumberSetting minDelay = add(new NumberSetting("Min Delay", "Lowest possible ticks between each item taken (20 ticks = 1 second)", 1, 1, 20, 1));
	private final NumberSetting maxDelay = add(new NumberSetting("Max Delay", "Highest possible ticks between each item taken", 2, 1, 20, 1));
	private final BoolSetting priorityItems = add(new BoolSetting("Priority Items", "Takes the more expensive instead of the cheaper items", true));
	private final BoolSetting closeWhenEmpty = add(new BoolSetting("Close When Empty", "Close the container once everything has been taken out", true));

	private AbstractContainerMenu active;
	private int activeSlots;
	private int cooldown;
	private volatile BlockPos clickedPos;
	private volatile long clickedAt;

	public BarrelGrabModule() {
		super("Barrel Grab", "Automatically takes everything out of a barrel when you open it", Category.AUTO);
	}

	private int randomDelay() {
		int lo = (int) Math.min(minDelay.get(), maxDelay.get());
		int hi = (int) Math.max(minDelay.get(), maxDelay.get());
		return ThreadLocalRandom.current().nextInt(lo, hi + 1);
	}

	@Override
	protected void onEnable() {
		active = null;
		cooldown = 0;
	}

	@Override
	public void onPacketSend(PacketEvent event) {
		if (event.getPacket() instanceof ServerboundUseItemOnPacket use) {
			//? if >=26.3 {
			/*clickedPos = use.hitResult().getBlockPos();
			*///?} else {
			clickedPos = use.getHitResult().getBlockPos();
			//?}
			clickedAt = System.currentTimeMillis();
		}
	}

	@Override
	public void onTick() {
		if (mc.player == null || mc.gameMode == null) return;
		AbstractContainerMenu handler = mc.player.containerMenu;
		boolean isGeneric = handler instanceof ChestMenu;
		boolean isShulker = handler instanceof ShulkerBoxMenu;
		if (!isGeneric && !isShulker) {
			active = null;
			return;
		}
		if (handler != active) {
			boolean barrel = isGeneric && isContainerNamed("container.barrel");
			boolean chest = isGeneric && (isContainerNamed("container.chest") || isContainerNamed("container.chestDouble"));
			if ((barrel || (chest || isShulker) && grabChests.get()) && openedByMe()) {
				active = handler;
				activeSlots = isGeneric ? ((ChestMenu) handler).getRowCount() * 9 : 27;
			} else {
				active = null;
			}
			cooldown = 0;
		}
		if (active == null) return;
		if (cooldown > 0) {
			cooldown--;
			return;
		}
		if (priorityItems.get()) {
			int bestSlot = -1;
			int bestRank = Integer.MAX_VALUE;
			for (int i = 0; i < activeSlots; i++) {
				Slot slot = active.getSlot(i);
				if (!slot.hasItem()) continue;
				int rank = priorityRank(slot.getItem());
				if (rank < bestRank) {
					bestRank = rank;
					bestSlot = i;
				}
			}
			if (bestSlot != -1) {
				mc.gameMode.handleInventoryMouseClick(active.containerId, bestSlot, 0, ClickType.QUICK_MOVE, mc.player);
				cooldown = randomDelay();
				return;
			}
		}
		for (int i = 0; i < activeSlots; i++) {
			Slot slot = active.getSlot(i);
			if (slot.hasItem()) {
				mc.gameMode.handleInventoryMouseClick(active.containerId, i, 0, ClickType.QUICK_MOVE, mc.player);
				cooldown = randomDelay();
				return;
			}
		}
		if (closeWhenEmpty.get()) mc.player.closeContainer();
		active = null;
	}

	/** Whether this menu came from a barrel, chest or shulker box you just right-clicked. */
	private boolean openedByMe() {
		BlockPos pos = clickedPos;
		if (pos == null || System.currentTimeMillis() - clickedAt > OPEN_WINDOW_MILLIS || mc.level == null) return false;
		BlockEntity be = mc.level.getBlockEntity(pos);
		return be instanceof BarrelBlockEntity || be instanceof ChestBlockEntity || be instanceof ShulkerBoxBlockEntity;
	}

	private int priorityRank(ItemStack stack) {
		if (stack.is(Items.ELYTRA)) return 0;
		if (stack.is(Items.DRAGON_HEAD)) return 1;
		if (stack.is(Items.NETHERITE_BLOCK)) return 2;
		if (stack.is(Items.NETHERITE_INGOT)) return 3;
		if (stack.is(Items.SPAWNER)) return 4;
		if (isNetheriteArmor(stack)) return 5;
		if (stack.is(Items.MACE)) return 6;
		if (stack.is(Items.ANCIENT_DEBRIS)) return 7;
		if (stack.is(Items.GILDED_BLACKSTONE)) return 8;
		if (stack.is(Items.ENCHANTED_GOLDEN_APPLE)) return 9;
		if (stack.is(Items.PIGLIN_HEAD)) return 10;
		if (stack.is(Items.ZOMBIE_HEAD)) return 11;
		if (stack.is(Items.SKELETON_SKULL)) return 12;
		return stack.is(Items.NETHER_STAR) ? 13 : Integer.MAX_VALUE;
	}

	private boolean isNetheriteArmor(ItemStack stack) {
		return stack.is(Items.NETHERITE_HELMET) || stack.is(Items.NETHERITE_CHESTPLATE) || stack.is(Items.NETHERITE_LEGGINGS) || stack.is(Items.NETHERITE_BOOTS);
	}

	private boolean isContainerNamed(String translationKey) {
		if (Mc.screen() == null) return false;
		Component title = Mc.screen().getTitle();
		return title != null && title.getString().equals(Component.translatable(translationKey).getString());
	}
}
