package dev.femboyware.module.client;

import dev.femboyware.util.Mc;
import dev.femboyware.gui.ClickGuiScreen;
import dev.femboyware.gui.Theme;
import dev.femboyware.module.Category;
import dev.femboyware.module.Module;
import org.lwjgl.glfw.GLFW;

public class ClickGuiModule extends Module {
	private ClickGuiScreen screen;
	private dev.femboyware.gui.StarGuiScreen star;
	/**
	 * How the menu looks. Panel: everything in one window with a sidebar. Columns: a column per
	 * section. In World: the panel hung in the world in front of you. Orbit: the columns in 3D,
	 * circling round you and bobbing. In World and Orbit keep your mouse locked; you aim with the
	 * crosshair and can walk about.
	 */
	public enum Style { STARLIGHT, PANEL, COLUMNS, IN_WORLD, ORBIT }

	private final dev.femboyware.setting.EnumSetting<Style> style = add(new dev.femboyware.setting.EnumSetting<>("Style", "Starlight: the full-screen menu. Panel: one window. Columns: a column per section. In World: the panel hung in the world in front of you. Orbit: the columns circling round you in 3D. In World and Orbit lock your mouse; aim with the crosshair", Style.STARLIGHT));
	private final dev.femboyware.setting.NumberSetting orbitRadius = add(new dev.femboyware.setting.NumberSetting("Orbit Radius", "How far from you the columns circle, in blocks", 2.4, 1.2, 6, 0.1)).visibleWhen(() -> style.get() == Style.ORBIT);
	private final dev.femboyware.setting.NumberSetting orbitSpeed = add(new dev.femboyware.setting.NumberSetting("Orbit Speed", "Degrees a second the ring spins round you (0 = still)", 15, 0, 60, 1)).visibleWhen(() -> style.get() == Style.ORBIT);
	private final dev.femboyware.setting.NumberSetting orbitBob = add(new dev.femboyware.setting.NumberSetting("Orbit Bob", "How far they bob up and down, in blocks", 0.06, 0, 0.4, 0.01)).visibleWhen(() -> style.get() == Style.ORBIT);
	/** Old on/off for the world panel, now Style: In World; only read once to carry it over. */
	private final dev.femboyware.setting.BoolSetting inWorld = add(new dev.femboyware.setting.BoolSetting("In World", "Old setting, now Style: In World", false)).visibleWhen(() -> false);
	/** The Starlight menu's own accent (pink unless you pick another), its size, backdrop and pausing. */
	private final dev.femboyware.setting.ColorSetting menuAccent = add(new dev.femboyware.setting.ColorSetting("Accent Colour", "One colour for the menu's buttons, switches and sliders", 0xFFFF4FAE)).visibleWhen(() -> false);
	private final dev.femboyware.setting.NumberSetting interfaceScale = add(new dev.femboyware.setting.NumberSetting("Interface Scale", "Size of everything in the menu, in percent", 100, 60, 140, 5)).visibleWhen(() -> style.get() == Style.STARLIGHT);
	private final dev.femboyware.setting.BoolSetting backgroundBlur = add(new dev.femboyware.setting.BoolSetting("Background Blur", "Frosted glass over the game behind the menu", true)).visibleWhen(() -> style.get() == Style.STARLIGHT);
	private final dev.femboyware.setting.NumberSetting backgroundDim = add(new dev.femboyware.setting.NumberSetting("Background Dim", "How much the game darkens behind the menu", 0.94, 0, 1, 0.02)).visibleWhen(() -> style.get() == Style.STARLIGHT);
	private final dev.femboyware.setting.BoolSetting starfield = add(new dev.femboyware.setting.BoolSetting("Starfield", "Twinkling stars behind the menu", true)).visibleWhen(() -> style.get() == Style.STARLIGHT);
	private final dev.femboyware.setting.BoolSetting window = add(new dev.femboyware.setting.BoolSetting("Window", "The menu as a window over the game: drag its top bar to move it, an edge or corner to resize it, double-click the top bar to fill the screen", true)).visibleWhen(() -> style.get() == Style.STARLIGHT);
	private final dev.femboyware.setting.NumberSetting windowX = add(new dev.femboyware.setting.NumberSetting("Window X", "Where the window is, as a share of the screen", 0.08, 0, 1, 0.0001)).visibleWhen(() -> false);
	private final dev.femboyware.setting.NumberSetting windowY = add(new dev.femboyware.setting.NumberSetting("Window Y", "Where the window is, as a share of the screen", 0.07, 0, 1, 0.0001)).visibleWhen(() -> false);
	private final dev.femboyware.setting.NumberSetting windowW = add(new dev.femboyware.setting.NumberSetting("Window Width", "How wide the window is, as a share of the screen", 0.84, 0.05, 1, 0.0001)).visibleWhen(() -> false);
	private final dev.femboyware.setting.NumberSetting windowH = add(new dev.femboyware.setting.NumberSetting("Window Height", "How tall the window is, as a share of the screen", 0.86, 0.05, 1, 0.0001)).visibleWhen(() -> false);
	private final dev.femboyware.setting.BoolSetting pauseSingleplayer = add(new dev.femboyware.setting.BoolSetting("Pause Singleplayer", "Pause the game while the menu is open", false)).visibleWhen(() -> style.get() == Style.STARLIGHT);
	/** Set once the Starlight menu has been switched to for you, so picking another style afterwards sticks. */
	private final dev.femboyware.setting.BoolSetting frostedHud = add(new dev.femboyware.setting.BoolSetting("Frosted Glass", "HUD elements on frosted glass (off: plain dark cards)", true)).visibleWhen(() -> false);
	private final dev.femboyware.setting.BoolSetting accentFromTheme = add(new dev.femboyware.setting.BoolSetting("Accent From Theme", "The menu's accent follows the Colors theme", true)).visibleWhen(() -> false);
	private final dev.femboyware.setting.BoolSetting starlightMoved = add(new dev.femboyware.setting.BoolSetting("Starlight Moved", "Switched to the Starlight menu once", false)).visibleWhen(() -> false);

	public dev.femboyware.setting.ColorSetting menuAccent() {
		return menuAccent;
	}

	public boolean starlight() {
		if (!starlightMoved.get()) {
			starlightMoved.set(true);
			style.set(Style.STARLIGHT);
		}
		return style.get() == Style.STARLIGHT;
	}

	public float interfaceScale() {
		return (float) (interfaceScale.get() / 100.0);
	}

	public boolean window() {
		return window.get();
	}

	/** The window's place and size as shares of the screen: x, y, width, height. */
	public float[] windowRect() {
		return new float[]{windowX.getFloat(), windowY.getFloat(), windowW.getFloat(), windowH.getFloat()};
	}

	public void setWindowRect(float x, float y, float w, float h) {
		windowX.set((double) x);
		windowY.set((double) y);
		windowW.set((double) w);
		windowH.set((double) h);
	}

	public boolean backgroundBlur() {
		return backgroundBlur.get();
	}

	public float backgroundDim() {
		return (float) (double) backgroundDim.get();
	}

	public boolean accentFromTheme() {
		return accentFromTheme.get();
	}

	public void setAccentFromTheme(boolean on) {
		accentFromTheme.set(on);
	}

	public boolean frostedHud() {
		return frostedHud.get();
	}

	public void setFrostedHud(boolean on) {
		frostedHud.set(on);
	}

	public boolean starfield() {
		return starfield.get();
	}

	public boolean pauseSingleplayer() {
		return pauseSingleplayer.get();
	}

	/** The starred modules, by name, kept in the config; set from the menu, not shown in it. */
	private final dev.femboyware.setting.StringSetting favorites = add(new dev.femboyware.setting.StringSetting("Favorites", "Starred modules", "")).visibleWhen(() -> false);

	/** The columns layout: Columns, and Orbit, which draws the same columns round you. */
	public boolean columns() {
		carryOver();
		return style.get() == Style.COLUMNS || style.get() == Style.ORBIT;
	}

	public boolean orbit() {
		carryOver();
		return style.get() == Style.ORBIT;
	}

	public double orbitRadius() {
		return orbitRadius.get();
	}

	public double orbitSpeed() {
		return orbitSpeed.get();
	}

	public double orbitBob() {
		return orbitBob.get();
	}

	/** The columns' Panel GUI button: back to the one window (from Orbit, the one in the world). */
	public void toggleStyle() {
		style.set(style.get() == Style.ORBIT ? Style.IN_WORLD : style.get() == Style.COLUMNS ? Style.PANEL : Style.COLUMNS);
	}

	/** In World used to be its own switch: a config with it on opens as Style: In World. */
	private void carryOver() {
		if (!inWorld.get()) return;
		inWorld.set(false);
		if (style.get() == Style.PANEL) style.set(Style.IN_WORLD);
	}

	/** How the menu comes in and goes out; closing plays its animation backwards. */
	public enum Animation { NONE, POP, GROW, SLIDE_UP, SLIDE_DOWN, SLIDE_LEFT, SLIDE_RIGHT, DROP, UNFOLD, FLIP, SPIN }

	private final dev.femboyware.setting.EnumSetting<Animation> openAnimation = add(new dev.femboyware.setting.EnumSetting<>("Open Animation", "How the menu comes in", Animation.POP));
	private final dev.femboyware.setting.NumberSetting openTime = add(new dev.femboyware.setting.NumberSetting("Open Time", "Seconds the open animation takes", 0.3, 0.05, 1.5, 0.01)).visibleWhen(() -> openAnimation.get() != Animation.NONE);
	private final dev.femboyware.setting.EnumSetting<Animation> closeAnimation = add(new dev.femboyware.setting.EnumSetting<>("Close Animation", "How the menu goes away (the animation played backwards)", Animation.GROW));
	private final dev.femboyware.setting.NumberSetting closeTime = add(new dev.femboyware.setting.NumberSetting("Close Time", "Seconds the close animation takes", 0.2, 0.05, 1.5, 0.01)).visibleWhen(() -> closeAnimation.get() != Animation.NONE);

	public Animation openAnimation() {
		return openAnimation.get();
	}

	public Animation closeAnimation() {
		return closeAnimation.get();
	}

	public double openTime() {
		return openTime.get();
	}

	public double closeTime() {
		return closeTime.get();
	}

	public boolean isFavorite(dev.femboyware.module.Module m) {
		for (String name : favorites.get().split("[|]")) if (name.equals(m.getName())) return true;
		return false;
	}

	public void toggleFavorite(dev.femboyware.module.Module m) {
		java.util.List<String> names = new java.util.ArrayList<>();
		for (String name : favorites.get().split("[|]")) if (!name.isEmpty()) names.add(name);
		if (!names.remove(m.getName())) names.add(m.getName());
		favorites.set(String.join("|", names));
	}

	public ClickGuiModule() {
		super("ClickGUI", "Opens this menu", Category.MENU, GLFW.GLFW_KEY_RIGHT_SHIFT);
	}

	/** The accent lives in the Customize panel's Colors module. */
	public int getAccent() {
		return Theme.accent();
	}

	@Override
	protected void onEnable() {
		if (nullCheck()) {
			setEnabled(false);
			return;
		}
		if (starlight()) {
			if (star == null) star = new dev.femboyware.gui.StarGuiScreen(this);
			if (Mc.screen() == star) star.reopen();
			else Mc.setScreen(star);
			return;
		}
		if (screen == null) screen = new ClickGuiScreen(this);
		// Still animating shut: bring it back rather than opening it again
		if (Mc.screen() == screen) screen.reopen();
		else Mc.setScreen(screen);
	}

	@Override
	protected void onDisable() {
		// Let go of whatever the world screen was walking with
		if (walking && !nullCheck()) {
			for (net.minecraft.client.KeyMapping key : new net.minecraft.client.KeyMapping[]{mc.options.keyUp, mc.options.keyDown, mc.options.keyLeft,
				mc.options.keyRight, mc.options.keyJump, mc.options.keySprint, mc.options.keyShift}) key.setDown(false);
		}
		walking = false;
		// When the screen itself is closing it already disables us; only close it when toggled elsewhere
		if (screen != null && Mc.screen() == screen && !screen.isClosing()) screen.onClose();
		if (star != null && Mc.screen() == star && !star.isClosing()) star.onClose();
	}

	/** Whether movement keys were last let through for the world screen, to let go of them after. */
	private boolean walking;

	/** With the GUI hanging in the world you can walk around while it's open, unless you're typing. */
	@Override
	public void onTick() {
		boolean walk = screen != null && Mc.screen() == screen && dev.femboyware.gui.WorldGui.showing(screen) && !screen.takesKeys();
		net.minecraft.client.KeyMapping[] keys = {mc.options.keyUp, mc.options.keyDown, mc.options.keyLeft, mc.options.keyRight,
			mc.options.keyJump, mc.options.keySprint, mc.options.keyShift};
		if (walk) {
			for (net.minecraft.client.KeyMapping key : keys) dev.femboyware.util.KeyUtil.sync(key);
		} else if (walking) {
			for (net.minecraft.client.KeyMapping key : keys) key.setDown(false);
		}
		walking = walk;
		// The mouse was kept locked for the world screen; the HUD editor goes back on your screen and needs it free
		if (screen != null && Mc.screen() == screen && !dev.femboyware.gui.WorldGui.showing(screen) && mc.mouseHandler.isMouseGrabbed()) mc.mouseHandler.releaseMouse();
	}

	@Override
	public void onRender3D(dev.femboyware.event.Render3DEvent event) {
		dev.femboyware.gui.WorldGui.drawPanel(event);
	}

	/** Whether the GUI hangs in the world in front of you (WorldGui). */
	public boolean worldScreen() {
		carryOver();
		return style.get() == Style.IN_WORLD;
	}

	/** How tall the world screen is, in blocks, at its usual distance. */
	public double worldSize() {
		return 1.6;
	}
}
