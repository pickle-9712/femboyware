package dev.femboyware.util;

import java.util.HashMap;
import java.util.Map;

/**
 * Keybinds are saved as GLFW key codes, the numbers 1.21.11 and 26.2 use. From 26.3 the game runs on
 * SDL, where the same key has a different number, so binds made on one version came out as random
 * other keys on the other. 26.3 translates through the key's name on the way in and out of the
 * config; older versions save the codes as they are.
 */
public final class KeyCodes {
	private KeyCodes() {
	}

	/** GLFW key code to the game's key name (key.keyboard.*), the same on every version. */
	private static final Map<Integer, String> NAMES = new HashMap<>();
	private static final Map<String, Integer> CODES = new HashMap<>();

	private static void put(int glfw, String name) {
		NAMES.put(glfw, "key.keyboard." + name);
		CODES.put("key.keyboard." + name, glfw);
	}

	static {
		put(32, "space");
		put(39, "apostrophe");
		put(44, "comma");
		put(45, "minus");
		put(46, "period");
		put(47, "slash");
		for (int i = 0; i <= 9; i++) put(48 + i, String.valueOf(i));
		put(59, "semicolon");
		put(61, "equal");
		for (char c = 'a'; c <= 'z'; c++) put(65 + (c - 'a'), String.valueOf(c));
		put(91, "left.bracket");
		put(92, "backslash");
		put(93, "right.bracket");
		put(96, "grave.accent");
		put(161, "world.1");
		put(162, "world.2");
		put(256, "escape");
		put(257, "enter");
		put(258, "tab");
		put(259, "backspace");
		put(260, "insert");
		put(261, "delete");
		put(262, "right");
		put(263, "left");
		put(264, "down");
		put(265, "up");
		put(266, "page.up");
		put(267, "page.down");
		put(268, "home");
		put(269, "end");
		put(280, "caps.lock");
		put(281, "scroll.lock");
		put(282, "num.lock");
		put(283, "print.screen");
		put(284, "pause");
		for (int i = 1; i <= 25; i++) put(289 + i, "f" + i);
		for (int i = 0; i <= 9; i++) put(320 + i, "keypad." + i);
		put(330, "keypad.decimal");
		put(331, "keypad.divide");
		put(332, "keypad.multiply");
		put(333, "keypad.subtract");
		put(334, "keypad.add");
		put(335, "keypad.enter");
		put(336, "keypad.equal");
		put(340, "left.shift");
		put(341, "left.control");
		put(342, "left.alt");
		put(343, "left.win");
		put(344, "right.shift");
		put(345, "right.control");
		put(346, "right.alt");
		put(347, "right.win");
		put(348, "menu");
	}

	/** A key as this version knows it, to the GLFW code saved in the config. */
	public static int toFile(int key) {
		if (key < 0) return key;
		//? if >=26.3 {
		/*String name = com.mojang.blaze3d.platform.InputConstants.Type.KEYBOARD.getOrCreate(key).getName();
		Integer glfw = CODES.get(name);
		return glfw == null ? -1 : glfw;
		*///?} else {
		return key;
		//?}
	}

	/**
	 * Jars before 1.0.208 saved 26.3's own SDL numbers. The ones GLFW never uses (below 32, and
	 * 163-255) can only have come from there, so letters, digits and modifiers bound back then are
	 * read as SDL and turned into the GLFW code they mean. -1 if {@code saved} isn't one of those.
	 */
	private static int oldSdl(int saved) {
		if (saved >= 4 && saved <= 29) return 65 + saved - 4; // a-z
		if (saved >= 30 && saved <= 38) return 49 + saved - 30; // 1-9
		if (saved == 39) return 48; // 0
		return switch (saved) {
			case 224 -> 341; // left control
			case 225 -> 340; // left shift
			case 226 -> 342; // left alt
			case 227 -> 343; // left win
			case 228 -> 345; // right control
			case 229 -> 344; // right shift
			case 230 -> 346; // right alt
			case 231 -> 347; // right win
			default -> -1;
		};
	}

	/** A GLFW code from the config, to the key as this version knows it (-1 if it has no such key). */
	public static int fromFile(int saved) {
		if (saved < 0) return saved;
		if (saved < 32 || (saved > 162 && saved < 256)) {
			int glfw = oldSdl(saved);
			if (glfw == -1) return -1;
			saved = glfw;
		}
		//? if >=26.3 {
		/*String name = NAMES.get(saved);
		if (name == null) return -1;
		com.mojang.blaze3d.platform.InputConstants.Key key = com.mojang.blaze3d.platform.InputConstants.getKey(name);
		return key == com.mojang.blaze3d.platform.InputConstants.UNKNOWN ? -1 : key.getValue();
		*///?} else {
		return saved;
		//?}
	}
}
