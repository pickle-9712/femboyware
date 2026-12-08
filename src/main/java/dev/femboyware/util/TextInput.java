package dev.femboyware.util;

/**
 * From 26.3 the game runs on SDL, which only sends typed characters while text input is switched on,
 * and the game only switches it on for its own text boxes. The mod's screens draw their own (the
 * ClickGUI search, setting text, number boxes), so without this nothing typed ever reached them.
 * Keeps text input on while one of our screens is open. Older versions (GLFW) always send characters.
 */
public final class TextInput {
	private TextInput() {
	}

	private static Object owner;

	/** Each tick and when one of our screens opens: on for our screens, off again once they're gone. */
	public static void sync() {
		//? if >=26.3 {
		/*net.minecraft.client.Minecraft mc = net.minecraft.client.Minecraft.getInstance();
		net.minecraft.client.gui.screens.Screen screen = dev.femboyware.util.Mc.screen();
		Object want = screen != null && screen.getClass().getName().startsWith("dev.femboyware.") ? screen : null;
		if (want == owner) return;
		if (owner != null) mc.textInputManager().stopTextInput(owner);
		owner = want;
		if (want != null) mc.textInputManager().startTextInput(want);
		*///?}
	}
}
