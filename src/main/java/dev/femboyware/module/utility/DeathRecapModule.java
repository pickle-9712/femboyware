package dev.femboyware.module.utility;

import dev.femboyware.FemboyWare;
import dev.femboyware.event.PacketEvent;
import dev.femboyware.module.Category;
import dev.femboyware.module.Module;
import dev.femboyware.setting.BoolSetting;
import dev.femboyware.setting.EnumSetting;
import dev.femboyware.setting.NumberSetting;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.protocol.game.ClientboundDamageEventPacket;
import net.minecraft.network.protocol.game.ClientboundEntityEventPacket;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityEvent;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;

/**
 * When you die, a card on the death screen shows what happened: who killed you and with what,
 * then every hit from your last few seconds (who, with what, how much, your health after it) and
 * any totems you popped on the way. Optionally a one-line summary in chat too.
 */
public class DeathRecapModule extends Module {
	public enum Side {
		LEFT, RIGHT
	}

	private final NumberSetting window = add(new NumberSetting("Window", "How many seconds before you died it covers", 15, 3, 60, 1));
	private final NumberSetting rows = add(new NumberSetting("Rows", "Most hits it lists (the latest ones)", 10, 3, 20, 1));
	private final EnumSetting<Side> side = add(new EnumSetting<>("Side", "Which side of the death screen the card sits on", Side.RIGHT));
	private final BoolSetting chat = add(new BoolSetting("Chat Summary", "A one-line recap in your chat as well (only you see it)", false));

	/** One thing that hurt you, or a totem pop. */
	private record Hit(long time, String attacker, String weapon, String cause, float damage, float healthAfter, boolean pop) {
	}

	/** A damage event waiting for the health drop it caused. */
	private record Pending(long time, String attacker, String weapon, String cause) {
	}

	private final List<Hit> hits = new ArrayList<>();
	private volatile Pending pending;
	private float lastHealth = -1;
	/** The hits leading up to the death being shown; null while alive. */
	private List<Hit> recap;
	private long diedAt;
	private Hit killer;

	public DeathRecapModule() {
		super("Death Recap", "When you die, see who killed you, with what, and every hit before it", Category.MISC);
	}

	@Override
	protected void onDisable() {
		hits.clear();
		recap = null;
		lastHealth = -1;
	}

	@Override
	public void onPacketReceive(PacketEvent event) {
		if (event.getPacket() instanceof ClientboundDamageEventPacket packet) {
			mc.execute(() -> {
				if (mc.player == null || mc.level == null || packet.entityId() != mc.player.getId()) return;
				DamageSource source = packet.getSource(mc.level);
				Entity cause = source.getEntity(), direct = source.getDirectEntity();
				String attacker = cause != null ? cause.getName().getString() : direct != null ? direct.getName().getString() : null;
				String weapon = null;
				if (direct != null && direct != cause) weapon = direct.getName().getString();
				else if (cause instanceof LivingEntity living) {
					ItemStack held = living.getMainHandItem();
					if (!held.isEmpty()) weapon = held.getHoverName().getString();
				}
				pending = new Pending(System.currentTimeMillis(), attacker, weapon, causeName(source.getMsgId()));
			});
		} else if (event.getPacket() instanceof ClientboundEntityEventPacket packet && packet.getEventId() == EntityEvent.PROTECTED_FROM_DEATH) {
			mc.execute(() -> {
				if (mc.player == null || mc.level == null || packet.getEntity(mc.level) != mc.player) return;
				hits.add(new Hit(System.currentTimeMillis(), null, null, "Totem popped", 0, mc.player.getHealth(), true));
			});
		}
	}

	@Override
	public void onTick() {
		if (mc.player == null) return;
		long now = System.currentTimeMillis();
		if (mc.player.isDeadOrDying()) {
			if (recap == null) died(now);
			return;
		}
		if (recap != null) {
			// Respawned: start a fresh log
			recap = null;
			hits.clear();
			lastHealth = -1;
		}
		float health = mc.player.getHealth() + mc.player.getAbsorptionAmount();
		if (lastHealth >= 0 && health < lastHealth - 0.01f) addHit(now, lastHealth - health, health);
		lastHealth = health;
		hits.removeIf(h -> now - h.time > window.get() * 1000);
	}

	private void addHit(long now, float damage, float after) {
		Pending p = pending;
		if (p != null && now - p.time < 1500) {
			hits.add(new Hit(now, p.attacker, p.weapon, p.cause, damage, after, false));
			pending = null;
		} else hits.add(new Hit(now, null, null, "Damage", damage, after, false));
	}

	private void died(long now) {
		// The killing blow: health hits zero without a drop seen this tick
		if (lastHealth > 0) addHit(now, lastHealth, 0);
		lastHealth = -1;
		diedAt = now;
		recap = new ArrayList<>();
		for (Hit h : hits) if (now - h.time <= window.get() * 1000) recap.add(h);
		killer = null;
		for (int i = recap.size() - 1; i >= 0 && killer == null; i--) if (!recap.get(i).pop && recap.get(i).attacker != null) killer = recap.get(i);
		if (chat.get()) dev.femboyware.util.ChatUtil.info(headline() + " (" + summary() + ")");
	}

	private String headline() {
		if (killer == null) {
			Hit last = recap.isEmpty() ? null : recap.get(recap.size() - 1);
			return last == null ? "You died" : "Died to " + last.cause.toLowerCase(Locale.ROOT);
		}
		return "Killed by " + killer.attacker + (killer.weapon != null ? " with " + killer.weapon : "");
	}

	private String summary() {
		float total = 0;
		int count = 0, pops = 0;
		long first = diedAt;
		for (Hit h : recap) {
			if (h.pop) pops++;
			else {
				total += h.damage;
				count++;
			}
			first = Math.min(first, h.time);
		}
		String s = String.format(Locale.ROOT, "%.1f hearts lost in %.1fs, %d hit%s", total / 2, (diedAt - first) / 1000f, count, count == 1 ? "" : "s");
		return pops > 0 ? s + ", " + pops + " totem" + (pops == 1 ? "" : "s") : s;
	}

	/** Called from the death screen after it draws. */
	public static void drawOnDeathScreen(GuiGraphics context) {
		DeathRecapModule module = FemboyWare.getModules().get(DeathRecapModule.class);
		if (module == null || !module.isEnabled() || module.recap == null) return;
		module.draw(context);
	}

	private void draw(GuiGraphics context) {
		var font = mc.font;
		int sw = context.guiWidth(), sh = context.guiHeight();
		int max = rows.getInt();
		List<Hit> shown = recap.subList(Math.max(0, recap.size() - max), recap.size());
		int w = 210, rowH = 20, head = 34;
		int h = head + Math.max(1, shown.size()) * rowH + 6;
		int x = side.get() == Side.RIGHT ? sw - w - 10 : 10, y = Math.max(10, (sh - h) / 2);
		context.fill(x, y, x + w, y + h, 0xC0101018);
		context.fill(x, y, x + w, y + 1, 0x60FFFFFF);
		context.fill(x, y, x + 2, y + h, 0xFFE0405A);
		context.drawString(font, headline(), x + 8, y + 6, 0xFFFFFFFF, true);
		context.drawString(font, summary(), x + 8, y + 18, 0xFFA8A8B8, false);
		int ry = y + head;
		if (shown.isEmpty()) context.drawString(font, "Nothing hit you", x + 8, ry + 6, 0xFF8888A0, false);
		for (Hit hit : shown) {
			String ago = String.format(Locale.ROOT, "%.1fs", (diedAt - hit.time) / 1000f);
			if (hit.pop) {
				context.drawString(font, "Totem popped", x + 8, ry + 2, 0xFFF5C451, false);
			} else {
				String who = hit.attacker != null ? hit.attacker : hit.cause;
				String dmg = String.format(Locale.ROOT, "-%.1f", hit.damage / 2);
				context.drawString(font, dmg, x + 8, ry + 2, 0xFFFF6070, false);
				context.drawString(font, ellipsize(who, w - 70), x + 40, ry + 2, 0xFFFFFFFF, false);
				String detail = hit.weapon != null ? hit.weapon : hit.attacker != null ? hit.cause : null;
				if (detail != null) context.drawString(font, ellipsize(detail, w - 52), x + 40, ry + 11, 0xFF9090A8, false);
			}
			context.drawString(font, ago, x + w - 8 - font.width(ago), ry + 2, 0xFF707088, false);
			// Health left after it, as a thin bar
			int bar = Math.round(Math.min(1, hit.healthAfter / 20f) * 26);
			context.fill(x + 8, ry + 13, x + 34, ry + 15, 0x40FFFFFF);
			context.fill(x + 8, ry + 13, x + 8 + bar, ry + 15, hit.healthAfter > 10 ? 0xFF4FD69C : hit.healthAfter > 5 ? 0xFFF5C451 : 0xFFE53950);
			ry += rowH;
		}
	}

	private String ellipsize(String s, int max) {
		if (mc.font.width(s) <= max) return s;
		while (!s.isEmpty() && mc.font.width(s + "...") > max) s = s.substring(0, s.length() - 1);
		return s + "...";
	}

	/** Damage type message ids in words. */
	private static String causeName(String id) {
		String base = id.contains(".") ? id.substring(0, id.indexOf('.')) : id;
		return switch (base) {
			case "player", "mob", "sting" -> "Melee";
			case "explosion", "badRespawnPoint" -> "Explosion";
			case "inFire", "onFire", "campfire" -> "Fire";
			case "magic", "indirectMagic" -> "Potion";
			case "outOfWorld", "outsideBorder" -> "Void";
			case "inWall" -> "Suffocation";
			case "mace_smash" -> "Mace smash";
			case "fireworks" -> "Firework";
			case "witherSkull" -> "Wither skull";
			case "sonic_boom" -> "Sonic boom";
			case "hotFloor" -> "Magma";
			case "lightningBolt" -> "Lightning";
			case "fallingBlock", "fallingStalactite" -> "Falling block";
			case "sweetBerryBush" -> "Berry bush";
			default -> {
				String words = base.replaceAll("([a-z])([A-Z])", "$1 $2").replace('_', ' ').toLowerCase(Locale.ROOT);
				yield words.isEmpty() ? "Damage" : Character.toUpperCase(words.charAt(0)) + words.substring(1);
			}
		};
	}
}
