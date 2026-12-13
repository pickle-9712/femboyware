package dev.femboyware.arch;

import dev.femboyware.util.TargetUtil;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;

/**
 * Arch client's Targets (FamilyFunction, used with permission), as written, plus femboyware's friend,
 * bodyguard and anti-bot checks so it never goes for your friends.
 */
public final class Targets {
	private Targets() {
	}

	public static boolean attackable(Minecraft client, Player target) {
		LocalPlayer player = client.player;
		return player != null && target != null && target != player && target.isAlive() && !target.isSpectator() && target.level() == player.level() && target.isPickable()
			&& TargetUtil.isValid(target);
	}

	public static boolean visible(Minecraft client, Player target, boolean throughWalls) {
		return throughWalls || client.player == null || client.player.hasLineOfSight(target);
	}

	public static boolean pickable(Entity entity) {
		return entity.isPickable() && entity.isAlive();
	}
}
