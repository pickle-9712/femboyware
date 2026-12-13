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
	public static final int CARD = 0xB8111015;
	public static final int BORDER = 0x1CFFFFFF;
	public static final int TEXT = 0xFFF4F2F8;
	public static final int MUTED = 0xFF9C98A8;
	public static final int FAINT = 0xFF6E6A7A;

	private static final Map<String, Identifier> ICONS = new HashMap<>();

	private HudKit() {
	}

	/** A rounded glass card. */
	public static void card(GuiGraphics context, float x1, float y1, float x2, float y2, float radius) {
		StarDraw.rect(context, x1, y1, x2, y2, radius, CARD);
		StarDraw.outline(context, x1, y1, x2, y2, radius, BORDER, 1);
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
