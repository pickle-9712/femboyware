package dev.femboyware.module.hud;

import dev.femboyware.setting.ColorSetting;
import dev.femboyware.FemboyWare;
import dev.femboyware.event.PacketEvent;
import dev.femboyware.gui.HudKit;
import dev.femboyware.gui.StarDraw;
import dev.femboyware.gui.Theme;
import dev.femboyware.module.combat.AuraModule;
import dev.femboyware.module.combat.AutoCrystalModule;
import dev.femboyware.module.combat.LegitAuraModule;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.network.protocol.game.ClientboundEntityEventPacket;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityEvent;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.EntityHitResult;

/**
 * A liquid glass card for whoever you're fighting: their face, name, health and absorption, the
 * armour they wear with its durability, how far away they are, and how many totems they've popped.
 * The target is whoever an aura or Auto Crystal is on, else the player you last hit, else the
 * player under your crosshair.
 */
public class TargetHudModule extends HudElement {
	private static final int WIDTH = 150;
	private static final int HEIGHT = 48;
	/** The player you hit stays the target this long. */
	private static final long HIT_MEMORY = 6000;

	/** Totems popped this life, by entity id; filled from the network thread. */
	private final Map<Integer, Integer> pops = new ConcurrentHashMap<>();
	private Player lastHit;
	private long lastHitTime;
	/** Health shown, eased towards the real value so the bar slides instead of jumping. */
	private float shownHealth = -1;
	private int shownId = -1;

	private final ColorSetting healthFull = add(new ColorSetting("Health Full Color", "Health bar and number at full health", 0xFF50FF50)).visibleWhen(this::usesCustomColors);
	private final ColorSetting healthLow = add(new ColorSetting("Health Low Color", "Health bar and number when nearly dead", 0xFFFF0050)).visibleWhen(this::usesCustomColors);
	private final ColorSetting absorptionColor = add(new ColorSetting("Absorption Color", "Extra hearts on the health bar", 0xFFFFC94A)).visibleWhen(this::usesCustomColors);

	public TargetHudModule() {
		super("Target HUD", "Shows your target's health, armour and totem pops", 55, 58);
	}

	@Override
	public void onPostAttack(Entity target) {
		if (target instanceof Player player) {
			lastHit = player;
			lastHitTime = System.currentTimeMillis();
		}
	}

	@Override
	public void onPacketReceive(PacketEvent event) {
		if (!(event.getPacket() instanceof ClientboundEntityEventPacket packet) || mc.level == null) return;
		Entity entity = packet.getEntity(mc.level);
		if (!(entity instanceof Player)) return;
		if (packet.getEventId() == EntityEvent.PROTECTED_FROM_DEATH) pops.merge(entity.getId(), 1, Integer::sum);
		else if (packet.getEventId() == EntityEvent.DEATH) pops.remove(entity.getId());
	}

	/** Who the card is about right now, or null to hide it. */
	private Player target() {
		LivingEntity aura = FemboyWare.getModules().get(AuraModule.class).getTarget();
		if (aura instanceof Player player && player.isAlive()) return player;
		Player legit = FemboyWare.getModules().get(LegitAuraModule.class).getTarget();
		if (legit != null && legit.isAlive()) return legit;
		AutoCrystalModule crystal = FemboyWare.getModules().get(AutoCrystalModule.class);
		if (crystal.isEnabled() && crystal.getTarget() != null && crystal.getTarget().isAlive()) return crystal.getTarget();
		if (lastHit != null && lastHit.isAlive() && !lastHit.isRemoved() && System.currentTimeMillis() - lastHitTime < HIT_MEMORY
			&& mc.player.distanceTo(lastHit) < 16) return lastHit;
		if (mc.hitResult instanceof EntityHitResult hit && hit.getEntity() instanceof Player player) return player;
		return null;
	}

	@Override
	public int width(boolean editing) {
		return editing || target() != null ? WIDTH : 0;
	}

	@Override
	public int height(boolean editing) {
		return HEIGHT;
	}

	@Override
	protected void draw(GuiGraphics context, int left, int top, boolean editing) {
		Player target = target();
		// In the HUD editor with nobody to fight, show yourself as an example
		if (target == null && editing) target = mc.player;
		if (target == null) {
			shownId = -1;
			return;
		}
		HudKit.card(context, left, top, left + WIDTH, top + HEIGHT, 7);

		// Face, with the hat layer
		StarDraw.rect(context, left + 5, top + 5, left + 25, top + 25, 4, 0x22FFFFFF);
		if (target instanceof AbstractClientPlayer client) HudKit.face(context, client, left + 6, top + 6, 18);

		float health = target.getHealth();
		float max = target.getMaxHealth();
		float absorption = target.getAbsorptionAmount();
		boolean friend = FemboyWare.getFriends().isFriend(target);
		float tagW = HudKit.width(friend ? "FRIEND" : "PLAYER", 0.5f, true) + 7;
		HudKit.text(context, HudKit.fit(target.getName().getString(), WIDTH - 40 - tagW, 0.8f, true), left + 30, top + 7, 0.8f, HudKit.TEXT, true);
		HudKit.tag(context, friend ? "FRIEND" : "PLAYER", left + WIDTH - 6, top + 10, friend ? 0xFF63D98F : 0xFFC9C5D4);
		// Hearts and the rest under the name
		HudKit.icon(context, "heart", left + 33, top + 19.5f, 6, healthColor(health / max));
		String hp = String.format(Locale.ROOT, "%.1f", health);
		HudKit.text(context, hp, left + 38, top + 17.3f, 0.62f, HudKit.TEXT, true);
		float after = left + 38 + HudKit.width(hp, 0.62f, true) + 3;
		if (absorption > 0) {
			String abs = String.format(Locale.ROOT, "+%.0f", absorption);
			HudKit.text(context, abs, after, top + 17.3f, 0.62f, usesCustomColors() ? absorptionColor.get() : Theme.absorption(), true);
			after += HudKit.width(abs, 0.62f, true) + 3;
		}
		// Totem Tracker's fuller line (totem in hand, how many left) when it's on
		String totems = dev.femboyware.module.render.TotemTrackerModule.text(target);
		int popped = pops.getOrDefault(target.getId(), 0);
		if (totems != null) HudKit.text(context, "· " + totems, after, top + 17.5f, 0.58f, dev.femboyware.module.render.TotemTrackerModule.color(target), false);
		else if (popped > 0 && !FemboyWare.isEnabled(dev.femboyware.module.render.TotemTrackerModule.class)) HudKit.text(context, "· " + popped + (popped == 1 ? " pop" : " pops"), after, top + 17.5f, 0.58f, HudKit.MUTED, false);
		String dist = String.format(Locale.ROOT, "%.1f m", mc.player.distanceTo(target));
		HudKit.text(context, dist, left + WIDTH - 6 - HudKit.width(dist, 0.58f, false), top + 17.5f, 0.58f, HudKit.MUTED, false);

		// Health bar: slides to the new value, absorption in gold beyond it
		if (shownId != target.getId() || shownHealth < 0) shownHealth = health;
		shownId = target.getId();
		shownHealth += (health - shownHealth) * 0.25f;
		float barLeft = left + 6, barRight = left + WIDTH - 6, barY = top + 30;
		StarDraw.rect(context, barLeft, barY, barRight, barY + 2.5f, 1.25f, 0x22FFFFFF);
		float fraction = Mth.clamp(shownHealth / (max + absorption), 0, 1);
		float filled = barLeft + (barRight - barLeft) * fraction;
		if (filled > barLeft + 1) StarDraw.rect(context, barLeft, barY, filled, barY + 2.5f, 1.25f, healthColor(health / max));
		if (absorption > 0) {
			float gold = Math.min(barRight, filled + (barRight - barLeft) * absorption / (max + absorption));
			if (gold > filled + 1) StarDraw.rect(context, filled, barY, gold, barY + 2.5f, 1.25f, usesCustomColors() ? absorptionColor.get() : Theme.absorption());
		}

		// Armour and hands along the bottom
		float itemLeft = left + 6;
		for (EquipmentSlot slot : new EquipmentSlot[]{EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET, EquipmentSlot.MAINHAND, EquipmentSlot.OFFHAND}) {
			ItemStack stack = target.getItemBySlot(slot);
			if (!stack.isEmpty()) {
				context.pose().pushMatrix();
				context.pose().translate(itemLeft, top + 35);
				context.pose().scale(0.6f, 0.6f);
				context.renderItem(stack, 0, 0);
				context.renderItemDecorations(mc.font, stack, 0, 0);
				context.pose().popMatrix();
			}
			itemLeft += 12;
		}
	}

	/** Green when healthy, through yellow, to red when nearly dead. */
	private int healthColor(float fraction) {
		fraction = Mth.clamp(fraction, 0, 1);
		if (usesCustomColors()) return LyricFont.mix(healthLow.get(), healthFull.get(), fraction);
		return LyricFont.mix(Theme.healthLow(), Theme.healthFull(), fraction);
	}
}
