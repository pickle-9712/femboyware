package dev.femboyware.module.render;

import dev.femboyware.module.Category;
import dev.femboyware.module.Module;
import dev.femboyware.setting.BoolSetting;
import dev.femboyware.setting.NumberSetting;
import dev.femboyware.util.MaceDamage;
import dev.femboyware.util.Mc;
import dev.femboyware.util.ProjectionUtil;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.Vec3;

/**
 * Under each player near you: how high you'd have to fall with your best mace to kill them (or pop
 * their totem), and while you're falling with a mace out, what a smash would do to them right now.
 * Worked out from their armor, toughness, Protection, health and absorption, and your mace's
 * Density and Breach.
 */
public class MaceDamageModule extends Module {
	private final NumberSetting range = add(new NumberSetting("Range", "How far away players get a readout", 32, 4, 128, 1));
	private final NumberSetting maxFall = add(new NumberSetting("Max Fall", "Highest fall it works a kill out for", 60, 10, 200, 1));
	private final BoolSetting assumeCrit = add(new BoolSetting("Assume Crit", "Work the kill height out for a crit (you don't crit while sprinting)", true));
	private final BoolSetting onlyWithMace = add(new BoolSetting("Only With Mace", "Show only when there's a mace in your hotbar", true));
	private final NumberSetting scale = add(new NumberSetting("Scale", "Text size", 1.0, 0.4, 3, 0.05));

	private record Readout(Player player, Vec3 screen, double distance, String kill, int killColor, String now, int nowColor) {}

	public MaceDamageModule() {
		super("Mace Damage", "Shows how far you need to fall with a mace to kill each player, and what a smash does to them right now", Category.ESP);
	}

	@Override
	public void onRender2D(GuiGraphics context, float tickDelta) {
		if (mc.player == null || mc.level == null || Mc.hudHidden()) return;
		int mace = MaceDamage.bestMace(mc.player, null, 20);
		if (mace < 0 && onlyWithMace.get()) return;
		ItemStack fallback = mace >= 0 ? mc.player.getInventory().getItem(mace) : new ItemStack(Items.MACE);
		List<Readout> readouts = new ArrayList<>();
		for (Player player : mc.level.players()) {
			if (player == mc.player || player.isSpectator() || !player.isAlive()) continue;
			double distance = mc.player.distanceTo(player);
			if (distance > range.get()) continue;
			// Below their feet, so it stays clear of nametags
			Vec3 screen = ProjectionUtil.toScreen(player.getPosition(tickDelta).add(0, -0.15, 0));
			if (screen == null) continue;
			readouts.add(readout(player, screen, distance, fallback));
		}
		readouts.sort(Comparator.comparingDouble(Readout::distance).reversed());
		for (Readout readout : readouts) draw(context, readout);
	}

	private Readout readout(Player player, Vec3 screen, double distance, ItemStack fallback) {
		int best = MaceDamage.bestMace(mc.player, player, 20);
		ItemStack mace = best >= 0 ? mc.player.getInventory().getItem(best) : fallback;
		boolean totem = MaceDamage.totem(player);
		double fall = MaceDamage.fallToKill(mc.player, player, mace, assumeCrit.get(), maxFall.get());
		String kill;
		int killColor;
		if (Double.isNaN(fall)) {
			kill = "No kill under " + maxFall.getInt() + " blocks";
			killColor = 0xFF9A9A9A;
		} else {
			kill = (totem ? "Pop" : "Kill") + " from " + blocks(fall);
			killColor = totem ? 0xFFFFB347 : fall <= 12 ? 0xFFFF5555 : 0xFFFFE070;
		}
		String now = null;
		int nowColor = 0;
		ItemStack held = mc.player.getMainHandItem();
		if (held.is(Items.MACE) && !mc.player.isFallFlying() && mc.player.fallDistance > MaceDamage.MIN_FALL) {
			double dealt = MaceDamage.dealt(mc.player, player, held, mc.player.fallDistance, MaceDamage.canCrit(mc.player));
			boolean lethal = dealt >= MaceDamage.health(player);
			now = "Smash now: " + hearts(dealt) + " / " + hearts(MaceDamage.health(player)) + (lethal ? totem ? "  POP" : "  KILL" : "");
			nowColor = lethal ? 0xFFFF4040 : 0xFFFFFFFF;
		}
		return new Readout(player, screen, distance, kill, killColor, now, nowColor);
	}

	private static String blocks(double fall) {
		int whole = (int) Math.ceil(fall);
		return whole + (whole == 1 ? " block" : " blocks");
	}

	private static String hearts(double damage) {
		return String.format("%.1f❤", damage / 2);
	}

	private void draw(GuiGraphics context, Readout readout) {
		Font font = mc.font;
		float size = scale.getFloat() * (float) Mth.clamp(10.0 / Math.max(readout.distance, 1.0), 0.8, 1.2);
		context.pose().pushMatrix();
		context.pose().translate((float) readout.screen.x, (float) readout.screen.y);
		context.pose().scale(size, size);
		int y = 2;
		int width = font.width(readout.kill);
		if (readout.now != null) width = Math.max(width, font.width(readout.now));
		int height = font.lineHeight * (readout.now != null ? 2 : 1) + 2;
		context.fill(-width / 2 - 2, y - 2, width / 2 + 2, y + height - 1, 0x90000000);
		if (readout.now != null) {
			context.drawString(font, readout.now, -font.width(readout.now) / 2, y, readout.nowColor);
			y += font.lineHeight + 1;
		}
		context.drawString(font, readout.kill, -font.width(readout.kill) / 2, y, readout.killColor);
		context.pose().popMatrix();
	}
}
