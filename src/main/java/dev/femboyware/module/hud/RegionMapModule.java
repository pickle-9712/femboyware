package dev.femboyware.module.hud;

import dev.femboyware.gui.HudKit;
import dev.femboyware.gui.StarDraw;
import dev.femboyware.setting.BoolSetting;
import dev.femboyware.setting.ColorSetting;
import dev.femboyware.setting.NumberSetting;
import dev.femboyware.util.DonutGoliaths;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.world.level.Level;

/**
 * DonutSMP's world map of goliaths on your HUD, coloured by region, with an arrow for where you
 * are and which way you face. Ported from the Anubis client's Region Map (GPL-3.0, by 4ldenz,
 * https://github.com/4ldenz/Anubis-client).
 */
public class RegionMapModule extends HudElement {
	private final NumberSetting cellSize = add(new NumberSetting("Cell Size", "Pixels per map square", 3, 2, 8, 1));
	private final NumberSetting opacity = add(new NumberSetting("Opacity", "How solid the map colours are", 0.75, 0.1, 1, 0.05));
	private final BoolSetting legend = add(new BoolSetting("Legend", "Region names under the map", true));
	private final BoolSetting info = add(new BoolSetting("Goliath Name", "The goliath you're on, over the map", true));
	private final ColorSetting arrow = add(new ColorSetting("Player Indicator", "Colour of your arrow", 0xFFFF3232));

	public RegionMapModule() {
		super("Region Map", "DonutSMP goliath map with where you are", 1, 240);
	}

	private int side() {
		return cellSize.get().intValue() * DonutGoliaths.GRID;
	}

	private static final int HEAD = 24, PAD = 6;

	private int legendRows() {
		return (DonutGoliaths.REGIONS.length + 1) / 2;
	}

	@Override
	public int width(boolean editing) {
		return Math.max(side() + PAD * 2, 110);
	}

	@Override
	public int height(boolean editing) {
		return (info.get() ? HEAD : PAD) + side() + PAD + (legend.get() ? 9 * legendRows() + 3 : 0);
	}

	@Override
	protected void draw(GuiGraphics context, int left, int top, boolean editing) {
		int w = width(editing);
		HudKit.card(context, left, top, left + w, top + height(editing), 8);
		int cell = cellSize.get().intValue();
		float x0 = left + (w - side()) / 2f, y0 = top + (info.get() ? HEAD : PAD);
		DonutGoliaths.Goliath here = null;
		boolean known = mc.player != null && mc.level != null && mc.level.dimension() != Level.END;
		double wx = 0, wz = 0;
		if (known) {
			double scale = mc.level.dimension() == Level.NETHER ? 8 : 1;
			wx = mc.player.getX() * scale;
			wz = mc.player.getZ() * scale;
			here = DonutGoliaths.at(wx, wz);
		}
		if (info.get()) {
			StarDraw.rect(context, left + 6, top + 6, left + 18, top + 18, 3.5f, 0x22FFFFFF);
			HudKit.icon(context, "map", left + 12, top + 12, 7.5f, HudKit.TEXT);
			HudKit.text(context, HudKit.fit(here == null ? "Not mapped" : here.label(), w - 30, 0.72f, true), left + 22, top + 6.5f, 0.72f, HudKit.TEXT, true);
			HudKit.text(context, "DonutSMP regions, overworld", left + 22, top + 14.5f, 0.5f, HudKit.MUTED, false);
		}
		int alpha = (int) Math.round(opacity.get() * 255);
		float inset = cell >= 4 ? 0.4f : 0.2f;
		for (int v = 0; v < DonutGoliaths.GRID; v++)
			for (int u = 0; u < DonutGoliaths.GRID; u++) {
				int found = DonutGoliaths.square(u, v);
				if (found < 0) continue;
				int region = found / 1000;
				boolean mine = here != null && found == here.region() * 1000 + here.index();
				int rgb = DonutGoliaths.COLORS[region] & 0xFFFFFF;
				float x = x0 + u * cell, y = y0 + v * cell;
				StarDraw.rect(context, x + inset, y + inset, x + cell - inset, y + cell - inset, Math.min(1.2f, cell * 0.2f), ((mine ? 255 : alpha) << 24) | rgb);
				if (mine) StarDraw.outline(context, x, y, x + cell, y + cell, Math.min(1.2f, cell * 0.2f), 0xFFFFFFFF, 1);
			}
		if (known) {
			double px = (wx + DonutGoliaths.HALF) / DonutGoliaths.SQUARE * cell + x0, pz = (wz + DonutGoliaths.HALF) / DonutGoliaths.SQUARE * cell + y0;
			int side = side();
			if (px >= x0 && pz >= y0 && px < x0 + side && pz < y0 + side) drawArrow(context, (float) px, (float) pz, mc.player.getYRot());
		}
		if (legend.get()) {
			float y = y0 + side() + 4, colW = (w - PAD * 2) / 2f;
			for (int i = 0; i < DonutGoliaths.REGIONS.length; i++) {
				float x = left + PAD + (i % 2) * colW, ly = y + (i / 2) * 9;
				StarDraw.circle(context, x + 2.5f, ly + 3, 2.2f, 0xFF000000 | DonutGoliaths.COLORS[i]);
				HudKit.text(context, DonutGoliaths.REGIONS[i], x + 7, ly + 1, 0.55f, HudKit.MUTED, false);
			}
		}
	}

	/** A small arrow pointing the way you face (north is up on the map). */
	private void drawArrow(GuiGraphics context, float x, float y, float yaw) {
		context.pose().pushMatrix();
		context.pose().translate(x, y);
		context.pose().rotate((float) Math.toRadians(yaw + 180));
		HudKit.icon(context, "navigate", 0, 0, 7, arrow.get() | 0xFF000000);
		context.pose().popMatrix();
	}
}
