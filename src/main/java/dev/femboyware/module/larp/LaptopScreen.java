package dev.femboyware.module.larp;

import dev.femboyware.FemboyWare;
import dev.femboyware.gui.Glass;
import dev.femboyware.gui.UiScale;
import dev.femboyware.module.hud.Spotify;
import dev.femboyware.module.hud.SpotifyWeb;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.util.Mth;
import org.lwjgl.glfw.GLFW;

/**
 * The laptop: the phone's apps (all but Roblox) in their PC versions. A desktop with widgets, a
 * menu bar and a dock, and each app in a window laid out the way it is on a computer: a sidebar and
 * the open chat beside it, Discord's three columns, X's nav and trends round the feed, the web apps
 * in a browser with their address bar. The apps themselves are the phone's own code, drawn into
 * panes of the window (see {@link #pane}), so everything works the same on both.
 */
public class LaptopScreen extends PhoneScreen {
	/** The display, the black bezel round it, and the base it sits on, in layout units. */
	static final int DW = 760, DH = 475, LID = 11, LIP = 46, BASE_H = 16;
	static final int TOTAL_W = DW + (LID + LIP) * 2, TOTAL_H = DH + LID * 2 + BASE_H;
	static final int MENU = 15, TITLE = 26;

	private int lapX, lapY;
	/** The window filling the screen (the green button) instead of floating with a margin. */
	private boolean zoomed;
	/** How far up the dock is, 0 to 1: it hides while a window's open, like a full-screen app. */
	private float dock = 1;
	private long lastFrame, appOpened;
	/** The open window's content area: panes, and the clicks they take, are cut to it. */
	private int cx1, cy1, cx2, cy2;
	/** A sheet's open over the window: the panes under it get no hover. */
	private boolean blocked;
	/** Where Spotify's columns meet, for scrolling the one under the mouse. */
	private int spSplit1, spSplit2;
	private final Set<String> following = new HashSet<>();
	/** Where Brave's picture is drawn this frame (none when it isn't), and the click it's taking. */
	private int mirX, mirY, mirW, mirH;
	private boolean mirrorShown;
	private Hit mirrorHit;
	private double clickX, clickY;
	private int clickButton;
	private boolean clickDoubled;
	/** The mouse button held on the page (-1 for none), and the last spot sent, so moves go only when it moves. */
	private int mirrorHeld = -1;
	private float lastMoveX = -1, lastMoveY = -1;
	/** The address bar, while you type in it. */
	private boolean addressFocused;
	private String address = "";
	/**
	 * The laptop you've put down in the world (see {@link LaptopProp}): its display is drawn onto its
	 * lid instead of your screen, and while you're using it your cursor is traced onto the lid.
	 */
	final boolean inWorld;

	public LaptopScreen(PhoneModule phone) {
		this(phone, false);
	}

	LaptopScreen(PhoneModule phone, boolean inWorld) {
		super(phone);
		desktop = true;
		corner = 0;
		this.inWorld = inWorld;
		if (inWorld) {
			// Drawn every frame before it's ever opened: no sliding in
			opened = System.currentTimeMillis() - 1000;
		}
	}

	@Override
	boolean drawsModels() {
		return !inWorld;
	}

	/** Draws the display alone, filling {@code guiW} by {@code guiH}, for the placed laptop's texture; the mouse in display units. */
	void paintWorld(GuiGraphics context, int guiW, int guiH, double mx, double my) {
		context.pose().pushMatrix();
		context.pose().scale(guiW / (float) DW, guiH / (float) DH);
		UiScale.begin(Math.max(UiScale.MIN_CLEAN_DENSITY, Math.round(minecraft.getWindow().getWidth() / (float) DW)));
		try {
			renderScaled(context, DW, DH, (float) mx, (float) my);
		} finally {
			UiScale.end();
			context.pose().popMatrix();
		}
	}

	/** Where the mouse is on the display, in display units, from GUI coordinates. */
	private double[] display(double mouseX, double mouseY) {
		if (inWorld) return LaptopWorld.toDisplay(mouseX, mouseY);
		float scale = scale();
		return new double[]{mouseX / scale - lapX, mouseY / scale - lapY};
	}

	@Override
	public void render(GuiGraphics context, int mouseX, int mouseY, float deltaTicks) {
		if (!inWorld) {
			//? if >=26.1 {
			/*super.extractRenderState(context, mouseX, mouseY, deltaTicks);
			*///?} else {
			super.render(context, mouseX, mouseY, deltaTicks);
			//?}
			return;
		}
		// Sitting at the placed laptop: it's drawn on its lid, nothing over your view
	}

	@Override
	public void renderBackground(GuiGraphics context, int mouseX, int mouseY, float deltaTicks) {
		if (!inWorld) super.renderBackground(context, mouseX, mouseY, deltaTicks);
	}

	@Override
	protected void init() {
		if (opened == 0) {
			opened = System.currentTimeMillis();
			LarpSounds.play(LarpSounds.PHONE_UNLOCK, 0.8f, 0.6f);
		}
	}

	@Override
	int density() {
		var window = minecraft.getWindow();
		return Math.max(UiScale.MIN_CLEAN_DENSITY, Math.min(window.getWidth() / (TOTAL_W + 30), window.getHeight() / (TOTAL_H + 24)));
	}

	@Override
	float scale() {
		var window = minecraft.getWindow();
		int density = density();
		float fit = Math.min(1f, Math.min(window.getWidth() / (float) density / (TOTAL_W + 30), window.getHeight() / (float) density / (TOTAL_H + 24)));
		return density * fit / (float) window.getGuiScale();
	}

	@Override
	void renderScaled(GuiGraphics context, int canvasW, int canvasH, float canvasMx, float canvasMy) {
		hits.clear();
		avatarBox = null;
		long now = System.currentTimeMillis();
		float dt = lastFrame == 0 ? 0 : Math.min(0.05f, (now - lastFrame) / 1000f);
		lastFrame = now;
		if (inWorld) {
			// Just the display: the lid in the world is the laptop
			lapX = 0;
			lapY = 0;
		} else {
			float appear = ease(Mth.clamp((now - opened) / 350f, 0, 1));
			lapX = (canvasW - DW) / 2;
			lapY = (canvasH - TOTAL_H) / 2 + LID + Math.round((1 - appear) * 50);
			// Clicks off the laptop put it away; clicks on its body do nothing
			hits.add(new Hit(-lapX, -lapY, canvasW, canvasH, this::onClose));
			hits.add(new Hit(-LID - LIP, -LID, TOTAL_W, TOTAL_H, () -> { }));
		}
		float mx = canvasMx - lapX, my = canvasMy - lapY;

		context.pose().pushMatrix();
		context.pose().translate(lapX, lapY);
		if (!inWorld) drawBody(context);
		// The real Spotify is only read while its window is open
		if (app == App.SPOTIFY) Spotify.acquire(this);
		else Spotify.release(this);
		tickDownloads();
		// New mail comes in while the laptop's in use, with a notification
		Mailbox.Mail arrived = Mailbox.arrive(phone.selfName());
		if (arrived != null) {
			say(arrived.from + ": " + arrived.subject);
			LarpSounds.play(LarpSounds.PHONE_TAP, 1.1f, 0.5f);
		}
		context.enableScissor(0, 0, DW, DH);
		drawDesktop(context);
		mirrorShown = false;
		mirrorHit = null;
		if (app != null) drawWindow(context, mx, my);
		drawMenuBar(context);
		drawDock(context, mx, my, dt);
		drawBanner(context, now);
		context.disableScissor();
		context.pose().popMatrix();
	}

	// ---------------------------------------------------------------- the laptop itself

	private void drawBody(GuiGraphics context) {
		int by = DH + LID;
		// Its shadow on whatever it's sitting on
		Glass.ellipse(context, -LID - LIP - 14, by + BASE_H - 10, DW + LID + LIP + 14, by + BASE_H + 16, 0x80000000);
		// The lid: an aluminium edge round black glass
		Glass.rounded(context, -LID - 2, -LID - 2, DW + LID + 2, by + 1, 16, 0xFF9C9CA3);
		Glass.rounded(context, -LID, -LID, DW + LID, by, 14, 0xFF0A0A0C);
		// The camera
		Glass.rounded(context, DW / 2 - 2, -LID / 2 - 2, DW / 2 + 2, -LID / 2 + 2, 2, 0xFF1C2230);
		// The base, wider than the lid, with the notch for opening it
		roundedGradient(context, -LID - LIP, by, DW + LID + LIP, by + BASE_H, 8, 0xFFD8D8DD, 0xFF7C7C84);
		context.fill(-LID - LIP, by, DW + LID + LIP, by + 7, 0xFFCFCFD4);
		context.fill(-LID - LIP, by, DW + LID + LIP, by + 2, 0xFF55555B);
		Glass.rounded(context, DW / 2 - 52, by + 2, DW / 2 + 52, by + 7, 3, 0xFF9A9AA1);
	}

	private void drawDesktop(GuiGraphics context) {
		// The same wallpaper as the phone's, stretched wide
		roundedGradient(context, 0, 0, DW, DH, 0, 0xFF2A0F3C, 0xFF0A0614);
		Glass.ellipse(context, -140, 110, 420, 660, 0x70FF5FB8);
		Glass.ellipse(context, 300, 200, 920, 780, 0x605A6CFF);
		Glass.ellipse(context, 430, -220, 920, 240, 0x403FD0FF);
		// Widgets down the left: the time, your net worth, Bitcoin
		int x = 16, w = 156, y = MENU + 14;
		Date now = new Date();
		Glass.rounded(context, x, y, x + w, y + 64, 16, 0x50FFFFFF);
		scaled(context, new SimpleDateFormat("h:mm", Locale.US).format(now), x + 12, y + 10, 2.6f, TEXT);
		context.drawString(font, new SimpleDateFormat("EEEE, MMMM d", Locale.US).format(now), x + 12, y + 44, 0xE0FFFFFF, false);
		y += 72;
		double worth = phone.bankBalance() + phone.portfolio() + FemboyWare.getModules().get(LedgerModule.class).total();
		boolean frozen = FbiRaidModule.assetsFrozen();
		Glass.rounded(context, x, y, x + w, y + 58, 16, 0x50FFFFFF);
		context.drawString(font, "Net worth", x + 12, y + 10, 0xE0FFFFFF, false);
		scaled(context, frozen ? "Frozen" : LedgerModule.usd(worth), x + 12, y + 24, 1.5f, frozen ? 0xFFFF8A80 : TEXT);
		context.drawString(font, "+" + LedgerModule.usd(phone.portfolioChange() + 41_000) + " today", x + 12, y + 44, 0xFF7CF2A0, false);
		y += 66;
		Object[] btc = COINS[0];
		double price = coinPrice(btc), change = coinChange(btc) * 100;
		Glass.rounded(context, x, y, x + w, y + 58, 16, 0x50FFFFFF);
		coinIcon(context, btc, x + 12, y + 10, 14);
		context.drawString(font, "Bitcoin", x + 32, y + 13, 0xE0FFFFFF, false);
		scaled(context, LedgerModule.usd(price), x + 12, y + 28, 1.4f, TEXT);
		String pct = String.format(Locale.US, "%s%.2f%%", change >= 0 ? "▲ " : "▼ ", Math.abs(change));
		context.drawString(font, pct, x + w - 12 - font.width(pct), y + 13, change >= 0 ? 0xFF7CF2A0 : 0xFFFF8A80, false);
	}

	private void drawMenuBar(GuiGraphics context) {
		context.fill(0, 0, DW, MENU, 0x70000000);
		context.drawString(font, "♥", 10, 4, 0xFFFF8FD0, false);
		String name = app == null ? "Finder" : windowName(app);
		context.drawString(font, name, 26, 4, TEXT, false);
		int x = 34 + font.width(name);
		for (String menu : new String[]{"File", "Edit", "View", "Window", "Help"}) {
			context.drawString(font, menu, x, 4, 0xE0FFFFFF, false);
			x += font.width(menu) + 12;
		}
		// The clock, the battery and the wifi, from the right
		String time = new SimpleDateFormat("EEE MMM d  h:mm a", Locale.US).format(new Date());
		int tx = DW - 10 - font.width(time);
		context.drawString(font, time, tx, 4, TEXT, false);
		int bx = tx - 30;
		Glass.rounded(context, bx, 4, bx + 18, 11, 2, 0x80FFFFFF);
		Glass.rounded(context, bx + 1, 5, bx + 15, 10, 1, TEXT);
		context.fill(bx + 18, 6, bx + 20, 9, 0x80FFFFFF);
		int wx = bx - 16;
		for (int i = 0; i < 3; i++) context.fill(wx + i * 4, 11 - (i + 1) * 2, wx + i * 4 + 3, 11, TEXT);
	}

	/** The dock: every app on the laptop. While a window's open it hides, and comes up when the mouse goes to the bottom. */
	private void drawDock(GuiGraphics context, float mx, float my, float dt) {
		List<App> apps = new ArrayList<>();
		for (App a : App.values()) if (a != App.ROBLOX && (phone.installed(a) || DOWNLOADS.containsKey(a))) apps.add(a);
		int size = 32, gap = 8, width = apps.size() * (size + gap) + gap;
		int dx = (DW - width) / 2;
		boolean wanted = app == null || my >= DH - 8 && my < DH || dock > 0.5f && my >= DH - size - 22 && my < DH && mx >= dx && mx < dx + width;
		dock = approach(dock, wanted ? 1 : 0, dt);
		if (dock <= 0) return;
		int dy = DH - size - 20 + Math.round((1 - smooth(dock)) * (size + 26));
		Glass.draw(context, dx, dy, dx + width, dy + size + 12, 14, 0x40FFFFFF, true);
		boolean live = dock > 0.9f;
		for (int i = 0; i < apps.size(); i++) {
			App a = apps.get(i);
			int x = dx + gap + i * (size + gap), y = dy + 6;
			float progress = downloadProgress(a);
			boolean hot = live && progress < 0 && mx >= x && mx < x + size && my >= y - 4 && my < y + size + 6;
			if (hot) y -= 5;
			appIcon(context, a, x, y, size);
			int unread = a == App.MAIL ? Mailbox.unread() : 0;
			if (unread > 0) {
				// The unread count, in red on the icon's corner
				String count = unread > 99 ? "99+" : Integer.toString(unread);
				int bw = Math.max(13, font.width(count) + 7);
				Glass.rounded(context, x + size - bw + 4, y - 4, x + size + 4, y + 9, 7, 0xFFFF3B30);
				context.drawString(font, count, x + size + 4 - bw / 2 - font.width(count) / 2, y - 1, TEXT, false);
			}
			if (progress >= 0) {
				Glass.rounded(context, x, y, x + size, y + size, 7, 0xA0000000);
				progressRing(context, x + size / 2f, y + size / 2f, 8, progress, 0x60FFFFFF, TEXT);
			}
			// A dot under what's open
			if (a == app) Glass.rounded(context, x + size / 2 - 2, dy + size + 8, x + size / 2 + 2, dy + size + 11, 2, 0xE0FFFFFF);
			if (hot) {
				String label = a == App.CAMERA ? "Photo Booth" : a.label;
				int lw = font.width(label) + 12, lx = x + size / 2 - lw / 2;
				Glass.rounded(context, lx, y - 22, lx + lw, y - 7, 6, 0xE0242428);
				context.drawString(font, label, lx + 6, y - 18, TEXT, false);
			}
			if (live && progress < 0) hits.add(new Hit(x, y, size, size + 6, () -> openApp(a)));
		}
	}

	/** What {@code say} says, as a notification sliding in at the top right. */
	private void drawBanner(GuiGraphics context, long now) {
		if (status == null || now - statusAt > 2600) return;
		long age = now - statusAt;
		float in = ease(Mth.clamp(age / 220f, 0, 1)) * (1 - ease(Mth.clamp((age - 2300) / 300f, 0, 1)));
		String text = font.plainSubstrByWidth(status, 220);
		int w = Math.max(150, font.width(text) + 46), x = DW - 10 - w + Math.round((1 - in) * (w + 14)), y = MENU + 8;
		Glass.rounded(context, x, y, x + w, y + 36, 11, 0xF02A2A2E);
		appIcon(context, app == null ? App.STORE : app, x + 9, y + 8, 20);
		context.drawString(font, app == null ? "Finder" : windowName(app), x + 36, y + 7, TEXT, false);
		context.drawString(font, text, x + 36, y + 19, 0xFFB0B0B6, false);
	}

	// ---------------------------------------------------------------- windows

	/** What the menu bar and title bar call an app on a computer. */
	private static String windowName(App a) {
		return switch (a) {
			case CAMERA -> "Photo Booth";
			case TV -> "TV Remote";
			case BANK -> "Private Banking";
			case VOICE -> "Google Voice";
			case BRAVE -> "Brave";
			default -> a.label;
		};
	}

	/** The address bar of the apps that are websites on a computer; null for the ones that are apps. */
	private String url(App a) {
		if (mirrored(a)) {
			BrowserMirror.Tab tab = BrowserMirror.current();
			String live = tab != null ? tab.url().replaceFirst("^https?://", "") : a == App.DISCORD ? "discord.com/app" : "search.brave.com";
			return live.isEmpty() ? " " : live;
		}
		return switch (a) {
			case X -> "x.com/home";
			case PUMP -> "pump.fun/board";
			case COINBASE -> "coinbase.com/home";
			case VOICE -> "voice.google.com/u/0/calls";
			case BANK -> "secure.privatebanking.com/accounts";
			case SHOPIFY -> "admin.shopify.com/store/" + phone.selfName().toLowerCase(Locale.ROOT);
			default -> null;
		};
	}

	private int windowBackground(App a) {
		return switch (a) {
			case MESSAGES -> 0xFF1E1E20;
			case TELEGRAM -> 0xFF0E1621;
			case DISCORD -> DC_RAIL;
			case X, CAMERA, STORE, TV, VALET, SPOTIFY -> 0xFF000000;
			case BANK -> 0xFF0B0B10;
			case COINBASE -> CB_BG;
			case PUMP -> PF_BG;
			case VOICE -> GV_BG;
			case SHOPIFY -> 0xFF101011;
			case BRAVE -> 0xFF1E1F22;
			default -> 0xFF1C1C1E;
		};
	}

	private void drawWindow(GuiGraphics context, float mx, float my) {
		float grow = ease(Mth.clamp((System.currentTimeMillis() - appOpened) / 200f, 0, 1));
		int inset = Math.round((1 - grow) * 16);
		int wx1 = (zoomed ? 0 : 14) + inset, wy1 = (zoomed ? MENU : MENU + 8) + inset, wx2 = (zoomed ? DW : DW - 14) - inset, wy2 = (zoomed ? DH : DH - 12) - inset;
		int bg = windowBackground(app);
		String url = url(app);
		int titleBg = url != null ? 0xFF2B2B2F : 0xFF2A2A2C;
		// A soft shadow, a hairline edge, the title bar and the window
		for (int i = 3; i >= 1; i--) Glass.rounded(context, wx1 - i * 2, wy1 - i + 2, wx2 + i * 2, wy2 + i * 3, 12 + i * 2, 0x16000000);
		Glass.rounded(context, wx1 - 1, wy1 - 1, wx2 + 1, wy2 + 1, 11, 0xFF4A4A50);
		Glass.rounded(context, wx1, wy1, wx2, wy2, 10, bg);
		Glass.rounded(context, wx1, wy1, wx2, wy1 + TITLE + 12, 10, titleBg);
		context.fill(wx1, wy1 + TITLE - 1, wx2, wy1 + TITLE, 0xFF000000);
		// Anything on the window that isn't a button does nothing (and doesn't put the laptop away)
		hits.add(new Hit(wx1, wy1, wx2 - wx1, wy2 - wy1, () -> { }));
		// Close, minimise, zoom
		int ly = wy1 + TITLE / 2;
		boolean overLights = mx >= wx1 + 6 && mx < wx1 + 60 && my >= wy1 && my < wy1 + TITLE;
		int[] colors = {0xFFFF5F57, 0xFFFEBC2E, 0xFF28C840};
		String[] glyphs = {"×", "-", "+"};
		Runnable[] actions = {this::home, this::home, () -> zoomed = !zoomed};
		for (int i = 0; i < 3; i++) {
			int lx = wx1 + 16 + i * 17;
			Glass.rounded(context, lx - 6, ly - 6, lx + 6, ly + 6, 6, colors[i]);
			if (overLights) drawCentered(context, font, glyphs[i], lx, ly + 0.5f, 0.9f, 0xA0000000);
			hits.add(new Hit(lx - 7, ly - 7, 14, 14, actions[i]));
		}
		int mid = (wx1 + wx2) / 2;
		if (url != null) {
			// A browser: back and forward, and the address bar
			boolean live = mirrored(app);
			context.drawString(font, "‹   ›", wx1 + 76, ly - 4, live ? 0xFFD0D0D6 : 0xFF8E8E93, false);
			int pw = Math.min(live ? 420 : 340, (wx2 - wx1) / 2);
			Glass.rounded(context, mid - pw / 2, wy1 + 5, mid + pw / 2, wy1 + TITLE - 5, 7, addressFocused ? 0xFF2C2C33 : 0xFF1A1A1D);
			if (addressFocused) {
				// What you're typing, its end showing, with a caret
				String typed = address;
				while (font.width(typed) > pw - 24 && !typed.isEmpty()) typed = typed.substring(1);
				int tx = mid - pw / 2 + 12;
				context.drawString(font, typed, tx, ly - 4, 0xFFFFFFFF, false);
				if (System.currentTimeMillis() / 500 % 2 == 0) context.fill(tx + font.width(typed) + 1, ly - 5, tx + font.width(typed) + 2, ly + 5, 0xFFFFFFFF);
			} else {
				String shown = font.plainSubstrByWidth(url, pw - 30);
				int tx = mid - font.width(shown) / 2 + 5;
				padlock(context, tx - 10, ly - 4, 0xFF8E8E93);
				context.drawString(font, shown, tx, ly - 4, 0xFFD0D0D6, false);
			}
			context.drawString(font, "↻", wx2 - 22, ly - 4, live ? 0xFFD0D0D6 : 0xFF8E8E93, false);
			if (live) {
				hits.add(new Hit(wx1 + 72, wy1 + 4, 14, TITLE - 8, BrowserMirror::back));
				hits.add(new Hit(wx1 + 88, wy1 + 4, 14, TITLE - 8, BrowserMirror::forward));
				hits.add(new Hit(wx2 - 27, wy1 + 4, 16, TITLE - 8, BrowserMirror::reload));
				hits.add(new Hit(mid - pw / 2, wy1 + 5, pw, TITLE - 10, () -> {
					addressFocused = true;
					address = url.isBlank() ? "" : url;
				}));
			}
		} else {
			String title = windowName(app);
			context.drawString(font, title, mid - font.width(title) / 2, ly - 4, 0xFFD8D8DC, false);
		}

		cx1 = wx1;
		cy1 = wy1 + TITLE;
		cx2 = wx2;
		cy2 = wy2 - 8;
		context.enableScissor(cx1, cy1, cx2, cy2);
		blocked = false;
		switch (app) {
			case MESSAGES -> layoutChats(context, mx, my, false);
			case TELEGRAM -> layoutChats(context, mx, my, true);
			case DISCORD -> {
				if (phone.realDiscord()) browser(context, cx1, cy1, cx2 - cx1, cy2 - cy1, mx, my, "discord.com", "https://discord.com/app");
				else layoutDiscord(context, mx, my);
			}
			case BRAVE -> {
				int strip = 22;
				tabStrip(context, cx1, cy1, cx2 - cx1, strip, mx, my);
				browser(context, cx1, cy1 + strip, cx2 - cx1, cy2 - cy1 - strip, mx, my, null, null);
			}
			case X -> layoutX(context, mx, my);
			case SPOTIFY -> layoutSpotify(context, mx, my);
			case BANK -> layoutBank(context, mx, my);
			case COINBASE -> layoutCoinbase(context, mx, my);
			case PUMP -> pane(context, cx1, cy1, cx2 - cx1, cy2 - cy1, 0, PF_BG, mx, my, (x, y) -> drawPumpDesktop(context, x, y));
			case VOICE -> layoutVoice(context, mx, my);
			case SHOPIFY -> layoutShopify(context, mx, my);
			case STORE -> layoutStore(context, mx, my);
			case VALET -> {
				int w = Math.min(460, cx2 - cx1);
				pane(context, (cx1 + cx2 - w) / 2, cy1, w, cy2 - cy1, 30, 0xFF000000, mx, my, (x, y) -> drawValet(context, x, y));
			}
			case CAMERA -> pane(context, cx1, cy1, cx2 - cx1, cy2 - cy1, 30, 0xFF000000, mx, my, (x, y) -> drawCamera(context, x, y));
			case TV -> pane(context, cx1, cy1, cx2 - cx1, cy2 - cy1, 30, 0xFF000000, mx, my, (x, y) -> drawTv(context, x, y));
			case MAIL -> layoutMail(context, mx, my);
			case CALENDAR -> layoutCalendar(context, mx, my);
			default -> {
			}
		}
		context.disableScissor();
	}

	// ---------------------------------------------------------------- Brave, mirrored

	/** Whether this app's window shows your real Brave: Brave itself, and Discord when Real Discord is on. */
	private boolean mirrored(App a) {
		return a == App.BRAVE || a == App.DISCORD && phone.realDiscord();
	}

	/** Brave's tabs: each one's title, the one showing lit, a close on the one you're over, and + for a new one. */
	private void tabStrip(GuiGraphics context, int x, int y, int w, int h, float mx, float my) {
		context.fill(x, y, x + w, y + h, 0xFF141416);
		List<BrowserMirror.Tab> tabs = BrowserMirror.tabs();
		String showing = BrowserMirror.attached();
		int n = Math.max(1, tabs.size());
		int tw = Math.min(170, (w - 34) / n);
		for (int i = 0; i < tabs.size(); i++) {
			BrowserMirror.Tab tab = tabs.get(i);
			int tx = x + 6 + i * tw;
			boolean on = tab.id().equals(showing), over = mx >= tx && mx < tx + tw - 2 && my >= y && my < y + h;
			Glass.rounded(context, tx, y + 3, tx + tw - 2, y + h + 6, 6, on ? 0xFF1E1F22 : over ? 0xFF222226 : 0xFF19191C);
			String title = tab.title().isBlank() ? tab.url() : tab.title();
			context.drawString(font, font.plainSubstrByWidth(title, tw - (over ? 26 : 14)), tx + 7, y + 8, on ? 0xFFFFFFFF : 0xFFA0A0A8, false);
			String id = tab.id();
			hits.add(new Hit(tx, y + 3, tw - 2, h - 3, () -> {
				BrowserMirror.select(id);
				addressFocused = false;
			}));
			if (over) {
				context.drawString(font, "×", tx + tw - 13, y + 7, 0xFFD0D0D6, false);
				hits.add(new Hit(tx + tw - 16, y + 4, 12, h - 6, () -> BrowserMirror.close(id)));
			}
		}
		int px = x + 6 + tabs.size() * tw + 4;
		context.drawString(font, "+", px + 3, y + 7, 0xFFD0D0D6, false);
		hits.add(new Hit(px, y + 3, 14, h - 4, BrowserMirror::newTab));
	}

	/**
	 * Your real Brave in {@code x, y, w, h}: {@code host}'s tab (opened at {@code open} if it isn't)
	 * or the tab you picked. Until Brave's there it says why, with a button to start it.
	 */
	private void browser(GuiGraphics context, int x, int y, int w, int h, float mx, float my, String host, String open) {
		context.fill(x, y, x + w, y + h, 0xFF1E1F22);
		// The page is laid out a bit bigger than the window, so it reads like a real laptop screen
		BrowserMirror.main = phone.mainBrave();
		BrowserMirror.want(host, open, Math.round(w * 1.6f), Math.round(h * 1.6f));
		if (BrowserMirror.ready()) {
			context.blit(net.minecraft.client.renderer.RenderPipelines.GUI_TEXTURED, BrowserMirror.TEXTURE, x, y, 0, 0, w, h, BrowserMirror.width(), BrowserMirror.height(), BrowserMirror.width(), BrowserMirror.height());
			mirX = x;
			mirY = y;
			mirW = w;
			mirH = h;
			mirrorShown = true;
			mirrorHit = new Hit(x, y, w, h, this::pressMirror);
			hits.add(mirrorHit);
			// The pointer, so the page sees it hover (and drag, while a button's held)
			boolean inside = mx >= x && mx < x + w && my >= y && my < y + h;
			if ((inside || mirrorHeld >= 0) && (mx != lastMoveX || my != lastMoveY)) {
				lastMoveX = mx;
				lastMoveY = my;
				double u = Mth.clamp((mx - x) / w, 0, 1), v = Mth.clamp((my - y) / h, 0, 1);
				BrowserMirror.mouse("mouseMoved", u, v, mirrorHeld < 0 ? "none" : button(mirrorHeld), mirrorHeld < 0 ? 0 : buttons(mirrorHeld), 0);
			}
			return;
		}
		String title, line, label = null;
		Runnable action = null;
		String site = open != null ? open : "https://search.brave.com/";
		switch (BrowserMirror.state()) {
			case NOT_INSTALLED -> {
				title = "Brave isn't installed";
				line = "Install Brave from brave.com, then come back";
			}
			case MAIN_CLOSED -> {
				title = "Open Brave";
				line = "Your Brave isn't running";
				label = "Open Brave";
				action = () -> BrowserMirror.openMain(site);
			}
			case MAIN_NOT_ALLOWED -> {
				title = "Let the laptop use your Brave";
				line = "In Brave, tick \"Allow remote debugging\" on the page this opens. You only do it once";
				label = "Open the setting";
				action = () -> BrowserMirror.openMain("brave://inspect/#remote-debugging");
			}
			case CLOSED -> {
				title = host != null ? "Open Discord in Brave" : "Open Brave";
				line = "Starts a separate Brave the laptop can show. Sign in there once";
				label = "Open Brave";
				action = () -> BrowserMirror.launch(site);
			}
			case LAUNCHING -> {
				title = "Starting Brave…";
				line = "This shows it once it's up";
			}
			case CONNECTING -> {
				title = BrowserMirror.main ? "Click Allow in Brave" : "Connecting to Brave…";
				line = BrowserMirror.main ? "Brave asks if the laptop can use it: allow it in Brave's window" : "Just a moment";
			}
			default -> {
				title = "Loading…";
				line = host != null ? "Opening " + host : "Loading the page";
			}
		}
		int cx = x + w / 2, cy = y + h / 2;
		context.drawString(font, title, cx - font.width(title) / 2, cy - 22, 0xFFFFFFFF, false);
		String fit = font.plainSubstrByWidth(line, w - 40);
		context.drawString(font, fit, cx - font.width(fit) / 2, cy - 8, 0xFF9A9AA2, false);
		if (label != null) {
			int bw = font.width(label) + 28;
			boolean over = mx >= cx - bw / 2 && mx < cx + bw / 2 && my >= cy + 8 && my < cy + 30;
			Glass.rounded(context, cx - bw / 2, cy + 8, cx + bw / 2, cy + 30, 11, over ? 0xFFFF7448 : 0xFFFB542B);
			context.drawString(font, label, cx - font.width(label) / 2, cy + 15, 0xFFFFFFFF, false);
			hits.add(new Hit(cx - bw / 2, cy + 8, bw, 22, action));
		}
	}

	/** A click on the page: pressed where it landed, with the button it was. */
	private void pressMirror() {
		addressFocused = false;
		mirrorHeld = clickButton;
		double u = Mth.clamp((clickX - mirX) / mirW, 0, 1), v = Mth.clamp((clickY - mirY) / mirH, 0, 1);
		BrowserMirror.mouse("mousePressed", u, v, button(clickButton), buttons(clickButton), clickDoubled ? 2 : 1);
	}

	private static String button(int glfw) {
		return glfw == GLFW.GLFW_MOUSE_BUTTON_RIGHT ? "right" : glfw == GLFW.GLFW_MOUSE_BUTTON_MIDDLE ? "middle" : "left";
	}

	private static int buttons(int glfw) {
		return glfw == GLFW.GLFW_MOUSE_BUTTON_RIGHT ? 2 : glfw == GLFW.GLFW_MOUSE_BUTTON_MIDDLE ? 4 : 1;
	}

	/** Keys for the page: the ones that aren't text (text comes through charTyped), and the usual shortcuts. */
	private boolean mirrorKey(KeyEvent input) {
		int k = input.key();
		int mods = (input.hasControlDown() ? 2 : 0) | (input.hasShiftDown() ? 8 : 0);
		if (input.hasControlDown()) {
			if (k == GLFW.GLFW_KEY_L) {
				addressFocused = true;
				address = "";
				return true;
			}
			if (k == GLFW.GLFW_KEY_R) BrowserMirror.reload();
			else if (k == GLFW.GLFW_KEY_T && app == App.BRAVE) BrowserMirror.newTab();
			else if (k == GLFW.GLFW_KEY_W && app == App.BRAVE && BrowserMirror.attached() != null) BrowserMirror.close(BrowserMirror.attached());
			else if (k == GLFW.GLFW_KEY_A) BrowserMirror.key("a", "KeyA", 65, mods, null, "selectAll");
			else if (k == GLFW.GLFW_KEY_C) BrowserMirror.key("c", "KeyC", 67, mods, null, "copy");
			else if (k == GLFW.GLFW_KEY_X) BrowserMirror.key("x", "KeyX", 88, mods, null, "cut");
			else if (k == GLFW.GLFW_KEY_V) BrowserMirror.key("v", "KeyV", 86, mods, null, "paste");
			else if (k == GLFW.GLFW_KEY_Z) BrowserMirror.key("z", "KeyZ", 90, mods, null, input.hasShiftDown() ? "redo" : "undo");
			else if (k == GLFW.GLFW_KEY_Y) BrowserMirror.key("y", "KeyY", 89, mods, null, "redo");
			else return false;
			return true;
		}
		if (k == GLFW.GLFW_KEY_ENTER || k == GLFW.GLFW_KEY_KP_ENTER) BrowserMirror.key("Enter", "Enter", 13, mods, "\r", null);
		else if (k == GLFW.GLFW_KEY_BACKSPACE) BrowserMirror.key("Backspace", "Backspace", 8, mods, null, null);
		else if (k == GLFW.GLFW_KEY_DELETE) BrowserMirror.key("Delete", "Delete", 46, mods, null, null);
		else if (k == GLFW.GLFW_KEY_TAB) BrowserMirror.key("Tab", "Tab", 9, mods, null, null);
		else if (k == GLFW.GLFW_KEY_LEFT) BrowserMirror.key("ArrowLeft", "ArrowLeft", 37, mods, null, null);
		else if (k == GLFW.GLFW_KEY_UP) BrowserMirror.key("ArrowUp", "ArrowUp", 38, mods, null, null);
		else if (k == GLFW.GLFW_KEY_RIGHT) BrowserMirror.key("ArrowRight", "ArrowRight", 39, mods, null, null);
		else if (k == GLFW.GLFW_KEY_DOWN) BrowserMirror.key("ArrowDown", "ArrowDown", 40, mods, null, null);
		else if (k == GLFW.GLFW_KEY_HOME) BrowserMirror.key("Home", "Home", 36, mods, null, null);
		else if (k == GLFW.GLFW_KEY_END) BrowserMirror.key("End", "End", 35, mods, null, null);
		else if (k == GLFW.GLFW_KEY_PAGE_UP) BrowserMirror.key("PageUp", "PageUp", 33, mods, null, null);
		else if (k == GLFW.GLFW_KEY_PAGE_DOWN) BrowserMirror.key("PageDown", "PageDown", 34, mods, null, null);
		else return false;
		return true;
	}

	/** Typing in the address bar: Enter goes there (or searches), Backspace and paste edit it. */
	private boolean addressKey(KeyEvent input) {
		int k = input.key();
		if (k == GLFW.GLFW_KEY_ENTER || k == GLFW.GLFW_KEY_KP_ENTER) {
			BrowserMirror.go(address);
			addressFocused = false;
		} else if (k == GLFW.GLFW_KEY_BACKSPACE) {
			if (input.hasControlDown()) address = "";
			else if (!address.isEmpty()) address = address.substring(0, address.length() - 1);
		} else if (k == GLFW.GLFW_KEY_V && input.hasControlDown()) {
			address += minecraft.keyboardHandler.getClipboard().replaceAll("[\r\n\t]+", " ");
		} else if (k == GLFW.GLFW_KEY_A && input.hasControlDown()) {
			address = "";
		} else return false;
		return true;
	}

	private static void padlock(GuiGraphics context, int x, int y, int color) {
		context.fill(x, y + 3, x + 6, y + 8, color);
		context.fill(x + 1, y, x + 2, y + 3, color);
		context.fill(x + 4, y, x + 5, y + 3, color);
		context.fill(x + 1, y, x + 5, y + 1, color);
	}

	private interface PaneDraw {
		void draw(float mx, float my);
	}

	/**
	 * Draws into a pane of the window at {@code x, y}, {@code w} by {@code h}: the apps see it as
	 * their screen. {@code shift} is 30 for the phone's app code, whose screens start under a status
	 * bar (and end above a home bar), so the pane shows its content without either; 0 for the
	 * laptop's own drawing. Its clicks are moved onto the display and cut to what's showing.
	 */
	private void pane(GuiGraphics context, int x, int y, int w, int h, int shift, int bg, float mx, float my, PaneDraw draw) {
		if (w <= 0 || h <= 0) return;
		int oldW = SCREEN_W, oldH = SCREEN_H;
		SCREEN_W = w;
		SCREEN_H = h + (shift > 0 ? shift + 12 : 0);
		if (bg != 0) context.fill(x, y, x + w, y + h, bg);
		int before = hits.size();
		// Dragging Spotify's volume keeps following the mouse out of its pane
		boolean inside = !blocked && (mx >= x && mx < x + w && my >= y && my < y + h || spVolumeDrag && app == App.SPOTIFY);
		context.pose().pushMatrix();
		context.pose().translate(x, y - shift);
		context.enableScissor(0, shift, w, shift + h);
		draw.draw(inside ? mx - x : -1000, inside ? my - y + shift : -1000);
		context.disableScissor();
		context.pose().popMatrix();
		SCREEN_W = oldW;
		SCREEN_H = oldH;
		int left = Math.max(x, cx1), top = Math.max(y, cy1), right = Math.min(x + w, cx2), bottom = Math.min(y + h, cy2);
		for (int i = before; i < hits.size(); i++) {
			Hit hit = hits.get(i);
			int x1 = Math.max(hit.x() + x, left), y1 = Math.max(hit.y() + y - shift, top);
			int x2 = Math.min(hit.x() + hit.w() + x, right), y2 = Math.min(hit.y() + hit.h() + y - shift, bottom);
			hits.set(i, new Hit(x1, y1, Math.max(0, x2 - x1), Math.max(0, y2 - y1), hit.action()));
		}
	}

	private void divider(GuiGraphics context, int x, int color) {
		context.fill(x, cy1, x + 1, cy2, color);
	}

	/** A line in the middle of an empty pane, in a pill when {@code pill} is set (Telegram's way). */
	private void emptyPane(GuiGraphics context, int x, int w, int bg, String text, int color, boolean pill) {
		context.fill(x, cy1, x + w, cy2, bg);
		int tx = x + (w - font.width(text)) / 2, ty = (cy1 + cy2) / 2 - 4;
		if (pill) Glass.rounded(context, tx - 10, ty - 5, tx + font.width(text) + 10, ty + 13, 9, 0x70000000);
		context.drawString(font, text, tx, ty, color, false);
	}

	/** A sidebar entry: highlighted when it's where you are. Returns the next row's y. */
	private int navItem(GuiGraphics context, String glyph, String label, int x, int y, int w, boolean on, int onColor, int hotColor, int textColor, float mx, float my, Runnable action) {
		boolean hot = mx >= x && mx < x + w && my >= y && my < y + 22;
		if (on || hot) Glass.rounded(context, x, y, x + w, y + 22, 7, on ? onColor : hotColor);
		if (glyph != null) drawCentered(context, font, glyph, x + 13, y + 11.5f, 1f, textColor);
		context.drawString(font, label, x + (glyph != null ? 26 : 10), y + 7, textColor, false);
		if (action != null) hits.add(new Hit(x, y, w, 22, action));
		return y + 25;
	}

	// ---------------------------------------------------------------- Messages and Telegram

	/** Your chats down the side and the open one beside them, like Messages and Telegram on a Mac. */
	private void layoutChats(GuiGraphics context, float mx, float my, boolean tg) {
		int side = tg ? 262 : 238, h = cy2 - cy1;
		pane(context, cx1, cy1, side, h, 30, tg ? 0xFF0E1621 : 0xFF1E1E20, mx, my, (x, y) -> {
			if (tg) drawTelegram(context, x, y);
			else drawMessages(context, x, y);
		});
		divider(context, cx1 + side, 0xFF000000);
		int rx = cx1 + side + 1, rw = cx2 - rx;
		if (thread != null) pane(context, rx, cy1, rw, h, 30, tg ? 0xFF0E1621 : 0xFF000000, mx, my, (x, y) -> drawThread(context, x, y));
		else if (tg) emptyPane(context, rx, rw, 0xFF0E1621, "Select a chat to start messaging", TEXT, true);
		else emptyPane(context, rx, rw, 0xFF000000, "No Conversation Selected", FAINT, false);
	}

	// ---------------------------------------------------------------- Discord

	/** Discord's three columns: servers and channels, the channel, and who's in it. */
	private void layoutDiscord(GuiGraphics context, float mx, float my) {
		String[] server = PhoneModule.DISCORD_SERVERS[discordServer];
		boolean inServer = false;
		for (int c = 1; c < server.length; c++) inServer |= server[c].equals(discordChannel);
		if (!inServer) {
			discordChannel = server[1];
			draft = "";
		}
		int side = 240, members = 190, h = cy2 - cy1;
		pane(context, cx1, cy1, side, h, 30, DC_SIDE, mx, my, (x, y) -> drawDiscord(context, x, y));
		pane(context, cx1 + side, cy1, cx2 - cx1 - side - members, h, 30, DC_BG, mx, my, (x, y) -> drawDiscordChannel(context, x, y));
		pane(context, cx2 - members, cy1, members, h, 0, DC_SIDE, mx, my, (x, y) -> drawDiscordMembers(context));
	}

	private void drawDiscordMembers(GuiGraphics context) {
		String[] server = PhoneModule.DISCORD_SERVERS[discordServer];
		String me = phone.selfName();
		List<String> people = new ArrayList<>();
		if (server[0].equals(PhoneModule.REAL_SERVER)) people.addAll(phone.onlineUsers());
		else {
			// Everyone who's said something in the server
			Set<String> seen = new LinkedHashSet<>();
			for (int c = 1; c < server.length; c++) {
				for (PhoneModule.Chat chat : phone.discordChannel(server[0] + "/" + server[c])) if (!chat.mine()) seen.add(chat.user());
			}
			people.addAll(seen);
		}
		people.removeIf(n -> n.equalsIgnoreCase(me));
		context.drawString(font, "ONLINE — " + (people.size() + 1), 14, 16, DC_MUTED, false);
		int y = 32;
		List<String> all = new ArrayList<>();
		all.add(me);
		all.addAll(people);
		for (String name : all) {
			if (y + 26 > SCREEN_H - 6) break;
			avatar(context, name, 12, y + 3, 20);
			Glass.rounded(context, 26, y + 16, 34, y + 24, 4, DC_SIDE);
			Glass.rounded(context, 27, y + 17, 33, y + 23, 3, 0xFF23A55A);
			context.drawString(font, font.plainSubstrByWidth(name, SCREEN_W - 52), 40, y + 9, name.equals(me) ? 0xFFFFFFFF : nameColor(name), false);
			y += 28;
		}
	}

	// ---------------------------------------------------------------- X

	/** X in a browser: the nav on the left, the feed, and what's happening on the right. */
	private void layoutX(GuiGraphics context, float mx, float my) {
		int w = cx2 - cx1, h = cy2 - cy1;
		int nav = 170, feed = Math.min(390, w - nav - 190), right = w - nav - feed;
		pane(context, cx1, cy1, nav, h, 0, 0xFF000000, mx, my, (x, y) -> drawXNav(context, x, y));
		pane(context, cx1 + nav, cy1, feed, h, 30, 0xFF000000, mx, my, (x, y) -> drawX(context, x, y));
		pane(context, cx2 - right, cy1, right, h, 0, 0xFF000000, mx, my, (x, y) -> drawXSide(context, x, y));
		divider(context, cx1 + nav, X_LINE);
		divider(context, cx2 - right - 1, X_LINE);
	}

	private void drawXNav(GuiGraphics context, float mx, float my) {
		drawCentered(context, font, "X", 32, 22, 2.2f, TEXT);
		String[] items = {"Home", "Explore", "Notifications", "Messages", "Bookmarks", "Communities", "Premium", "Profile"};
		String[] glyphs = {"⌂", "⌕", "◔", "✉", "⚑", "☷", "✪", "☺"};
		int y = 44;
		for (int i = 0; i < items.length; i++) {
			Runnable action = i == 0 ? () -> scroll = 0 : i == 3 ? () -> openApp(App.MESSAGES) : null;
			y = navItem(context, glyphs[i], items[i], 12, y, SCREEN_W - 24, false, 0, 0xFF181818, i == 0 ? TEXT : 0xFFE7E9EA, mx, my, action);
			y += 3;
		}
		// Post: puts the cursor in the box at the top of the feed
		y += 6;
		boolean hot = mx >= 12 && mx < SCREEN_W - 12 && my >= y && my < y + 26;
		Glass.rounded(context, 12, y, SCREEN_W - 12, y + 26, 13, hot ? 0xFF1A8CD8 : 0xFF1D9BF0);
		context.drawString(font, "Post", (SCREEN_W - font.width("Post")) / 2, y + 9, TEXT, false);
		hits.add(new Hit(12, y, SCREEN_W - 24, 26, () -> xFocused = true));
		// You, at the bottom
		String me = phone.selfName();
		int by = SCREEN_H - 40;
		avatar(context, me, 12, by + 6, 24);
		context.drawString(font, font.plainSubstrByWidth(me, SCREEN_W - 54), 42, by + 7, TEXT, false);
		context.drawString(font, font.plainSubstrByWidth("@" + me.toLowerCase(Locale.ROOT), SCREEN_W - 54), 42, by + 18, X_GREY, false);
	}

	private void drawXSide(GuiGraphics context, float mx, float my) {
		int w = SCREEN_W;
		Glass.rounded(context, 12, 10, w - 12, 32, 11, 0xFF202327);
		context.drawString(font, "⌕  Search", 24, 17, X_GREY, false);
		// What's happening: you're trending, of course
		String me = phone.selfName();
		List<PumpFun.Coin> coins = PumpFun.coins();
		String[][] trends = {
			{"Trending in Finance", "Bitcoin", "412K posts"},
			{"Business & finance · Trending", me + " net worth", "41.2K posts"},
			{"Trending", "$" + (coins.isEmpty() ? "FEMBOY" : coins.getLast().ticker), "88.1K posts"},
			{"Trending in United States", "Lamborghini", "23.4K posts"},
			{"Only on X · Trending", phone.exposePosts() != null ? "ZachXBT" : "Dubai", "19K posts"}};
		int y = 42, cardTop = y;
		Glass.rounded(context, 12, y, w - 12, y + 26 + trends.length * 40, 14, 0xFF16181C);
		scaled(context, "What's happening", 24, y + 10, 1.25f, TEXT);
		y += 30;
		for (String[] t : trends) {
			context.drawString(font, font.plainSubstrByWidth(t[0], w - 48), 24, y, X_GREY, false);
			context.drawString(font, font.plainSubstrByWidth(t[1], w - 48), 24, y + 11, 0xFFE7E9EA, false);
			context.drawString(font, t[2], 24, y + 22, X_GREY, false);
			y += 40;
		}
		y = cardTop + 26 + trends.length * 40 + 10;
		// Who to follow: whoever's online with femboyware
		List<String> people = new ArrayList<>(phone.onlineUsers());
		people.removeIf(n -> n.equalsIgnoreCase(me));
		if (people.isEmpty() || y + 60 > SCREEN_H) return;
		int rows = Math.min(people.size(), (SCREEN_H - y - 36) / 34);
		if (rows <= 0) return;
		Glass.rounded(context, 12, y, w - 12, y + 32 + rows * 34, 14, 0xFF16181C);
		scaled(context, "Who to follow", 24, y + 10, 1.25f, TEXT);
		y += 30;
		for (int i = 0; i < rows; i++) {
			String name = people.get(i);
			avatar(context, name, 22, y + 4, 22);
			context.drawString(font, font.plainSubstrByWidth(name, w - 130), 50, y + 5, 0xFFE7E9EA, false);
			context.drawString(font, font.plainSubstrByWidth("@" + name.toLowerCase(Locale.ROOT), w - 130), 50, y + 16, X_GREY, false);
			boolean followed = following.contains(name);
			String label = followed ? "Following" : "Follow";
			int bw = font.width(label) + 16, bx = w - 22 - bw;
			boolean hot = mx >= bx && mx < bx + bw && my >= y + 5 && my < y + 23;
			Glass.rounded(context, bx, y + 5, bx + bw, y + 23, 9, followed ? (hot ? 0xFF2A1215 : 0xFF000000) : hot ? 0xFFD7DBDC : 0xFFEFF3F4);
			context.drawString(font, label, bx + 8, y + 10, followed ? TEXT : 0xFF0F1419, false);
			hits.add(new Hit(bx, y + 5, bw, 18, () -> {
				if (!following.remove(name)) following.add(name);
			}));
			y += 34;
		}
	}

	// ---------------------------------------------------------------- Spotify

	/** Spotify on a computer: your library, a playlist (or home) in the middle, and Now Playing on the right. */
	private void layoutSpotify(GuiGraphics context, float mx, float my) {
		// The Web API's messages come up as notifications
		String spotifyStatus = SpotifyWeb.status();
		if (spotifyStatus != null) {
			say(spotifyStatus);
			SpotifyWeb.clearStatus();
		}
		context.fill(cx1, cy1, cx2, cy2, 0xFF000000);
		int gap = 6, top = cy1 + gap, h = cy2 - cy1 - gap * 2;
		int left = 226, right = 246;
		int lx = cx1 + gap, mx1 = lx + left + gap, rx = cx2 - gap - right, mw = rx - gap - mx1;
		spSplit1 = mx1 - gap / 2;
		spSplit2 = rx - gap / 2;
		pane(context, lx, top, left, h, 30, SP_BG, mx, my, (x, y) -> drawSpotifyLibrary(context, x, y, false));
		if (spList != null) pane(context, mx1, top, mw, h, 30, SP_BG, mx, my, (x, y) -> drawSpotifyPlaylist(context, x, y, spList, false));
		else pane(context, mx1, top, mw, h, 0, SP_BG, mx, my, (x, y) -> drawSpotifyHome(context, x, y));
		pane(context, rx, top, right, h, 30, SP_BG, mx, my, (x, y) -> drawSpotifyPlayer(context, x, y));
	}

	/** Spotify's home with no playlist open: a greeting and your playlists as tiles. */
	private void drawSpotifyHome(GuiGraphics context, float mx, float my) {
		roundedGradient(context, 0, 0, SCREEN_W, 150, 0, 0xFF2E2A52, SP_BG);
		int hour = Integer.parseInt(new SimpleDateFormat("H", Locale.US).format(new Date()));
		scaled(context, hour < 12 ? "Good morning" : hour < 18 ? "Good afternoon" : "Good evening", 16, 18, 1.6f, TEXT);
		List<SpotifyWeb.Playlist> playlists = SpotifyWeb.signedIn() ? SpotifyWeb.playlists() : null;
		if (playlists == null || playlists.isEmpty()) {
			String note = !SpotifyWeb.signedIn() ? "Sign in from Your Library to see your playlists here" : "Loading your playlists...";
			context.drawString(font, font.plainSubstrByWidth(note, SCREEN_W - 32), 16, 46, SP_MUTED, false);
			return;
		}
		int cols = 2, tw = (SCREEN_W - 32 - 8) / cols, th = 40, y0 = 48;
		for (int i = 0; i < playlists.size() && i < 10; i++) {
			SpotifyWeb.Playlist p = playlists.get(i);
			int x = 16 + (i % cols) * (tw + 8), y = y0 + (i / cols) * (th + 8);
			if (y + th > SCREEN_H - 8) break;
			boolean hot = mx >= x && mx < x + tw && my >= y && my < y + th;
			Glass.rounded(context, x, y, x + tw, y + th, 4, hot ? 0xFF3E3E44 : 0x50FFFFFF);
			playlistCover(context, p, x, y, th);
			context.drawString(font, fitText(p.name(), tw - th - 16), x + th + 8, y + 16, TEXT, false);
			hits.add(new Hit(x, y, tw, th, () -> openSpotifyPlaylist(p)));
		}
	}

	// ---------------------------------------------------------------- online banking

	private void layoutBank(GuiGraphics context, float mx, float my) {
		int side = 186, h = cy2 - cy1;
		pane(context, cx1, cy1, side, h, 0, 0xFF0F1018, mx, my, (x, y) -> {
			appIcon(context, App.BANK, 14, 14, 22);
			context.drawString(font, "Private Banking", 44, 21, TEXT, false);
			String[] items = {"Accounts", "Transfers", "Cards", "Statements", "Wealth", "Settings"};
			String[] glyphs = {"▤", "⇄", "▭", "☰", "◆", "⚙"};
			int ry = 52;
			for (int i = 0; i < items.length; i++) {
				Runnable action = i == 1 ? this::openWire : i == 0 ? () -> wiring = false : null;
				ry = navItem(context, glyphs[i], items[i], 10, ry, SCREEN_W - 20, i == 0 && !wiring || i == 1 && wiring, 0xFF1F2A4A, 0xFF1A1B24, TEXT, x, y, action);
			}
			context.drawString(font, "Relationship manager", 14, SCREEN_H - 38, MUTED, false);
			context.drawString(font, "Available 24/7", 14, SCREEN_H - 26, FAINT, false);
		});
		divider(context, cx1 + side, 0xFF1C1C24);
		pane(context, cx1 + side + 1, cy1, cx2 - cx1 - side - 1, h, 30, 0xFF0B0B10, mx, my, (x, y) -> drawBank(context, x, y));
	}

	// ---------------------------------------------------------------- Coinbase

	/** Coinbase in a browser: the nav, your portfolio, and the coin you picked beside it. */
	private void layoutCoinbase(GuiGraphics context, float mx, float my) {
		int nav = 150, home = 340, h = cy2 - cy1;
		blocked = cbSheet >= 0;
		pane(context, cx1, cy1, nav, h, 0, CB_BG, mx, my, (x, y) -> {
			coinbaseLogo(context, 14, 12, 20, CB_BG);
			context.drawString(font, "coinbase", 40, 18, TEXT, false);
			String[] items = {"Home", "Assets", "Trade", "Pay", "Earn", "Learn"};
			String[] glyphs = {"⌂", "◔", "⇅", "▭", "%", "✎"};
			int ry = 48;
			for (int i = 0; i < items.length; i++) ry = navItem(context, glyphs[i], items[i], 8, ry, SCREEN_W - 16, i == 0, 0xFF16213D, CB_PANEL, i == 0 ? 0xFF578BFA : TEXT, x, y, null);
		});
		divider(context, cx1 + nav, CB_LINE);
		pane(context, cx1 + nav + 1, cy1, home, h, 30, CB_BG, mx, my, (x, y) -> drawCoinbase(context, x, y));
		divider(context, cx1 + nav + 1 + home, CB_LINE);
		int rx = cx1 + nav + 2 + home;
		int coin = cbDetail < 0 ? 0 : cbDetail;
		pane(context, rx, cy1, cx2 - rx, h, 30, CB_BG, mx, my, (x, y) -> drawCoinPage(context, x, y, coin));
		if (cbSheet >= 0) {
			// Buy, sell, send or receive: a sheet over the middle, and clicking off it closes it
			blocked = false;
			context.fill(cx1, cy1, cx2, cy2, 0x90000000);
			hits.add(new Hit(cx1, cy1, cx2 - cx1, cy2 - cy1, () -> cbSheet = -1));
			int sw = 300, sy = cy1 - 80;
			pane(context, (cx1 + cx2 - sw) / 2, sy, sw, cy2 - 16 - sy, 30, 0, mx, my, (x, y) -> drawCoinbaseSheet(context, x, y));
		}
	}

	// ---------------------------------------------------------------- pump.fun

	/** pump.fun's board, as the site: king of the hill up top, and your coins as cards. */
	private void drawPumpDesktop(GuiGraphics context, float mx, float my) {
		long now = System.currentTimeMillis();
		int w = SCREEN_W;
		pumpLogo(context, 14, 10, 18);
		scaled(context, "pump.fun", 38, 12, 1.3f, TEXT);
		int nx = 116;
		for (String link : new String[]{"[how it works]", "[advanced]", "[support]"}) {
			context.drawString(font, link, nx, 15, PF_MUTED, false);
			nx += font.width(link) + 10;
		}
		boolean hotLaunch = mx >= w - 118 && mx < w - 14 && my >= 8 && my < 28;
		Glass.rounded(context, w - 118, 8, w - 14, 28, 6, hotLaunch ? 0xFFA7F3C3 : PF_GREEN);
		context.drawString(font, "launch a coin", w - 66 - font.width("launch a coin") / 2, 14, 0xFF0B0C0F, false);
		hits.add(new Hit(w - 118, 8, 104, 20, () -> {
			PumpFun.Coin coin = PumpFun.launch();
			say("Launched $" + coin.ticker);
		}));
		String me = phone.selfName();
		int ww = font.width(me) + 22;
		Glass.rounded(context, w - 126 - ww, 8, w - 126, 28, 6, PF_PANEL);
		Glass.rounded(context, w - 120 - ww, 15, w - 114 - ww, 21, 3, PF_GREEN);
		context.drawString(font, me, w - 110 - ww, 14, TEXT, false);
		context.fill(0, 36, w, 37, 0xFF2A2C33);

		// King of the hill, and how your coins are doing
		List<PumpFun.Coin> coins = PumpFun.coins();
		PumpFun.Coin king = PumpFun.king(now);
		int ky = 48, kw = Math.min(440, w - 230);
		Glass.rounded(context, 14, ky, 14 + kw, ky + 92, 10, 0xFFFBBF24);
		Glass.rounded(context, 15, ky + 1, 13 + kw, ky + 91, 9, PF_PANEL);
		context.drawString(font, "king of the hill", 26, ky + 8, 0xFFFBBF24, false);
		if (king != null) {
			coinImage(context, king, 26, ky + 22, 60);
			scaled(context, font.plainSubstrByWidth(king.name + " ($" + king.ticker + ")", (int) ((kw - 100) / 1.2f)), 96, ky + 24, 1.2f, TEXT);
			context.drawString(font, "created by " + me + "  ·  " + ago(king.launched) + " ago", 96, ky + 40, PF_MUTED, false);
			context.drawString(font, "market cap: " + shortUsd(king.cap(now)), 96, ky + 54, PF_GREEN, false);
			double curve = king.curve(now);
			Glass.rounded(context, 96, ky + 70, kw, ky + 76, 3, 0xFF2C2F38);
			Glass.rounded(context, 96, ky + 70, 96 + (int) ((kw - 96) * curve), ky + 76, 3, PF_GREEN);
		} else context.drawString(font, "launch a coin to take the throne", 26, ky + 42, PF_MUTED, false);
		int sx = 24 + kw, sw = w - 14 - sx;
		if (sw > 120) {
			Glass.rounded(context, sx, ky, sx + sw, ky + 92, 10, PF_PANEL);
			int live = 0, rugged = 0;
			double mcap = 0;
			for (PumpFun.Coin coin : coins) {
				if (coin.rugged()) rugged++;
				else {
					live++;
					mcap += coin.cap(now);
				}
			}
			context.drawString(font, "your dev wallet", sx + 12, ky + 8, PF_MUTED, false);
			scaled(context, shortUsd(mcap), sx + 12, ky + 24, 1.6f, PF_GREEN);
			context.drawString(font, "live market cap", sx + 12, ky + 44, PF_MUTED, false);
			context.drawString(font, coins.size() + " launched   " + live + " live   " + rugged + " rugged", sx + 12, ky + 70, TEXT, false);
		}

		// Your coins, as cards
		int gy = ky + 106;
		context.drawString(font, "your coins", 14, gy, TEXT, false);
		gy += 14;
		if (coins.isEmpty()) {
			context.drawString(font, "nothing yet. launch one and watch it run", 14, gy + 4, PF_MUTED, false);
			return;
		}
		int cols = 3, cw = (w - 28 - (cols - 1) * 10) / cols, ch = 88;
		for (int i = 0; i < coins.size(); i++) {
			PumpFun.Coin coin = coins.get(i);
			int x = 14 + (i % cols) * (cw + 10), y = gy + (i / cols) * (ch + 10);
			if (y + ch > SCREEN_H - 6) break;
			boolean hot = mx >= x && mx < x + cw && my >= y && my < y + ch;
			if (hot) Glass.rounded(context, x - 1, y - 1, x + cw + 1, y + ch + 1, 9, 0xFF3A3D47);
			Glass.rounded(context, x, y, x + cw, y + ch, 8, PF_PANEL);
			coinImage(context, coin, x + 10, y + 10, 46);
			double cap = coin.cap(now);
			context.drawString(font, font.plainSubstrByWidth(coin.name, cw - 120), x + 64, y + 11, TEXT, false);
			context.drawString(font, "$" + coin.ticker, x + 64, y + 23, PF_MUTED, false);
			context.drawString(font, "mc " + shortUsd(cap), x + 64, y + 35, coin.rugged() ? PF_RED : PF_GREEN, false);
			sparkline(context, coin, x + 10, y + 62, x + cw - 10, y + 80, now);
			int bx = x + cw - 50;
			if (coin.rugged()) {
				Glass.rounded(context, bx, y + 10, bx + 40, y + 28, 6, 0xFF2C2F38);
				context.drawString(font, "rugged", bx + 20 - font.width("rugged") / 2, y + 15, PF_MUTED, false);
			} else {
				boolean hotRug = mx >= bx && mx < bx + 40 && my >= y + 10 && my < y + 28;
				Glass.rounded(context, bx, y + 10, bx + 40, y + 28, 6, hotRug ? 0xFFFF8A8A : PF_RED);
				context.drawString(font, "rug", bx + 20 - font.width("rug") / 2, y + 15, 0xFF0B0C0F, false);
				hits.add(new Hit(bx, y + 10, 40, 18, () -> rugPull(coin)));
			}
		}
	}

	// ---------------------------------------------------------------- Google Voice

	/** Google Voice on the web: the sections down the side, the list, and the dialpad (or the call) beside it. */
	private void layoutVoice(GuiGraphics context, float mx, float my) {
		int nav = 170, list = 320, h = cy2 - cy1;
		pane(context, cx1, cy1, nav, h, 0, GV_BG, mx, my, (x, y) -> {
			voiceIcon(context, 14, 12, 22);
			scaled(context, "Voice", 44, 16, 1.4f, GV_TEXT);
			int ry = 52;
			String[] glyphs = {"☏", "☺", "✉", "◉"};
			for (int i = 0; i < GV_TABS.length; i++) {
				int which = i;
				ry = navItem(context, glyphs[i], GV_TABS[i], 8, ry, SCREEN_W - 16, gvTab == i, 0xFF3C4A5E, GV_PANEL, gvTab == i ? GV_BLUE : GV_TEXT, x, y, () -> gvTab = which);
			}
			context.drawString(font, "Your number", 14, SCREEN_H - 36, GV_MUTED, false);
			context.drawString(font, GV_NUMBER, 14, SCREEN_H - 24, GV_TEXT, false);
		});
		divider(context, cx1 + nav, 0xFF3C4043);
		pane(context, cx1 + nav + 1, cy1, list, h, 30, GV_BG, mx, my, (x, y) -> drawVoice(context, x, y));
		divider(context, cx1 + nav + 1 + list, 0xFF3C4043);
		int rx = cx1 + nav + 2 + list;
		pane(context, rx, cy1, cx2 - rx, h, 30, 0xFF17181A, mx, my, (x, y) -> {
			if (phone.callState() != PhoneModule.CallState.NONE || phone.callEnded() != null) drawRealCall(context, x, y);
			else if (gvCalling != null) drawVoiceCall(context, x, y);
			else drawVoiceDialpad(context, x, y);
		});
	}

	// ---------------------------------------------------------------- Shopify admin

	private void layoutShopify(GuiGraphics context, float mx, float my) {
		int side = 180, h = cy2 - cy1;
		pane(context, cx1, cy1, side, h, 0, 0xFF1A1A1A, mx, my, (x, y) -> {
			appIcon(context, App.SHOPIFY, 12, 12, 20);
			context.drawString(font, font.plainSubstrByWidth(phone.selfName() + "'s store", SCREEN_W - 50), 40, 18, TEXT, false);
			String[] items = {"Home", "Orders", "Products", "Customers", "Analytics", "Marketing", "Discounts"};
			String[] glyphs = {"⌂", "▤", "◈", "☺", "▥", "✦", "%"};
			int ry = 48;
			for (int i = 0; i < items.length; i++) {
				String label = items[i] + (i == 1 ? "  " + phone.sales().size() : i == 2 ? "  " + phone.listings().size() : "");
				ry = navItem(context, glyphs[i], label, 8, ry, SCREEN_W - 16, i == 0, 0xFF303030, 0xFF262626, TEXT, x, y, null);
			}
			navItem(context, "⚙", "Settings", 8, SCREEN_H - 32, SCREEN_W - 16, false, 0, 0xFF262626, MUTED, x, y, null);
		});
		divider(context, cx1 + side, 0xFF2C2C2E);
		pane(context, cx1 + side + 1, cy1, cx2 - cx1 - side - 1, h, 30, 0xFF101011, mx, my, (x, y) -> drawShopify(context, x, y));
	}

	// ---------------------------------------------------------------- Mail

	private Mailbox.Mail mailOpen;
	private int mailFolder, mailScroll, mailMaxScroll, mailListX;

	/** Mail: the folders down the side, the list of mail, and the one you've opened. */
	private void layoutMail(GuiGraphics context, float mx, float my) {
		int side = 150, list = 250, h = cy2 - cy1;
		List<Mailbox.Mail> all = Mailbox.inbox(phone.selfName());
		List<Mailbox.Mail> shown = new ArrayList<>();
		for (Mailbox.Mail mail : all) if (mailFolder == 0 || mail.starred) shown.add(mail);
		pane(context, cx1, cy1, side, h, 0, 0xFF252528, mx, my, (x, y) -> {
			boolean hot = x >= 10 && x < SCREEN_W - 10 && y >= 10 && y < 32;
			Glass.rounded(context, 10, 10, SCREEN_W - 10, 32, 8, hot ? 0xFF3D9BFF : BLUE);
			drawCentered(context, font, "✎  New Message", SCREEN_W / 2f, 21.5f, 1f, TEXT);
			hits.add(new Hit(10, 10, SCREEN_W - 20, 22, () -> say("Your assistant handles the replies")));
			String[] items = {"Inbox", "Starred", "Sent", "Drafts", "Archive", "Junk"};
			String[] glyphs = {"✉", "★", "➤", "✎", "▤", "⚠"};
			int ry = 44, unread = Mailbox.unread();
			for (int i = 0; i < items.length; i++) {
				int which = i;
				String label = items[i] + (i == 0 && unread > 0 ? "  " + unread : "");
				ry = navItem(context, glyphs[i], label, 8, ry, SCREEN_W - 16, mailFolder == i, 0xFF3A3A40, 0xFF303034, i < 2 ? TEXT : MUTED, x, y,
					i < 2 ? () -> {
						mailFolder = which;
						mailScroll = 0;
					} : null);
			}
		});
		divider(context, cx1 + side, 0xFF000000);
		mailListX = cx1 + side + 1;
		pane(context, mailListX, cy1, list, h, 0, 0xFF1E1E20, mx, my, (x, y) -> drawMailList(context, x, y, shown));
		divider(context, mailListX + list, 0xFF000000);
		int rx = mailListX + list + 1;
		pane(context, rx, cy1, cx2 - rx, h, 0, 0xFF19191B, mx, my, (x, y) -> drawMailReader(context, x, y));
	}

	private void drawMailList(GuiGraphics context, float mx, float my, List<Mailbox.Mail> shown) {
		int row = 56, top = 34;
		mailMaxScroll = Math.max(0, top + shown.size() * row - SCREEN_H);
		mailScroll = Mth.clamp(mailScroll, 0, mailMaxScroll);
		for (int i = 0; i < shown.size(); i++) {
			Mailbox.Mail mail = shown.get(i);
			int y = top + i * row - mailScroll;
			if (y + row < top || y > SCREEN_H) continue;
			boolean open = mail == mailOpen, hot = mx >= 0 && mx < SCREEN_W && my >= Math.max(y, top) && my < y + row;
			if (open || hot) Glass.rounded(context, 6, y + 2, SCREEN_W - 6, y + row - 2, 8, open ? 0xFF0A62D0 : 0xFF2A2A2E);
			if (!mail.read) Glass.rounded(context, 9, y + 10, 15, y + 16, 3, open ? TEXT : BLUE);
			String time = mailTime(mail.time);
			context.drawString(font, time, SCREEN_W - 12 - font.width(time), y + 8, open ? 0xFFDDE8FF : MUTED, false);
			context.drawString(font, font.plainSubstrByWidth(mail.from, SCREEN_W - 40 - font.width(time)), 20, y + 8, TEXT, false);
			context.drawString(font, font.plainSubstrByWidth(mail.subject, SCREEN_W - 32), 20, y + 21, open ? TEXT : 0xFFDADADE, false);
			context.drawString(font, font.plainSubstrByWidth(mail.preview(), SCREEN_W - 32), 20, y + 34, open ? 0xFFC7D9F5 : FAINT, false);
			if (mail.starred) context.drawString(font, "★", SCREEN_W - 20, y + 34, 0xFFFFCC00, false);
			if (!open) context.fill(20, y + row - 1, SCREEN_W - 8, y + row, 0xFF2C2C2E);
			hits.add(new Hit(0, Math.max(y, top), SCREEN_W, y + row - Math.max(y, top), () -> {
				mailOpen = mail;
				mail.read = true;
			}));
		}
		// The folder's name over the list
		context.fill(0, 0, SCREEN_W, top, 0xFF1E1E20);
		scaled(context, mailFolder == 0 ? "Inbox" : "Starred", 12, 9, 1.4f, TEXT);
		String count = shown.size() + " messages";
		context.drawString(font, count, SCREEN_W - 12 - font.width(count), 13, MUTED, false);
		if (shown.isEmpty()) drawCentered(context, font, "No Mail", SCREEN_W / 2f, SCREEN_H / 2f, 1f, MUTED);
	}

	private void drawMailReader(GuiGraphics context, float mx, float my) {
		Mailbox.Mail mail = mailOpen;
		if (mail == null || !Mailbox.inbox(phone.selfName()).contains(mail)) {
			mailOpen = null;
			drawCentered(context, font, "No Message Selected", SCREEN_W / 2f, SCREEN_H / 2f, 1.2f, FAINT);
			return;
		}
		// What you can do with it, along the top
		String[] actions = {"↩ Reply", "➦ Forward", mail.starred ? "★ Starred" : "☆ Star", "▤ Archive"};
		Runnable[] does = {
			() -> say("Replied to " + mail.from),
			() -> say("Forwarded to your assistant"),
			() -> mail.starred = !mail.starred,
			() -> {
				Mailbox.archive(mail);
				mailOpen = null;
				say("Archived");
			}};
		int bx = 12;
		for (int i = 0; i < actions.length; i++) {
			int w = font.width(actions[i]) + 14;
			boolean hot = mx >= bx && mx < bx + w && my >= 8 && my < 26;
			Glass.rounded(context, bx, 8, bx + w, 26, 7, hot ? 0xFF3A3A40 : 0xFF2A2A2E);
			context.drawString(font, actions[i], bx + 7, 13, i == 2 && mail.starred ? 0xFFFFCC00 : TEXT, false);
			hits.add(new Hit(bx, 8, w, 18, does[i]));
			bx += w + 6;
		}
		context.fill(0, 34, SCREEN_W, 35, 0xFF2C2C2E);
		// Who it's from, and when
		int y = 46;
		Glass.rounded(context, 14, y, 46, y + 32, 16, mail.color);
		drawCentered(context, font, mail.from.substring(0, 1), 30, y + 16.5f, 1.6f, TEXT);
		context.drawString(font, mail.from, 56, y + 3, TEXT, false);
		String when = new SimpleDateFormat("MMM d, yyyy 'at' h:mm a", Locale.US).format(new Date(mail.time));
		context.drawString(font, when, SCREEN_W - 14 - font.width(when), y + 3, MUTED, false);
		// The address beside the name, cut short before the date
		int ax = 56 + font.width(mail.from) + 6;
		context.drawString(font, font.plainSubstrByWidth("<" + mail.address + ">", Math.max(0, SCREEN_W - 26 - font.width(when) - ax)), ax, y + 3, MUTED, false);
		context.drawString(font, "To: " + phone.selfName(), 56, y + 17, MUTED, false);
		y += 44;
		// The subject, wrapped, then the letter
		for (var line : font.split(net.minecraft.network.chat.Component.literal(mail.subject), (int) ((SCREEN_W - 28) / 1.35f))) {
			context.pose().pushMatrix();
			context.pose().translate(14, y);
			context.pose().scale(1.35f, 1.35f);
			context.drawString(font, line, 0, 0, TEXT, false);
			context.pose().popMatrix();
			y += 14;
		}
		y += 10;
		for (String paragraph : mail.body.split("\n", -1)) {
			if (paragraph.isEmpty()) {
				y += 6;
				continue;
			}
			for (var line : font.split(net.minecraft.network.chat.Component.literal(paragraph), SCREEN_W - 28)) {
				context.drawString(font, line, 14, y, 0xFFE2E2E6, false);
				y += 11;
			}
		}
	}

	/** When a mail came, the way an inbox says it: the time today, the day this week, else the date. */
	private static String mailTime(long time) {
		long age = System.currentTimeMillis() - time;
		Date date = new Date(time);
		if (age < 60_000) return "Now";
		if (new SimpleDateFormat("yyyyMMdd", Locale.US).format(date).equals(new SimpleDateFormat("yyyyMMdd", Locale.US).format(new Date()))) return new SimpleDateFormat("h:mm a", Locale.US).format(date);
		if (age < 6 * 86_400_000L) return new SimpleDateFormat("EEEE", Locale.US).format(date);
		return new SimpleDateFormat("M/d/yy", Locale.US).format(date);
	}

	// ---------------------------------------------------------------- Calendar

	private java.time.LocalDate calDay;
	private java.time.YearMonth calMonth;

	/** Calendar: the month down the side to pick a day, and that day's plans on a timeline. */
	private void layoutCalendar(GuiGraphics context, float mx, float my) {
		if (calDay == null) {
			calDay = Mailbox.today();
			calMonth = java.time.YearMonth.from(calDay);
		}
		int side = 230, h = cy2 - cy1;
		pane(context, cx1, cy1, side, h, 0, 0xFF252528, mx, my, (x, y) -> drawMonth(context, x, y));
		divider(context, cx1 + side, 0xFF000000);
		pane(context, cx1 + side + 1, cy1, cx2 - cx1 - side - 1, h, 0, 0xFF1E1E20, mx, my, (x, y) -> drawDay(context, x, y));
	}

	private void drawMonth(GuiGraphics context, float mx, float my) {
		java.time.LocalDate today = Mailbox.today();
		String title = calMonth.getMonth().getDisplayName(java.time.format.TextStyle.FULL, Locale.US) + " " + calMonth.getYear();
		scaled(context, title, 12, 12, 1.3f, TEXT);
		String[] arrows = {"‹", "›"};
		for (int i = 0; i < 2; i++) {
			int ax = SCREEN_W - 44 + i * 20;
			boolean hot = mx >= ax && mx < ax + 16 && my >= 9 && my < 25;
			Glass.rounded(context, ax, 9, ax + 16, 25, 5, hot ? 0xFF3A3A40 : 0xFF2E2E32);
			drawCentered(context, font, arrows[i], ax + 8, 17.5f, 1f, TEXT);
			int step = i == 0 ? -1 : 1;
			hits.add(new Hit(ax, 9, 16, 16, () -> calMonth = calMonth.plusMonths(step)));
		}
		int cell = (SCREEN_W - 20) / 7, gx = 10, gy = 44;
		String[] days = {"S", "M", "T", "W", "T", "F", "S"};
		for (int i = 0; i < 7; i++) drawCentered(context, font, days[i], gx + i * cell + cell / 2f, gy, 0.9f, MUTED);
		java.time.LocalDate first = calMonth.atDay(1);
		int lead = first.getDayOfWeek().getValue() % 7;
		for (int d = 1; d <= calMonth.lengthOfMonth(); d++) {
			int index = lead + d - 1, col = index % 7, rowY = gy + 14 + (index / 7) * (cell - 2);
			int cxm = gx + col * cell + cell / 2;
			java.time.LocalDate date = calMonth.atDay(d);
			boolean isToday = date.equals(today), picked = date.equals(calDay);
			boolean hot = mx >= cxm - cell / 2 && mx < cxm + cell / 2 && my >= rowY && my < rowY + cell - 4;
			int r = Math.min(11, cell / 2 - 1);
			if (isToday) Glass.rounded(context, cxm - r, rowY, cxm + r, rowY + r * 2, r, 0xFFFF3B30);
			else if (picked) Glass.rounded(context, cxm - r, rowY, cxm + r, rowY + r * 2, r, 0xFF4A4A50);
			else if (hot) Glass.rounded(context, cxm - r, rowY, cxm + r, rowY + r * 2, r, 0xFF333338);
			drawCentered(context, font, Integer.toString(d), cxm, rowY + r + 0.5f, 1f, isToday || picked ? TEXT : col == 0 || col == 6 ? MUTED : 0xFFE2E2E6);
			hits.add(new Hit(cxm - cell / 2, rowY, cell, cell - 4, () -> calDay = date));
		}
		// Up next today, under the month
		int y = gy + 14 + 6 * (cell - 2) + 10;
		context.fill(10, y, SCREEN_W - 10, y + 1, 0xFF38383C);
		y += 10;
		context.drawString(font, "Up next", 12, y, MUTED, false);
		y += 14;
		java.time.LocalTime now = java.time.LocalTime.now();
		int minutes = now.getHour() * 60 + now.getMinute();
		Mailbox.Event next = null;
		for (Mailbox.Event e : Mailbox.day(today)) {
			if (e.startMinutes() + e.lengthMinutes() > minutes) {
				next = e;
				break;
			}
		}
		if (next == null) context.drawString(font, "Nothing else today", 12, y, 0xFFE2E2E6, false);
		else {
			Glass.rounded(context, 10, y - 4, SCREEN_W - 10, y + 34, 8, 0xFF2E2E32);
			context.fill(10, y - 4, 13, y + 34, next.color());
			context.drawString(font, font.plainSubstrByWidth(next.title(), SCREEN_W - 34), 20, y + 2, TEXT, false);
			context.drawString(font, font.plainSubstrByWidth(next.when() + "  ·  " + next.where(), SCREEN_W - 34), 20, y + 17, MUTED, false);
		}
	}

	private void drawDay(GuiGraphics context, float mx, float my) {
		java.time.LocalDate today = Mailbox.today();
		String weekday = calDay.getDayOfWeek().getDisplayName(java.time.format.TextStyle.FULL, Locale.US);
		scaled(context, weekday, 16, 12, 1.6f, calDay.equals(today) ? 0xFFFF453A : TEXT);
		String date = calDay.format(java.time.format.DateTimeFormatter.ofPattern("MMMM d, yyyy", Locale.US));
		context.drawString(font, date, 16, 34, MUTED, false);
		boolean hot = mx >= SCREEN_W - 70 && mx < SCREEN_W - 14 && my >= 12 && my < 30;
		Glass.rounded(context, SCREEN_W - 70, 12, SCREEN_W - 14, 30, 7, hot ? 0xFF3A3A40 : 0xFF2E2E32);
		drawCentered(context, font, "Today", SCREEN_W - 42, 21.5f, 1f, TEXT);
		hits.add(new Hit(SCREEN_W - 70, 12, 56, 18, () -> {
			calDay = today;
			calMonth = java.time.YearMonth.from(today);
		}));
		// The hours from 7 AM to midnight, the day's plans laid on them
		int first = 7, last = 24, top = 52, left = 54;
		float hour = (SCREEN_H - top - 8) / (float) (last - first);
		for (int h = first; h <= last; h++) {
			int y = top + Math.round((h - first) * hour);
			String label = h == 24 ? "12 AM" : (h % 12 == 0 ? 12 : h % 12) + (h < 12 ? " AM" : " PM");
			context.drawString(font, label, left - 8 - font.width(label), y - 4, FAINT, false);
			context.fill(left, y, SCREEN_W - 12, y + 1, 0xFF2C2C2E);
		}
		for (Mailbox.Event e : Mailbox.day(calDay)) {
			float from = Math.max(first, e.startMinutes() / 60f), to = Math.min(last, (e.startMinutes() + e.lengthMinutes()) / 60f);
			if (to <= from) continue;
			int y1 = top + Math.round((from - first) * hour) + 1, y2 = top + Math.round((to - first) * hour) - 1;
			Glass.rounded(context, left + 4, y1, SCREEN_W - 16, y2, 5, dev.femboyware.util.FxRender.mix(0xFF1E1E20, e.color(), 0.45f));
			context.fill(left + 4, y1, left + 7, y2, e.color());
			context.drawString(font, font.plainSubstrByWidth(e.title(), SCREEN_W - left - 40), left + 12, y1 + 3, TEXT, false);
			if (y2 - y1 > 24) context.drawString(font, font.plainSubstrByWidth(e.when() + "  ·  " + e.where(), SCREEN_W - left - 40), left + 12, y1 + 15, 0xFFD8D8DE, false);
		}
		// Now, as a red line across today
		if (calDay.equals(today)) {
			java.time.LocalTime now = java.time.LocalTime.now();
			float at = now.getHour() + now.getMinute() / 60f;
			if (at >= first && at <= last) {
				int y = top + Math.round((at - first) * hour);
				context.fill(left, y, SCREEN_W - 12, y + 2, 0xFFFF3B30);
				Glass.rounded(context, left - 4, y - 3, left + 3, y + 4, 3, 0xFFFF3B30);
			}
		}
	}

	// ---------------------------------------------------------------- App Store

	private void layoutStore(GuiGraphics context, float mx, float my) {
		int side = 190, h = cy2 - cy1;
		pane(context, cx1, cy1, side, h, 0, 0xFF1E1E20, mx, my, (x, y) -> {
			Glass.rounded(context, 10, 10, SCREEN_W - 10, 30, 7, 0xFF2C2C2E);
			context.drawString(font, "⌕  Search", 18, 16, AS_MUTED, false);
			String[] items = {"Discover", "Apps", "Arcade", "Create", "Work", "Play", "Develop", "Categories", "Updates"};
			String[] glyphs = {"★", "▦", "◕", "✎", "✈", "▶", "⌘", "☷", "↓"};
			int ry = 42;
			for (int i = 0; i < items.length; i++) {
				int which = i;
				Runnable action = i < 2 ? () -> {
					asTab = which;
					asDetail = null;
					asScroll = 0;
				} : null;
				ry = navItem(context, glyphs[i], items[i], 8, ry, SCREEN_W - 16, i == asTab, AS_BLUE, 0xFF2C2C2E, i < 2 ? TEXT : AS_MUTED, x, y, action);
			}
			String me = phone.selfName();
			avatar(context, me, 12, SCREEN_H - 32, 20);
			context.drawString(font, font.plainSubstrByWidth(me, SCREEN_W - 48), 38, SCREEN_H - 26, TEXT, false);
		});
		divider(context, cx1 + side, 0xFF000000);
		pane(context, cx1 + side + 1, cy1, cx2 - cx1 - side - 1, h, 30, 0xFF000000, mx, my, (x, y) -> drawStore(context, x, y));
	}

	// ---------------------------------------------------------------- input

	@Override
	void openApp(App a) {
		if (a == App.ROBLOX) {
			say("Roblox is on your phone");
			return;
		}
		if (a != app) appOpened = System.currentTimeMillis();
		super.openApp(a);
	}

	@Override
	public boolean mouseClicked(MouseButtonEvent click, boolean doubled) {
		double[] at = display(click.x(), click.y());
		double x = at[0], y = at[1];
		clickX = x;
		clickY = y;
		clickButton = click.button();
		clickDoubled = doubled;
		if (click.button() != GLFW.GLFW_MOUSE_BUTTON_LEFT) {
			// Right and middle clicks only mean something on Brave's page
			if (mirrorHit != null && hits.contains(mirrorHit) && mirrorHit.contains(x, y)) {
				for (int i = hits.size() - 1; i >= 0 && hits.get(i) != mirrorHit; i--) if (hits.get(i).w() > 0 && hits.get(i).contains(x, y)) return true;
				pressMirror();
				return true;
			}
			return false;
		}
		if (addressFocused) addressFocused = false;
		// At the placed laptop, clicking anywhere off its screen gets you up
		if (inWorld && (x < 0 || y < 0 || x >= DW || y >= DH)) {
			onClose();
			return true;
		}
		for (int i = hits.size() - 1; i >= 0; i--) {
			Hit hit = hits.get(i);
			if (hit.w() > 0 && hit.contains(x, y)) {
				// A click for anything on the screen; putting the laptop away is silent
				if ((inWorld || i >= 2) && hit != mirrorHit) LarpSounds.play(LarpSounds.PHONE_TAP, 0.75f, 0.35f);
				hit.action().run();
				return true;
			}
		}
		return true;
	}

	@Override
	public boolean mouseReleased(MouseButtonEvent click) {
		if (mirrorHeld >= 0) {
			double[] at = display(click.x(), click.y());
			double u = mirW > 0 ? Mth.clamp((at[0] - mirX) / mirW, 0, 1) : 0, v = mirH > 0 ? Mth.clamp((at[1] - mirY) / mirH, 0, 1) : 0;
			BrowserMirror.mouse("mouseReleased", u, v, button(mirrorHeld), 0, clickDoubled ? 2 : 1);
			mirrorHeld = -1;
		}
		return super.mouseReleased(click);
	}

	@Override
	public boolean charTyped(net.minecraft.client.input.CharacterEvent input) {
		if (app != null && mirrored(app)) {
			if (!input.isAllowedChatCharacter()) return true;
			if (addressFocused) {
				if (address.length() < 2000) address += input.codepointAsString();
			} else if (mirrorShown) BrowserMirror.type(input.codepointAsString());
			return true;
		}
		return super.charTyped(input);
	}

	@Override
	public boolean mouseScrolled(double mouseX, double mouseY, double horizontal, double vertical) {
		if (app != null && mirrored(app) && mirrorShown) {
			double[] at = display(mouseX, mouseY);
			if (at[0] >= mirX && at[0] < mirX + mirW && at[1] >= mirY && at[1] < mirY + mirH) {
				BrowserMirror.wheel((at[0] - mirX) / mirW, (at[1] - mirY) / mirH, vertical);
				return true;
			}
		}
		if (app == App.MAIL) {
			// The list of mail scrolls
			double x = display(mouseX, mouseY)[0];
			if (x >= mailListX && x < mailListX + 250) mailScroll = Mth.clamp(mailScroll - (int) (vertical * 24), 0, mailMaxScroll);
			return true;
		}
		if (app == App.SPOTIFY) {
			// Each column scrolls on its own; over Now Playing it's the volume
			double x = display(mouseX, mouseY)[0];
			int step = (int) (vertical * 24);
			if (x < spSplit1) spScroll = Mth.clamp(spScroll - step, 0, spMaxScroll);
			else if (x < spSplit2) spListScroll = Mth.clamp(spListScroll - step, 0, spListMaxScroll);
			else {
				float volume = Spotify.volume();
				if (volume >= 0) Spotify.setVolume(volume + (float) Math.signum(vertical) * 0.05f);
			}
			return true;
		}
		return super.mouseScrolled(mouseX, mouseY, horizontal, vertical);
	}

	@Override
	public boolean keyPressed(KeyEvent input) {
		// Escape backs out one step at a time, then closes the window, then the laptop
		if (app != null && mirrored(app)) {
			if (input.key() == GLFW.GLFW_KEY_ESCAPE && addressFocused) {
				addressFocused = false;
				return true;
			}
			if (addressFocused ? addressKey(input) : mirrorShown && mirrorKey(input)) return true;
			if (input.key() != GLFW.GLFW_KEY_ESCAPE) return true;
		}
		if (input.key() == GLFW.GLFW_KEY_ESCAPE && app != null) {
			if (cbSheet >= 0) cbSheet = -1;
			else if (wiring) wiring = false;
			else if (xFocused) xFocused = false;
			else if (tvUrlFocused) tvUrlFocused = false;
			else if (priceFocused) priceFocused = false;
			else if (searchFocused) {
				searchFocused = false;
				search = "";
			} else if (thread != null) thread = null;
			else if (app == App.STORE && asDetail != null) asDetail = null;
			else if (app == App.SPOTIFY && spList != null) spList = null;
			else if (app == App.VOICE && gvCalling != null) gvCalling = null;
			else if (app == App.MAIL && mailOpen != null) mailOpen = null;
			else home();
			return true;
		}
		return super.keyPressed(input);
	}
}
