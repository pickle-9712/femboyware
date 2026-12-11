package dev.femboyware.module.donut;

import dev.femboyware.util.Mc;
import dev.femboyware.util.ProjectionUtil;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;

/**
 * Loot beam labels: a big picture of the item with its name under it, up the beam about 20
 * degrees above your eye line (in the sky from far off, just over the item close up). Placed in
 * the world while the beams are drawn, then drawn on the HUD, so they're the same size at any
 * distance.
 */
public final class BeamLabels {
	/** A label to draw this frame: where on the beam, the item to show, its name and the beam's colour. */
	public record Label(Vec3 at, ItemStack icon, String name, int color) {}

	/** The item picture is this many times a hotbar icon. */
	private static final float ICON_SCALE = 2.5f;
	/** The picture's height on screen, above the label's point, and how far the name reaches below it. */
	private static final double ICON_SIZE = 16 * ICON_SCALE, TEXT_BELOW = 13;
	/** About 20 degrees: how far above your eye line a far beam's label sits, as a slope. */
	private static final double SLOPE = 0.36;

	private record OnScreen(double x, double y, double depth, Label label, double width) {}

	/** Whether a label at {@code x, y}, {@code width} wide, would cover one already placed. */
	private static boolean covers(List<OnScreen> placed, double x, double y, double width) {
		for (OnScreen p : placed) {
			if (Math.abs(p.x - x) < (p.width + width) / 2 + 2 && y - ICON_SIZE < p.y + TEXT_BELOW && y + TEXT_BELOW > p.y - ICON_SIZE) return true;
		}
		return false;
	}

	/** Labels placed this frame by Loot Drop and Loot Beams, all drawn together so they can stack. */
	private static final List<Label> pending = new ArrayList<>();

	private BeamLabels() {
	}

	/** Queues a label while the beams are drawn; it's drawn with the HUD this frame. */
	public static void add(Label label) {
		// Nothing drew the last frame's (HUD hidden): don't let them pile up
		if (pending.size() > 512) pending.clear();
		pending.add(label);
	}

	/** Draws every label queued this frame, then forgets them; the first module to call it draws all. */
	public static void flush(GuiGraphics context) {
		if (pending.isEmpty()) return;
		List<Label> labels = List.copyOf(pending);
		pending.clear();
		draw(context, labels);
	}

	/** Where on a beam from {@code base} up to {@code beamTop} its label goes, seen from {@code camera}. */
	public static Vec3 anchor(Vec3 camera, Vec3 base, double beamTop) {
		double dx = base.x - camera.x, dz = base.z - camera.z;
		double low = base.y + 2.4;
		double y = Math.min(Math.max(low, camera.y + Math.sqrt(dx * dx + dz * dz) * SLOPE), Math.max(low, beamTop));
		return new Vec3(base.x, y, base.z);
	}

	/**
	 * Draws the labels. One that would cover another (beams in a line) moves to the nearest free
	 * spot above, below or beside it, the nearest label keeping its place; far ones are drawn first.
	 */
	private static void draw(GuiGraphics context, List<Label> labels) {
		if (labels.isEmpty() || Mc.hudHidden()) return;
		Font font = Minecraft.getInstance().font;
		List<OnScreen> shown = new ArrayList<>();
		for (Label label : labels) {
			Vec3 screen = ProjectionUtil.toScreen(label.at);
			if (screen != null) shown.add(new OnScreen(screen.x, screen.y, screen.z, label, Math.max(ICON_SIZE, font.width(label.name))));
		}
		shown.sort(Comparator.comparingDouble(OnScreen::depth));
		List<OnScreen> placed = new ArrayList<>();
		double slot = ICON_SIZE + TEXT_BELOW + 2;
		double top = ICON_SIZE + 2, bottom = Minecraft.getInstance().getWindow().getGuiScaledHeight() - TEXT_BELOW;
		double screenWidth = Minecraft.getInstance().getWindow().getGuiScaledWidth();
		for (OnScreen s : shown) {
			// The nearest free spot on screen: where it belongs, else the closest one up, down or to the
			// side; with none left (a crowd of beams), that label is left out rather than piled on
			double step = s.width + 4;
			double bestX = 0, bestY = 0, bestCost = Double.MAX_VALUE;
			for (int dy = -4; dy <= 4; dy++) {
				for (int dx = -3; dx <= 3; dx++) {
					double cost = Math.abs(dy) * slot + Math.abs(dx) * step;
					if (cost >= bestCost) continue;
					double x = s.x + dx * step, y = s.y + dy * slot;
					if (y < top || y > bottom || x - s.width / 2 < 0 || x + s.width / 2 > screenWidth || covers(placed, x, y, s.width)) continue;
					bestX = x;
					bestY = y;
					bestCost = cost;
				}
			}
			if (bestCost < Double.MAX_VALUE) placed.add(new OnScreen(bestX, bestY, s.depth, s.label, s.width));
		}
		for (int i = placed.size() - 1; i >= 0; i--) {
			OnScreen s = placed.get(i);
			Label label = s.label;
			context.pose().pushMatrix();
			context.pose().translate((float) s.x, (float) s.y);
			context.pose().pushMatrix();
			context.pose().scale(ICON_SCALE, ICON_SCALE);
			context.renderItem(label.icon, -8, -16);
			context.pose().popMatrix();
			context.drawString(font, label.name, -font.width(label.name) / 2, 3, label.color | 0xFF000000, true);
			context.pose().popMatrix();
		}
	}
}
