package dev.femboyware.arch;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.function.Predicate;
import java.util.function.ToDoubleFunction;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;

/** Arch client's TargetFinder (FamilyFunction, used with permission), as written. Arch's Sticky Target module isn't here. */
public final class TargetFinder {
	private TargetFinder() {
	}

	public static boolean eligible(Minecraft client, Player target, boolean throughWalls) {
		return target != null && Targets.attackable(client, target) && target.isPickable() && Targets.visible(client, target, throughWalls);
	}

	public static Player nearest(Minecraft client, boolean throughWalls, Predicate<Player> filter, ToDoubleFunction<Player> distance) {
		Player nearest = null;
		double nearestDistance = Double.POSITIVE_INFINITY;
		for (AbstractClientPlayer target : client.level.players()) {
			if (filter.test(target) && eligible(client, target, throughWalls)) {
				double value = distance.applyAsDouble(target);
				if (value < nearestDistance) {
					nearest = target;
					nearestDistance = value;
				}
			}
		}
		return nearest;
	}

	public static List<Player> sorted(Minecraft client, boolean throughWalls, Predicate<Player> filter, ToDoubleFunction<Player> distance) {
		ArrayList<Player> targets = new ArrayList<>();
		for (AbstractClientPlayer target : client.level.players()) {
			if (filter.test(target) && eligible(client, target, throughWalls)) {
				targets.add(target);
			}
		}
		targets.sort(Comparator.comparingDouble(distance));
		return targets;
	}

	public static double hitboxDistanceSqr(Vec3 eyes, Player target) {
		return eyes.distanceToSqr(RotationUtils.nearestPoint(eyes, target.getBoundingBox()));
	}
}
