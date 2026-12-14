package dev.femboyware.module.hud;

import dev.femboyware.FemboyWare;
import dev.femboyware.gui.Glass;
import dev.femboyware.gui.Theme;
import dev.femboyware.module.Module;
import dev.femboyware.module.client.ClickGuiModule;
import dev.femboyware.setting.BoolSetting;
import dev.femboyware.setting.EnumSetting;
import dev.femboyware.setting.NumberSetting;
import dev.femboyware.util.ChatUtil;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.util.Mth;

/**
 * Pop-ups for modules turning on or off, and the client's alerts (staff joining, a stash found,
 * "no ender pearl in your hotbar" and the like), as glass toasts that slide in and fade away, or
 * sent to chat if you'd rather. With this off, alerts just go to chat. What a dot-command says back
 * always stays in chat. Phone and Ledger notifications are the separate Notifications module.
 */
public class ModuleNotificationsModule extends HudElement {
	public enum Where { TOASTS, CHAT, BOTH, HIDDEN }

	public enum Style { GLASS_CARDS, CLASSIC }

	private static final int WIDTH = 120;
	private static final int MAX_WIDTH = 230;
	private static final int HEIGHT = 18;
	private static final int GAP = 3;
	/** Sliding in and out takes this long, at each end of its time on screen. */
	private static final long SLIDE = 200;

	private enum Kind { ON, OFF, ALERT }

	private record Toast(String title, String text, Kind kind, long shownAt, String icon) {}

	private final EnumSetting<Style> style = add(new EnumSetting<>("Style", "Glass Cards: frosted cards with the module's icon and a switch, like the menu. Classic: the small strips", Style.GLASS_CARDS));
	private final BoolSetting toggles = add(new BoolSetting("Module Toggles", "A pop-up when a module turns on or off", true));
	private final EnumSetting<Where> alerts = add(new EnumSetting<>("Alerts", "Where the client's alerts go (staff joining, things found, warnings)", Where.TOASTS));
	private final NumberSetting duration = add(new NumberSetting("Duration", "Seconds each notification stays", 2.5, 1, 10, 0.5));
	private final NumberSetting alertDuration = add(new NumberSetting("Alert Duration", "Seconds an alert stays (they've more to read)", 5, 1, 15, 0.5))
		.visibleWhen(() -> alerts.get() == Where.TOASTS || alerts.get() == Where.BOTH);
	private final NumberSetting maxShown = add(new NumberSetting("Max Shown", "How many stack up at once", 6, 1, 12, 1));

	private final List<Toast> toasts = new ArrayList<>();

	public ModuleNotificationsModule() {
		super("Module Notifications", "Pop-ups when modules turn on or off, and the client's alerts", 99, 80);
		setEnabled(true);
	}

	/** Called whenever any module is switched on or off. */
	/** While set, toggles aren't announced: a theme switching the modules it uses on and off. */
	public static boolean quiet;

	public static void onToggle(Module module) {
		if (quiet) return;
		ModuleNotificationsModule self = FemboyWare.getModules().get(ModuleNotificationsModule.class);
		if (self == null || !self.isEnabled() || !self.toggles.get() || module instanceof ClickGuiModule || module == self) return;
		// Toggling the same module again replaces its notification instead of stacking up
		self.toasts.removeIf(toast -> toast.kind != Kind.ALERT && toast.title.equals(module.getName()));
		self.push(new Toast(module.getName(), "", module.isEnabled() ? Kind.ON : Kind.OFF, System.currentTimeMillis(),
			dev.femboyware.gui.StarGuiScreen.moduleIcon(module)));
	}

	/**
	 * One of the client's alerts, from {@link ChatUtil#info}. True if it's been dealt with here
	 * (shown, or swallowed because this module's off); false means put it in chat.
	 */
	public static boolean alert(String message) {
		var modules = FemboyWare.getModules();
		ModuleNotificationsModule self = modules == null ? null : modules.get(ModuleNotificationsModule.class);
		if (self == null) return false;
		// Off: no toasts, the alert goes to chat like normal
		if (!self.isEnabled()) return false;
		Where where = self.alerts.get();
		if (where == Where.CHAT) return false;
		if (where == Where.HIDDEN) return true;
		// "Phase: no ender pearl" reads as a title and a line
		String title = dev.femboyware.module.theme.BrandingModule.name(), text = message;
		int colon = message.indexOf(": ");
		if (colon > 0 && colon <= 22 && !message.substring(0, colon).contains(" at ")) {
			title = message.substring(0, colon);
			text = message.substring(colon + 2);
		}
		Toast toast = new Toast(title, text, Kind.ALERT, System.currentTimeMillis(), "sparkle");
		var mc = net.minecraft.client.Minecraft.getInstance();
		if (mc.isSameThread()) self.push(toast);
		else mc.execute(() -> self.push(toast));
		if (where == Where.BOTH) return false;
		return true;
	}

	private void push(Toast toast) {
		// The same alert again just refreshes it
		toasts.removeIf(t -> t.kind == Kind.ALERT && t.title.equals(toast.title) && t.text.equals(toast.text));
		toasts.add(toast);
		while (toasts.size() > maxShown.getInt()) toasts.removeFirst();
	}

	@Override
	public int width(boolean editing) {
		return style.get() == Style.GLASS_CARDS ? CARD_W : WIDTH;
	}

	@Override
	public int height(boolean editing) {
		return style.get() == Style.GLASS_CARDS ? CARD_H : HEIGHT;
	}

	private long life(Toast toast) {
		return (long) ((toast.kind == Kind.ALERT ? alertDuration.get() : duration.get()) * 1000);
	}

	/** The alert's text broken over at most two lines that fit {@code width}. */
	private List<String> lines(String text, int width) {
		List<String> lines = new ArrayList<>();
		StringBuilder line = new StringBuilder();
		for (String word : text.split(" ")) {
			String next = line.isEmpty() ? word : line + " " + word;
			if (mc.font.width(next) > width && !line.isEmpty()) {
				lines.add(line.toString());
				line = new StringBuilder(word);
			} else line = new StringBuilder(next);
		}
		if (!line.isEmpty()) lines.add(line.toString());
		if (lines.size() > 2) {
			String second = lines.get(1) + " " + String.join(" ", lines.subList(2, lines.size()));
			while (mc.font.width(second + "...") > width && second.length() > 1) second = second.substring(0, second.length() - 1);
			lines = new ArrayList<>(List.of(lines.get(0), second.stripTrailing() + "..."));
		}
		return lines;
	}

	@Override
	protected void draw(GuiGraphics context, int left, int top, boolean editing) {
		long now = System.currentTimeMillis();
		toasts.removeIf(toast -> now - toast.shownAt > life(toast));
		if (style.get() == Style.GLASS_CARDS) {
			drawCards(context, left, top, editing, now);
			return;
		}
		List<Toast> shown = toasts.isEmpty() && editing ? List.of(new Toast("Module Notifications", "", Kind.ON, now - SLIDE, "hud")) : toasts;
		int offset = 0;
		for (int i = 0; i < shown.size(); i++) {
			Toast toast = shown.get(shown.size() - 1 - i);
			long age = now - toast.shownAt, life = life(toast);
			boolean alert = toast.kind == Kind.ALERT;

			// Alerts grow to fit what they say, up to two lines
			List<String> lines = alert ? lines(toast.text, MAX_WIDTH - 24) : List.of();
			int w = WIDTH, h = HEIGHT;
			if (alert) {
				int textWidth = mc.font.width(toast.title);
				for (String line : lines) textWidth = Math.max(textWidth, mc.font.width(line));
				w = Mth.clamp(textWidth + 24, WIDTH, MAX_WIDTH);
				h = 14 + lines.size() * 10;
			}

			// Slides in from the nearest side of the screen, and back out at the end
			float in = Mth.clamp(age / (float) SLIDE, 0, 1);
			float out = Mth.clamp((life - age) / (float) SLIDE, 0, 1);
			float shown01 = Math.min(in, out);
			float eased = shown01 * shown01 * (3 - 2 * shown01);
			int slide = Math.round((1 - eased) * (w + 10) * (onRight() ? 1 : -1));
			int y = onBottom() ? top + HEIGHT - offset - h : top + offset;
			int x = (onRight() ? left + WIDTH - w : left) + slide;
			offset += h + GAP;

			Glass.draw(context, x, y, x + w, y + h, 5, backgroundColor(Theme.panel()), true);
			int muted = usesCustomColors() ? mutedColor() : Theme.offDot();
			if (alert) {
				// The accent bar down the side, the title, then what it says
				Glass.rounded(context, x + 5, y + 5, x + 7, y + h - 5, 1, accentColor());
				context.drawString(mc.font, toast.title, x + 13, y + 4, accentColor());
				for (int l = 0; l < lines.size(); l++) context.drawString(mc.font, lines.get(l), x + 13, y + 14 + l * 10, textColor());
				// How long it's got left, as a thin line along the bottom
				float left01 = 1 - Mth.clamp(age / (float) life, 0, 1);
				context.fill(x + 5, y + h - 2, x + 5 + Math.round((w - 10) * left01), y + h - 1, accentColor() & 0x80FFFFFF);
			} else {
				// A coloured dot: the accent when switched on, grey when off
				boolean on = toast.kind == Kind.ON;
				Glass.rounded(context, x + 6, y + 6, x + 12, y + 12, 3, on ? accentColor() : muted);
				context.drawString(mc.font, toast.title, x + 17, y + 5, textColor());
				String state = on ? "on" : "off";
				context.drawString(mc.font, state, x + w - 6 - mc.font.width(state), y + 5, on ? accentColor() : mutedColor());
			}
		}
	}

	// ---------------------------------------------------------------- glass cards

	private static final int CARD_W = 150, CARD_H = 30, CARD_MAX_W = 240;

	/** Frosted cards like the menu's: the module's icon in a tile, its name, Enabled or Disabled, and a switch. */
	private void drawCards(GuiGraphics context, int left, int top, boolean editing, long now) {
		List<Toast> shown = toasts.isEmpty() && editing ? List.of(new Toast("Module Notifications", "", Kind.ON, now - SLIDE, "hud")) : toasts;
		int accent = accentColor() | 0xFF000000;
		int text = textColor();
		int muted = usesCustomColors() ? mutedColor() : dev.femboyware.gui.HudKit.MUTED;
		int offset = 0;
		for (int i = 0; i < shown.size(); i++) {
			Toast toast = shown.get(shown.size() - 1 - i);
			long age = now - toast.shownAt, life = life(toast);
			boolean alert = toast.kind == Kind.ALERT;
			List<String> lines = alert ? cardLines(toast.text, CARD_MAX_W - 44) : List.of();
			int w = CARD_W, h = CARD_H;
			if (alert) {
				float textWidth = dev.femboyware.gui.HudKit.width(toast.title, 0.7f, true);
				for (String line : lines) textWidth = Math.max(textWidth, dev.femboyware.gui.HudKit.width(line, 0.6f, false));
				w = Mth.clamp(Math.round(textWidth) + 46, CARD_W, CARD_MAX_W);
				h = Math.max(CARD_H, 17 + lines.size() * 9 + 5);
			}

			// Slides in from the nearest side with a little overshoot, fades as it goes
			float in = Mth.clamp(age / (float) (SLIDE * 1.6f), 0, 1);
			float out = Mth.clamp((life - age) / (float) SLIDE, 0, 1);
			float back = 1.7f;
			float easedIn = 1 + (back + 1) * (float) Math.pow(in - 1, 3) + back * (float) Math.pow(in - 1, 2);
			float eased = Math.min(easedIn, out * out * (3 - 2 * out));
			float slide = (1 - eased) * (w + 12) * (onRight() ? 1 : -1);
			int y = onBottom() ? top + CARD_H - offset - h : top + offset;
			float x = (onRight() ? left + CARD_W - w : left) + slide;
			offset += h + GAP + 1;
			float alpha = Mth.clamp(Math.min(in * 2, out), 0, 1);
			dev.femboyware.gui.StarDraw.alpha = alpha;

			context.pose().pushMatrix();
			context.pose().translate(x - Math.round(x), 0);
			int cx = Math.round(x);
			dev.femboyware.gui.HudKit.card(context, cx, y, cx + w, y + h, 8);
			// Icon tile: the accent when on (or for alerts), faint glass when off
			boolean lit = toast.kind != Kind.OFF;
			float tx = cx + 6, ty = y + (alert ? 6 : (h - 19) / 2f);
			if (lit) {
				dev.femboyware.gui.StarDraw.gradient(context, tx, ty, tx + 19, ty + 19, 5.5f, accent, dev.femboyware.gui.StarDraw.lerp(accent, 0xFFFFFFFF, 0.25f));
			} else {
				dev.femboyware.gui.StarDraw.rect(context, tx, ty, tx + 19, ty + 19, 5.5f, 0x1AFFFFFF);
			}
			int iconColor = lit ? onColor(accent) : muted;
			dev.femboyware.gui.HudKit.icon(context, toast.icon, tx + 9.5f, ty + 9.5f, 10, fade(iconColor, alpha));
			if (alert) {
				dev.femboyware.gui.HudKit.text(context, dev.femboyware.gui.HudKit.fit(toast.title, w - 36, 0.7f, true), cx + 32, y + 6, 0.7f, fade(accent, alpha), true);
				for (int l = 0; l < lines.size(); l++) dev.femboyware.gui.HudKit.text(context, lines.get(l), cx + 32, y + 16 + l * 9, 0.6f, fade(text, alpha), false);
				// Time left, along the bottom
				float left01 = 1 - Mth.clamp(age / (float) life, 0, 1);
				dev.femboyware.gui.StarDraw.rect(context, cx + 8, y + h - 3, cx + 8 + (w - 16) * left01, y + h - 2, 0.5f, (accent & 0xFFFFFF) | 0x90000000);
			} else {
				boolean on = toast.kind == Kind.ON;
				dev.femboyware.gui.HudKit.text(context, dev.femboyware.gui.HudKit.fit(toast.title, w - 64, 0.7f, true), cx + 32, y + 7, 0.7f, fade(text, alpha), true);
				dev.femboyware.gui.HudKit.text(context, on ? "Enabled" : "Disabled", cx + 32, y + 17, 0.58f, fade(on ? accent : muted, alpha), false);
				// The switch, flicking over as the card comes in
				float flick = Mth.clamp((age - SLIDE * 0.6f) / 180f, 0, 1);
				float k = on ? flick : 1 - flick;
				float sx = cx + w - 26, sy = y + h / 2f - 5;
				dev.femboyware.gui.StarDraw.rect(context, sx, sy, sx + 18, sy + 10, 5, dev.femboyware.gui.StarDraw.lerp(0x40FFFFFF, accent, k));
				dev.femboyware.gui.StarDraw.circle(context, sx + 5 + 8 * k, sy + 5, 3.6f, 0xFFFFFFFF);
			}
			context.pose().popMatrix();
			dev.femboyware.gui.StarDraw.alpha = 1;
		}
	}

	/** White, or dark slate on a very light accent so the icon still shows. */
	private static int onColor(int accent) {
		float lum = (0.299f * ((accent >> 16) & 255) + 0.587f * ((accent >> 8) & 255) + 0.114f * (accent & 255)) / 255f;
		return lum > 0.72f ? 0xFF2B3240 : 0xFFFFFFFF;
	}

	private static int fade(int color, float alpha) {
		return (Math.round((color >>> 24) * alpha) << 24) | (color & 0xFFFFFF);
	}

	/** The alert's text in Inter, over at most two lines that fit {@code width}. */
	private static List<String> cardLines(String text, int width) {
		List<String> lines = new ArrayList<>();
		StringBuilder line = new StringBuilder();
		for (String word : text.split(" ")) {
			String next = line.isEmpty() ? word : line + " " + word;
			if (dev.femboyware.gui.HudKit.width(next, 0.6f, false) > width && !line.isEmpty()) {
				lines.add(line.toString());
				line = new StringBuilder(word);
			} else line = new StringBuilder(next);
		}
		if (!line.isEmpty()) lines.add(line.toString());
		if (lines.size() > 2) {
			String second = String.join(" ", lines.subList(1, lines.size()));
			lines = new ArrayList<>(List.of(lines.get(0), dev.femboyware.gui.HudKit.fit(second, width, 0.6f, false)));
		}
		return lines;
	}
}
