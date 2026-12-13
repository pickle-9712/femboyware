package dev.femboyware.module.hud;

import dev.femboyware.gui.HudKit;
import dev.femboyware.gui.StarDraw;
import dev.femboyware.setting.BoolSetting;
import dev.femboyware.setting.ChoiceSetting;
import java.time.LocalTime;
import java.util.List;
import java.util.Locale;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.util.Mth;

/** A bar across the top: a compass tape of where you're facing, a timer and your coordinates. */
public class CompassBarModule extends HudElement {
	private static final String[] POINTS = {"S", "SW", "W", "NW", "N", "NE", "E", "SE"};
	private static final int TAPE = 120, H = 18;

	private final BoolSetting compass = add(new BoolSetting("Compass", "The compass tape", true));
	private final BoolSetting timer = add(new BoolSetting("Timer", "A clock", true));
	private final ChoiceSetting timerMode = add(new ChoiceSetting("Timer Shows", "How long you've been on, or the time of day", "Session", () -> List.of("Session", "Clock"))).visibleWhen(timer::get);
	private final BoolSetting coords = add(new BoolSetting("Coordinates", "Where you are", true));

	private long joinedAt;
	private Object joinedLevel;

	public CompassBarModule() {
		super("Compass Bar", "Compass, timer and coordinates in a bar across the top", 50, 1, false);
	}

	private String timeText() {
		if (timerMode.get().equals("Clock")) {
			LocalTime t = LocalTime.now();
			return String.format(Locale.ROOT, "%02d:%02d", t.getHour(), t.getMinute());
		}
		if (mc.level != joinedLevel) {
			joinedLevel = mc.level;
			joinedAt = System.currentTimeMillis();
		}
		long s = (System.currentTimeMillis() - joinedAt) / 1000;
		return s >= 3600 ? String.format(Locale.ROOT, "%d:%02d:%02d", s / 3600, s / 60 % 60, s % 60) : String.format(Locale.ROOT, "%02d:%02d", s / 60, s % 60);
	}

	private String coordText() {
		if (mc.player == null) return "X 0 · Y 64 · Z 0";
		return "X " + mc.player.getBlockX() + " · Y " + mc.player.getBlockY() + " · Z " + mc.player.getBlockZ();
	}

	private float timeWidth() {
		return timer.get() ? 14 + HudKit.width(timeText(), 0.7f, true) + 6 : 0;
	}

	private float coordWidth() {
		return coords.get() ? HudKit.width(coordText(), 0.68f, true) + 14 : 0;
	}

	@Override
	public int width(boolean editing) {
		float w = (compass.get() ? TAPE : 0) + timeWidth() + coordWidth();
		int parts = (compass.get() ? 1 : 0) + (timer.get() ? 1 : 0) + (coords.get() ? 1 : 0);
		return parts == 0 ? 0 : (int) Math.ceil(w + 4 * (parts - 1) + 6);
	}

	@Override
	public int height(boolean editing) {
		return H + 6;
	}

	@Override
	protected void draw(GuiGraphics context, int left, int top, boolean editing) {
		int w = width(editing);
		if (w <= 0) return;
		HudKit.card(context, left, top, left + w, top + H, H / 2f);
		float x = left + 3;
		float cy = top + H / 2f;
		if (compass.get()) {
			float yaw = mc.player == null ? 0 : Mth.wrapDegrees(mc.player.getYRot());
			float pxPerDeg = 0.85f;
			float cx = x + TAPE / 2f;
			context.enableScissor(Math.round(x + 4), top, Math.round(x + TAPE - 4), top + H);
			for (int deg = -180; deg < 540; deg += 15) {
				float diff = Mth.wrapDegrees(deg - yaw);
				float tx = cx + diff * pxPerDeg;
				if (tx < x - 10 || tx > x + TAPE + 10) continue;
				float fade = 1 - Math.min(1, Math.abs(tx - cx) / (TAPE / 2f));
				int alpha = Math.round(255 * Math.max(0.1f, fade));
				int norm = Math.floorMod(deg, 360);
				if (norm % 45 == 0) {
					String p = POINTS[norm / 45];
					HudKit.textCenter(context, p, tx, cy - 3.2f, 0.68f, (alpha << 24) | (p.length() == 1 ? 0xFFFFFF : 0xC9C5D4), true);
				} else StarDraw.rect(context, tx - 0.5f, cy - 1.5f, tx + 0.5f, cy + 1.5f, 0.5f, (Math.round(alpha * 0.5f) << 24) | 0xFFFFFF);
			}
			context.disableScissor();
			// Where you're facing, and the exact heading under the bar
			StarDraw.rect(context, cx - 0.5f, top + 1.5f, cx + 0.5f, top + 4, 0.5f, 0xFFFFFFFF);
			String heading = Math.round(Mth.wrapDegrees(yaw + 180) + 180) % 360 + "°";
			float hw = HudKit.width(heading, 0.55f, true) + 6;
			HudKit.pill(context, cx - hw / 2, top + H + 0.5f, cx + hw / 2, top + H + 6, 0xB8111015);
			HudKit.textCenter(context, heading, cx, top + H + 1.4f, 0.55f, HudKit.MUTED, true);
			x += TAPE + 4;
		}
		if (timer.get()) {
			StarDraw.rect(context, x - 2, cy - 5, x - 1.5f, cy + 5, 0.25f, 0x18FFFFFF);
			HudKit.icon(context, "clock", x + 6, cy, 6.5f, HudKit.MUTED);
			HudKit.text(context, timeText(), x + 12, cy - 3.2f, 0.7f, HudKit.TEXT, true);
			x += timeWidth() + 4;
		}
		if (coords.get()) {
			StarDraw.rect(context, x - 2, cy - 5, x - 1.5f, cy + 5, 0.25f, 0x18FFFFFF);
			HudKit.text(context, coordText(), x + 5, cy - 3.1f, 0.68f, 0xFFDAD6E2, true);
		}
	}
}
