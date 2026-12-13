package dev.femboyware.gui;

import dev.femboyware.module.hud.LyricFont;
import java.util.HashMap;
import java.util.Map;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;

/** The Starlight look for HUD elements: dark glass cards, smooth Inter text and the menu's icons. In GUI units. */
public final class HudKit {
	// Taken from the Colors theme's HUD colours each time a card is drawn
	public static int CARD = 0xB8111015;
	public static int BORDER = 0x1CFFFFFF;
	public static int TEXT = 0xFFF4F2F8;
	public static int MUTED = 0xFF9C98A8;
	public static int FAINT = 0xFF6E6A7A;

	private static void refresh() {
		TEXT = Theme.hudText() | 0xFF000000;
		MUTED = Theme.hudMuted() | 0xFF000000;
		int base = StarDraw.lerp(0xFF000000 | (Theme.list() & 0xFFFFFF), 0xFF000000, 0.2f);
		CARD = 0xB8000000 | (base & 0xFFFFFF);
		FAINT = StarDraw.lerp(MUTED, base, 0.35f);
	}

	private static final Map<String, Identifier> ICONS = new HashMap<>();

	private HudKit() {
	}

	/** Whether HUD cards are frosted glass (the HUD elements panel's switch), else plain dark cards. */
	public static boolean frosted() {
		var modules = dev.femboyware.FemboyWare.getModules();
		return modules == null || modules.get(dev.femboyware.module.client.ClickGuiModule.class).frostedHud();
	}

	/** A rounded card: frosted glass, or a plain dark one. */
	public static void card(GuiGraphics context, float x1, float y1, float x2, float y2, float radius) {
		refresh();
		if (frosted()) {
			Glass.draw(context, Math.round(x1), Math.round(y1), Math.round(x2), Math.round(y2), Math.round(radius), 0x8A000000 | (CARD & 0xFFFFFF), false);
			return;
		}
		StarDraw.rect(context, x1, y1, x2, y2, radius, CARD);
		StarDraw.outline(context, x1, y1, x2, y2, radius, BORDER, 1);
	}

	/** A round card, for the radar. */
	public static void disc(GuiGraphics context, float x1, float y1, float x2, float y2) {
		refresh();
		if (frosted()) {
			Glass.ellipse(context, Math.round(x1), Math.round(y1), Math.round(x2), Math.round(y2), 0x8A000000 | (CARD & 0xFFFFFF));
			StarDraw.outline(context, x1, y1, x2, y2, (x2 - x1) / 2, 0x30FFFFFF, 1);
			return;
		}
		StarDraw.circle(context, (x1 + x2) / 2, (y1 + y2) / 2, (x2 - x1) / 2, CARD);
		StarDraw.outline(context, x1, y1, x2, y2, (x2 - x1) / 2, BORDER, 1);
	}

	/** A rank-style tag: coloured text in a tinted, outlined pill. Returns its width. */
	public static float tag(GuiGraphics context, String s, float right, float cy, int color) {
		float w = width(s, 0.5f, true) + 7;
		StarDraw.rect(context, right - w, cy - 4, right, cy + 4, 4, (0x30 << 24) | (color & 0xFFFFFF));
		StarDraw.outline(context, right - w, cy - 4, right, cy + 4, 4, (0x70 << 24) | (color & 0xFFFFFF), 1);
		text(context, s, right - w + 3.5f, cy - 2.4f, 0.5f, color | 0xFF000000, true);
		return w;
	}

	/** {@code s} cut short with an ellipsis to fit {@code max}. */
	public static String fit(String s, float max, float scale, boolean bold) {
		if (width(s, scale, bold) <= max) return s;
		String cut = s;
		while (!cut.isEmpty() && width(cut + "...", scale, bold) > max) cut = cut.substring(0, cut.length() - 1);
		return cut.trim() + "...";
	}

	/** A small pill, like the coordinates' and timer's. */
	public static void pill(GuiGraphics context, float x1, float y1, float x2, float y2, int color) {
		StarDraw.rect(context, x1, y1, x2, y2, (y2 - y1) / 2, color);
	}

	public static Component inter(String s, float scale, boolean bold) {
		return (bold ? LyricFont.INTER_BOLD : LyricFont.INTER).text(s, scale, false);
	}

	public static float width(String s, float scale, boolean bold) {
		return Minecraft.getInstance().font.width(inter(s, scale, bold)) * scale;
	}

	public static void text(GuiGraphics context, String s, float x, float y, float scale, int color, boolean bold) {
		if (s.isEmpty() || (color >>> 24) == 0) return;
		context.pose().pushMatrix();
		context.pose().translate(x, y);
		context.pose().scale(scale, scale);
		context.drawString(Minecraft.getInstance().font, inter(s, scale, bold), 0, 0, color, false);
		context.pose().popMatrix();
	}

	public static void textCenter(GuiGraphics context, String s, float cx, float y, float scale, int color, boolean bold) {
		text(context, s, cx - width(s, scale, bold) / 2, y, scale, color, bold);
	}

	/** One of the menu's white icons, {@code size} across, centred on {@code cx, cy}. */
	public static void icon(GuiGraphics context, String name, float cx, float cy, float size, int color) {
		Identifier id = ICONS.computeIfAbsent(name, n -> Identifier.fromNamespaceAndPath("femboyware", "textures/gui/icons/" + n + ".png"));
		context.pose().pushMatrix();
		context.pose().translate(cx - size / 2, cy - size / 2);
		context.pose().scale(size / 16f, size / 16f);
		context.blit(RenderPipelines.GUI_TEXTURED, id, 0, 0, 0, 0, 16, 16, 64, 64, 64, 64, color);
		context.pose().popMatrix();
	}

	/** Someone in the tab list's face. */
	public static void face(GuiGraphics context, net.minecraft.client.multiplayer.PlayerInfo info, float x, float y, float size) {
		context.pose().pushMatrix();
		context.pose().translate(x, y);
		context.pose().scale(size / 16f, size / 16f);
		//? if >=26.1 {
		/*net.minecraft.client.gui.components.PlayerFaceExtractor.extractRenderState(context, info.getSkin(), 0, 0, 16);
		*///?} else {
		net.minecraft.client.gui.components.PlayerFaceRenderer.draw(context, info.getSkin(), 0, 0, 16);
		//?}
		context.pose().popMatrix();
	}

	/** A player's face. */
	public static void face(GuiGraphics context, net.minecraft.client.player.AbstractClientPlayer player, float x, float y, float size) {
		context.pose().pushMatrix();
		context.pose().translate(x, y);
		context.pose().scale(size / 16f, size / 16f);
		//? if >=26.1 {
		/*net.minecraft.client.gui.components.PlayerFaceExtractor.extractRenderState(context, player.getSkin(), 0, 0, 16);
		*///?} else {
		net.minecraft.client.gui.components.PlayerFaceRenderer.draw(context, player.getSkin(), 0, 0, 16);
		//?}
		context.pose().popMatrix();
	}

	/** Your own face, {@code size} across. */
	public static void face(GuiGraphics context, float x, float y, float size) {
		Minecraft mc = Minecraft.getInstance();
		if (mc.player == null) {
			icon(context, "person", x + size / 2, y + size / 2, size * 0.8f, TEXT);
			return;
		}
		context.pose().pushMatrix();
		context.pose().translate(x, y);
		context.pose().scale(size / 16f, size / 16f);
		//? if >=26.1 {
		/*net.minecraft.client.gui.components.PlayerFaceExtractor.extractRenderState(context, mc.player.getSkin(), 0, 0, 16);
		*///?} else {
		net.minecraft.client.gui.components.PlayerFaceRenderer.draw(context, mc.player.getSkin(), 0, 0, 16);
		//?}
		context.pose().popMatrix();
	}
}
