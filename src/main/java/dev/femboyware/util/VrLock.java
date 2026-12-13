package dev.femboyware.util;

import java.util.function.BooleanSupplier;

/**
 * Whether the VR headset is on (Visor sets this; it stays false on versions without Visor). While it
 * is, keybinds don't toggle modules: the only keys the game gets are moving, jumping, crouching and Escape.
 */
public final class VrLock {
	private static volatile BooleanSupplier on = () -> false;

	private VrLock() {
	}

	public static void set(BooleanSupplier supplier) {
		on = supplier;
	}

	public static boolean active() {
		return on.getAsBoolean();
	}
}
