package dev.femboyware.module.hud;

import dev.femboyware.gui.HudKit;
import dev.femboyware.setting.BoolSetting;
import dev.femboyware.util.KeyUtil;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Locale;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.multiplayer.PlayerInfo;

/** A glass card with your face over your ping, speed, clicks per second and frame rate. */
public class StatsCardModule extends HudElement {
	private static final int W = 62, ROW = 11;

	private final BoolSetting head = add(new BoolSetting("Head", "Your face at the top", true));
	private final BoolSetting ping = add(new BoolSetting("Ping", "Your ping to the server", true));
	private final BoolSetting speed = add(new BoolSetting("Speed", "How fast you're moving, in km/h", true));
	private final BoolSetting cps = add(new BoolSetting("CPS", "Left and right clicks per second", true));
	private final BoolSetting fps = add(new BoolSetting("FPS", "Frames per second", true));

	private final Deque<Long> left = new ArrayDeque<>(), right = new ArrayDeque<>();
	private boolean leftWas, rightWas;

	public StatsCardModule() {
		super("Stats Card", "Your ping, speed, CPS and FPS on a glass card", 1, 2, false);
	}

	private record Row(String icon, String value, String unit) {
	}

	private List<Row> rows() {
		List<Row> rows = new ArrayList<>();
		if (ping.get()) {
			PlayerInfo entry = mc.player == null || mc.getConnection() == null ? null : mc.getConnection().getPlayerInfo(mc.player.getUUID());
			rows.add(new Row("globe", String.valueOf(entry == null ? 0 : entry.getLatency()), "ms"));
		}
		if (speed.get()) {
			double perTick = mc.player == null ? 0 : Math.hypot(mc.player.getX() - mc.player.xo, mc.player.getZ() - mc.player.zo);
			rows.add(new Row("bolt", String.format(Locale.ROOT, "%.1f", perTick * 20 * 3.6), "km/h"));
		}
		if (cps.get()) rows.add(new Row("keyboard", left.size() + " · " + right.size(), "CPS"));
		if (fps.get()) rows.add(new Row("chart", String.valueOf(mc.getFps()), "FPS"));
		return rows;
	}

	@Override
	public int width(boolean editing) {
		return W;
	}

	@Override
	public int height(boolean editing) {
		int n = rows().size();
		return (head.get() ? 16 : 3) + n * ROW + 4;
	}

	@Override
	protected void draw(GuiGraphics context, int x, int y, boolean editing) {
		long now = System.currentTimeMillis();
		boolean l = mc.player != null && KeyUtil.isPhysicallyPressed(mc.options.keyAttack);
		boolean r = mc.player != null && KeyUtil.isPhysicallyPressed(mc.options.keyUse);
		if (l && !leftWas) left.add(now);
		if (r && !rightWas) right.add(now);
		leftWas = l;
		rightWas = r;
		while (!left.isEmpty() && now - left.peekFirst() > 1000) left.pollFirst();
		while (!right.isEmpty() && now - right.peekFirst() > 1000) right.pollFirst();

		int h = height(editing);
		HudKit.card(context, x, y, x + W, y + h, 6);
		float cy = y + 3;
		if (head.get()) {
			dev.femboyware.gui.StarDraw.rect(context, x + 4, y + 4, x + 15, y + 15, 3, 0x22FFFFFF);
			HudKit.face(context, x + 5.5f, y + 5.5f, 8);
			cy = y + 16;
		}
		for (Row row : rows()) {
			HudKit.icon(context, row.icon(), x + 8, cy + ROW / 2f, 6, HudKit.MUTED);
			HudKit.text(context, row.value(), x + 14, cy + 3, 0.72f, HudKit.TEXT, true);
			HudKit.text(context, row.unit(), x + 14 + HudKit.width(row.value(), 0.72f, true) + 2, cy + 3.4f, 0.62f, HudKit.MUTED, false);
			cy += ROW;
		}
	}
}
