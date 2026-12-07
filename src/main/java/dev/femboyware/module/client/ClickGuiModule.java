package dev.femboyware.module.client;

import dev.femboyware.util.Mc;
import dev.femboyware.gui.ClickGuiScreen;
import dev.femboyware.gui.Theme;
import dev.femboyware.module.Category;
import dev.femboyware.module.Module;
import org.lwjgl.glfw.GLFW;

public class ClickGuiModule extends Module {
	private ClickGuiScreen screen;
	/**
	 * How the menu looks. Panel: everything in one window with a sidebar. Columns: a column per
	 * section. In World: the panel hung in the world in front of you. Orbit: the columns in 3D,
	 * circling round you and bobbing. In World and Orbit keep your mouse locked; you aim with the
	 * crosshair and can walk about.
	 */
	public enum Style { PANEL, COLUMNS, IN_WORLD, ORBIT }

	private final dev.femboyware.setting.EnumSetting<Style> style = add(new dev.femboyware.setting.EnumSetting<>("Style", "Panel: one window. Columns: a column per section. In World: the panel hung in the world in front of you. Orbit: the columns circling round you in 3D. In World and Orbit lock your mouse; aim with the crosshair", Style.PANEL));
	private final dev.femboyware.setting.NumberSetting orbitRadius = add(new dev.femboyware.setting.NumberSetting("Orbit Radius", "How far from you the columns circle, in blocks", 2.4, 1.2, 6, 0.1)).visibleWhen(() -> style.get() == Style.ORBIT);
	private final dev.femboyware.setting.NumberSetting orbitSpeed = add(new dev.femboyware.setting.NumberSetting("Orbit Speed", "Degrees a second the ring spins round you (0 = still)", 15, 0, 60, 1)).visibleWhen(() -> style.get() == Style.ORBIT);
	private final dev.femboyware.setting.NumberSetting orbitBob = add(new dev.femboyware.setting.NumberSetting("Orbit Bob", "How far they bob up and down, in blocks", 0.06, 0, 0.4, 0.01)).visibleWhen(() -> style.get() == Style.ORBIT);
	/** Old on/off for the world panel, now Style: In World; only read once to carry it over. */
	private final dev.femboyware.setting.BoolSetting inWorld = add(new dev.femboyware.setting.BoolSetting("In World", "Old setting, now Style: In World", false)).visibleWhen(() -> false);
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
		super("ClickGUI", "Opens this menu", Category.MISC, GLFW.GLFW_KEY_RIGHT_SHIFT);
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
