package dev.femboyware.util;

import com.mojang.blaze3d.platform.InputConstants;
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import org.lwjgl.glfw.GLFW;

public final class KeyUtil {
	private static final Minecraft mc = Minecraft.getInstance();

	private KeyUtil() {
	}

	/** Whether the key or mouse button bound to {@code binding} is held down right now, ignoring screens. */
	public static boolean isPhysicallyPressed(KeyMapping binding) {
		InputConstants.Key key = KeyBindingHelper.getBoundKeyOf(binding);
		if (key.getValue() == InputConstants.UNKNOWN.getValue()) return false;
		long handle = mc.getWindow().handle();
		if (key.getType() == InputConstants.Type.MOUSE) return GLFW.glfwGetMouseButton(handle, key.getValue()) == GLFW.GLFW_PRESS;
		return isKeyDown(key.getValue());
	}

	/**
	 * Mouse buttons in keybinds: 1000 plus the button counted the GLFW way (middle 2, side buttons
	 * 3 and 4), the same on every version, so they never clash with keyboard keys.
	 */
	public static final int MOUSE = 1000;

	public static boolean isMouse(int key) {
		return key >= MOUSE;
	}

	/** The keybind code for a mouse button as the game reports it (26.3 counts them the SDL way). */
	public static int mouseCode(int button) {
		//? if >=26.3 {
		/*return MOUSE + (button >= 4 ? button - 1 : button == 2 ? 2 : button - 1);
		*///?} else {
		return MOUSE + button;
		//?}
	}

	/** The game's own number for the mouse button in {@code key}. */
	private static int rawButton(int key) {
		int b = key - MOUSE;
		//? if >=26.3 {
		/*return b >= 3 ? b + 1 : b == 2 ? 2 : b + 1;
		*///?} else {
		return b;
		//?}
	}

	/** A key's name for a keybind button: "Mouse 4" and "Mouse 5" for the side buttons. */
	public static String keyName(int key) {
		if (key < 0) return "None";
		if (isMouse(key)) return key - MOUSE == 2 ? "Middle Mouse" : "Mouse " + (key - MOUSE + 1);
		return InputConstants.Type.KEYSYM.getOrCreate(key).getDisplayName().getString();
	}

	/** Whether a keyboard key, or a mouse button bound as one, is held down right now. */
	public static boolean isKeyDown(int key) {
		if (isMouse(key)) return GLFW.glfwGetMouseButton(mc.getWindow().handle(), rawButton(key)) == GLFW.GLFW_PRESS;
		//? if >=26.3 {
		/*return InputConstants.isKeyDown(key);
		*///?} else {
		return InputConstants.isKeyDown(mc.getWindow(), key);
		//?}
	}

	/** Puts {@code binding} back to whatever the physical key says. */
	public static void sync(KeyMapping binding) {
		binding.setDown(isPhysicallyPressed(binding));
	}
}
