package dev.femboyware.module.hud;

import dev.femboyware.util.Mc;
import dev.femboyware.gui.ClickGuiScreen;
import dev.femboyware.gui.Theme;
import dev.femboyware.module.Category;
import dev.femboyware.module.Module;
import dev.femboyware.setting.BoolSetting;
import dev.femboyware.setting.ColorSetting;
import dev.femboyware.setting.NumberSetting;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.util.Mth;

/**
 * Something drawn on the HUD, in the HUD panel. Its place is a share of the screen, so it stays
 * put at any window size; drag it about while the ClickGUI is open, or set X and Y exactly.
 */
public abstract class HudElement extends Module {
	private final NumberSetting x;
	private final NumberSetting y;
	/** Off, the element follows the theme. Null on elements with colour settings of their own. */
	private BoolSetting customColors;
	private ColorSetting customText;
	private ColorSetting customAccent;
	private ColorSetting customMuted;
	private ColorSetting customBackground;

	protected HudElement(String name, String description, double defaultX, double defaultY) {
		this(name, description, defaultX, defaultY, true);
	}

	protected HudElement(String name, String description, double defaultX, double defaultY, boolean standardColors) {
		super(name, description, Category.ELEMENTS);
		x = add(new NumberSetting("X", "Across the screen, in percent; or drag it while the ClickGUI is open", defaultX, 0, 100, 0.5));
		y = add(new NumberSetting("Y", "Down the screen, in percent; or drag it while the ClickGUI is open", defaultY, 0, 100, 0.5));
		if (standardColors) {
			customColors = add(new BoolSetting("Custom Colors", "Pick this element's colours yourself instead of following the theme", false));
			customText = add(new ColorSetting("Text Color", "Main text", 0xFFFFFFFF)).visibleWhen(this::usesCustomColors);
			customAccent = add(new ColorSetting("Accent Color", "Highlights", 0xFFFF77C8)).visibleWhen(this::usesCustomColors);
			customMuted = add(new ColorSetting("Muted Color", "Secondary text", 0xB0FFFFFF)).visibleWhen(this::usesCustomColors);
			customBackground = add(new ColorSetting("Background Color", "Tint of its background", 0x70201028)).visibleWhen(this::usesCustomColors);
		}
	}

	protected boolean usesCustomColors() {
		return customColors != null && customColors.get();
	}

	protected int textColor() {
		return usesCustomColors() ? customText.get() : Theme.hudText();
	}

	protected int accentColor() {
		return usesCustomColors() ? customAccent.get() : Theme.hudAccent();
	}

	protected int mutedColor() {
		return usesCustomColors() ? customMuted.get() : Theme.hudMuted();
	}

	/** The background tint, or {@code themed} when following the theme. */
	protected int backgroundColor(int themed) {
		return usesCustomColors() ? customBackground.get() : themed;
	}

	/**
	 * What the HUD editor moves about: just this element, or for an element holding several
	 * things (like Image's pictures) each of them on its own.
	 */
	public java.util.List<HudElement> parts() {
		return java.util.List.of(this);
	}

	/** Right-clicked in the HUD editor; true if it did something with it. */
	public boolean editorRightClick() {
		return false;
	}

	/** Its place as percents of the screen's spare room, for elements that save their own parts. */
	public double xPercent() {
		return x.get();
	}

	public double yPercent() {
		return y.get();
	}

	public void setPercent(double px, double py) {
		x.set(px);
		y.set(py);
	}

	/** Hides X and Y from its settings, for elements whose parts each have their own place. */
	protected void hidePosition() {
		x.visibleWhen(() -> false);
		y.visibleWhen(() -> false);
	}

	/** Whether its corner can be dragged in the ClickGUI to resize it. */
	public boolean resizable() {
		return false;
	}

	/** Sets a resizable element's size in GUI units. */
	public void resizeTo(int width, int height, int screenWidth, int screenHeight) {
	}

	/** Size right now, in GUI units. {@code editing} is true in the ClickGUI, where empty elements show an example. */
	public abstract int width(boolean editing);

	public abstract int height(boolean editing);

	/** Draws the element with its top left at {@code left, top}. */
	protected abstract void draw(GuiGraphics context, int left, int top, boolean editing);

	@Override
	public void onRender2D(GuiGraphics context, float tickDelta) {
		// In the ClickGUI the editor draws every element itself, with outlines, over the blur
		if (Mc.hudHidden() || mc.getDebugOverlay().showDebugScreen() || Mc.screen() instanceof ClickGuiScreen || (Mc.screen() instanceof dev.femboyware.gui.StarGuiScreen && !((dev.femboyware.gui.StarGuiScreen) Mc.screen()).isHudEditing())) return;
		if (width(false) <= 0) return;
		draw(context, left(context.guiWidth(), false), top(context.guiHeight(), false), false);
	}

	/** Draws it for the ClickGUI's HUD editor. */
	public void drawForEditor(GuiGraphics context) {
		draw(context, left(context.guiWidth(), true), top(context.guiHeight(), true), true);
	}

	public int left(int screenWidth, boolean editing) {
		return (int) Math.round((screenWidth - width(editing)) * x.get() / 100);
	}

	public int top(int screenHeight, boolean editing) {
		return (int) Math.round((screenHeight - height(editing)) * y.get() / 100);
	}

	/** Moves the element so its top left sits at {@code left, top}, kept on screen. */
	public void moveTo(int left, int top, int screenWidth, int screenHeight) {
		int spareX = Math.max(1, screenWidth - width(true));
		int spareY = Math.max(1, screenHeight - height(true));
		x.set(Math.round(Mth.clamp(left / (double) spareX, 0, 1) * 200) / 2.0);
		y.set(Math.round(Mth.clamp(top / (double) spareY, 0, 1) * 200) / 2.0);
	}

	/** Whether it sits on the right half of the screen, so lists line up against the right edge. */
	protected boolean onRight() {
		return x.get() > 50;
	}

	/** Whether it sits on the bottom half, so lists grow upwards. */
	protected boolean onBottom() {
		return y.get() > 50;
	}
}
