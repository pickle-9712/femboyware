package dev.femboyware.module.hud;

import dev.femboyware.FemboyWare;
import dev.femboyware.gui.HudKit;
import dev.femboyware.gui.StarDraw;
import dev.femboyware.module.client.FakePlayerModule;
import dev.femboyware.module.utility.FriendsModule;
import dev.femboyware.setting.BoolSetting;
import dev.femboyware.setting.ColorSetting;
import dev.femboyware.setting.NumberSetting;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.util.Mth;

/**
 * A round radar of the players around you, turning with you (or north up), with N/E/S/W and range
 * rings. Ported from the Anubis client's Radar (GPL-3.0, by 4ldenz,
 * https://github.com/4ldenz/Anubis-client), drawn with femboyware's glass.
 */
public class RadarModule extends HudElement {
	private static final String[] LETTERS = {"N", "E", "S", "W"};
	private static final int[] DX = {0, 1, 0, -1}, DZ = {-1, 0, 1, 0};

	private final NumberSetting range = add(new NumberSetting("Range", "Blocks from the centre to the edge", 48, 8, 256, 1));
	private final NumberSetting size = add(new NumberSetting("Size", "How big it is", 110, 60, 240, 1));
	private final BoolSetting rotate = add(new BoolSetting("Rotate", "Turn with you, so up is where you look (off: north is up)", true));
	private final BoolSetting names = add(new BoolSetting("Names", "Write names next to the dots", false));
	private final ColorSetting dot = add(new ColorSetting("Player Color", "Colour of other players (friends use the Friends colour)", 0xFFFF4566));

	public RadarModule() {
		super("Radar", "A round radar of the players around you", 1, 120);
	}

	@Override
	public int width(boolean editing) {
		return size.get().intValue();
	}

	@Override
	public int height(boolean editing) {
		return size.get().intValue();
	}

	@Override
	protected void draw(GuiGraphics context, int left, int top, boolean editing) {
		int s = size.get().intValue();
		float r = s / 2f, cx = left + r, cy = top + r;
		HudKit.disc(context, left, top, left + s, top + s);
		// Soft range rings and a faint cross
		for (float ring : new float[]{1 / 3f, 2 / 3f}) {
			float rr = (r - 8) * ring;
			StarDraw.outline(context, cx - rr, cy - rr, cx + rr, cy + rr, rr, 0x12FFFFFF, 1);
		}
		StarDraw.rect(context, cx - 0.25f, cy - r + 10, cx + 0.25f, cy + r - 10, 0.25f, 0x10FFFFFF);
		StarDraw.rect(context, cx - r + 10, cy - 0.25f, cx + r - 10, cy + 0.25f, 0.25f, 0x10FFFFFF);
		float partial = mc.getDeltaTracker().getGameTimeDeltaPartialTick(false);
		double yaw = mc.player != null && rotate.get() ? Math.toRadians(mc.player.getViewYRot(partial)) : Math.PI;
		float sin = (float) Math.sin(yaw), cos = (float) Math.cos(yaw);
		float letterR = r - 6.5f;
		for (int i = 0; i < 4; i++) {
			float ox = -DX[i] * cos - DZ[i] * sin, oy = DX[i] * sin - DZ[i] * cos;
			HudKit.textCenter(context, LETTERS[i], cx + ox * letterR, cy + oy * letterR - 2.2f, 0.5f, i == 0 ? HudKit.TEXT : HudKit.FAINT, true);
		}
		if (mc.player != null && mc.level != null) {
			double rangeSq = range.get() * range.get();
			float perBlock = (r - 12) / range.get().floatValue();
			double px = Mth.lerp(partial, mc.player.xo, mc.player.getX()), pz = Mth.lerp(partial, mc.player.zo, mc.player.getZ());
			FakePlayerModule fakes = FemboyWare.getModules().get(FakePlayerModule.class);
			for (AbstractClientPlayer other : mc.level.players()) {
				if (other == mc.player || other.isRemoved() || other.isDeadOrDying() || other.isSpectator()) continue;
				double dx = Mth.lerp(partial, other.xo, other.getX()) - px, dz = Mth.lerp(partial, other.zo, other.getZ()) - pz;
				if (dx * dx + dz * dz > rangeSq) continue;
				// World to radar: up on the radar is where you look
				float sx = (float) (rotate.get() ? -dx * cos - dz * sin : dx), sy = (float) (rotate.get() ? dx * sin - dz * cos : dz);
				float x = cx + sx * perBlock, y = cy + sy * perBlock;
				int color = FriendsModule.color(other, fakes.isFake(other.getId()) ? 0xFFAAAAAA : dot.get()) | 0xFF000000;
				StarDraw.circle(context, x, y, 3.2f, (0x40 << 24) | (color & 0xFFFFFF));
				StarDraw.circle(context, x, y, 1.6f, color);
				if (names.get()) HudKit.text(context, other.getGameProfile().name(), x + 4, y - 2.5f, 0.5f, HudKit.TEXT, true);
			}
		}
		// You: an arrow pointing the way you face (up when it turns with you)
		float turn = rotate.get() || mc.player == null ? 0 : mc.player.getViewYRot(partial) + 180;
		context.pose().pushMatrix();
		context.pose().translate(cx, cy);
		context.pose().rotate((float) Math.toRadians(turn));
		HudKit.icon(context, "navigate", 0, 0, 8, 0xFFFFFFFF);
		context.pose().popMatrix();
	}
}
