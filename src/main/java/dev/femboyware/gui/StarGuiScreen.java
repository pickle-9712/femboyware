package dev.femboyware.gui;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.blaze3d.platform.InputConstants;
import dev.femboyware.FemboyWare;
import dev.femboyware.manager.ConfigManager;
import dev.femboyware.manager.ConfigMarket;
import dev.femboyware.module.Category;
import dev.femboyware.module.Module;
import dev.femboyware.module.client.ClickGuiModule;
import dev.femboyware.module.client.ConfigsModule;
import dev.femboyware.module.client.LarpOnlyModule;
import dev.femboyware.module.client.MarketplaceModule;
import dev.femboyware.module.hud.HudElement;
import dev.femboyware.module.hud.LyricFont;
import dev.femboyware.setting.BoolSetting;
import dev.femboyware.setting.ButtonSetting;
import dev.femboyware.setting.Choice;
import dev.femboyware.setting.ColorSetting;
import dev.femboyware.setting.KeySetting;
import dev.femboyware.setting.NumberSetting;
import dev.femboyware.setting.Setting;
import dev.femboyware.setting.StringSetting;
import dev.femboyware.util.ChatUtil;
import dev.femboyware.util.FilePicker;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.CharacterEvent;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import org.lwjgl.glfw.GLFW;

/**
 * The Starlight menu: full screen over a dark, starry sky. A row of round section buttons along the
 * top (the open one stretches into a pill with its name), the section's title, and its modules as
 * cards four to a row, each with its icon and a switch. Right click a card for its settings in a
 * window over the page. Configs has your library and Discover (what other femboyware users posted).
 * Everything is laid out again each frame; clicks are checked against what was drawn last frame.
 */
public class StarGuiScreen extends Screen {
	private static final long STARTED = System.currentTimeMillis();
	private static final Identifier NEBULA = Identifier.fromNamespaceAndPath("femboyware", "textures/gui/nebula.png");
	private static final Map<String, Identifier> ICONS = new HashMap<>();

	private static final float MARGIN = 30, CARD_H = 54, GAP = 8, TOP = 82;
	// The menu's colours, refreshed from the Colors theme every frame (these are the femboyware theme's)
	private static int TEXT = 0xFFF4F2F8, MUTED = 0xFF9C97AA, FAINT = 0xFF6E6980;
	private static int CARD = 0x9C15111D, CARD_HOVER = 0xB81D1828, BORDER = 0x1EFFFFFF, BORDER_HOVER = 0x34FFFFFF;
	private static int CONTROL = 0x1AFFFFFF, CONTROL_HOVER = 0x2CFFFFFF, MODAL = 0xF6131019;
	/** The theme's second and fifth glows, for the background's drifting clouds and gradients. */
	private static int GLOW_A = 0xFF8A3CFF, GLOW_B = 0xFF4B3CFF;

	/** Takes the menu's colours from the Colors theme: its text, its panel tint for the cards, its glows. */
	private static void refreshPalette() {
		TEXT = Theme.text() | 0xFF000000;
		MUTED = Theme.muted() | 0xFF000000;
		int panel = Theme.panel() & 0xFFFFFF;
		// Cards are the panel's hue, kept dark so text stays readable
		int base = StarDraw.lerp(0xFF000000 | panel, 0xFF000000, 0.15f) & 0xFFFFFF;
		FAINT = StarDraw.lerp(MUTED, 0xFF000000 | base, 0.35f);
		CARD = 0x9C000000 | StarDraw.lerp(0xFF000000 | base, 0xFF2A2A30, 0.25f) & 0xFFFFFF;
		CARD_HOVER = 0xB8000000 | StarDraw.lerp(0xFF000000 | base, 0xFF3A3A44, 0.35f) & 0xFFFFFF;
		MODAL = 0xF6000000 | StarDraw.lerp(0xFF000000 | base, 0xFF1A1A20, 0.3f) & 0xFFFFFF;
		GLOW_A = Theme.blob(1) | 0xFF000000;
		GLOW_B = Theme.blob(4) | 0xFF000000;
		boolean themed = (Theme.panel() & 0xFFFFFF) != (dev.femboyware.module.theme.ColorsModule.DEFAULT_PANEL & 0xFFFFFF);
		SHADE = themed ? StarDraw.lerp(0xFF000000 | (Theme.panel() & 0xFFFFFF), 0xFF000000, 0.5f) & 0xFFFFFF : 0x05030A;
	}

	private static final String[] SWATCH_NAMES = {"Pink", "Lilac", "Rose", "Crimson", "Sunset", "Gold", "Mint", "Aqua", "Ocean", "Ice", "Mono"};
	private static final int[] SWATCHES = {0xFFFF4FAE, 0xFFA77BFF, 0xFFF48FB1, 0xFFE53950, 0xFFFF8A4C, 0xFFF5C451, 0xFF4FD69C, 0xFF3ED3E0, 0xFF3D7BFF, 0xFFC9D6FF, 0xFFE4E4EA};

	private enum Page { PROFILE, GROUP, CONFIGS }

	private enum Modal { NONE, SETTINGS, NAME, IMPORT, PUBLISH }

	private record Hit(float x1, float y1, float x2, float y2, Runnable left, Runnable right, Runnable middle) {
		boolean contains(double x, double y) {
			return x >= x1 && x < x2 && y >= y1 && y < y2;
		}
	}

	private final ClickGuiModule module;
	private final List<Hit> hits = new ArrayList<>();
	private final Map<Object, Float> anims = new HashMap<>();
	private Page page = Page.GROUP;
	private Category.Group group = Category.Group.PVP;
	private boolean discover;
	private String search = "";
	private boolean searchFocused;
	private Modal modal = Modal.NONE;
	private Module settingsModule;
	private long modalAt;
	/** A text field being typed in: a setting, or one of the dialogs' fields. */
	private StringSetting typingSetting;
	private final StringBuilder nameField = new StringBuilder(), descField = new StringBuilder(), discoverSearch = new StringBuilder();
	private int focusedField = -1;
	/** Cursor and selection for each text box, by what it edits. */
	private final Map<Object, TextEditor> editors = new HashMap<>();
	/** The box being drag-selected, where its text starts and its text size. */
	private TextEditor textDrag;
	private float textDragX, textDragScale;
	/** About the click being handled: the box that had focus before it, double-click, Shift. */
	private TextEditor clickPrev;
	private boolean clickDoubled, clickShift;
	private Module bindingModule;
	private KeySetting bindingKey;
	/** What the number box being typed in is for, and what's in it so far. */
	private NumberTarget typingNumber;
	private final StringBuilder numberField = new StringBuilder();
	/** The same as they were before the click being handled, so clicking in the open box carries on in it. */
	private NumberTarget clickNumber;
	private String clickNumberText = "";
	private NumberSetting dragNumber;
	private ColorSetting dragColor;
	private int dragShift;
	private float dragX1, dragX2;
	private Choice openChoice;
	private float choiceX, choiceY, choiceW;
	private final Set<ColorSetting> expanded = new HashSet<>();
	private boolean customAccent;
	private float scroll, smooth, contentHeight, viewHeight, modalScroll, modalSmooth, modalContent, modalView;
	private float clipY1 = -1e9f, clipY2 = 1e9f;
	private boolean hudEditing;
	private float hudPanelX = -1, hudPanelY, hudPanelScroll, hudPanelSmooth, hudPanelMax;
	private float hudPanelX2, hudPanelY2;
	private boolean draggingPanel;
	private float panelGrabX, panelGrabY;
	private HudElement draggingElement, resizingElement;
	private int elementOffsetX, elementOffsetY;
	private String toast;
	private String toastLoad;
	private long toastAt;
	private long openedAt;
	private long lastFrame;
	/** Things in lists fade in when they first show and glide to where they belong: {progress, x, y, frame last drawn}. */
	private final Map<Object, float[]> appear = new HashMap<>();
	private long frame;
	private int appearing;
	private String tag = "";
	private String contentKey = "";
	private long contentAt;
	private long closeAt;
	private Modal closingModal = Modal.NONE;
	private long modalClosedAt;
	private long choiceAt;
	private float global = 1;
	private float dt;
	private boolean closing;
	private float canvasW, canvasH, scale;
	private int density;
	private float mouseX, mouseY;
	/** The window's place and size on the screen in GUI pixels (the whole screen when Window is off). */
	private float winX, winY, winW, winH;
	/** What's being dragged: MOVE, or the edges being pulled (1 left, 2 right, 4 top, 8 bottom). */
	private int winDrag;
	private double winDragX, winDragY;
	private final float[] winStart = new float[4];
	/** Where the window was before a double-click filled the screen with it. */
	private static float[] winRestore;
	private static final int MOVE = 16;
	/** The smallest the window goes, in menu units, so the top bar still fits. */
	private static final float MIN_W = 470, MIN_H = 280;

	private volatile List<ConfigMarket.Listing> listings = List.of();
	private volatile String discoverStatus = "Loading...";
	private volatile boolean fetching;
	private long fetchedAt;
	private final Map<String, int[]> configInfo = new HashMap<>();

	public StarGuiScreen(ClickGuiModule module) {
		super(Component.literal("femboyware"));
		this.module = module;
	}

	@Override
	protected void init() {
		super.init();
		openedAt = System.nanoTime();
		closeAt = 0;
		appear.clear();
		dev.femboyware.util.TextInput.sync();
	}

	public boolean isHudEditing() {
		return hudEditing;
	}

	public boolean isClosing() {
		return closing;
	}

	/** Pressed open again while it was fading out: stay. */
	public void reopen() {
		closeAt = 0;
	}

	/** Fades out first, then closes. */
	@Override
	public void onClose() {
		if (hudEditing) {
			super.onClose();
			return;
		}
		if (closeAt == 0) closeAt = System.nanoTime();
	}

	@Override
	public void tick() {
		super.tick();
		if (closeAt != 0 && closeFade() >= 1) {
			closeAt = 0;
			super.onClose();
		}
	}

	private float closeFade() {
		return closeAt == 0 ? 0 : Math.min(1, (System.nanoTime() - closeAt) / 1e9f / 0.16f);
	}

	/** Where an item of a list goes this frame, gliding from where it was and fading in when new: {alpha, x, y}. */
	private float[] place(Object key, float x, float y) {
		float[] p = appear.get(key);
		if (p == null) {
			p = new float[]{-Math.min(0.32f, appearing++ * 0.03f), x, y, frame};
			appear.put(key, p);
		} else {
			float k = 1 - (float) Math.exp(-dt * 15);
			p[1] += (x - p[1]) * k;
			p[2] += (y - p[2]) * k;
			if (Math.abs(x - p[1]) < 0.05f) p[1] = x;
			if (Math.abs(y - p[2]) < 0.05f) p[2] = y;
		}
		p[0] = Math.min(1, p[0] + dt / 0.3f);
		p[3] = frame;
		float e = 1 - (float) Math.pow(1 - Math.max(0, p[0]), 3);
		return new float[]{e, p[1], p[2] + 9 * (1 - e)};
	}

	@Override
	public boolean isPauseScreen() {
		return module.pauseSingleplayer();
	}

	@Override
	public void removed() {
		closing = true;
		hudEditing = false;
		module.setEnabled(false);
		closing = false;
		FemboyWare.getConfig().save();
	}

	// ---------------------------------------------------------------- helpers

	/** An icon colour that shows up on the accent: white, or dark slate when the accent itself is light (white themes). */
	private int onAccent() {
		int c = accent();
		float lum = (0.299f * ((c >> 16) & 255) + 0.587f * ((c >> 8) & 255) + 0.114f * (c & 255)) / 255f;
		return lum > 0.72f ? 0xFF2B3240 : 0xFFFFFFFF;
	}

	private int accent() {
		return (module.accentFromTheme() ? Theme.accent() : module.menuAccent().get()) | 0xFF000000;
	}

	private int accentLeft() {
		return StarDraw.lerp(accent(), GLOW_A, 0.3f);
	}

	private int accentRight() {
		return StarDraw.lerp(accent(), 0xFFFFFFFF, 0.1f);
	}

	private static int fade(int color, float a) {
		return (Math.round((color >>> 24) * Math.max(0, Math.min(1, a))) << 24) | (color & 0xFFFFFF);
	}

	private float ease(Object key, boolean on, float rate) {
		float v = anims.getOrDefault(key, on ? 1f : 0f);
		float target = on ? 1 : 0;
		v += (target - v) * (1 - (float) Math.exp(-dt * rate));
		if (Math.abs(target - v) < 0.002f) v = target;
		anims.put(key, v);
		return v;
	}

	private boolean over(float x1, float y1, float x2, float y2) {
		return mouseX >= x1 && mouseX < x2 && mouseY >= y1 && mouseY < y2 && mouseY >= clipY1 && mouseY < clipY2;
	}

	private void hit(float x1, float y1, float x2, float y2, Runnable left) {
		hit(x1, y1, x2, y2, left, null, null);
	}

	private void hit(float x1, float y1, float x2, float y2, Runnable left, Runnable right, Runnable middle) {
		float cy1 = Math.max(y1, clipY1), cy2 = Math.min(y2, clipY2);
		if (cy2 <= cy1) return;
		hits.add(new Hit(x1, cy1, x2, cy2, left, right, middle));
	}

	private static Component inter(String s, float scale, boolean bold) {
		return (bold ? LyricFont.INTER_BOLD : LyricFont.INTER).text(s, scale, false);
	}

	private record Width(String text, float scale, boolean bold, int density) {
	}

	/** Text widths, kept: measuring builds a styled component each time, which adds up over a whole page every frame. */
	private final Map<Width, Float> widths = new HashMap<>();

	private float tw(String s, float scale, boolean bold) {
		Width key = new Width(s, scale, bold, UiScale.density());
		Float width = widths.get(key);
		if (width != null) return width;
		if (widths.size() > 8000) widths.clear();
		width = font.width(inter(s, scale, bold)) * scale;
		widths.put(key, width);
		return width;
	}

	private void text(GuiGraphics context, String s, float x, float y, float scale, int color, boolean bold) {
		color = StarDraw.faded(color);
		if ((color >>> 24) < 4 || s.isEmpty()) return;
		context.pose().pushMatrix();
		context.pose().translate(x, y);
		context.pose().scale(scale, scale);
		context.drawString(font, inter(s, scale, bold), 0, 0, color, false);
		context.pose().popMatrix();
	}

	private void textRight(GuiGraphics context, String s, float right, float y, float scale, int color, boolean bold) {
		text(context, s, right - tw(s, scale, bold), y, scale, color, bold);
	}

	private void textCenter(GuiGraphics context, String s, float cx, float y, float scale, int color, boolean bold) {
		text(context, s, cx - tw(s, scale, bold) / 2, y, scale, color, bold);
	}

	private record Fit(String text, float max, float scale, boolean bold, int density) {
	}

	private final Map<Fit, String> fitted = new HashMap<>();

	private String ellipsize(String s, float max, float scale, boolean bold) {
		Fit key = new Fit(s, Math.round(max * 4) / 4f, scale, bold, UiScale.density());
		String done = fitted.get(key);
		if (done != null) return done;
		if (fitted.size() > 4000) fitted.clear();
		done = ellipsizeNow(s, key.max(), scale, bold);
		fitted.put(key, done);
		return done;
	}

	private String ellipsizeNow(String s, float max, float scale, boolean bold) {
		if (tw(s, scale, bold) <= max) return s;
		// The longest start that fits with the dots, found by halving rather than a letter at a time
		int lo = 0, hi = s.length() - 1;
		while (lo < hi) {
			int mid = (lo + hi + 1) >>> 1;
			if (tw(s.substring(0, mid) + "...", scale, bold) <= max) lo = mid;
			else hi = mid - 1;
		}
		return s.substring(0, lo).trim() + "...";
	}

	private List<String> wrap(String s, float max, float scale) {
		List<String> lines = new ArrayList<>();
		StringBuilder line = new StringBuilder();
		for (String word : s.split(" ")) {
			String next = line.isEmpty() ? word : line + " " + word;
			if (tw(next, scale, false) > max && !line.isEmpty()) {
				lines.add(line.toString());
				line = new StringBuilder(word);
			} else line = new StringBuilder(next);
		}
		if (!line.isEmpty()) lines.add(line.toString());
		return lines;
	}

	private static void icon(GuiGraphics context, String name, float cx, float cy, float size, int color) {
		Identifier id = ICONS.computeIfAbsent(name, n -> Identifier.fromNamespaceAndPath("femboyware", "textures/gui/icons/" + n + ".png"));
		context.pose().pushMatrix();
		context.pose().translate(cx - size / 2, cy - size / 2);
		context.pose().scale(size / 16f, size / 16f);
		context.blit(RenderPipelines.GUI_TEXTURED, id, 0, 0, 0, 0, 16, 16, 64, 64, 64, 64, StarDraw.faded(color));
		context.pose().popMatrix();
	}

	private void face(GuiGraphics context, float x, float y, float size) {
		Minecraft mc = Minecraft.getInstance();
		if (mc.player == null) {
			icon(context, "person", x + size / 2, y + size / 2, size * 0.7f, TEXT);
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

	/** A card or panel: translucent body and a faint rim. */
	private void panel(GuiGraphics context, float x1, float y1, float x2, float y2, float r, int fill, int border) {
		StarDraw.rect(context, x1, y1, x2, y2, r, fill);
		StarDraw.outline(context, x1, y1, x2, y2, r, border, 1);
	}

	/** A pill button: accent gradient when {@code primary}, else a soft grey. Returns its width. */
	private float button(GuiGraphics context, String label, String iconName, float x, float y, float h, boolean primary, boolean rightAligned, Runnable action) {
		float s = 0.72f;
		float w = tw(label, s, true) + (iconName == null ? 0 : 11) + 16;
		if (rightAligned) x -= w;
		boolean hover = over(x, y, x + w, y + h);
		float hv = ease("btn" + label + iconName + Math.round(x) + Math.round(y), hover, 16);
		if (primary) {
			glow(context, x + w / 2, y + h / 2 + 1, w * 1.5f, h * 2.6f, fade(accent(), 0.28f + 0.12f * hv));
			StarDraw.gradient(context, x, y, x + w, y + h, h / 2, accentLeft(), accentRight());
			StarDraw.rect(context, x, y, x + w, y + h, h / 2, fade(0xFFFFFFFF, 0.12f * hv));
		} else {
			StarDraw.rect(context, x, y, x + w, y + h, h / 2, StarDraw.lerp(CONTROL, CONTROL_HOVER, hv));
			StarDraw.outline(context, x, y, x + w, y + h, h / 2, BORDER, 1);
		}
		float tx = x + 8;
		if (iconName != null) {
			icon(context, iconName, tx + 3.5f, y + h / 2, 7, primary ? onAccent() : TEXT);
			tx += 11;
		}
		text(context, label, tx, y + h / 2 - 2.9f, s, primary ? onAccent() : TEXT, true);
		if (action != null) hit(x, y, x + w, y + h, action);
		return w;
	}

	private void toggle(GuiGraphics context, float x, float y, float w, float h, float t) {
		int off = 0x2EFFFFFF;
		StarDraw.rect(context, x, y, x + w, y + h, h / 2, off);
		StarDraw.gradient(context, x, y, x + w, y + h, h / 2, fade(accentLeft(), t), fade(accentRight(), t));
		float r = h / 2 - 1.6f;
		float cx = x + h / 2 + t * (w - h);
		StarDraw.circle(context, cx, y + h / 2, r, StarDraw.lerp(0xFFFFFFFF, onAccent() == 0xFFFFFFFF ? 0xFFFFFFFF : 0xFF3A4252, t));
	}

	private String groupTitle(Category.Group g) {
		return switch (g) {
			case PVP -> "Combat";
			case CLICKGUI -> "Client";
			default -> g.getDisplayName();
		};
	}

	private static String groupSubtitle(Category.Group g) {
		return switch (g) {
			case PVP -> "Win every fight, and see it coming";
			case MOVEMENT -> "Get around exactly how you like";
			case VISUAL -> "How the world looks to you";
			case UTILITY -> "Handy things that do the work for you";
			case HUD -> "What sits on your screen while you play";
			case CUSTOMIZE -> "Make femboyware look like yours";
			case CLICKGUI -> "This menu, and how femboyware feels";
		};
	}

	private static String groupIcon(Category.Group g) {
		return switch (g) {
			case PVP -> "pvp";
			case MOVEMENT -> "movement";
			case VISUAL -> "visual";
			case UTILITY -> "utility";
			case HUD -> "hud";
			case CUSTOMIZE -> "customize";
			case CLICKGUI -> "gear";
		};
	}

	public static String moduleIcon(Module m) {
		if (m instanceof ClickGuiModule) return "monitor";
		if (m instanceof ConfigsModule) return "layers";
		if (m instanceof MarketplaceModule) return "compass";
		return groupIcon(m.getCategory().getGroup());
	}

	private String displayName(Module m) {
		return m instanceof ClickGuiModule ? "Interface" : m.getName();
	}

	private String displayDescription(Module m) {
		return m instanceof ClickGuiModule ? "Your colour, scale and the look of the menu" : m.getDescription();
	}

	private boolean settingsOnly(Module m) {
		return m instanceof ClickGuiModule || m instanceof ConfigsModule || m instanceof MarketplaceModule;
	}

	private static List<Module> modules(Category.Group g) {
		List<Module> out = new ArrayList<>();
		for (Category c : Category.values()) {
			if (c.getGroup() != g) continue;
			for (Module m : FemboyWare.getModules().getModules(c)) if (!LarpOnlyModule.hides(m)) out.add(m);
		}
		return out;
	}

	private List<Module> searchResults() {
		String q = search.trim().toLowerCase(Locale.ROOT);
		List<Module> out = new ArrayList<>();
		for (Module m : FemboyWare.getModules().getModules()) {
			if (LarpOnlyModule.hides(m)) continue;
			if (m.getName().toLowerCase(Locale.ROOT).contains(q) || m.getDescription().toLowerCase(Locale.ROOT).contains(q)) out.add(m);
		}
		out.sort((a, b) -> Boolean.compare(!a.getName().toLowerCase(Locale.ROOT).startsWith(q), !b.getName().toLowerCase(Locale.ROOT).startsWith(q)));
		return out;
	}

	private static String keyName(int key) {
		return dev.femboyware.util.KeyUtil.keyName(key);
	}

	private void showToast(String text, String load) {
		toast = text;
		toastLoad = load;
		toastAt = System.nanoTime();
	}

	private void go(Page p, Category.Group g) {
		page = p;
		if (g != null) group = g;
		search = "";
		searchFocused = false;
		scroll = smooth = 0;
		if (p == Page.CONFIGS && discover) refreshDiscover(false);
	}

	private void openSettings(Module m) {
		if (m instanceof ConfigsModule) {
			discover = false;
			go(Page.CONFIGS, null);
			return;
		}
		if (m instanceof MarketplaceModule) {
			discover = true;
			go(Page.CONFIGS, null);
			return;
		}
		settingsModule = m;
		closingModal = Modal.NONE;
		modal = Modal.SETTINGS;
		modalAt = System.nanoTime();
		modalScroll = modalSmooth = 0;
		openChoice = null;
	}

	private void openModal(Modal m) {
		closingModal = Modal.NONE;
		modal = m;
		modalAt = System.nanoTime();
		nameField.setLength(0);
		descField.setLength(0);
		focusedField = m == Modal.NAME || m == Modal.PUBLISH ? 0 : -1;
		typingSetting = null;
	}

	private void closeModal() {
		if (modal != Modal.NONE) {
			closingModal = modal;
			modalClosedAt = System.nanoTime();
		}
		modal = Modal.NONE;
		typingSetting = null;
		focusedField = -1;
		bindingModule = null;
		bindingKey = null;
		openChoice = null;
	}

	// ---------------------------------------------------------------- frame

	@Override
	public void renderBackground(GuiGraphics context, int mouseX, int mouseY, float deltaTicks) {
		refreshPalette();
		if (hudEditing) {
			context.fill(0, 0, width, height, 0x30000000);
			return;
		}
		if (module.backgroundBlur() && Minecraft.getInstance().level != null) renderBlurredBackground(context);
		float open = Math.min(1, (System.nanoTime() - openedAt) / 1e9f / 0.25f) * (1 - closeFade());
		float dim = Minecraft.getInstance().level == null ? 1 : module.backgroundDim();
		int a = Math.round(255 * dim * open);
		boolean win = module.window();
		if (win) {
			// A window: the game shows round it, a little darker, and a soft shadow sits under it
			updateWindow();
			context.fill(0, 0, width, height, fade(Minecraft.getInstance().level == null ? 0xFF000000 | SHADE : 0x58000000, open));
			glow(context, winX + winW / 2, winY + winH / 2 + 6, winW * 1.3f, winH * 1.4f, fade(0xFF000000, 0.6f * open));
			context.enableScissor(Math.round(winX), Math.round(winY), Math.round(winX + winW), Math.round(winY + winH));
			context.pose().pushMatrix();
			context.pose().translate(winX, winY);
			context.pose().scale(winW / width, winH / height);
		}
		// The default look keeps its violet nebula; any other theme gets it in grey, tinted the theme's colour
		boolean themed = (Theme.panel() & 0xFFFFFF) != (dev.femboyware.module.theme.ColorsModule.DEFAULT_PANEL & 0xFFFFFF);
		if (themed) context.blit(RenderPipelines.GUI_TEXTURED, greyNebula(), 0, 0, 0, 0, width, height, 960, 540, 960, 540, (a << 24) | nebulaTint());
		else context.blit(RenderPipelines.GUI_TEXTURED, NEBULA, 0, 0, 0, 0, width, height, 960, 540, 960, 540, (a << 24) | 0x9A9AA6);
		context.fill(0, 0, width, height, fade(0x40000000 | SHADE, dim * open));
		// Slow clouds of colour drifting about: the accent, a violet and a deep blue
		double t = (System.nanoTime() - STARTED * 1_000_000L) / 1e9;
		float k = dim * open;
		glow(context, width * (0.22f + 0.06f * (float) Math.sin(t * 0.07)), height * (0.82f + 0.05f * (float) Math.cos(t * 0.05)), width * 0.55f, height * 0.75f, fade(accent(), 0.42f * k));
		glow(context, width * (0.80f + 0.05f * (float) Math.cos(t * 0.06)), height * (0.78f + 0.06f * (float) Math.sin(t * 0.045)), width * 0.6f, height * 0.8f, fade(GLOW_B, 0.45f * k));
		glow(context, width * (0.55f + 0.08f * (float) Math.sin(t * 0.04)), height * (0.18f + 0.05f * (float) Math.sin(t * 0.08)), width * 0.7f, height * 0.55f, fade(GLOW_A, 0.26f * k));
		glow(context, width * (0.08f + 0.04f * (float) Math.cos(t * 0.09)), height * 0.12f, width * 0.35f, height * 0.45f, fade(accent(), 0.10f * k));
		// A dark edge round the screen pulls the eye to the middle
		context.fillGradient(0, 0, width, height / 6, fade(0xFF000000 | SHADE, 0.55f * k), SHADE);
		context.fillGradient(0, height - height / 5, width, height, SHADE, fade(0xFF000000 | SHADE, 0.45f * k));
		if (module.starfield()) stars(context, open * Math.max(0.35f, dim));
		if (win) {
			context.pose().popMatrix();
			context.disableScissor();
		}
	}

	// ---------------------------------------------------------------- text boxes

	private TextEditor editorFor(StringSetting setting) {
		return editors.computeIfAbsent(setting, k -> new TextEditor(setting));
	}

	private TextEditor bufferEditor(StringBuilder buffer) {
		return editors.computeIfAbsent(buffer, k -> new TextEditor(buffer::toString, v -> {
			buffer.setLength(0);
			buffer.append(v.length() > 60 ? v.substring(0, 60) : v);
		}));
	}

	private TextEditor searchEditor() {
		return editors.computeIfAbsent("search", k -> new TextEditor(() -> search, v -> {
			search = v;
			scroll = smooth = 0;
		}));
	}

	/** The box that has focus, or null. */
	private TextEditor activeEditor() {
		if (typingSetting != null) return editorFor(typingSetting);
		StringBuilder field = fieldBuffer();
		if (field != null) return bufferEditor(field);
		return searchFocused ? searchEditor() : null;
	}

	/** {@link #focusedField} while a slider's number is being typed in. */
	private static final int NUMBER_FIELD = 20;

	/** A slider: a number setting, or one channel of a colour. */
	private record NumberTarget(Setting<?> setting, int shift) {}

	private boolean typingNumber(NumberTarget target) {
		return focusedField == NUMBER_FIELD && target.equals(typingNumber);
	}

	/** The value next to a slider, which you click to type another one in. */
	private void numberBox(GuiGraphics context, NumberTarget target, String value, float x1, float y1, float x2, float y2, float size) {
		boolean focused = typingNumber(target);
		float ty = (y1 + y2) / 2 - size * 4;
		StarDraw.rect(context, x1, y1, x2, y2, 4, focused ? 0x22FFFFFF : over(x1, y1, x2, y2) ? CONTROL_HOVER : CONTROL);
		if (focused) {
			StarDraw.outline(context, x1, y1, x2, y2, 4, fade(accent(), 0.8f), 1);
			boxText(context, bufferEditor(numberField), numberField.toString(), "", x1 + 4, x2 - 3, y1, y2, ty, size, true);
		} else {
			textCenter(context, value, (x1 + x2) / 2, ty, size, TEXT, true);
		}
		hit(x1, y1, x2, y2, () -> {
			boolean already = target.equals(clickNumber);
			numberField.setLength(0);
			numberField.append(already ? clickNumberText : value);
			typingNumber = target;
			focusedField = NUMBER_FIELD;
			TextEditor editor = bufferEditor(numberField);
			// All of it selected, so typing replaces it
			if (already) textClick(editor, x1 + 4, size);
			else editor.selectAll();
		}, target.setting()::reset, null);
	}

	/** Stops typing in a slider's number box, and puts what was typed in the setting. */
	private void commitNumber() {
		if (focusedField != NUMBER_FIELD) return;
		focusedField = -1;
		String text = numberField.toString();
		if (text.isBlank()) return;
		Double value = NumberSetting.parse(text);
		if (value == null) {
			showToast("\"" + text + "\" isn't a number", null);
		} else if (typingNumber.setting() instanceof NumberSetting n) {
			// Left as it was: nothing typed, and the box may show fewer decimals than it has
			if (text.equals(n.display())) return;
			n.setExact(value);
			if (value < n.getMin() || value > n.getMax()) showToast(n.getName() + " can be " + n.displayRange(), null);
		} else if (typingNumber.setting() instanceof ColorSetting c) {
			c.setChannel(typingNumber.shift(), (int) Math.round(Math.max(0, Math.min(255, value))));
			if (value < 0 || value > 255) showToast("Colors can be 0 to 255", null);
		}
	}

	/** A click in a box whose text starts at {@code textX}: puts the cursor there (Shift selects to it, a double-click takes the word) and starts drag-selecting. */
	private void textClick(TextEditor editor, float textX, float size) {
		editor.clickAt(t -> tw(t, size, false), mouseX - (textX - editor.starScroll), clickShift && clickPrev == editor);
		if (clickDoubled) editor.selectWord();
		textDrag = editor;
		textDragX = textX;
		textDragScale = size;
	}

	/**
	 * The text of a box you can type in, from {@code tx} to {@code right}. Focused, it's the whole
	 * text scrolled to keep the cursor in view, with the selection and a caret; otherwise it's cut
	 * short with dots.
	 */
	private void boxText(GuiGraphics context, TextEditor editor, String value, String placeholder, float tx, float right, float y1, float y2, float ty, float size, boolean focused) {
		if (!focused) {
			editor.starScroll = 0;
			text(context, ellipsize(value.isEmpty() ? placeholder : value, right - tx, size, false), tx, ty, size, value.isEmpty() ? FAINT : TEXT, false);
			return;
		}
		float inner = right - tx;
		int cursor = editor.cursor(), anchor = editor.anchor();
		float caret = tw(value.substring(0, cursor), size, false);
		float sc = editor.starScroll;
		if (caret - sc > inner - 1) sc = caret - inner + 1;
		if (caret - sc < 0) sc = caret;
		sc = Math.max(0, Math.min(sc, Math.max(0, tw(value, size, false) - inner + 1)));
		editor.starScroll = sc;
		float ox = tx - sc;
		context.enableScissor((int) Math.floor(tx - 1), Math.round(y1), (int) Math.ceil(right + 1), Math.round(y2));
		if (cursor != anchor) {
			float a = tw(value.substring(0, Math.min(cursor, anchor)), size, false), b = tw(value.substring(0, Math.max(cursor, anchor)), size, false);
			StarDraw.rect(context, ox + a, y1 + 3, ox + b, y2 - 3, 0, fade(accent(), 0.45f));
		}
		if (value.isEmpty()) text(context, placeholder, tx, ty, size, FAINT, false);
		else text(context, value, ox, ty, size, TEXT, false);
		if (editor.caretOn()) StarDraw.rect(context, ox + caret - 0.3f, y1 + 3.5f, ox + caret + 0.4f, y2 - 3.5f, 0, TEXT);
		context.disableScissor();
	}

	// ---------------------------------------------------------------- window

	private float starScale() {
		int d = Math.max(2, Math.min(UiScale.MAX_DENSITY, Math.round(UiScale.canvasDensity() * module.interfaceScale())));
		return (float) (d / Minecraft.getInstance().getWindow().getGuiScale());
	}

	/** Puts the window where it was saved, kept on the screen and no smaller than the menu needs. */
	private void updateWindow() {
		if (!module.window()) {
			winX = winY = 0;
			winW = width;
			winH = height;
			return;
		}
		if (winDrag != 0) return;
		float[] r = module.windowRect();
		setWindow(r[0] * width, r[1] * height, r[2] * width, r[3] * height, false);
	}

	private void setWindow(float x, float y, float w, float h, boolean save) {
		float s = starScale();
		float mw = Math.min(width, MIN_W * s), mh = Math.min(height, MIN_H * s);
		winW = Math.max(mw, Math.min(width, w));
		winH = Math.max(mh, Math.min(height, h));
		winX = Math.max(0, Math.min(width - winW, x));
		winY = Math.max(0, Math.min(height - winH, y));
		if (save && width > 0 && height > 0) module.setWindowRect(winX / width, winY / height, winW / width, winH / height);
	}

	/** Which edges of the window are under the mouse (screen pixels); the bottom right corner has a bigger grip. */
	private int edgesAt(double mx, double my) {
		float g = 3, c = 9;
		if (mx < winX - g || mx > winX + winW + g || my < winY - g || my > winY + winH + g) return 0;
		int e = 0;
		if (mx < winX + g) e |= 1;
		if (mx > winX + winW - g) e |= 2;
		if (my < winY + g) e |= 4;
		if (my > winY + winH - g) e |= 8;
		if (mx > winX + winW - c && my > winY + winH - c) e |= 2 | 8;
		return e;
	}

	private void startWindowDrag(int what, double mx, double my) {
		winDrag = what;
		winDragX = mx;
		winDragY = my;
		winStart[0] = winX;
		winStart[1] = winY;
		winStart[2] = winW;
		winStart[3] = winH;
	}

	private void dragWindow(double mx, double my) {
		float dx = (float) (mx - winDragX), dy = (float) (my - winDragY);
		float x = winStart[0], y = winStart[1], w = winStart[2], h = winStart[3];
		float s = starScale();
		float mw = Math.min(width, MIN_W * s), mh = Math.min(height, MIN_H * s);
		if (winDrag == MOVE) {
			x += dx;
			y += dy;
		} else {
			if ((winDrag & 1) != 0) {
				float right = x + w;
				x = Math.max(0, Math.min(right - mw, x + dx));
				w = right - x;
			}
			if ((winDrag & 2) != 0) w = Math.max(mw, Math.min(width - x, w + dx));
			if ((winDrag & 4) != 0) {
				float bottom = y + h;
				y = Math.max(0, Math.min(bottom - mh, y + dy));
				h = bottom - y;
			}
			if ((winDrag & 8) != 0) h = Math.max(mh, Math.min(height - y, h + dy));
		}
		setWindow(x, y, w, h, true);
	}

	/** Double-click on the top bar: fill the screen, or go back to where it was. */
	private void toggleFull() {
		if (winW >= width - 1 && winH >= height - 1) {
			float[] r = winRestore != null ? winRestore : new float[]{0.08f * width, 0.07f * height, 0.84f * width, 0.86f * height};
			setWindow(r[0], r[1], r[2], r[3], true);
		} else {
			winRestore = new float[]{winX, winY, winW, winH};
			setWindow(0, 0, width, height, true);
		}
	}

	/** A thin edge round the window and the grip in its bottom right corner, lit while it's held or under the mouse. */
	private void windowFrame(GuiGraphics context) {
		StarDraw.outline(context, 0, 0, canvasW, canvasH, 0, 0x2AFFFFFF, 1);
		double rx = winX + mouseX * scale, ry = winY + mouseY * scale;
		boolean hot = (winDrag != 0 && winDrag != MOVE) || edgesAt(rx, ry) == (2 | 8);
		int c = hot ? fade(accent(), 0.95f) : 0x50FFFFFF;
		for (int gx = 0; gx < 3; gx++) {
			for (int gy = 0; gx + gy < 3; gy++) {
				float px = canvasW - 4 - gx * 3.2f, py = canvasH - 4 - gy * 3.2f;
				StarDraw.rect(context, px - 0.8f, py - 0.8f, px + 0.8f, py + 0.8f, 0.8f, c);
			}
		}
	}

	private static final Identifier GLOW = Identifier.fromNamespaceAndPath("femboyware", "textures/gui/glow.png");
	private static final Identifier GREY_NEBULA = Identifier.fromNamespaceAndPath("femboyware", "starlight_grey_nebula");
	private static boolean greyMade;
	/** The darkest tone of the theme, for the shade over the background and round its edges. */
	private static int SHADE = 0x05030A;

	/** The theme's panel colour, lifted to a mid tone and softened, to tint the grey nebula with. */
	private static int nebulaTint() {
		int p = Theme.panel() & 0xFFFFFF;
		int r = (p >> 16) & 255, g = (p >> 8) & 255, b = p & 255;
		int max = Math.max(1, Math.max(r, Math.max(g, b)));
		float f = 0xB4 / (float) max;
		int tint = 0xFF000000 | Math.min(255, Math.round(r * f)) << 16 | Math.min(255, Math.round(g * f)) << 8 | Math.min(255, Math.round(b * f));
		return StarDraw.lerp(tint, 0xFFA4A6AC, 0.45f) & 0xFFFFFF;
	}

	/** The nebula picture without its colour, made once from the original. */
	private static Identifier greyNebula() {
		if (greyMade) return GREY_NEBULA;
		greyMade = true;
		var minecraft = Minecraft.getInstance();
		try (var in = minecraft.getResourceManager().getResource(NEBULA).orElseThrow().open()) {
			com.mojang.blaze3d.platform.NativeImage image = com.mojang.blaze3d.platform.NativeImage.read(in);
			for (int y = 0; y < image.getHeight(); y++) {
				for (int x = 0; x < image.getWidth(); x++) {
					int c = image.getPixel(x, y);
					int l = Math.round(0.299f * ((c >> 16) & 255) + 0.587f * ((c >> 8) & 255) + 0.114f * (c & 255));
					// Brighter, since the colour it lost made it look lighter than its grey
					l = Math.min(255, Math.round(l * 1.25f));
					image.setPixel(x, y, (c & 0xFF000000) | l << 16 | l << 8 | l);
				}
			}
			var texture = new net.minecraft.client.renderer.texture.DynamicTexture(() -> "femboyware grey nebula", image);
			minecraft.getTextureManager().register(GREY_NEBULA, texture);
			texture.upload();
			return GREY_NEBULA;
		} catch (Exception e) {
			return NEBULA;
		}
	}

	/** A soft round glow of {@code color} (its alpha is how strong), {@code w} by {@code h} about the centre. */
	private static void glow(GuiGraphics context, float cx, float cy, float w, float h, int color) {
		color = StarDraw.faded(color);
		if ((color >>> 24) == 0 || w <= 0 || h <= 0) return;
		context.pose().pushMatrix();
		context.pose().translate(cx - w / 2, cy - h / 2);
		context.pose().scale(w / 128f, h / 128f);
		context.blit(RenderPipelines.GUI_TEXTURED, GLOW, 0, 0, 0, 0, 128, 128, 128, 128, 128, 128, color);
		context.pose().popMatrix();
	}

	private void stars(GuiGraphics context, float open) {
		Random random = new Random(1337);
		double t = (System.nanoTime() - STARTED * 1_000_000L) / 1e9;
		float px = 1f / (float) Minecraft.getInstance().getWindow().getGuiScale();
		for (int i = 0; i < 220; i++) {
			// Stars drift very slowly sideways, the near ones faster, so the sky feels deep
			float depth = 0.3f + random.nextFloat() * 0.7f;
			float x = (float) ((random.nextFloat() * width + t * 1.6 * depth) % width), y = random.nextFloat() * height;
			float phase = random.nextFloat() * 6.28f, speed = 0.5f + random.nextFloat() * 1.8f;
			float twinkle = 0.3f + 0.7f * (0.5f + 0.5f * (float) Math.sin(t * speed + phase));
			float kind = random.nextFloat();
			boolean bright = kind > 0.93f;
			int tint = kind > 0.97f ? 0xFFD8C8FF : kind < 0.08f ? 0xFFFFD0EA : 0xFFFFFFFF;
			float a = twinkle * open * (bright ? 1f : 0.5f + 0.45f * depth);
			if (bright) {
				glow(context, x, y, 10 * px * UiScale.canvasDensity(), 10 * px * UiScale.canvasDensity(), fade(tint, 0.35f * a));
				float arm = 3.5f * px * UiScale.canvasDensity() * twinkle;
				context.pose().pushMatrix();
				context.pose().translate(x, y);
				context.pose().scale(px, px);
				context.fill(Math.round(-arm / px), 0, Math.round(arm / px) + 1, 1, fade(tint, 0.5f * a));
				context.fill(0, Math.round(-arm / px), 1, Math.round(arm / px) + 1, fade(tint, 0.5f * a));
				context.pose().popMatrix();
			}
			context.pose().pushMatrix();
			context.pose().translate(x, y);
			context.pose().scale(px, px);
			int base = Math.max(1, UiScale.canvasDensity() / 3);
			int size = bright ? base * 2 : base;
			context.fill(0, 0, size, size, fade(tint, a));
			context.pose().popMatrix();
		}
		// Now and then a shooting star
		double period = 5.5;
		int n = (int) (t / period);
		double local = t - n * period;
		if (local < 0.9) {
			Random shot = new Random(n * 7919L);
			float sx = width * (0.15f + shot.nextFloat() * 0.7f), sy = height * (0.05f + shot.nextFloat() * 0.35f);
			float len = width * 0.35f, p = (float) (local / 0.9);
			float dx = len * 0.9f, dy = len * 0.35f;
			float headX = sx + dx * p, headY = sy + dy * p;
			float fadeOut = p < 0.15f ? p / 0.15f : 1 - (p - 0.15f) / 0.85f;
			for (int i = 0; i < 24; i++) {
				float back = i / 24f;
				float gx = headX - dx * 0.25f * back, gy = headY - dy * 0.25f * back;
				float size = (1 - back) * 4 * px * UiScale.canvasDensity();
				glow(context, gx, gy, size, size, fade(0xFFFFFFFF, 0.55f * (1 - back) * fadeOut * open));
			}
		}
	}

	@Override
	public void render(GuiGraphics context, int mouseX, int mouseY, float deltaTicks) {
		int rawMouseX = mouseX, rawMouseY = mouseY;
		dev.femboyware.util.TextInput.sync();
		long now = System.nanoTime();
		dt = lastFrame == 0 ? 0 : Math.min(0.1f, (now - lastFrame) / 1e9f);
		lastFrame = now;
		if (hudEditing) {
			renderHudEditor(context, rawMouseX, rawMouseY);
			return;
		}
		double guiScale = Minecraft.getInstance().getWindow().getGuiScale();
		density = Math.max(2, Math.min(UiScale.MAX_DENSITY, Math.round(UiScale.canvasDensity() * module.interfaceScale())));
		scale = (float) (density / guiScale);
		updateWindow();
		canvasW = winW / scale;
		canvasH = winH / scale;
		this.mouseX = (rawMouseX - winX) / scale;
		this.mouseY = (rawMouseY - winY) / scale;
		hits.clear();
		clipY1 = -1e9f;
		clipY2 = 1e9f;
		context.pose().pushMatrix();
		context.pose().translate(winX, winY);
		context.pose().scale(scale, scale);
		UiScale.begin(density);
		try {
			frame++;
			appearing = 0;
			float open = Math.min(1, (now - openedAt) / 1e9f / 0.25f);
			float ease = 1 - (float) Math.pow(1 - open, 3);
			float close = closeFade();
			float closeEase = close * close;
			global = ease * (1 - close);
			StarDraw.alpha = global;
			context.pose().translate(canvasW / 2, canvasH / 2);
			float zoom = 1 - 0.015f * (1 - ease) - 0.02f * closeEase;
			context.pose().scale(zoom, zoom);
			context.pose().translate(-canvasW / 2, -canvasH / 2 + 6 * (1 - ease) + 4 * closeEase);
			if (dragNumber != null || dragColor != null) updateDrag();
			topBar(context);
			pageContent(context);
			footer(context);
			if (modal == Modal.NONE) toast(context);
			if (module.window()) windowFrame(context);
			if (modal != Modal.NONE) {
				// Only the dialog can be clicked while it's open; a click outside closes it
				hits.clear();
				clipY1 = -1e9f;
				clipY2 = 1e9f;
				hit(0, 0, canvasW, canvasH, this::closeModal);
				float mopen = Math.min(1, (now - modalAt) / 1e9f / 0.2f);
				drawModal(context, modal, 1 - (float) Math.pow(1 - mopen, 3));
			} else if (closingModal != Modal.NONE) {
				// The dialog that was just closed shrinks and fades away; nothing in it can be clicked
				float t = Math.min(1, (now - modalClosedAt) / 1e9f / 0.14f);
				if (t >= 1) closingModal = Modal.NONE;
				else {
					int before = hits.size();
					drawModal(context, closingModal, 1 - t * t);
					while (hits.size() > before) hits.remove(hits.size() - 1);
				}
			}
			if (openChoice != null) choicePopup(context);
			StarDraw.alpha = global;
			// In front of a dialog, or its dimming would hide it
			if (modal != Modal.NONE) toast(context);
			appear.values().removeIf(p -> p[3] != frame);
		} finally {
			StarDraw.alpha = 1;
			UiScale.end();
			context.pose().popMatrix();
		}
	}

	private void drawModal(GuiGraphics context, Modal which, float k) {
		context.fill(0, 0, (int) Math.ceil(canvasW), (int) Math.ceil(canvasH), fade(0xA0000000, k * global));
		context.pose().pushMatrix();
		float s = 0.95f + 0.05f * k;
		context.pose().translate(canvasW / 2, canvasH / 2);
		context.pose().scale(s, s);
		context.pose().translate(-canvasW / 2, -canvasH / 2 + 5 * (1 - k));
		StarDraw.alpha = global * k;
		switch (which) {
			case SETTINGS -> {
				if (settingsModule != null) settingsModal(context);
			}
			case NAME -> nameModal(context);
			case IMPORT -> importModal(context);
			case PUBLISH -> publishModal(context);
			default -> {
			}
		}
		StarDraw.alpha = global;
		context.pose().popMatrix();
	}

	// ---------------------------------------------------------------- top bar

	private void topBar(GuiGraphics context) {
		float cy = 26;
		// The logo
		glow(context, 25, cy, 34, 34, fade(accent(), 0.45f));
		StarDraw.gradient(context, 18, cy - 7, 32, cy + 7, 7, accentLeft(), accentRight());
		icon(context, "sparkle", 25, cy, 8, onAccent());
		// The name (from Branding), letter by letter with even spacing; a "ware" or "client" ending in the accent
		String brand = dev.femboyware.module.theme.BrandingModule.name().toUpperCase(java.util.Locale.ROOT);
		int split = brand.length();
		for (String end : new String[]{"WARE", "CLIENT", " CLIENT"}) if (brand.length() > end.length() && brand.endsWith(end)) split = brand.length() - end.length();
		float bx = 38;
		for (int i = 0; i < brand.length(); i++) {
			String ch = String.valueOf(brand.charAt(i));
			int color = i < split ? TEXT : StarDraw.lerp(accentRight(), 0xFFFFFFFF, 0.2f);
			text(context, ch, bx, cy - 3.1f, 0.78f, color, true);
			bx += tw(ch, 0.78f, true) + 1.5f;
		}

		// Sections: round buttons, the open one a pill with its name
		List<Object> items = new ArrayList<>();
		items.add(Page.PROFILE);
		for (Category.Group g : new Category.Group[]{Category.Group.PVP, Category.Group.MOVEMENT, Category.Group.VISUAL, Category.Group.UTILITY,
			Category.Group.HUD, Category.Group.CUSTOMIZE, Category.Group.CLICKGUI}) if (!modules(g).isEmpty()) items.add(g);
		items.add(Page.CONFIGS);
		float d = 18, gap = 3.5f;
		float[] widths = new float[items.size()];
		float total = 0;
		for (int i = 0; i < items.size(); i++) {
			Object item = items.get(i);
			boolean selected = search.isBlank() && selected(item);
			float sel = ease("navsel" + i, selected, 14);
			float full = d + 10 + tw(label(item), 0.72f, true) + 6;
			widths[i] = d + (full - d) * sel;
			total += widths[i] + (i > 0 ? gap : 0);
		}
		// Centred, but never over the name on a narrow window
		float x = Math.max(bx + 12, canvasW / 2 - total / 2);
		for (int i = 0; i < items.size(); i++) {
			Object item = items.get(i);
			float w = widths[i];
			float sel = anims.getOrDefault("navsel" + i, 0f);
			boolean hover = over(x, cy - d / 2, x + w, cy + d / 2);
			float hv = ease("navhover" + i, hover, 16);
			if (sel > 0.01f) glow(context, x + w / 2, cy + 2, w * 1.7f, d * 3f, fade(accent(), 0.38f * sel));
			StarDraw.rect(context, x, cy - d / 2, x + w, cy + d / 2, d / 2, StarDraw.lerp(0x1CFFFFFF, 0x30FFFFFF, hv));
			if (sel > 0.01f) StarDraw.gradient(context, x, cy - d / 2, x + w, cy + d / 2, d / 2, fade(accentLeft(), sel), fade(accentRight(), sel));
			else StarDraw.outline(context, x, cy - d / 2, x + w, cy + d / 2, d / 2, 0x14FFFFFF, 1);
			float iconX = x + d / 2;
			if (item == Page.PROFILE) {
				context.enableScissor(Math.round(iconX - 6), Math.round(cy - 6), Math.round(iconX + 6), Math.round(cy + 6));
				face(context, iconX - 6, cy - 6, 12);
				context.disableScissor();
			} else icon(context, iconOf(item), iconX, cy, 8.5f, StarDraw.lerp(StarDraw.lerp(0xFFC9C5D4, 0xFFFFFFFF, hv), onAccent(), sel));
			if (sel > 0.05f) {
				context.enableScissor(Math.round(x), Math.round(cy - d / 2), Math.round(x + w), Math.round(cy + d / 2));
				text(context, label(item), x + d - 2, cy - 2.9f, 0.72f, fade(onAccent(), sel), true);
				context.disableScissor();
			}
			Object target = item;
			hit(x, cy - d / 2, x + w, cy + d / 2, () -> {
				if (target instanceof Page p) go(p, null);
				else go(Page.GROUP, (Category.Group) target);
			});
			x += w + gap;
		}

		// Search
		float sw = 70, sh = 18, sx = canvasW - 18 - sw;
		boolean hover = over(sx, cy - sh / 2, sx + sw, cy + sh / 2);
		StarDraw.rect(context, sx, cy - sh / 2, sx + sw, cy + sh / 2, sh / 2, hover || searchFocused ? 0x24FFFFFF : 0x16FFFFFF);
		StarDraw.outline(context, sx, cy - sh / 2, sx + sw, cy + sh / 2, sh / 2, searchFocused ? fade(accent(), 0.8f) : 0x16FFFFFF, 1);
		icon(context, "search", sx + 10, cy, 7, MUTED);
		String shown = search.isEmpty() ? "Search" : search;
		boxText(context, searchEditor(), search, shown, sx + 17, sx + sw - 18, cy - sh / 2, cy + sh / 2, cy - 2.8f, 0.7f, searchFocused);
		StarDraw.rect(context, sx + sw - 15, cy - 5, sx + sw - 6, cy + 5, 2.5f, 0x16FFFFFF);
		textCenter(context, "/", sx + sw - 10.5f, cy - 2.6f, 0.62f, FAINT, false);
		hit(sx, cy - sh / 2, sx + sw, cy + sh / 2, () -> {
			searchFocused = true;
			textClick(searchEditor(), sx + 17, 0.7f);
		});
	}

	private boolean selected(Object item) {
		if (item instanceof Page p) return page == p;
		return page == Page.GROUP && group == item;
	}

	private String label(Object item) {
		if (item == Page.PROFILE) return "Profile";
		if (item == Page.CONFIGS) return "Configs";
		return groupTitle((Category.Group) item);
	}

	private String iconOf(Object item) {
		if (item == Page.CONFIGS) return "layers";
		return groupIcon((Category.Group) item);
	}

	// ---------------------------------------------------------------- pages

	private void header(GuiGraphics context, String title, String subtitle) {
		glow(context, MARGIN + tw(title, 1.75f, true) / 2, 53, tw(title, 1.75f, true) * 1.8f + 40, 46, fade(accent(), 0.13f));
		text(context, title, MARGIN, 46, 1.75f, TEXT, true);
		text(context, subtitle, MARGIN, 64, 0.76f, MUTED, false);
	}

	private void pageContent(GuiGraphics context) {
		float top = TOP, bottom = canvasH - 22;
		boolean searching = !search.isBlank();
		tag = searching ? "search" : page + "/" + (page == Page.GROUP ? group : page == Page.CONFIGS ? discover : "");
		if (!tag.equals(contentKey)) {
			contentKey = tag;
			contentAt = System.nanoTime();
		}
		// A new page's title slides in from the left
		float h = Math.min(1, (System.nanoTime() - contentAt) / 1e9f / 0.3f);
		float he = 1 - (float) Math.pow(1 - h, 3);
		StarDraw.alpha = global * he;
		context.pose().pushMatrix();
		context.pose().translate(-10 * (1 - he), 0);
		if (searching) header(context, "Search", "Everything that matches \"" + search.trim() + "\"");
		else switch (page) {
			case PROFILE -> header(context, "Profile", "You, and what you've got going");
			case GROUP -> header(context, groupTitle(group), groupSubtitle(group));
			case CONFIGS -> {
				header(context, "Configs", "Save your setups and switch between them");
				configsHeader(context);
				if (!discover) {
					yourSetup(context, top);
					top += 44;
				}
			}
		}
		if (page == Page.GROUP && group == Category.Group.HUD && !searching)
			button(context, "Edit HUD layout", "hud", canvasW - MARGIN, 50, 17, true, true, () -> hudEditing = true);
		context.pose().popMatrix();
		StarDraw.alpha = global;

		viewHeight = bottom - top;
		scroll = Math.max(0, Math.min(scroll, Math.max(0, contentHeight - viewHeight)));
		smooth += (scroll - smooth) * (1 - (float) Math.exp(-dt * 16));
		if (Math.abs(scroll - smooth) < 0.2f) smooth = scroll;
		clipY1 = top;
		clipY2 = bottom;
		context.enableScissor(0, Math.round(top - 4), (int) Math.ceil(canvasW), Math.round(bottom));
		float y = top - smooth;
		float end;
		if (searching) end = cards(context, searchResults(), MARGIN, canvasW - MARGIN, y, 4, "Nothing found");
		else end = switch (page) {
			case PROFILE -> profile(context, y);
			case GROUP -> cards(context, modules(group), MARGIN, canvasW - MARGIN, y, 4, "Nothing here");
			case CONFIGS -> discover ? discoverGrid(context, y) : library(context, y);
		};
		context.disableScissor();
		StarDraw.alpha = global;
		contentHeight = end - y;
		clipY1 = -1e9f;
		clipY2 = 1e9f;
		if (contentHeight > viewHeight) {
			float barH = Math.max(14, viewHeight * viewHeight / contentHeight);
			float barY = top + (viewHeight - barH) * smooth / Math.max(1, contentHeight - viewHeight);
			StarDraw.rect(context, canvasW - 12, barY, canvasW - 10, barY + barH, 1, 0x40FFFFFF);
		}
	}

	/** Module cards, {@code cols} to a row. Returns where they end. */
	private float cards(GuiGraphics context, List<Module> list, float x1, float x2, float y, int cols, String empty) {
		float base = StarDraw.alpha;
		if (list.isEmpty()) {
			float[] p = place(new Key(tag, empty), 0, 0);
			StarDraw.alpha = base * p[0];
			textCenter(context, empty, (x1 + x2) / 2, y + 30 + p[2], 0.8f, MUTED, false);
			StarDraw.alpha = base;
			return y + 60;
		}
		float cw = (x2 - x1 - GAP * (cols - 1)) / cols;
		for (int i = 0; i < list.size(); i++) {
			Module m = list.get(i);
			float[] p = place(new Key(tag + cols, m), (i % cols) * (cw + GAP), (i / cols) * (CARD_H + GAP));
			StarDraw.alpha = base * p[0];
			card(context, m, x1 + p[1], y + p[2], cw);
		}
		StarDraw.alpha = base;
		return y + ((list.size() + cols - 1) / cols) * (CARD_H + GAP);
	}

	private void card(GuiGraphics context, Module m, float x, float y, float w) {
		if (y + CARD_H < clipY1 || y > clipY2) return;
		boolean hover = over(x, y, x + w, y + CARD_H) && modal == Modal.NONE;
		float hv = ease(new Key("card", m), hover, 14);
		boolean page = settingsOnly(m);
		float on = ease(new Key("on", m), !page && m.isEnabled(), 12);
		context.pose().pushMatrix();
		context.pose().translate(0, -1.2f * hv);
		if (on > 0.01f) glow(context, x + w / 2, y + CARD_H / 2 + 3, w * 1.35f, CARD_H * 2.1f, fade(accent(), 0.16f * on));
		if (hv > 0.01f) glow(context, x + w / 2, y + CARD_H / 2, w * 1.3f, CARD_H * 2f, fade(StarDraw.lerp(GLOW_A, 0xFFFFFFFF, 0.5f), 0.07f * hv));
		panel(context, x, y, x + w, y + CARD_H, 7, StarDraw.lerp(CARD, CARD_HOVER, hv), StarDraw.lerp(StarDraw.lerp(BORDER, BORDER_HOVER, hv), fade(accent(), 0.55f), on * 0.8f));
		// Icon
		float ix = x + 9, iy = y + 9, is = 19;
		if (on > 0.01f) glow(context, ix + is / 2, iy + is / 2, is * 2.4f, is * 2.4f, fade(accent(), 0.4f * on));
		StarDraw.rect(context, ix, iy, ix + is, iy + is, 5.5f, 0x1AFFFFFF);
		if (on > 0.01f) StarDraw.gradient(context, ix, iy, ix + is, iy + is, 5.5f, fade(accentLeft(), on), fade(accentRight(), on));
		icon(context, moduleIcon(m), ix + is / 2, iy + is / 2, 10, StarDraw.lerp(StarDraw.lerp(0xFFB9B4C6, 0xFFFFFFFF, hv * 0.5f), onAccent(), on));
		// Switch, or an arrow for the ones that open a page
		float right = x + w - 9;
		if (page) icon(context, "chevron", right - 4, y + 15, 7, StarDraw.lerp(FAINT, TEXT, hv));
		else {
			toggle(context, right - 21, y + 10, 21, 11.5f, on);
			if (!m.getSettings().isEmpty()) icon(context, "sliders", right - 21 - 10, y + 15.7f, 7, fade(0xFFFFFFFF, 0.28f + 0.3f * hv));
		}
		String name = displayName(m);
		if (m.getKey() >= 0 && m.getKeys().size() > 0) {
			String key = keyName(m.getKey());
			float kw = tw(key, 0.56f, true) + 7;
			float nx = x + 9 + Math.min(tw(name, 0.88f, true), w - 30 - kw) + 4;
			StarDraw.rect(context, nx, y + 33.2f, nx + kw, y + 41.2f, 2.5f, 0x18FFFFFF);
			text(context, key, nx + 3.5f, y + 35.4f, 0.56f, MUTED, true);
		}
		text(context, ellipsize(name, w - 18, 0.88f, true), x + 9, y + 33.5f, 0.88f, TEXT, true);
		text(context, ellipsize(displayDescription(m), w - 18, 0.66f, false), x + 9, y + 43.5f, 0.66f, MUTED, false);
		if (bindingModule == m && modal == Modal.NONE) {
			StarDraw.rect(context, x, y, x + w, y + CARD_H, 7, 0xC0100D16);
			textCenter(context, "Press a key...  (Esc clears)", x + w / 2, y + CARD_H / 2 - 3, 0.72f, accent(), true);
		}
		context.pose().popMatrix();
		hit(x, y, x + w, y + CARD_H, () -> {
			if (page) openSettings(m);
			else m.toggle();
		}, () -> openSettings(m), () -> {
			if (!page) bindingModule = m;
		});
	}

	private record Key(String kind, Object of) {
	}

	// ---------------------------------------------------------------- profile

	private float profile(GuiGraphics context, float y) {
		Minecraft mc = Minecraft.getInstance();
		String name = mc.getUser() != null ? mc.getUser().getName() : "you";
		float lw = 150, lx = MARGIN, lh = 210;
		panel(context, lx, y, lx + lw, y + lh, 9, CARD, BORDER);
		StarDraw.circle(context, lx + 14, y + 15, 2, accent());
		text(context, String.join(" ", dev.femboyware.module.theme.BrandingModule.name().toUpperCase(java.util.Locale.ROOT).split("")) + "   I D", lx + 20, y + 12.6f, 0.55f, MUTED, true);
		float cx = lx + lw / 2, cy = y + 82;
		double t = (System.nanoTime() - openedAt) / 1e9;
		// A little moon going round the avatar
		for (int i = 0; i < 60; i++) {
			double a = i / 60.0 * Math.PI * 2;
			float px = cx + (float) Math.cos(a) * 54, py = cy + (float) Math.sin(a) * 12 + 4;
			if (Math.sin(a) < 0) StarDraw.circle(context, px, py, 0.5f, 0x40FFFFFF);
		}
		// The moon: on the far side of its orbit it goes behind the avatar, smaller and dimmer
		double moon = t * 0.6;
		float moonX = cx + (float) Math.cos(moon) * 54, moonY = cy + (float) Math.sin(moon) * 12 + 4;
		float near = 0.5f + 0.5f * (float) Math.sin(moon);
		float moonR = 1.5f + near, moonA = 0.55f + 0.45f * near;
		if (Math.sin(moon) < 0) StarDraw.circle(context, moonX, moonY, moonR, fade(0xFFFFFFFF, moonA));
		StarDraw.gradient(context, cx - 40, cy - 40, cx + 40, cy + 40, 40, accentLeft(), accentRight());
		String letter = name.isEmpty() ? "?" : name.substring(0, 1).toUpperCase(Locale.ROOT);
		textCenter(context, letter, cx, cy - 15, 4f, onAccent(), true);
		for (int i = 0; i < 60; i++) {
			double a = i / 60.0 * Math.PI * 2;
			float px = cx + (float) Math.cos(a) * 54, py = cy + (float) Math.sin(a) * 12 + 4;
			if (Math.sin(a) >= 0) StarDraw.circle(context, px, py, 0.5f, 0x60FFFFFF);
		}
		if (Math.sin(moon) >= 0) StarDraw.circle(context, moonX, moonY, moonR, fade(0xFFFFFFFF, moonA));
		textCenter(context, name, cx, y + 136, 1.15f, TEXT, true);
		String userTag = dev.femboyware.module.theme.BrandingModule.name() + " user";
		float tagW = tw(userTag, 0.66f, false) + 10;
		icon(context, "sparkle", cx - tagW / 2 + 3, y + 153.5f, 6, accent());
		text(context, userTag, cx - tagW / 2 + 9, y + 151.5f, 0.66f, accent(), false);
		int on = 0;
		for (Module m : FemboyWare.getModules().getModules()) if (m.isEnabled() && !settingsOnly(m)) on++;
		int favs = 0;
		for (Module m : FemboyWare.getModules().getModules()) if (module.isFavorite(m)) favs++;
		String[][] stats = {{String.valueOf(on), "MODULES ON"}, {String.valueOf(favs), "FAVOURITES"}, {String.valueOf(FemboyWare.getConfig().profileNames().size()), "CONFIGS"}};
		context.fill(Math.round(lx + 10), Math.round(y + 168), Math.round(lx + lw - 10), Math.round(y + 168) + 1, 0x14FFFFFF);
		for (int i = 0; i < 3; i++) {
			float sx = lx + lw / 6 + i * lw / 3;
			textCenter(context, stats[i][0], sx, y + 176, 0.9f, TEXT, true);
			textCenter(context, stats[i][1], sx, y + 189, 0.5f, FAINT, true);
		}

		// Stat cards
		float rx = lx + lw + GAP, rw = canvasW - MARGIN - rx;
		long secs = (System.currentTimeMillis() - STARTED) / 1000;
		String played = secs >= 3600 ? secs / 3600 + "h " + (secs % 3600) / 60 + "m" : secs / 60 + "m";
		String server = mc.getCurrentServer() != null ? mc.getCurrentServer().ip : mc.hasSingleplayerServer() ? "Singleplayer" : "Menu";
		String[][] cardsText = {{"clock", "PLAYTIME", played, "this session"}, {"bolt", "MODULES ON", String.valueOf(on), "right now"},
			{"globe", "SERVER", server, mc.player != null && mc.getConnection() != null && mc.getConnection().getPlayerInfo(mc.player.getUUID()) != null
				? mc.getConnection().getPlayerInfo(mc.player.getUUID()).getLatency() + " ms" : "not connected"},
			{"chart", "FPS", String.valueOf(mc.getFps()), "frames a second"}};
		float scw = (rw - GAP * 3) / 4;
		for (int i = 0; i < 4; i++) {
			float sx = rx + i * (scw + GAP);
			panel(context, sx, y, sx + scw, y + 50, 8, CARD, BORDER);
			StarDraw.rect(context, sx + 9, y + 9, sx + 21, y + 21, 3.5f, 0x1AFFFFFF);
			icon(context, cardsText[i][0], sx + 15, y + 15, 7, 0xFFD0CCDA);
			text(context, cardsText[i][1], sx + 26, y + 12.6f, 0.55f, MUTED, true);
			text(context, ellipsize(cardsText[i][2], scw - 18, 1.15f, true), sx + 9, y + 27, 1.15f, TEXT, true);
			text(context, ellipsize(cardsText[i][3], scw - 18, 0.6f, false), sx + 9, y + 40, 0.6f, MUTED, false);
		}
		float gy = y + 50 + GAP + 6;
		text(context, "Turned on", rx, gy, 0.9f, TEXT, true);
		text(context, "Everything running right now", rx, gy + 11, 0.62f, MUTED, false);
		List<Module> enabled = new ArrayList<>();
		for (Module m : FemboyWare.getModules().getModules()) if (m.isEnabled() && !settingsOnly(m) && !LarpOnlyModule.hides(m)) enabled.add(m);
		float end = cards(context, enabled, rx, canvasW - MARGIN, gy + 24, 3, "Nothing's on yet");
		return Math.max(end, y + lh + 10);
	}

	// ---------------------------------------------------------------- configs

	private void configsHeader(GuiGraphics context) {
		float y = 49, h = 17;
		float right = canvasW - MARGIN;
		if (!discover) {
			right -= button(context, "New config", "plus", right, y, h, true, true, () -> openModal(Modal.NAME)) + 5;
			right -= button(context, "Import", "import", right, y, h, false, true, () -> openModal(Modal.IMPORT)) + 8;
		} else {
			right -= button(context, "Share yours", "share", right, y, h, true, true, () -> {
				openModal(Modal.PUBLISH);
			}) + 5;
			float fw = 110;
			float fx = right - fw;
			boolean focused = focusedField == 10;
			StarDraw.rect(context, fx, y, fx + fw, y + h, h / 2, focused ? 0x22FFFFFF : 0x14FFFFFF);
			StarDraw.outline(context, fx, y, fx + fw, y + h, h / 2, focused ? fade(accent(), 0.7f) : 0x14FFFFFF, 1);
			icon(context, "search", fx + 9, y + h / 2, 6.5f, MUTED);
			String shown = discoverSearch.isEmpty() ? "Search configs" : discoverSearch.toString();
			boxText(context, bufferEditor(discoverSearch), discoverSearch.toString(), shown, fx + 16, fx + fw - 10, y, y + h, y + h / 2 - 2.8f, 0.68f, focused);
			hit(fx, y, fx + fw, y + h, () -> {
				focusedField = 10;
				textClick(bufferEditor(discoverSearch), fx + 16, 0.68f);
			});
			right = fx - 8;
		}
		// Library | Discover
		String[] tabs = {"Library", "Discover"};
		String[] icons = {"library", "compass"};
		float[] ws = new float[2];
		float total = 4;
		for (int i = 0; i < 2; i++) {
			ws[i] = tw(tabs[i], 0.72f, true) + 26;
			total += ws[i];
		}
		float x = right - total;
		StarDraw.rect(context, x, y, x + total, y + h, h / 2, 0x16FFFFFF);
		StarDraw.outline(context, x, y, x + total, y + h, h / 2, 0x14FFFFFF, 1);
		float sx = x + 2;
		for (int i = 0; i < 2; i++) {
			boolean sel = (i == 1) == discover;
			float s = ease("cfgtab" + i, sel, 14);
			if (s > 0.01f) StarDraw.gradient(context, sx, y + 2, sx + ws[i], y + h - 2, (h - 4) / 2, fade(accentLeft(), s), fade(accentRight(), s));
			icon(context, icons[i], sx + 10, y + h / 2, 7, StarDraw.lerp(MUTED, onAccent(), s));
			text(context, tabs[i], sx + 16, y + h / 2 - 2.9f, 0.72f, StarDraw.lerp(MUTED, onAccent(), s), true);
			boolean toDiscover = i == 1;
			hit(sx, y, sx + ws[i], y + h, () -> {
				discover = toDiscover;
				scroll = smooth = 0;
				focusedField = -1;
				if (toDiscover) refreshDiscover(false);
			});
			sx += ws[i];
		}
	}

	private ConfigsModule configs() {
		return FemboyWare.getModules().get(ConfigsModule.class);
	}

	private void yourSetup(GuiGraphics context, float y) {
		float x1 = MARGIN, x2 = canvasW - MARGIN, h = 36;
		panel(context, x1, y, x2, y + h, 8, CARD, BORDER);
		StarDraw.rect(context, x1 + 9, y + 8, x1 + 29, y + 28, 5.5f, 0x1AFFFFFF);
		icon(context, "layers", x1 + 19, y + 18, 10, 0xFFD0CCDA);
		String current = configs().getInfo();
		text(context, "Your setup", x1 + 36, y + 10, 0.9f, TEXT, true);
		text(context, current == null ? "Not saved as a config yet" : "Using " + current, x1 + 36, y + 21.5f, 0.64f, MUTED, false);
		button(context, "Save as config", "save", x2 - 9, y + 9.5f, 17, true, true, () -> {
			openModal(Modal.NAME);
			if (current != null) nameField.append(current);
		});
	}

	private int[] info(String name) {
		Path path = ConfigManager.profiles().resolve(name + ".json");
		try {
			long modified = Files.getLastModifiedTime(path).toMillis();
			int[] cached = configInfo.get(name);
			if (cached != null && cached[1] == (int) (modified / 1000)) return cached;
			int count = 0;
			JsonElement e = JsonParser.parseString(Files.readString(path));
			if (e.isJsonObject()) {
				for (Map.Entry<String, JsonElement> entry : e.getAsJsonObject().entrySet()) {
					if (entry.getValue().isJsonObject() && entry.getValue().getAsJsonObject().has("enabled")
						&& entry.getValue().getAsJsonObject().get("enabled").getAsBoolean()) count++;
				}
			}
			int[] info = {count, (int) (modified / 1000)};
			configInfo.put(name, info);
			return info;
		} catch (Exception e) {
			return new int[]{0, 0};
		}
	}

	private static String ago(int seconds) {
		if (seconds == 0) return "";
		long days = (System.currentTimeMillis() / 1000 - seconds) / 86400;
		return days <= 0 ? "saved today" : days == 1 ? "saved yesterday" : "saved " + days + " days ago";
	}

	/** A config's picture: a little patch of starry sky, its colours picked from the name. */
	private void banner(GuiGraphics context, String seed, float x1, float y1, float x2, float y2) {
		int h = seed.hashCode();
		int[] palette = {0xFF4A1B7A, 0xFF7A1F6B, 0xFF1F2F7A, 0xFF5A1F9A, 0xFF8A2A5A, 0xFF23206A, 0xFF6A2AA0};
		int a = palette[Math.floorMod(h, palette.length)], b = palette[Math.floorMod(h >> 5, palette.length)];
		StarDraw.gradient(context, x1, y1, x2, y2 + 8, 7, a, b);
		context.fill(Math.round(x1), Math.round(y2), Math.round(x2), Math.round(y2 + 8), 0xFF15111D);
		Random random = new Random(h);
		for (int i = 0; i < 22; i++) {
			float sx = x1 + 4 + random.nextFloat() * (x2 - x1 - 8), sy = y1 + 4 + random.nextFloat() * (y2 - y1 - 8);
			StarDraw.circle(context, sx, sy, random.nextFloat() < 0.2f ? 0.9f : 0.5f, fade(0xFFFFFFFF, 0.4f + random.nextFloat() * 0.6f));
		}
		// A planet with a ring
		float px = x1 + (0.3f + random.nextFloat() * 0.4f) * (x2 - x1), py = y1 + (y2 - y1) * 0.52f;
		StarDraw.circle(context, px, py, 7, 0xFFE8E4F0);
		StarDraw.circle(context, px - 1.5f, py - 1.5f, 5, 0xFFFFFFFF);
		for (int i = 0; i < 40; i++) {
			double ang = i / 40.0 * Math.PI * 2;
			StarDraw.circle(context, px + (float) Math.cos(ang) * 13, py + (float) Math.sin(ang) * 3.2f, 0.6f, fade(0xFFFFFFFF, Math.sin(ang) > 0 ? 0.9f : 0.3f));
		}
	}

	private float library(GuiGraphics context, float y) {
		List<String> names = FemboyWare.getConfig().profileNames();
		if (names.isEmpty()) {
			float cx = canvasW / 2, cy = y + 50;
			StarDraw.circle(context, cx, cy, 13, 0x1AFFFFFF);
			icon(context, "layers", cx, cy, 11, 0xFFD0CCDA);
			textCenter(context, "No configs yet", cx, cy + 20, 0.95f, TEXT, true);
			textCenter(context, "A config keeps your whole setup, so you can switch between setups in a click.", cx, cy + 32, 0.66f, MUTED, false);
			float bw1 = tw("New config", 0.72f, true) + 27, bw2 = tw("Import", 0.72f, true) + 27;
			float bx = cx - (bw1 + bw2 + 5) / 2;
			button(context, "New config", "plus", bx, cy + 45, 17, true, false, () -> openModal(Modal.NAME));
			button(context, "Import", "import", bx + bw1 + 5, cy + 45, 17, false, false, () -> openModal(Modal.IMPORT));
			return y + 120;
		}
		int cols = 4;
		float cw = (canvasW - 2 * MARGIN - GAP * (cols - 1)) / cols, ch = 98;
		String current = configs().getInfo();
		float base = StarDraw.alpha;
		for (int i = 0; i < names.size(); i++) {
			String name = names.get(i);
			float[] p = place(new Key("cfg", name), (i % cols) * (cw + GAP), (i / cols) * (ch + GAP));
			StarDraw.alpha = base * p[0];
			float x = MARGIN + p[1], cy = y + p[2];
			if (cy + ch < clipY1 || cy > clipY2) continue;
			boolean hover = over(x, cy, x + cw, cy + ch) && modal == Modal.NONE;
			float hv = ease(new Key("cfg", name), hover, 14);
			boolean using = name.equals(current);
			panel(context, x, cy, x + cw, cy + ch, 8, StarDraw.lerp(CARD, CARD_HOVER, hv), using ? fade(accent(), 0.7f) : StarDraw.lerp(BORDER, BORDER_HOVER, hv));
			banner(context, name, x + 1, cy + 1, x + cw - 1, cy + 58);
			int[] info = info(name);
			text(context, ellipsize(name, cw - 60, 0.88f, true), x + 9, cy + 66, 0.88f, TEXT, true);
			text(context, info[0] + " modules" + (info[1] == 0 ? "" : "  ·  " + ago(info[1])), x + 9, cy + 78, 0.6f, MUTED, false);
			if (using) button(context, "In use", "check", x + cw - 9, cy + 69, 15, false, true, null);
			else button(context, "Load", null, x + cw - 9, cy + 69, 15, true, true, () -> {
				configs().load(name);
				showToast("Switched to \"" + name + "\"", null);
			});
			if (hv > 0.05f) {
				float bx = x + cw - 9 - 13;
				smallCircle(context, "trash", bx, cy + 8, hv, () -> {
					if (FemboyWare.getConfig().deleteProfile(name)) showToast("Deleted \"" + name + "\"", null);
				});
				smallCircle(context, "share", bx - 16, cy + 8, hv, () -> exportProfile(name));
			}
		}
		return y + ((names.size() + cols - 1) / cols) * (ch + GAP);
	}

	private void smallCircle(GuiGraphics context, String iconName, float x, float y, float alpha, Runnable action) {
		boolean hover = over(x, y, x + 13, y + 13);
		StarDraw.circle(context, x + 6.5f, y + 6.5f, 6.5f, fade(hover ? 0xD0302838 : 0xA0181420, alpha));
		icon(context, iconName, x + 6.5f, y + 6.5f, 6.5f, fade(0xFFFFFFFF, alpha));
		hit(x, y, x + 13, y + 13, action);
	}

	private void exportProfile(String name) {
		FilePicker.saveAs("Export " + name, "femboyware configs", "json", name + ".json", path -> {
			try {
				// Passwords stay out: load-free copy without secret settings isn't possible from the file, so
				// export what's saved, which never holds account tokens (those live in their own file)
				Files.copy(ConfigManager.profiles().resolve(name + ".json"), path, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
				ChatUtil.info("Exported " + name + " to " + path);
			} catch (Exception e) {
				ChatUtil.info("Couldn't export " + name + ": " + e.getMessage());
			}
		});
	}

	private void refreshDiscover(boolean force) {
		if (fetching || (!force && System.currentTimeMillis() - fetchedAt < 30_000)) return;
		fetching = true;
		fetchedAt = System.currentTimeMillis();
		if (listings.isEmpty()) discoverStatus = "Loading...";
		ConfigMarket.list().whenComplete((found, error) -> Minecraft.getInstance().execute(() -> {
			fetching = false;
			if (error != null) {
				discoverStatus = "Couldn't reach the marketplace: " + ConfigMarket.reason(error);
				return;
			}
			listings = found;
			discoverStatus = found.isEmpty() ? "Nobody has shared a config yet. Be the first with Share yours." : "";
		}));
	}

	private String libraryName(ConfigMarket.Listing l) {
		String name = ConfigManager.clean(l.name() + " by " + l.author());
		return name.isEmpty() ? "marketplace " + l.id() : name;
	}

	private float discoverGrid(GuiGraphics context, float y) {
		String q = discoverSearch.toString().trim().toLowerCase(Locale.ROOT);
		List<ConfigMarket.Listing> shown = new ArrayList<>();
		for (ConfigMarket.Listing l : listings) {
			if (q.isEmpty() || l.name().toLowerCase(Locale.ROOT).contains(q) || l.author().toLowerCase(Locale.ROOT).contains(q)
				|| l.description().toLowerCase(Locale.ROOT).contains(q)) shown.add(l);
		}
		if (shown.isEmpty()) {
			String why = listings.isEmpty() ? discoverStatus : "No configs match \"" + q + "\"";
			float cy = y + 40;
			StarDraw.circle(context, canvasW / 2, cy, 13, 0x1AFFFFFF);
			icon(context, "compass", canvasW / 2, cy, 11, 0xFFD0CCDA);
			int line = 0;
			for (String s : wrap(why, 300, 0.7f)) textCenter(context, s, canvasW / 2, cy + 22 + 10 * line++, 0.7f, MUTED, false);
			if (!fetching) button(context, "Try again", "reset", canvasW / 2 + (tw("Try again", 0.72f, true) + 27) / 2, cy + 26 + 10 * line, 17, false, true, () -> refreshDiscover(true));
			return y + 110;
		}
		Set<String> have = new HashSet<>(FemboyWare.getConfig().profileNames());
		int cols = 4;
		float cw = (canvasW - 2 * MARGIN - GAP * (cols - 1)) / cols, ch = 104;
		float base = StarDraw.alpha;
		for (int i = 0; i < shown.size(); i++) {
			ConfigMarket.Listing l = shown.get(i);
			float[] p = place(new Key("market", l.id()), (i % cols) * (cw + GAP), (i / cols) * (ch + GAP));
			StarDraw.alpha = base * p[0];
			float x = MARGIN + p[1], cy = y + p[2];
			if (cy + ch < clipY1 || cy > clipY2) continue;
			boolean hover = over(x, cy, x + cw, cy + ch) && modal == Modal.NONE;
			float hv = ease(new Key("market", l.id()), hover, 14);
			panel(context, x, cy, x + cw, cy + ch, 8, StarDraw.lerp(CARD, CARD_HOVER, hv), StarDraw.lerp(BORDER, BORDER_HOVER, hv));
			banner(context, l.id() + l.name(), x + 1, cy + 1, x + cw - 1, cy + 60);
			icon(context, "download", x + 10, cy + 53, 6, 0xE0FFFFFF);
			text(context, String.valueOf(l.downloads()), x + 15, cy + 50.6f, 0.6f, 0xE0FFFFFF, true);
			text(context, ellipsize(l.name(), cw - 62, 0.88f, true), x + 9, cy + 68, 0.88f, TEXT, true);
			StarDraw.circle(context, x + 12.5f, cy + 84, 3.5f, 0x30FFFFFF);
			icon(context, "person", x + 12.5f, cy + 84, 5, 0xFFD0CCDA);
			text(context, ellipsize(l.author(), cw - 70, 0.62f, false), x + 19, cy + 81.6f, 0.62f, MUTED, false);
			if (!l.description().isBlank()) text(context, ellipsize(l.description(), cw - 18, 0.58f, false), x + 9, cy + 92.5f, 0.58f, FAINT, false);
			boolean added = have.contains(libraryName(l));
			if (added) button(context, "Added", "check", x + cw - 9, cy + 70, 15, false, true, () -> configs().load(libraryName(l)));
			else button(context, "Get", "download", x + cw - 9, cy + 70, 15, false, true, () -> get(l));
			if (hv > 0.05f && ConfigMarket.mine(l.id())) smallCircle(context, "trash", x + cw - 22, cy + 8, hv, () -> ConfigMarket.delete(l.id())
				.whenComplete((ok, error) -> Minecraft.getInstance().execute(() -> {
					if (error != null) showToast("Couldn't delete it: " + ConfigMarket.reason(error), null);
					else {
						showToast("Took \"" + l.name() + "\" off Discover", null);
						refreshDiscover(true);
					}
				})));
		}
		return y + ((shown.size() + cols - 1) / cols) * (ch + GAP);
	}

	/** Downloads a shared config into your library (it isn't switched to until you Load it). */
	private void get(ConfigMarket.Listing l) {
		showToast("Getting \"" + l.name() + "\"...", null);
		ConfigMarket.download(l.id()).whenComplete((json, error) -> Minecraft.getInstance().execute(() -> {
			if (error != null) {
				showToast("Couldn't get it: " + ConfigMarket.reason(error), null);
				return;
			}
			if (!looksLikeConfig(json)) {
				showToast("That isn't a femboyware config", null);
				return;
			}
			String name = libraryName(l);
			try {
				Files.createDirectories(ConfigManager.profiles());
				Files.writeString(ConfigManager.profiles().resolve(name + ".json"), json.toString());
				showToast("Added \"" + l.name() + "\" to your library", name);
			} catch (Exception e) {
				showToast("Couldn't save it: " + e.getMessage(), null);
			}
		}));
	}

	private static boolean looksLikeConfig(JsonObject root) {
		for (Module m : FemboyWare.getModules().getModules()) if (root.has(m.getName()) && root.get(m.getName()).isJsonObject()) return true;
		return false;
	}

	// ---------------------------------------------------------------- footer, toast

	private void footer(GuiGraphics context) {
		String hint;
		if (!search.isBlank()) hint = "Click to toggle  ·  Right-click for settings  ·  Esc clears the search";
		else hint = switch (page) {
			case PROFILE -> "Right-click a module for settings  ·  Esc to close";
			case GROUP -> "Click to toggle  ·  Right-click for settings  ·  Middle-click to bind  ·  Esc to close";
			case CONFIGS -> discover ? "Get adds a config to your library  ·  Esc to close" : "Load switches to a config  ·  Ctrl+V to import  ·  Esc to close";
		};
		textCenter(context, hint, canvasW / 2, canvasH - 13, 0.6f, FAINT, false);
	}

	private void toast(GuiGraphics context) {
		if (toast == null) return;
		float t = (System.nanoTime() - toastAt) / 1e9f;
		if (t > 4.5f) {
			toast = null;
			return;
		}
		float a = Math.min(1, t / 0.2f) * Math.min(1, (4.5f - t) / 0.4f);
		float w = tw(toast, 0.72f, true) + 34 + (toastLoad != null ? tw("Load", 0.68f, true) + 20 : 0);
		float x = canvasW / 2 - w / 2, y = canvasH - 44 + 6 * (1 - a), h = 20;
		StarDraw.rect(context, x, y, x + w, y + h, h / 2, fade(0xF01A1622, a));
		StarDraw.outline(context, x, y, x + w, y + h, h / 2, fade(0x30FFFFFF, a), 1);
		StarDraw.circle(context, x + 11, y + h / 2, 6, fade(0x30FFFFFF, a));
		icon(context, "download", x + 11, y + h / 2, 6, fade(accent(), a));
		text(context, toast, x + 21, y + h / 2 - 2.9f, 0.72f, fade(TEXT, a), true);
		if (toastLoad != null) {
			String load = toastLoad;
			float bw = tw("Load", 0.68f, true) + 14, bx = x + w - bw - 3;
			StarDraw.rect(context, bx, y + 3, bx + bw, y + h - 3, (h - 6) / 2, fade(0x22FFFFFF, a));
			text(context, "Load", bx + 7, y + h / 2 - 2.8f, 0.68f, fade(TEXT, a), true);
			hit(bx, y + 3, bx + bw, y + h - 3, () -> {
				configs().load(load);
				toast = null;
			});
		}
	}

	// ---------------------------------------------------------------- dialogs

	/** The window a dialog sits in; returns its left, top, right. */
	private float[] modalFrame(GuiGraphics context, float w, float h, String iconName, String title, String subtitle) {
		float x1 = canvasW / 2 - w / 2, y1 = Math.max(20, canvasH / 2 - h / 2), x2 = x1 + w;
		hit(x1, y1, x2, y1 + h, () -> {
		});
		glow(context, (x1 + x2) / 2, y1 + h / 2, (x2 - x1) * 1.5f, h * 1.6f, fade(accent(), 0.12f));
		panel(context, x1, y1, x2, y1 + h, 10, MODAL, 0x26FFFFFF);
		context.fillGradient(Math.round(x1 + 10), Math.round(y1 + 1), Math.round(x2 - 10), Math.round(y1 + 50), 0x0CFFFFFF, 0x00FFFFFF);
		float tx = x1 + 15;
		if (iconName != null) {
			StarDraw.rect(context, x1 + 15, y1 + 14, x1 + 39, y1 + 38, 7, 0x22FFFFFF);
			icon(context, iconName, x1 + 27, y1 + 26, 11, TEXT);
			tx = x1 + 47;
		}
		text(context, title, tx, y1 + (iconName != null ? 16 : 15), 1.15f, TEXT, true);
		if (subtitle != null) text(context, ellipsize(subtitle, w - (tx - x1) - 36, 0.68f, false), tx, y1 + (iconName != null ? 30 : 29), 0.68f, MUTED, false);
		float cx = x2 - 22, cy = y1 + 22;
		boolean hover = over(cx - 7, cy - 7, cx + 7, cy + 7);
		StarDraw.circle(context, cx, cy, 7, hover ? 0x30FFFFFF : 0x16FFFFFF);
		icon(context, "close", cx, cy, 6, TEXT);
		hit(cx - 7, cy - 7, cx + 7, cy + 7, this::closeModal);
		return new float[]{x1, y1, x2};
	}

	private void field(GuiGraphics context, float x1, float y, float x2, StringBuilder value, String placeholder, int index) {
		boolean focused = focusedField == index;
		float h = 18;
		StarDraw.rect(context, x1, y, x2, y + h, 6, focused ? 0x20FFFFFF : 0x12FFFFFF);
		StarDraw.outline(context, x1, y, x2, y + h, 6, focused ? fade(accent(), 0.8f) : 0x16FFFFFF, 1);
		String shown = value.isEmpty() ? placeholder : value.toString();
		boxText(context, bufferEditor(value), value.toString(), placeholder, x1 + 7, x2 - 9, y, y + h, y + h / 2 - 2.9f, 0.72f, focused);
		hit(x1, y, x2, y + h, () -> {
			focusedField = index;
			typingSetting = null;
			textClick(bufferEditor(value), x1 + 7, 0.72f);
		});
	}

	private void nameModal(GuiGraphics context) {
		float[] f = modalFrame(context, 250, 108, "save", "Save as config", "Keeps everything as it is now, under a name");
		field(context, f[0] + 15, f[1] + 50, f[2] - 15, nameField, "Name your config", 0);
		button(context, "Save", "save", f[2] - 15, f[1] + 80, 17, true, true, this::saveNamed);
		button(context, "Cancel", null, f[2] - 15 - tw("Save", 0.72f, true) - 34, f[1] + 80, 17, false, true, this::closeModal);
	}

	private void saveNamed() {
		String name = ConfigManager.clean(nameField.toString());
		if (name.isEmpty()) {
			showToast("Type a name first", null);
			return;
		}
		configs().save(name);
		closeModal();
		showToast("Saved \"" + name + "\" to your library", null);
	}

	private void importModal(GuiGraphics context) {
		float[] f = modalFrame(context, 270, 130, null, "Import a config", "Paste a config someone sent you, or pick the file");
		float x1 = f[0] + 15, x2 = f[2] - 15, y = f[1] + 46, h = 34;
		boolean hover = over(x1, y, x2, y + h);
		StarDraw.rect(context, x1, y, x2, y + h, 8, hover ? 0x16FFFFFF : 0x0CFFFFFF);
		// A dashed rim
		for (float dx = x1 + 8; dx < x2 - 8; dx += 6) {
			context.fill(Math.round(dx), Math.round(y), Math.round(dx + 3), Math.round(y) + 1, 0x30FFFFFF);
			context.fill(Math.round(dx), Math.round(y + h) - 1, Math.round(dx + 3), Math.round(y + h), 0x30FFFFFF);
		}
		StarDraw.circle(context, x1 + 17, y + h / 2, 8, 0x1CFFFFFF);
		icon(context, "import", x1 + 17, y + h / 2, 8, TEXT);
		text(context, "Paste a config", x1 + 31, y + 9, 0.8f, TEXT, true);
		text(context, "Click here or press Ctrl+V", x1 + 31, y + 20, 0.62f, MUTED, false);
		StarDraw.rect(context, x2 - 30, y + h / 2 - 5.5f, x2 - 9, y + h / 2 + 5.5f, 3, 0x16FFFFFF);
		textCenter(context, "Ctrl V", x2 - 19.5f, y + h / 2 - 2.4f, 0.56f, MUTED, true);
		hit(x1, y, x2, y + h, this::pasteConfig);
		float by = f[1] + 100;
		boolean fh = over(x1, by, x1 + 60, by + 17);
		icon(context, "save", x1 + 4, by + 8.5f, 7, fh ? TEXT : MUTED);
		text(context, "From a file", x1 + 11, by + 5.6f, 0.72f, fh ? TEXT : MUTED, true);
		hit(x1, by, x1 + 60, by + 17, () -> {
			closeModal();
			configs().importFile();
		});
		button(context, "Cancel", null, x2, by, 17, false, true, this::closeModal);
	}

	private void pasteConfig() {
		String clip = Minecraft.getInstance().keyboardHandler.getClipboard().trim();
		try {
			JsonElement e = JsonParser.parseString(clip);
			if (!e.isJsonObject() || !looksLikeConfig(e.getAsJsonObject())) throw new IllegalStateException();
			int n = 1;
			Set<String> have = new HashSet<>(FemboyWare.getConfig().profileNames());
			while (have.contains("Imported " + n)) n++;
			String name = "Imported " + n;
			Files.createDirectories(ConfigManager.profiles());
			Files.writeString(ConfigManager.profiles().resolve(name + ".json"), e.toString());
			closeModal();
			discover = false;
			showToast("Added \"" + name + "\" to your library", name);
		} catch (Exception ex) {
			showToast("What you copied isn't a femboyware config", null);
		}
	}

	private void publishModal(GuiGraphics context) {
		float[] f = modalFrame(context, 260, 136, "share", "Share yours", "Your setup as it is now, for every femboyware user");
		field(context, f[0] + 15, f[1] + 50, f[2] - 15, nameField, "Name it", 0);
		field(context, f[0] + 15, f[1] + 74, f[2] - 15, descField, "A line about it (optional)", 1);
		text(context, "Passwords are left out", f[0] + 15, f[1] + 112, 0.6f, FAINT, false);
		button(context, "Share", "share", f[2] - 15, f[1] + 106, 17, true, true, this::publish);
	}

	private void publish() {
		String name = nameField.toString().trim();
		if (name.isEmpty()) {
			showToast("Give it a name first", null);
			return;
		}
		Minecraft mc = Minecraft.getInstance();
		String author = mc.getUser() != null ? mc.getUser().getName() : "someone";
		closeModal();
		showToast("Sharing \"" + name + "\"...", null);
		ConfigMarket.post(name, author, descField.toString().trim(), FemboyWare.getConfig().snapshot(true)).whenComplete((id, error) -> mc.execute(() -> {
			if (error != null) showToast("Couldn't share it: " + ConfigMarket.reason(error), null);
			else {
				showToast("Shared \"" + name + "\" on Discover", null);
				refreshDiscover(true);
			}
		}));
	}

	// ---------------------------------------------------------------- a module's settings

	private static final float ROW = 30;

	private void settingsModal(GuiGraphics context) {
		Module m = settingsModule;
		if (m == null) {
			closeModal();
			return;
		}
		float w = 270;
		float bodyMax = canvasH - 40 - 52 - 28;
		float content = settingsHeight(m);
		float body = Math.min(content, bodyMax);
		float h = 52 + body + 28;
		float[] f = modalFrame(context, w, h, moduleIcon(m), displayName(m), displayDescription(m));
		float x1 = f[0], y1 = f[1], x2 = f[2];
		context.fill(Math.round(x1 + 15), Math.round(y1 + 50), Math.round(x2 - 15), Math.round(y1 + 50) + 1, 0x12FFFFFF);
		float top = y1 + 52, bottom = top + body;
		modalView = body;
		modalContent = content;
		modalScroll = Math.max(0, Math.min(modalScroll, Math.max(0, content - body)));
		modalSmooth += (modalScroll - modalSmooth) * (1 - (float) Math.exp(-dt * 16));
		if (Math.abs(modalScroll - modalSmooth) < 0.2f) modalSmooth = modalScroll;
		float oldY1 = clipY1, oldY2 = clipY2;
		clipY1 = top;
		clipY2 = bottom;
		context.enableScissor(Math.round(x1), Math.round(top), Math.round(x2), Math.round(bottom));
		settingRows(context, m, x1 + 15, x2 - 15, top - modalSmooth);
		context.disableScissor();
		clipY1 = oldY1;
		clipY2 = oldY2;
		if (content > body) {
			float barH = Math.max(12, body * body / content);
			float barY = top + (body - barH) * modalSmooth / Math.max(1, content - body);
			StarDraw.rect(context, x2 - 6, barY, x2 - 4, barY + barH, 1, 0x40FFFFFF);
		}
		// Footer
		float fy = bottom + 8;
		context.fill(Math.round(x1 + 15), Math.round(bottom), Math.round(x2 - 15), Math.round(bottom) + 1, 0x12FFFFFF);
		boolean resetHover = over(x1 + 15, fy, x1 + 90, fy + 12);
		icon(context, "reset", x1 + 19, fy + 6, 7, resetHover ? TEXT : MUTED);
		text(context, "Reset to defaults", x1 + 26, fy + 3.2f, 0.64f, resetHover ? TEXT : MUTED, false);
		hit(x1 + 15, fy, x1 + 90, fy + 12, () -> {
			for (Setting<?> s : m.getSettings()) {
				if (s instanceof ButtonSetting || s.getDescription() == null || s.getDescription().isEmpty()) continue;
				if (!s.isVisible()) continue;
				s.reset();
			}
			showToast("Reset " + displayName(m), null);
		});
		float ex = x2 - 15 - tw("to close", 0.62f, false);
		text(context, "to close", ex, fy + 3.4f, 0.62f, MUTED, false);
		StarDraw.rect(context, ex - 19, fy + 1, ex - 4, fy + 11, 3, 0x1CFFFFFF);
		textCenter(context, "Esc", ex - 11.5f, fy + 3.6f, 0.54f, MUTED, true);
	}

	private boolean hasEnabledRow(Module m) {
		return !settingsOnly(m);
	}

	private float settingsHeight(Module m) {
		float h = 0;
		if (m instanceof ClickGuiModule) h += 70;
		if (hasEnabledRow(m)) h += ROW;
		for (Setting<?> s : m.getSettings()) {
			if (!s.isVisible() || (m instanceof ClickGuiModule && s == module.menuAccent())) continue;
			h += ROW;
			if (s instanceof ColorSetting c) h += (4 * 16 + 4) * anims.getOrDefault(new Key("expand", c), expanded.contains(c) ? 1f : 0f);
		}
		h += ROW;
		return h + 4;
	}

	private void rowText(GuiGraphics context, String name, String desc, float x, float y, float maxW) {
		text(context, ellipsize(name, maxW, 0.8f, true), x, y + 7, 0.8f, TEXT, true);
		if (desc != null && !desc.isEmpty()) text(context, ellipsize(desc, maxW, 0.62f, false), x, y + 17.5f, 0.62f, MUTED, false);
	}

	private void divider(GuiGraphics context, float x1, float x2, float y) {
		if (y < clipY1 || y > clipY2) return;
		context.fill(Math.round(x1), Math.round(y), Math.round(x2), Math.round(y) + 1, 0x0CFFFFFF);
	}

	private void settingRows(GuiGraphics context, Module m, float x1, float x2, float y) {
		if (m instanceof ClickGuiModule) {
			y = accentRow(context, x1, x2, y);
			divider(context, x1, x2, y);
		}
		if (hasEnabledRow(m)) {
			rowText(context, "Enabled", "Turn " + m.getName() + " on or off", x1, y, x2 - x1 - 40);
			float t = ease(new Key("modalOn", m), m.isEnabled(), 12);
			toggle(context, x2 - 23, y + 9, 23, 12.5f, t);
			hit(x1, y, x2, y + ROW, m::toggle);
			y += ROW;
			divider(context, x1, x2, y);
		}
		for (Setting<?> s : m.getSettings()) {
			if (!s.isVisible() || (m instanceof ClickGuiModule && s == module.menuAccent())) continue;
			y = settingRow(context, s, x1, x2, y);
			divider(context, x1, x2, y);
		}
		// The keybind
		rowText(context, "Keybind", "Choose a key for " + m.getName(), x1, y, x2 - x1 - 70);
		String key = bindingModule == m ? "Press a key..." : m.getKeys().isEmpty() ? "None" : keyName(m.getKey());
		float bw = Math.max(34, tw(key, 0.68f, true) + 16), bx = x2 - bw, by = y + 7.5f;
		boolean hover = over(bx, by, x2, by + 15);
		StarDraw.rect(context, bx, by, x2, by + 15, 5, bindingModule == m ? fade(accent(), 0.35f) : hover ? CONTROL_HOVER : CONTROL);
		textCenter(context, key, bx + bw / 2, by + 4.6f, 0.68f, TEXT, true);
		hit(bx, by, x2, by + 15, () -> bindingModule = m, () -> m.setKey(-1), null);
	}

	private float accentRow(GuiGraphics context, float x1, float x2, float y) {
		rowText(context, "Accent colour", "Follow your Colors theme, or pick one colour for this menu", x1, y, x2 - x1 - 60);
		int current = accent();
		boolean fromTheme = module.accentFromTheme();
		int match = -1;
		if (!fromTheme) for (int i = 0; i < SWATCHES.length; i++) if ((SWATCHES[i] & 0xFFFFFF) == (current & 0xFFFFFF)) match = i;
		String label = fromTheme ? "Theme" : match >= 0 && !customAccent ? SWATCH_NAMES[match] : "Custom";
		float lw = tw(label, 0.64f, false);
		StarDraw.circle(context, x2 - lw - 6, y + 10, 2, current);
		textRight(context, label, x2, y + 7.6f, 0.64f, MUTED, false);
		// Theme, the swatches, then Custom
		int n = SWATCHES.length + 2;
		float step = (x2 - x1) / n, r = 6.2f;
		for (int i = 0; i < n; i++) {
			float cx = x1 + step * i + step / 2, cy = y + 42;
			boolean theme = i == 0, custom = i == n - 1;
			int swatch = theme || custom ? -1 : i - 1;
			boolean selected = theme ? fromTheme : custom ? !fromTheme && (match < 0 || customAccent) : !fromTheme && swatch == match && !customAccent;
			boolean hover = over(cx - r - 2, cy - r - 2, cx + r + 2, cy + r + 12);
			if (selected) StarDraw.circle(context, cx, cy, r + 2, 0xFFFFFFFF);
			if (selected) StarDraw.circle(context, cx, cy, r + 1, MODAL | 0xFF000000);
			if (custom) {
				int[] wheel = {0xFFFF4F4F, 0xFFFFC94F, 0xFF4FFF8A, 0xFF4FC9FF, 0xFF9A4FFF, 0xFFFF4FD8};
				for (int k = 0; k < 48; k++) {
					double a = k / 48.0 * Math.PI * 2;
					int col = StarDraw.lerp(wheel[(k / 8) % 6], wheel[(k / 8 + 1) % 6], (k % 8) / 8f);
					StarDraw.circle(context, cx + (float) Math.cos(a) * (r - 1.2f), cy + (float) Math.sin(a) * (r - 1.2f), 1.3f, col);
				}
				icon(context, "plus", cx, cy, 5, TEXT);
			} else if (theme) {
				StarDraw.circle(context, cx, cy, r, Theme.accent() | 0xFF000000);
				icon(context, "customize", cx, cy, 6.5f, 0xE0FFFFFF);
			} else {
				StarDraw.circle(context, cx, cy, r, SWATCHES[swatch]);
				StarDraw.circle(context, cx - 1.5f, cy - 1.8f, r * 0.45f, 0x30FFFFFF);
			}
			String name = theme ? "Theme" : custom ? "Custom" : SWATCH_NAMES[swatch];
			textCenter(context, name, cx, cy + r + 4, 0.5f, selected ? TEXT : hover ? MUTED : FAINT, selected);
			hit(cx - step / 2, cy - r - 2, cx + step / 2, cy + r + 12, () -> {
				if (theme) {
					module.setAccentFromTheme(true);
					customAccent = false;
					expanded.remove(module.menuAccent());
				} else if (custom) {
					if (module.accentFromTheme()) module.menuAccent().set(Theme.accent() | 0xFF000000);
					module.setAccentFromTheme(false);
					customAccent = !customAccent;
					if (customAccent) expanded.add(module.menuAccent());
					else expanded.remove(module.menuAccent());
				} else {
					module.setAccentFromTheme(false);
					customAccent = false;
					expanded.remove(module.menuAccent());
					module.menuAccent().set(SWATCHES[swatch]);
				}
			});
		}
		y += 66;
		if (customAccent && !module.accentFromTheme()) {
			y = channelSliders(context, module.menuAccent(), x1, x2, y);
		}
		return y + 4;
	}

	private float settingRow(GuiGraphics context, Setting<?> s, float x1, float x2, float y) {
		float controlW;
		if (s instanceof BoolSetting b) {
			rowText(context, s.getName(), s.getDescription(), x1, y, x2 - x1 - 40);
			float t = ease(new Key("bool", b), b.get(), 12);
			toggle(context, x2 - 23, y + 9, 23, 12.5f, t);
			hit(x1, y, x2, y + ROW, b::toggle, b::reset, null);
		} else if (s instanceof NumberSetting n) {
			String value = n.display();
			float valueW = Math.max(34, tw(value, 0.68f, true) + 10), trackW = 86;
			float tx2 = x2 - valueW - 8, tx1 = tx2 - trackW;
			rowText(context, s.getName(), s.getDescription(), x1, y, tx1 - x1 - 10);
			float frac = (float) ((n.get() - n.getMin()) / Math.max(1e-9, n.getMax() - n.getMin()));
			float ty = y + ROW / 2;
			StarDraw.rect(context, tx1, ty - 1.5f, tx2, ty + 1.5f, 1.5f, 0x22FFFFFF);
			StarDraw.gradient(context, tx1, ty - 1.5f, tx1 + Math.max(3, trackW * frac), ty + 1.5f, 1.5f, accentLeft(), accentRight());
			boolean hover = over(tx1 - 4, y, tx2 + 4, y + ROW) || dragNumber == n;
			float kr = hover ? 4.6f : 4f;
			StarDraw.circle(context, tx1 + trackW * frac, ty, kr, 0xFFFFFFFF);
			float fx1 = tx1, fx2 = tx2;
			hit(tx1 - 5, y, tx2 + 5, y + ROW, () -> {
				dragNumber = n;
				dragX1 = fx1;
				dragX2 = fx2;
				updateDrag();
			}, n::reset, null);
			numberBox(context, new NumberTarget(n, 0), value, x2 - valueW, ty - 7.5f, x2, ty + 7.5f, 0.68f);
		} else if (s instanceof Choice c) {
			List<String> options = c.optionNames();
			float segW = 0;
			for (String o : options) segW += tw(o, 0.66f, true) + 14;
			if (options.size() <= 3 && segW + 4 <= 140) {
				controlW = segW + 4;
				float bx = x2 - controlW, by = y + 7.5f, bh = 15;
				rowText(context, s.getName(), s.getDescription(), x1, y, bx - x1 - 10);
				StarDraw.rect(context, bx, by, x2, by + bh, bh / 2, 0x14FFFFFF);
				StarDraw.outline(context, bx, by, x2, by + bh, bh / 2, 0x10FFFFFF, 1);
				float sx = bx + 2;
				for (int i = 0; i < options.size(); i++) {
					float ow = tw(options.get(i), 0.66f, true) + 14;
					boolean sel = c.selectedIndex() == i;
					float st = ease(new Key("seg" + i, c), sel, 14);
					if (st > 0.01f) StarDraw.gradient(context, sx, by + 2, sx + ow, by + bh - 2, (bh - 4) / 2, fade(accentLeft(), st), fade(accentRight(), st));
					textCenter(context, options.get(i), sx + ow / 2, by + bh / 2 - 2.6f, 0.66f, StarDraw.lerp(MUTED, onAccent(), st), true);
					int index = i;
					hit(sx, by, sx + ow, by + bh, () -> c.setIndex(index), c::reset, null);
					sx += ow;
				}
			} else {
				String value = c.getDisplayName();
				controlW = Math.min(120, tw(value, 0.66f, true) + 26);
				float bx = x2 - controlW, by = y + 7.5f, bh = 15;
				rowText(context, s.getName(), s.getDescription(), x1, y, bx - x1 - 10);
				boolean open = openChoice == c;
				boolean hover = over(bx, by, x2, by + bh);
				StarDraw.rect(context, bx, by, x2, by + bh, bh / 2, open || hover ? CONTROL_HOVER : CONTROL);
				if (open) StarDraw.outline(context, bx, by, x2, by + bh, bh / 2, fade(accent(), 0.7f), 1);
				text(context, ellipsize(value, controlW - 24, 0.66f, true), bx + 8, by + bh / 2 - 2.6f, 0.66f, TEXT, true);
				context.pose().pushMatrix();
				context.pose().translate(x2 - 9, by + bh / 2);
				context.pose().rotate((float) Math.toRadians(open ? -90 : 90));
				icon(context, "chevron", 0, 0, 6, MUTED);
				context.pose().popMatrix();
				float fx = bx, fy = by + bh + 2;
				hit(bx, by, x2, by + bh, () -> {
					if (openChoice == c) openChoice = null;
					else {
						openChoice = c;
						choiceAt = System.nanoTime();
						choiceX = fx;
						choiceY = fy;
						choiceW = Math.max(90, x2 - fx);
						choiceScroll = 0;
					}
				}, c::reset, null);
			}
		} else if (s instanceof ColorSetting c) {
			rowText(context, s.getName(), s.getDescription(), x1, y, x2 - x1 - 40);
			float cx = x2 - 8, cy = y + ROW / 2;
			StarDraw.circle(context, cx, cy, 7.5f, 0x40FFFFFF);
			StarDraw.circle(context, cx, cy, 6.5f, c.get() | 0xFF000000);
			hit(x1, y, x2, y + ROW, () -> {
				if (!expanded.remove(c)) expanded.add(c);
			}, c::reset, null);
			float ex = ease(new Key("expand", c), expanded.contains(c), 18);
			if (ex > 0.01f) {
				float top = y + ROW, full = 4 * 16 + 4;
				if (ex >= 0.99f) return channelSliders(context, c, x1, x2, top);
				float base = StarDraw.alpha;
				StarDraw.alpha = base * ex;
				context.enableScissor(Math.round(x1 - 4), Math.round(top), Math.round(x2 + 4), Math.round(top + full * ex));
				channelSliders(context, c, x1, x2, top - full * 0.3f * (1 - ex));
				context.disableScissor();
				StarDraw.alpha = base;
				return top + full * ex;
			}
		} else if (s instanceof StringSetting str) {
			float fw = 110, fx = x2 - fw, fy = y + 7, fh = 16;
			rowText(context, s.getName(), s.getDescription(), x1, y, fx - x1 - 10);
			boolean focused = typingSetting == str;
			StarDraw.rect(context, fx, fy, x2, fy + fh, 5, focused ? 0x22FFFFFF : 0x12FFFFFF);
			StarDraw.outline(context, fx, fy, x2, fy + fh, 5, focused ? fade(accent(), 0.8f) : 0x14FFFFFF, 1);
			boxText(context, editorFor(str), str.get(), "Empty", fx + 6, x2 - 6, fy, fy + fh, fy + fh / 2 - 2.6f, 0.66f, focused);
			hit(fx, fy, x2, fy + fh, () -> {
				typingSetting = str;
				focusedField = -1;
				textClick(editorFor(str), fx + 6, 0.66f);
			}, str::reset, null);
		} else if (s instanceof KeySetting k) {
			String key = bindingKey == k ? "Press a key..." : keyName(k.get());
			float bw = Math.max(34, tw(key, 0.68f, true) + 16), bx = x2 - bw, by = y + 7.5f;
			rowText(context, s.getName(), s.getDescription(), x1, y, bx - x1 - 10);
			boolean hover = over(bx, by, x2, by + 15);
			StarDraw.rect(context, bx, by, x2, by + 15, 5, bindingKey == k ? fade(accent(), 0.35f) : hover ? CONTROL_HOVER : CONTROL);
			textCenter(context, key, bx + bw / 2, by + 4.6f, 0.68f, TEXT, true);
			hit(bx, by, x2, by + 15, () -> bindingKey = k, k::reset, null);
		} else if (s instanceof ButtonSetting b) {
			float bw = Math.min(110, tw(s.getName(), 0.68f, true) + 18);
			rowText(context, s.getName(), s.getDescription(), x1, y, x2 - x1 - bw - 10);
			float bx = x2 - bw, by = y + 7.5f;
			boolean hover = over(bx, by, x2, by + 15);
			StarDraw.gradient(context, bx, by, x2, by + 15, 7.5f, StarDraw.lerp(accentLeft(), 0xFFFFFFFF, hover ? 0.12f : 0), StarDraw.lerp(accentRight(), 0xFFFFFFFF, hover ? 0.12f : 0));
			textCenter(context, ellipsize(s.getName(), bw - 10, 0.68f, true), bx + bw / 2, by + 4.6f, 0.68f, onAccent(), true);
			hit(bx, by, x2, by + 15, b::press);
		} else {
			rowText(context, s.getName(), s.getDescription(), x1, y, x2 - x1);
		}
		return y + ROW;
	}

	private static final String[] CHANNELS = {"Red", "Green", "Blue", "Alpha"};
	private static final int[] SHIFTS = {16, 8, 0, 24};

	private float channelSliders(GuiGraphics context, ColorSetting c, float x1, float x2, float y) {
		for (int i = 0; i < 4; i++) {
			int value = c.getChannel(SHIFTS[i]);
			float ty = y + 8, tx1 = x1 + 40, tx2 = x2 - 34;
			text(context, CHANNELS[i], x1 + 8, ty - 2.6f, 0.62f, MUTED, false);
			StarDraw.rect(context, tx1, ty - 1.5f, tx2, ty + 1.5f, 1.5f, 0x22FFFFFF);
			int full = SHIFTS[i] == 24 ? 0xFFFFFFFF : 0xFF000000 | (0xFF << SHIFTS[i]);
			StarDraw.gradient(context, tx1, ty - 1.5f, tx1 + Math.max(3, (tx2 - tx1) * value / 255f), ty + 1.5f, 1.5f, 0xFF303030, full);
			StarDraw.circle(context, tx1 + (tx2 - tx1) * value / 255f, ty, 3.6f, 0xFFFFFFFF);
			int shift = SHIFTS[i];
			float fx1 = tx1, fx2 = tx2;
			hit(tx1 - 5, y, tx2 + 5, y + 16, () -> {
				dragColor = c;
				dragShift = shift;
				dragX1 = fx1;
				dragX2 = fx2;
				updateDrag();
			});
			numberBox(context, new NumberTarget(c, shift), String.valueOf(value), x2 - 26, ty - 6.5f, x2, ty + 6.5f, 0.64f);
			y += 16;
		}
		return y + 4;
	}

	private void updateDrag() {
		float frac = Math.max(0, Math.min(1, (mouseX - dragX1) / Math.max(1, dragX2 - dragX1)));
		if (dragNumber != null) {
			double v = dragNumber.getMin() + frac * (dragNumber.getMax() - dragNumber.getMin());
			double step = dragNumber.getStep();
			if (step > 0) v = dragNumber.getMin() + Math.round((v - dragNumber.getMin()) / step) * step;
			dragNumber.set(Math.max(dragNumber.getMin(), Math.min(dragNumber.getMax(), v)));
		} else if (dragColor != null) {
			dragColor.setChannel(dragShift, Math.round(frac * 255));
		}
	}

	private float choiceScroll;

	private void choicePopup(GuiGraphics context) {
		Choice c = openChoice;
		List<String> options = c.optionNames();
		float itemH = 14, visible = Math.min(options.size(), 9);
		float h = visible * itemH + 6;
		float x1 = Math.min(choiceX, canvasW - choiceW - 6), y1 = choiceY;
		if (y1 + h > canvasH - 6) y1 = Math.max(6, choiceY - h - 19);
		float x2 = x1 + choiceW;
		float maxScroll = Math.max(0, options.size() * itemH - visible * itemH);
		choiceScroll = Math.max(0, Math.min(choiceScroll, maxScroll));
		hits.add(new Hit(0, 0, canvasW, canvasH, () -> openChoice = null, () -> openChoice = null, null));
		hits.add(new Hit(x1, y1, x2, y1 + h, () -> {
		}, null, null));
		float t = Math.min(1, (System.nanoTime() - choiceAt) / 1e9f / 0.14f);
		float te = 1 - (float) Math.pow(1 - t, 3);
		StarDraw.alpha = global * te;
		context.pose().pushMatrix();
		context.pose().translate(0, -4 * (1 - te));
		panel(context, x1, y1, x2, y1 + h, 7, 0xFA1A1622, 0x2CFFFFFF);
		context.enableScissor(Math.round(x1), Math.round(y1 + 3), Math.round(x2), Math.round(y1 + h - 3));
		for (int i = 0; i < options.size(); i++) {
			float iy = y1 + 3 + i * itemH - choiceScroll;
			if (iy + itemH < y1 || iy > y1 + h) continue;
			boolean sel = c.selectedIndex() == i;
			boolean hover = mouseX >= x1 && mouseX < x2 && mouseY >= iy && mouseY < iy + itemH && mouseY >= y1 && mouseY < y1 + h;
			if (sel || hover) StarDraw.rect(context, x1 + 3, iy, x2 - 3, iy + itemH, 4, sel ? fade(accent(), 0.35f) : 0x16FFFFFF);
			text(context, ellipsize(options.get(i), choiceW - 16, 0.66f, sel), x1 + 9, iy + itemH / 2 - 2.6f, 0.66f, sel ? TEXT : MUTED, sel);
			int index = i;
			if (iy >= y1 && iy + itemH <= y1 + h + 0.5f) hits.add(new Hit(x1, iy, x2, iy + itemH, () -> {
				c.setIndex(index);
				openChoice = null;
			}, null, null));
		}
		context.disableScissor();	context.pose().popMatrix();
		StarDraw.alpha = global;
	}

	// ---------------------------------------------------------------- HUD editor

	private void renderHudEditor(GuiGraphics context, int mx, int my) {
		if (draggingElement != null) draggingElement.moveTo(mx - elementOffsetX, my - elementOffsetY, width, height);
		if (resizingElement != null) {
			int left = resizingElement.left(width, true), top = resizingElement.top(height, true);
			resizingElement.resizeTo(mx - left, my - top, width, height);
			resizingElement.moveTo(left, top, width, height);
		}
		UiScale.beginClient();
		try {
			for (HudElement element : hudElements()) {
				element.drawForEditor(context);
				int left = element.left(width, true), top = element.top(height, true);
				int right = left + element.width(true), bottom = top + element.height(true);
				boolean hot = element == draggingElement || (draggingElement == null && mx >= left && mx < right && my >= top && my < bottom);
				int color = hot ? accent() : 0x80FFFFFF;
				for (int x = left - 1; x < right + 1; x += 4) {
					context.fill(x, top - 1, Math.min(x + 2, right + 1), top, color);
					context.fill(x, bottom, Math.min(x + 2, right + 1), bottom + 1, color);
				}
				for (int y = top - 1; y < bottom + 1; y += 4) {
					context.fill(left - 1, y, left, Math.min(y + 2, bottom + 1), color);
					context.fill(right, y, right + 1, Math.min(y + 2, bottom + 1), color);
				}
				if (element.resizable()) context.fill(right - 5, bottom - 5, right + 1, bottom + 1, color);
			}
		} finally {
			UiScale.endClient();
		}
		// The panel of every HUD element, in the menu's own canvas
		density = Math.max(2, Math.min(UiScale.MAX_DENSITY, Math.round(UiScale.canvasDensity() * module.interfaceScale())));
		scale = (float) (density / Minecraft.getInstance().getWindow().getGuiScale());
		canvasW = width / scale;
		canvasH = height / scale;
		this.mouseX = mx / scale;
		this.mouseY = my / scale;
		hits.clear();
		clipY1 = -1e9f;
		clipY2 = 1e9f;
		StarDraw.alpha = 1;
		context.pose().pushMatrix();
		context.pose().scale(scale, scale);
		UiScale.begin(density);
		try {
			hudPanel(context);
		} finally {
			UiScale.end();
			context.pose().popMatrix();
		}
	}

	private void hudPanel(GuiGraphics context) {
		// "Done" pill along the top
		String label = "Drag your HUD about";
		float pw = tw(label, 0.7f, false) + 72, px = canvasW / 2 - pw / 2, py = 8;
		hit(px, py, px + pw, py + 20, () -> {
		});
		panel(context, px, py, px + pw, py + 20, 10, 0xF0141019, 0x22FFFFFF);
		icon(context, "hud_editor", px + 11, py + 10, 7.5f, MUTED);
		text(context, label, px + 19, py + 7.2f, 0.7f, TEXT, false);
		button(context, "Done", "check", px + pw - 2.5f, py + 2.5f, 15, true, true, () -> hudEditing = false);

		List<HudElement> all = new ArrayList<>();
		for (Module m : FemboyWare.getModules().getModules(Category.ELEMENTS)) if (m instanceof HudElement e) all.add(e);
		int on = 0;
		for (HudElement e : all) if (e.isEnabled()) on++;
		int cols = 3;
		float tile = 74, tileH = 50, gap = 5, pad = 10, headH = 36, footH = 22;
		float w = pad * 2 + cols * tile + (cols - 1) * gap;
		int rows = (all.size() + cols - 1) / cols;
		float gridH = rows * tileH + Math.max(0, rows - 1) * gap;
		float viewH = Math.min(gridH, canvasH * 0.58f);
		float h = headH + viewH + footH + 4;
		if (hudPanelX < 0) {
			hudPanelX = 16;
			hudPanelY = canvasH / 2 - h / 2;
		}
		if (draggingPanel) {
			hudPanelX = mouseX - panelGrabX;
			hudPanelY = mouseY - panelGrabY;
		}
		hudPanelX = Math.max(4, Math.min(hudPanelX, canvasW - w - 4));
		hudPanelY = Math.max(32, Math.min(hudPanelY, canvasH - h - 4));
		float x1 = hudPanelX, y1 = hudPanelY, x2 = x1 + w, y2 = y1 + h;
		hudPanelX2 = x2;
		hudPanelY2 = y2;
		hit(x1, y1, x2, y2, () -> {
		});
		glow(context, (x1 + x2) / 2, (y1 + y2) / 2, w * 1.6f, h * 1.5f, 0x50000000);
		panel(context, x1, y1, x2, y2, 11, 0xF2131118, 0x24FFFFFF);
		// Header: drag it to move the panel
		StarDraw.rect(context, x1 + 10, y1 + 9, x1 + 28, y1 + 27, 5, 0x1CFFFFFF);
		icon(context, "layers", x1 + 19, y1 + 18, 9, TEXT);
		text(context, "HUD elements", x1 + 34, y1 + 10.5f, 0.85f, TEXT, true);
		text(context, on + " of " + all.size() + " active", x1 + 34, y1 + 21.5f, 0.62f, MUTED, false);
		hit(x1, y1, x2 - 28, y1 + headH, () -> {
			draggingPanel = true;
			panelGrabX = mouseX - hudPanelX;
			panelGrabY = mouseY - hudPanelY;
		});
		boolean overClose = over(x2 - 24, y1 + 10, x2 - 8, y1 + 26);
		StarDraw.circle(context, x2 - 16, y1 + 18, 8, overClose ? 0x30FFFFFF : 0x16FFFFFF);
		icon(context, "close", x2 - 16, y1 + 18, 6.5f, TEXT);
		hit(x2 - 24, y1 + 10, x2 - 8, y1 + 26, () -> hudEditing = false);

		// The tiles
		float gy = y1 + headH;
		hudPanelMax = Math.max(0, gridH - viewH);
		hudPanelScroll = Math.max(0, Math.min(hudPanelScroll, hudPanelMax));
		hudPanelSmooth += (hudPanelScroll - hudPanelSmooth) * (1 - (float) Math.exp(-dt * 16));
		clipY1 = gy;
		clipY2 = gy + viewH;
		context.enableScissor(Math.round(x1), Math.round(gy), Math.round(x2), Math.round(gy + viewH));
		for (int i = 0; i < all.size(); i++) {
			float tx = x1 + pad + (i % cols) * (tile + gap), ty = gy + (i / cols) * (tileH + gap) - hudPanelSmooth;
			if (ty + tileH < gy || ty > gy + viewH) continue;
			hudTile(context, all.get(i), tx, ty, tile, tileH);
		}
		context.disableScissor();
		clipY1 = -1e9f;
		clipY2 = 1e9f;
		if (hudPanelMax > 0) {
			float barH = Math.max(12, viewH * viewH / gridH);
			float barY = gy + (viewH - barH) * hudPanelSmooth / hudPanelMax;
			StarDraw.rect(context, x2 - 5, barY, x2 - 3.5f, barY + barH, 0.75f, 0x40FFFFFF);
		}
		context.fill(Math.round(x1 + 10), Math.round(y2 - footH), Math.round(x2 - 10), Math.round(y2 - footH) + 1, 0x12FFFFFF);
		text(context, "Right-click a tile for its settings", x1 + 10, y2 - footH + 8, 0.58f, FAINT, false);
		// Frosted glass: every HUD element's card
		float fr = ease("frosted", module.frostedHud(), 14);
		float fx = x2 - 10 - 16;
		textRight(context, "Frosted glass", fx - 5, y2 - footH + 7.6f, 0.62f, TEXT, true);
		toggle(context, fx, y2 - footH + 6.5f, 16, 9, fr);
		hit(fx - 5 - tw("Frosted glass", 0.62f, true), y2 - footH + 3, x2 - 8, y2 - 3, () -> module.setFrostedHud(!module.frostedHud()));
	}

	private void hudTile(GuiGraphics context, HudElement m, float x, float y, float w, float h) {
		boolean hover = over(x, y, x + w, y + h);
		float hv = ease(new Key("hudtile", m), hover, 14);
		float on = ease(new Key("hudon", m), m.isEnabled(), 12);
		if (on > 0.01f) glow(context, x + w / 2, y + h / 2, w * 1.3f, h * 1.8f, fade(accent(), 0.12f * on));
		panel(context, x, y, x + w, y + h, 7, StarDraw.lerp(CARD, CARD_HOVER, hv), StarDraw.lerp(StarDraw.lerp(BORDER, BORDER_HOVER, hv), fade(accent(), 0.55f), on * 0.8f));
		icon(context, moduleIcon(m), x + w / 2, y + 18, 11, StarDraw.lerp(0xFF7C7888, 0xFFFFFFFF, Math.max(on, hv * 0.4f)));
		text(context, ellipsize(displayName(m), w - 34, 0.62f, true), x + 7, y + h - 12.5f, 0.62f, StarDraw.lerp(MUTED, TEXT, on), true);
		toggle(context, x + w - 23, y + h - 14, 16, 9, on);
		hit(x, y, x + w, y + h, m::toggle, () -> {
			hudEditing = false;
			openSettings(m);
		}, null);
	}

	private static List<HudElement> hudElements() {
		List<HudElement> elements = new ArrayList<>();
		for (Module m : FemboyWare.getModules().getModules(Category.ELEMENTS)) {
			if (m instanceof HudElement element && m.isEnabled()) {
				for (HudElement part : element.parts()) if (part.width(true) > 0) elements.add(part);
			}
		}
		return elements;
	}

	private boolean hudClick(double mx, double my, int button) {
		// The panel and the Done pill first
		float cx = (float) (mx / scale), cy = (float) (my / scale);
		mouseX = cx;
		mouseY = cy;
		for (int i = hits.size() - 1; i >= 0; i--) {
			Hit h = hits.get(i);
			if (!h.contains(cx, cy)) continue;
			Runnable action = button == GLFW.GLFW_MOUSE_BUTTON_LEFT ? h.left : button == GLFW.GLFW_MOUSE_BUTTON_RIGHT ? h.right : button == GLFW.GLFW_MOUSE_BUTTON_MIDDLE ? h.middle : null;
			if (action != null) action.run();
			return true;
		}
		List<HudElement> elements = hudElements();
		for (int i = elements.size() - 1; i >= 0; i--) {
			HudElement element = elements.get(i);
			int left = element.left(width, true), top = element.top(height, true);
			int right = left + element.width(true), bottom = top + element.height(true);
			if (element.resizable() && mx >= right - 5 && mx < right + 2 && my >= bottom - 5 && my < bottom + 2) {
				resizingElement = element;
				return true;
			}
			if (mx >= left && mx < right && my >= top && my < bottom) {
				if (button == GLFW.GLFW_MOUSE_BUTTON_RIGHT && element.editorRightClick()) return true;
				draggingElement = element;
				elementOffsetX = (int) mx - left;
				elementOffsetY = (int) my - top;
				return true;
			}
		}
		return true;
	}

	// ---------------------------------------------------------------- input

	@Override
	public boolean mouseClicked(MouseButtonEvent click, boolean doubled) {
		int button = click.button();
		if (closeAt != 0) return true;
		if (hudEditing) return hudClick(click.x(), click.y(), button);
		double x = (click.x() - winX) / scale, y = (click.y() - winY) / scale;
		mouseX = (float) x;
		mouseY = (float) y;
		boolean wasTyping = typingSetting != null || focusedField >= 0 || searchFocused;
		clickPrev = activeEditor();
		clickDoubled = doubled;
		clickShift = click.hasShiftDown();
		clickNumber = focusedField == NUMBER_FIELD ? typingNumber : null;
		clickNumberText = numberField.toString();
		commitNumber();
		if (bindingModule != null || bindingKey != null) {
			// Middle and side mouse buttons bind; left and right click cancel
			int code = button == GLFW.GLFW_MOUSE_BUTTON_LEFT || button == GLFW.GLFW_MOUSE_BUTTON_RIGHT ? -2 : dev.femboyware.util.KeyUtil.mouseCode(button);
			if (code >= 0 && bindingModule != null) bindingModule.setKey(code);
			else if (code >= 0) bindingKey.set(code);
			bindingModule = null;
			bindingKey = null;
			return true;
		}
		typingSetting = null;
		int keepField = focusedField;
		focusedField = -1;
		searchFocused = false;
		if (module.window() && button == GLFW.GLFW_MOUSE_BUTTON_LEFT && openChoice == null) {
			int edges = edgesAt(click.x(), click.y());
			if (edges != 0) {
				startWindowDrag(edges, click.x(), click.y());
				return true;
			}
		}
		for (int i = hits.size() - 1; i >= 0; i--) {
			Hit h = hits.get(i);
			if (!h.contains(x, y)) continue;
			Runnable action = button == GLFW.GLFW_MOUSE_BUTTON_LEFT ? h.left : button == GLFW.GLFW_MOUSE_BUTTON_RIGHT ? h.right : button == GLFW.GLFW_MOUSE_BUTTON_MIDDLE ? h.middle : null;
			if (action != null) action.run();
			return true;
		}
		// The top bar's empty space moves the window; a double-click fills the screen with it
		if (module.window() && button == GLFW.GLFW_MOUSE_BUTTON_LEFT && modal == Modal.NONE && x >= 0 && x < canvasW && y >= 0 && y < 44) {
			if (doubled) toggleFull();
			else startWindowDrag(MOVE, click.x(), click.y());
			return true;
		}
		if (wasTyping && keepField == 10) focusedField = -1;
		return true;
	}

	@Override
	public boolean mouseReleased(MouseButtonEvent click) {
		dragNumber = null;
		dragColor = null;
		draggingElement = null;
		resizingElement = null;
		draggingPanel = false;
		winDrag = 0;
		textDrag = null;
		return true;
	}

	@Override
	public boolean mouseDragged(MouseButtonEvent click, double offsetX, double offsetY) {
		if (winDrag != 0) {
			dragWindow(click.x(), click.y());
			return true;
		}
		mouseX = (float) ((click.x() - winX) / scale);
		mouseY = (float) ((click.y() - winY) / scale);
		if (textDrag != null) {
			float size = textDragScale;
			textDrag.dragAt(t -> tw(t, size, false), mouseX - (textDragX - textDrag.starScroll));
			return true;
		}
		if (dragNumber != null || dragColor != null) updateDrag();
		return true;
	}

	@Override
	public boolean mouseScrolled(double rawX, double rawY, double horizontalAmount, double verticalAmount) {
		if (hudEditing) {
			float x = (float) (rawX / scale), y = (float) (rawY / scale);
			if (x >= hudPanelX && x < hudPanelX2 && y >= hudPanelY && y < hudPanelY2) hudPanelScroll = Math.max(0, Math.min(hudPanelScroll - (float) verticalAmount * 24, hudPanelMax));
			return true;
		}
		if (openChoice != null) {
			choiceScroll -= (float) verticalAmount * 14;
			return true;
		}
		if (modal == Modal.SETTINGS) {
			modalScroll = Math.max(0, Math.min(modalScroll - (float) verticalAmount * 24, Math.max(0, modalContent - modalView)));
			return true;
		}
		if (modal != Modal.NONE) return true;
		scroll = Math.max(0, Math.min(scroll - (float) verticalAmount * 30, Math.max(0, contentHeight - viewHeight)));
		return true;
	}

	private boolean typing() {
		return typingSetting != null || focusedField >= 0 || searchFocused;
	}

	@Override
	public boolean keyPressed(KeyEvent input) {
		int key = input.key();
		if (closeAt != 0) return true;
		if (hudEditing) {
			if (key == GLFW.GLFW_KEY_ESCAPE) hudEditing = false;
			return true;
		}
		boolean unbind = key == GLFW.GLFW_KEY_ESCAPE || key == GLFW.GLFW_KEY_DELETE || key == GLFW.GLFW_KEY_BACKSPACE;
		if (bindingModule != null) {
			bindingModule.setKey(unbind ? -1 : key);
			bindingModule = null;
			return true;
		}
		if (bindingKey != null) {
			bindingKey.set(unbind ? -1 : key);
			bindingKey = null;
			return true;
		}
		if (openChoice != null && key == GLFW.GLFW_KEY_ESCAPE) {
			openChoice = null;
			return true;
		}
		if (typing()) {
			if (key == GLFW.GLFW_KEY_ESCAPE || key == GLFW.GLFW_KEY_ENTER || key == GLFW.GLFW_KEY_KP_ENTER) {
				boolean enter = key != GLFW.GLFW_KEY_ESCAPE;
				if (focusedField == NUMBER_FIELD) {
					// Escape leaves the setting as it was
					if (enter) commitNumber();
					focusedField = -1;
					return true;
				}
				if (enter && modal == Modal.NAME) saveNamed();
				else if (enter && modal == Modal.PUBLISH && focusedField == 1) publish();
				else if (enter && modal == Modal.PUBLISH) focusedField = 1;
				else {
					if (searchFocused && key == GLFW.GLFW_KEY_ESCAPE) search = "";
					typingSetting = null;
					focusedField = -1;
					searchFocused = false;
				}
				return true;
			}
			if (key == GLFW.GLFW_KEY_TAB && modal == Modal.PUBLISH) {
				focusedField = focusedField == 0 ? 1 : 0;
				TextEditor next = activeEditor();
				if (next != null) next.end();
				return true;
			}
			TextEditor editor = activeEditor();
			if (editor != null) editor.keyPressed(input);
			return true;
		}
		if (key == GLFW.GLFW_KEY_ESCAPE) {
			if (modal != Modal.NONE) closeModal();
			else if (!search.isBlank()) search = "";
			else onClose();
			return true;
		}
		if (key == GLFW.GLFW_KEY_V && input.hasControlDown() && page == Page.CONFIGS && modal == Modal.NONE) {
			pasteConfig();
			return true;
		}
		if (key == GLFW.GLFW_KEY_SLASH && modal == Modal.NONE) {
			searchFocused = true;
			searchEditor().end();
			return true;
		}
		// The menu's own bind closes it again (not the very press that opened it)
		if (modal == Modal.NONE && module.hasKey(key) && System.nanoTime() - openedAt > 300_000_000L) {
			onClose();
			return true;
		}
		return true;
	}

	private StringBuilder fieldBuffer() {
		return switch (focusedField) {
			case 0 -> nameField;
			case 1 -> descField;
			case 10 -> discoverSearch;
			case NUMBER_FIELD -> numberField;
			default -> null;
		};
	}

	@Override
	public boolean charTyped(CharacterEvent input) {
		if (closeAt != 0) return true;
		if (hudEditing || bindingModule != null || bindingKey != null) return true;
		if (!input.isAllowedChatCharacter()) return true;
		String c = input.codepointAsString();
		if (typing()) {
			if (focusedField == NUMBER_FIELD && !c.matches("[0-9.,+-]")) return true;
			TextEditor editor = activeEditor();
			if (editor != null) editor.type(c);
			return true;
		}
		// Typing anywhere searches
		if (modal == Modal.NONE && !c.isBlank() && !c.equals("/")) {
			searchFocused = true;
			search = c;
			scroll = smooth = 0;
			searchEditor().end();
		}
		return true;
	}
}
