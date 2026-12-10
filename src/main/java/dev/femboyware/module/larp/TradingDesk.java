package dev.femboyware.module.larp;

import dev.femboyware.event.Render3DEvent;
import dev.femboyware.util.FxRender;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.util.Locale;

/**
 * The placed desk's trading setup ({@code .ledger place}): a row of monitors on an arm at the back
 * of the desk, over the laptop, the outer two turned in toward you. Each one is a dark trading
 * screen for a coin: its name, the live price and its 24 hour move, and the day's chart, green when
 * it's up and red when it's down. Real prices from Coinbase, ticking as they change; made up ones
 * that still move until those arrive (or with no internet). Only on your screen.
 */
final class TradingDesk {
	private TradingDesk() {
	}

	/** One monitor's half width and its height, its bezel, and how high its bottom stands over the desk. */
	private static final float HALF = 0.42f, TALL = 0.48f, BEZEL = 0.018f, LIFT = 0.86f, DEPTH = 0.035f;
	/** The gap between monitors. */
	private static final float GAP = 0.025f;
	private static final int FRAME = 0xFF101114, STEEL = 0xFF2E3138, BG = 0xFF0B0E11, GRID = 0xFF1A1F26, PANEL = 0xFF12161C,
		UP = 0xFF0ECB81, DOWN = 0xFFF6465D, TEXT = 0xFFEAECEF, DIM = 0xFF848E9C;
	/** Made up prices for while the real ones load: a rough start for each coin. */
	private static final java.util.Map<String, Double> GUESS = java.util.Map.of("BTC", 97_000.0, "ETH", 3_600.0, "SOL", 180.0, "DOGE", 0.38, "XRP", 2.3);

	/**
	 * The monitors on the desk whose middle on the floor is {@code deskAt}, turned {@code yaw}, its top
	 * at {@code top} and its back edge {@code back} (negative: behind the middle), one for each coin.
	 */
	static void draw(Render3DEvent event, Vec3 deskAt, float yaw, float top, float back, String[] coins) {
		if (coins.length == 0) return;
		Vec3 cam = event.camera().pos;
		Quaternionf desk = new Quaternionf().rotateY((float) Math.toRadians(-yaw));
		float z = back + 0.1f, bottom = top + LIFT;
		int n = Math.min(coins.length, 5);

		// The arm: a pole up from a clamp on the back edge, and a bar across behind the screens
		ShapeBuilder arm = new ShapeBuilder(FxRender.solidQuads(event), event.matrices().last(), desk,
			(float) (deskAt.x - cam.x), (float) (deskAt.y - cam.y), (float) (deskAt.z - cam.z));
		arm.box(-0.08f, top, z - 0.1f, 0.08f, top + 0.03f, z + 0.02f, STEEL);
		arm.box(-0.03f, top, z - 0.07f, 0.03f, bottom + TALL / 2, z - 0.01f, STEEL);
		float span = n == 1 ? 0 : (HALF * 2 + GAP) * (n - 1) / 2 * 0.9f;
		arm.box(-span, bottom + TALL / 2 - 0.025f, z - 0.07f, span, bottom + TALL / 2 + 0.025f, z - 0.03f, STEEL);

		// The screens round an arc, each turned to face its middle out in front: the middle one flat on,
		// the outer ones turned in, edge to edge
		float step = 2 * (float) Math.atan((HALF + BEZEL + GAP / 2) / ARC);
		for (int i = 0; i < n; i++) {
			float angle = (i - (n - 1) / 2f) * step;
			Vector3f spot = new Vector3f(ARC * (float) Math.sin(angle), bottom, z + ARC * (1 - (float) Math.cos(angle))).rotate(desk);
			Quaternionf face = new Quaternionf(desk).rotateY(-angle);
			monitor(event, cam, deskAt.add(spot.x, spot.y, spot.z), face, coins[i].trim().toUpperCase(Locale.ROOT), i);
		}
	}

	/** How far out in front the monitors' arc is centred. */
	private static final float ARC = 1.5f;

	/** One monitor, its bottom middle at {@code at}, facing out along {@code face}'s +z. */
	private static void monitor(Render3DEvent event, Vec3 cam, Vec3 at, Quaternionf face, String coin, int index) {
		float ox = (float) (at.x - cam.x), oy = (float) (at.y - cam.y), oz = (float) (at.z - cam.z);
		ShapeBuilder b = new ShapeBuilder(FxRender.solidQuads(event), event.matrices().last(), face, ox, oy, oz);
		b.box(-HALF - BEZEL, -BEZEL, -DEPTH, HALF + BEZEL, TALL + BEZEL, 0, FRAME);
		// A mount on its back, onto the arm
		b.box(-0.06f, TALL / 2 - 0.06f, -DEPTH - 0.03f, 0.06f, TALL / 2 + 0.06f, -DEPTH, STEEL);
		// The screen glows: it isn't darkened at night
		ShapeBuilder s = new ShapeBuilder(FxRender.solidQuads(event), event.matrices().last(), face, ox, oy, oz).lit(1f);
		float f = 0.001f;
		panel(s, -HALF, 0, HALF, TALL, f, BG);

		double[] closes = closes(coin);
		double price = closes[closes.length - 1], open = closes[0];
		double live = CoinbaseMarket.price(coin), change = CoinbaseMarket.change(coin);
		if (!Double.isNaN(live)) price = live;
		if (Double.isNaN(change)) change = open > 0 ? price / open - 1 : 0;
		int trend = change >= 0 ? UP : DOWN;

		// The top bar, and a little order book down the right
		float barLow = TALL - 0.13f, bookLeft = HALF - 0.15f;
		panel(s, -HALF, barLow, HALF, TALL, f * 2, PANEL);
		panel(s, bookLeft, 0.015f, HALF - 0.012f, barLow - 0.012f, f * 2, PANEL);
		float seconds = (float) (System.nanoTime() / 1e9 % 10_000);
		for (int row = 0; row < 12; row++) {
			boolean ask = row < 6;
			float y = barLow - 0.035f - row * 0.026f;
			float size = 0.02f + 0.08f * (float) Math.abs(Math.sin(row * 2.7 + index * 1.3 + Math.floor(seconds * 2 + row * 0.37) * 0.9));
			panel(s, HALF - 0.016f - size, y, HALF - 0.016f, y + 0.014f, f * 3, ask ? 0xFF3A1820 : 0xFF0F3326);
			panel(s, bookLeft + 0.008f, y + 0.004f, bookLeft + 0.05f, y + 0.01f, f * 4, ask ? DOWN : UP);
		}

		// The chart: grid lines, the area under the price shaded, and the price line over it
		float cx1 = -HALF + 0.02f, cx2 = bookLeft - 0.02f, cy1 = 0.03f, cy2 = barLow - 0.025f;
		for (int g = 0; g <= 4; g++) {
			float gy = cy1 + (cy2 - cy1) * g / 4;
			panel(s, cx1, gy, cx2, gy + 0.002f, f * 2, GRID);
		}
		double low = Double.MAX_VALUE, high = -Double.MAX_VALUE;
		for (double c : closes) {
			low = Math.min(low, c);
			high = Math.max(high, c);
		}
		low = Math.min(low, price);
		high = Math.max(high, price);
		double pad = (high - low) * 0.08 + 1e-9;
		low -= pad;
		high += pad;
		int points = closes.length;
		int fill = FxRender.mix(BG, trend, 0.22f);
		float prevX = 0, prevY = 0;
		for (int i = 0; i < points; i++) {
			double value = i == points - 1 ? price : closes[i];
			float px = cx1 + (cx2 - cx1) * i / (points - 1);
			float py = cy1 + (cy2 - cy1) * (float) ((value - low) / (high - low));
			if (i > 0) {
				s.quad(new float[]{prevX, cy1, f * 3}, new float[]{px, cy1, f * 3}, new float[]{px, py, f * 3}, new float[]{prevX, prevY, f * 3}, fill);
				line(s, prevX, prevY, px, py, 0.0045f, f * 4, trend);
			}
			prevX = px;
			prevY = py;
		}
		// The latest price: a dot at the end of the line and a dashed line across to the right
		panel(s, prevX - 0.008f, prevY - 0.008f, prevX + 0.008f, prevY + 0.008f, f * 5, TEXT);
		for (float dx = prevX + 0.015f; dx < cx2; dx += 0.03f) panel(s, dx, prevY - 0.001f, Math.min(cx2, dx + 0.015f), prevY + 0.001f, f * 4, trend);

		// The words: the coin, its price and its move, and the chart's range
		Matrix4f text = new Matrix4f(event.matrices().last().pose()).translate(ox, oy, oz).rotate(face).translate(-HALF + 0.02f, TALL - 0.02f, f * 6);
		// Top line: the pair and the day's move; under it the price, big
		text(event, text, coin + "/USD", 0, 0, 0.0042f, DIM);
		text(event, text, String.format(Locale.ROOT, "%+.2f%%", change * 100), 0.26f, 0, 0.0042f, trend);
		text(event, text, "1D", HALF * 2 - 0.1f, 0, 0.0042f, DIM);
		text(event, text, money(price), 0, 0.045f, 0.0068f, trend);
	}

	/** Prices to chart, oldest first: the day's real ones, or made up ones that still wander while those load. */
	private static double[] closes(String coin) {
		double[] real = CoinbaseMarket.chart(coin, 1);
		if (real != null && real.length > 1) return real;
		double base = GUESS.getOrDefault(coin, 10.0);
		int n = 96;
		double[] out = new double[n];
		long seed = coin.hashCode();
		double drift = ((seed & 7) - 3) * 0.004;
		double t = System.currentTimeMillis() / 60_000.0;
		for (int i = 0; i < n; i++) {
			double k = t - (n - 1 - i) * 0.25;
			out[i] = base * (1 + drift * i / n + 0.012 * Math.sin(k * 0.9 + seed) + 0.006 * Math.sin(k * 2.3 + seed * 3) + 0.003 * Math.sin(k * 7.1));
		}
		return out;
	}

	private static String money(double price) {
		if (price >= 1000) return String.format(Locale.ROOT, "$%,.2f", price);
		if (price >= 1) return String.format(Locale.ROOT, "$%.3f", price);
		return String.format(Locale.ROOT, "$%.5f", price);
	}

	/** A flat rectangle on the screen at depth {@code f}. */
	private static void panel(ShapeBuilder s, float x1, float y1, float x2, float y2, float f, int color) {
		s.quad(new float[]{x1, y1, f}, new float[]{x2, y1, f}, new float[]{x2, y2, f}, new float[]{x1, y2, f}, color);
	}

	/** A line {@code width} thick on the screen from one point to another. */
	private static void line(ShapeBuilder s, float x1, float y1, float x2, float y2, float width, float f, int color) {
		float dx = x2 - x1, dy = y2 - y1, len = (float) Math.sqrt(dx * dx + dy * dy);
		if (len < 1e-6f) return;
		float nx = -dy / len * width / 2, ny = dx / len * width / 2;
		s.quad(new float[]{x1 - nx, y1 - ny, f}, new float[]{x2 - nx, y2 - ny, f}, new float[]{x2 + nx, y2 + ny, f}, new float[]{x1 + nx, y1 + ny, f}, color);
	}

	/** Text on the screen's face, its top left {@code x} across and {@code y} down from {@code origin}, {@code size} blocks per pixel. */
	private static void text(Render3DEvent event, Matrix4f origin, String words, float x, float y, float size, int color) {
		Font font = Minecraft.getInstance().font;
		Matrix4f m = new Matrix4f(origin).translate(x, -y, 0).scale(size, -size, size);
		event.consumers().drawText(font, words, 0, 0, color, false, m, Font.DisplayMode.POLYGON_OFFSET, 0, 0xF000F0);
	}
}
