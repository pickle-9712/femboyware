package dev.femboyware.util;

import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;

/** Client-side chat messages from the client itself. Nothing is sent to the server. */
public final class ChatUtil {
	private ChatUtil() {
	}

	/** Above 0 while a dot-command runs: its replies belong in chat. */
	public static int replying;

	/**
	 * Something from the client. A command's reply goes in chat; anything else (alerts, warnings,
	 * things found) goes to the Notifications module, which shows it as a toast, in chat, or both.
	 */
	public static void info(String message) {
		Minecraft mc = Minecraft.getInstance();
		if (mc.gui == null) return;
		if (replying == 0 && dev.femboyware.module.hud.ModuleNotificationsModule.alert(message)) return;
		chat(message);
	}

	/** Straight to chat, whatever the Notifications module says. */
	public static void chat(String message) {
		if (Minecraft.getInstance().gui == null) return;
		Mc.addChat(Component.literal("[" + dev.femboyware.module.theme.BrandingModule.name() + "] ").withStyle(style -> style.withColor(dev.femboyware.gui.Theme.chatPrefix() & 0xFFFFFF))
			.append(Component.literal(message).withStyle(ChatFormatting.WHITE)));
	}

	public static String coords(BlockPos pos) {
		return pos.getX() + ", " + pos.getY() + ", " + pos.getZ();
	}

	/** Which way something {@code dx}, {@code dz} away points, as on a compass: north, north-east and so on. */
	public static String compass(double dx, double dz) {
		String[] names = {"south", "south-west", "west", "north-west", "north", "north-east", "east", "south-east"};
		// Minecraft's yaw: 0 is south (+z), 90 west (-x)
		double yaw = Math.toDegrees(Math.atan2(-dx, dz));
		return names[(int) Math.floorMod(Math.round(yaw / 45.0), 8)];
	}
}
