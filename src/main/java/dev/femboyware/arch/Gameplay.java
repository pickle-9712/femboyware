package dev.femboyware.arch;

import dev.femboyware.util.Mc;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;

/** Arch client's Gameplay (FamilyFunction, used with permission). Its AutoTotem check isn't here: femboyware has no Arch AutoTotem. */
public final class Gameplay {
	private Gameplay() {
	}

	public static boolean focused(Minecraft client) {
		return !inMenu(client) && ArchCompat.windowFocused(client);
	}

	public static boolean inMenu(Minecraft client) {
		return Mc.screen() != null;
	}

	public static boolean canAct(Minecraft client) {
		LocalPlayer player = client.player;
		return player != null && client.level != null && player.isAlive() && !player.isSpectator() && focused(client);
	}
}
