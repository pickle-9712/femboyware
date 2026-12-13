package dev.femboyware.arch;

import net.minecraft.core.BlockPos;
import net.minecraft.world.Difficulty;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;
import net.minecraft.util.Mth;

/**
 * Arch client's AnchorDamage (FamilyFunction, used with permission): the blast damage AnchorAura picks
 * anchors by, as written. Its after-armour estimate (only used for Arch's HUD and CrystalAura) isn't here.
 */
public final class AnchorDamage {
	private AnchorDamage() {
	}

	public static boolean harmless(Player player) {
		return player.isCreative() || player.isSpectator() || player.getAbilities().invulnerable || player.level().getDifficulty() == Difficulty.PEACEFUL;
	}

	public static float blastDamage(Player player, BlockPos anchor, BlockPos shield) {
		return blastDamage(player, Vec3.atCenterOf(anchor), 5.0F, anchor, shield);
	}

	public static float crystalDamage(Player player, Vec3 crystal) {
		return blastDamage(player, crystal, 6.0F, null, null);
	}

	private static float blastDamage(Player player, Vec3 center, float radius, BlockPos anchor, BlockPos shield) {
		return blastDamage(player, center, radius, anchor, shield, Shapes.block(), Vec3.ZERO);
	}

	private static float blastDamage(Player player, Vec3 center, float radius, BlockPos anchor, BlockPos shield, VoxelShape shape, Vec3 offset) {
		Level level = player.level();
		double distance = Math.sqrt(player.position().add(offset).distanceToSqr(center)) / (double) (radius * 2.0F);
		if (distance > 1.0) {
			return 0.0F;
		} else {
			double impact = (1.0 - distance) * (double) exposure(level, center, player, anchor, shield, shape, offset);
			float damage = (float) ((impact * impact + impact) / 2.0 * 7.0 * (double) (radius * 2.0F) + 1.0);
			Difficulty difficulty = level.getDifficulty();
			if (difficulty == Difficulty.EASY) {
				damage = Math.min(damage / 2.0F + 1.0F, damage);
			} else if (difficulty == Difficulty.HARD) {
				damage = damage * 3.0F / 2.0F;
			}
			return damage;
		}
	}

	private static float exposure(Level level, Vec3 center, Player player, BlockPos anchor, BlockPos shield, VoxelShape shape, Vec3 offset) {
		AABB box = player.getBoundingBox().move(offset);
		double stepX = 1.0 / ((box.maxX - box.minX) * 2.0 + 1.0);
		double stepY = 1.0 / ((box.maxY - box.minY) * 2.0 + 1.0);
		double stepZ = 1.0 / ((box.maxZ - box.minZ) * 2.0 + 1.0);
		double offsetX = (1.0 - Math.floor(1.0 / stepX) * stepX) / 2.0;
		double offsetZ = (1.0 - Math.floor(1.0 / stepZ) * stepZ) / 2.0;
		if (!(stepX < 0.0) && !(stepY < 0.0) && !(stepZ < 0.0)) {
			CollisionContext context = CollisionContext.of(player);
			int clear = 0;
			int total = 0;
			for (double x = 0.0; x <= 1.0; x += stepX) {
				for (double y = 0.0; y <= 1.0; y += stepY) {
					for (double z = 0.0; z <= 1.0; z += stepZ) {
						Vec3 point = new Vec3(Mth.lerp(x, box.minX, box.maxX) + offsetX, Mth.lerp(y, box.minY, box.maxY), Mth.lerp(z, box.minZ, box.maxZ) + offsetZ);
						if (!blocked(level, point, center, anchor, shield, shape, context)) {
							++clear;
						}
						++total;
					}
				}
			}
			return (float) clear / (float) total;
		} else {
			return 0.0F;
		}
	}

	private static boolean blocked(Level level, Vec3 from, Vec3 to, BlockPos anchor, BlockPos shield, VoxelShape shieldShape, CollisionContext context) {
		return BlockGetter.traverseBlocks(from, to, level, (world, pos) -> {
			if (pos.equals(anchor)) {
				return null;
			} else if (pos.equals(shield)) {
				return shieldShape.clip(from, to, pos) != null ? Boolean.TRUE : null;
			} else {
				VoxelShape shape = world.getBlockState(pos).getCollisionShape(world, pos, context);
				return shape.clip(from, to, pos) != null ? Boolean.TRUE : null;
			}
		}, (world) -> Boolean.FALSE);
	}
}
