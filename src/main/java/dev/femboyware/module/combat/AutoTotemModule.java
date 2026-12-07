package dev.femboyware.module.combat;

import dev.femboyware.FemboyWare;
import dev.femboyware.event.PacketEvent;
import dev.femboyware.module.Category;
import dev.femboyware.module.Module;
import dev.femboyware.setting.BoolSetting;
import dev.femboyware.setting.EnumSetting;
import dev.femboyware.setting.NumberSetting;
import dev.femboyware.util.DamageCalculator;
import dev.femboyware.util.InventoryUtil;
import dev.femboyware.util.Timer;
import java.util.HashMap;
import java.util.Map;
import net.minecraft.network.protocol.game.ClientboundAddEntityPacket;
import net.minecraft.network.protocol.game.ClientboundEntityEventPacket;
import net.minecraft.network.protocol.game.ClientboundSetHealthPacket;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.boss.enderdragon.EndCrystal;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.AABB;

/**
 * Keeps a totem in your offhand. Smart mode holds crystals instead and only falls back to a totem
 * when you're in danger: low health, a crystal nearby that could kill you, a long fall or flying.
 */
public class AutoTotemModule extends Module {
	/** Entity status the server sends when a totem of undying pops. */
	private static final byte TOTEM_POP = 35;

	public enum Mode { TOTEM, SMART }

	private final EnumSetting<Mode> mode = add(new EnumSetting<>("Mode", "Totem always holds a totem, Smart holds crystals until you're in danger", Mode.SMART));
	private final NumberSetting health = add(new NumberSetting("Health", "Hold a totem at or below this much health plus absorption", 14, 1, 36, 0.5)).visibleWhen(() -> mode.is(Mode.SMART));
	private final BoolSetting crystalCheck = add(new BoolSetting("Crystal Check", "Hold a totem while a nearby crystal could kill you", true)).visibleWhen(() -> mode.is(Mode.SMART));
	private final BoolSetting fallCheck = add(new BoolSetting("Fall Check", "Hold a totem while falling far", true)).visibleWhen(() -> mode.is(Mode.SMART));
	private final BoolSetting elytraCheck = add(new BoolSetting("Elytra Check", "Hold a totem while flying with an elytra", true)).visibleWhen(() -> mode.is(Mode.SMART));
	private final BoolSetting instantRefill = add(new BoolSetting("Instant Refill", "Replace a popped totem the moment the server says it popped, ignoring the delay", true));
	private final NumberSetting delay = add(new NumberSetting("Delay", "Milliseconds between swaps", 0, 0, 500, 10));

	private final Timer timer = new Timer();
	/** Where each item in the offhand came from, so it goes back to the same slot. */
	private final Map<Item, Integer> home = new HashMap<>();

	public AutoTotemModule() {
		super("Auto Totem", "Keeps a totem in your offhand, or crystals until you're in danger", Category.PROTECT);
	}

	@Override
	public String getInfo() {
		if (nullCheck()) return null;
		return String.valueOf(InventoryUtil.count(stack -> stack.is(Items.TOTEM_OF_UNDYING)));
	}

	@Override
	protected void onEnable() {
		// Both manage the offhand and would fight over it
		FemboyWare.getModules().get(OffhandModule.class).setEnabled(false);
	}

	@Override
	public void onTick() {
		update();
	}

	/** Checked every frame too, so a swap goes out as soon as it's needed instead of on the next tick. */
	@Override
	public void onFrame() {
		if (!nullCheck()) update();
	}

	private void update() {
		if (!canSwap() || !timer.passed(delay.get())) return;
		Item wanted = desired();
		if (mc.player.getOffhandItem().is(wanted)) return;

		int slot = find(wanted);
		// Out of crystals: a totem is always the safe fallback
		if (slot < 0 && wanted != Items.TOTEM_OF_UNDYING && !mc.player.getOffhandItem().is(Items.TOTEM_OF_UNDYING)) {
			slot = find(Items.TOTEM_OF_UNDYING);
		}
		if (slot < 0) return;
		toOffhand(slot);
		timer.reset();
	}

	/**
	 * Puts {@code slot} in the offhand without shuffling your inventory: what was in the offhand goes
	 * back to the slot it came from (if that's still free) rather than wherever the new item was.
	 */
	private void toOffhand(int slot) {
		ItemStack old = mc.player.getOffhandItem();
		Integer back = old.isEmpty() ? null : home.get(old.getItem());
		InventoryUtil.swapWithOffhand(slot);
		if (back != null && back != slot && mc.player.getInventory().getItem(back).isEmpty()) {
			InventoryUtil.click(InventoryUtil.screenSlot(slot), 0, ClickType.PICKUP);
			InventoryUtil.click(InventoryUtil.screenSlot(back), 0, ClickType.PICKUP);
		}
		home.put(mc.player.getOffhandItem().getItem(), slot);
	}

	@Override
	public void onPacketReceive(PacketEvent event) {
		// Health dropping or a crystal appearing: check right away rather than waiting for the tick
		if (event.getPacket() instanceof ClientboundSetHealthPacket || event.getPacket() instanceof ClientboundAddEntityPacket add && add.getType() == EntityType.END_CRYSTAL) {
			mc.execute(() -> {
				if (isEnabled() && !nullCheck()) update();
			});
			return;
		}
		if (!instantRefill.get() || !(event.getPacket() instanceof ClientboundEntityEventPacket packet) || packet.getEventId() != TOTEM_POP) return;
		mc.execute(() -> {
			if (!isEnabled() || nullCheck() || packet.getEntity(mc.level) != mc.player || !canSwap()) return;
			// The offhand still shows the used totem until the inventory update arrives, so swap regardless
			int slot = find(Items.TOTEM_OF_UNDYING);
			if (slot < 0) return;
			// The popped totem is gone, so the offhand is really empty: nothing else gets moved
			InventoryUtil.swapWithOffhand(slot);
			home.put(Items.TOTEM_OF_UNDYING, slot);
			timer.reset();
		});
	}

	private boolean canSwap() {
		return mc.player.containerMenu == mc.player.inventoryMenu && !FemboyWare.getModules().get(QuiverModule.class).isBusy();
	}

	/** Prefers the main inventory, so hotbar totems stay put for Mainhand Totem. */
	private int find(Item item) {
		int slot = InventoryUtil.findMain(stack -> stack.is(item));
		return slot >= 0 ? slot : InventoryUtil.findInventory(stack -> stack.is(item));
	}

	private Item desired() {
		if (mode.is(Mode.TOTEM) || inDanger()) return Items.TOTEM_OF_UNDYING;
		return Items.END_CRYSTAL;
	}

	private boolean inDanger() {
		float hp = mc.player.getHealth() + mc.player.getAbsorptionAmount();
		if (hp <= health.get()) return true;
		if (elytraCheck.get() && mc.player.isFallFlying()) return true;
		if (fallCheck.get() && mc.player.fallDistance > 10 && !mc.player.isFallFlying()) return true;
		if (!crystalCheck.get()) return false;
		for (Entity entity : mc.level.getEntities(mc.player, new AABB(mc.player.blockPosition()).inflate(12))) {
			if (!(entity instanceof EndCrystal crystal) || !crystal.isAlive()) continue;
			if (DamageCalculator.crystalDamage(mc.player, crystal.position(), false, false) >= hp - 0.5f) return true;
		}
		return false;
	}
}
