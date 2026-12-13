package dev.femboyware.arch;

import java.util.function.Predicate;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.projectile.ProjectileUtil;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.ClipContext.Block;
import net.minecraft.world.level.ClipContext.Fluid;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.VoxelShape;

/**
 * Arch client's RotationRaycast (FamilyFunction, used with permission): the traces the copied modules
 * use, as written. Its held-item trace (for spears) isn't used by them and isn't here.
 */
public final class RotationRaycast {
	private RotationRaycast() {
	}

	/** The rotation an interaction goes out with: the server's (packet) rotation, else the camera. */
	public static Rotation interactionRotation(Minecraft client, float tickDelta) {
		Rotation rotation = ArchRotations.packetRotation();
		return rotation != null ? rotation : new Rotation(client.player.getViewYRot(tickDelta), client.player.getViewXRot(tickDelta));
	}

	public static BlockHitResult blocks(Rotation rotation, double range, ClipContext.Fluid fluids) {
		Minecraft minecraft = Minecraft.getInstance();
		if (minecraft.player != null && minecraft.level != null) {
			Vec3 eyes = minecraft.player.getEyePosition();
			Vec3 end = eyes.add(rotation.direction().scale(range));
			return minecraft.level.clip(new ClipContext(eyes, end, Block.OUTLINE, fluids, minecraft.player));
		} else {
			return null;
		}
	}

	public static BlockHitResult blocks(Rotation rotation, double range, ClipContext.Fluid fluids, BlockPos only) {
		Minecraft minecraft = Minecraft.getInstance();
		if (only != null && minecraft.player != null && minecraft.level != null) {
			Vec3 eyes = minecraft.player.getEyePosition();
			return block(eyes, eyes.add(rotation.direction().scale(range)), only, fluids);
		} else {
			return blocks(rotation, range, fluids);
		}
	}

	public static BlockHitResult block(Vec3 from, Vec3 to, BlockPos pos) {
		return block(from, to, pos, Fluid.NONE);
	}

	public static BlockHitResult block(Vec3 from, Vec3 to, BlockPos pos, ClipContext.Fluid fluids) {
		Minecraft minecraft = Minecraft.getInstance();
		if (minecraft.level == null) {
			return null;
		} else {
			BlockState state = minecraft.level.getBlockState(pos);
			VoxelShape shape = state.getShape(minecraft.level, pos);
			BlockHitResult hit = shape.isEmpty() ? null : shape.clip(from, to, pos);
			FluidState fluid = state.getFluidState();
			if (hit == null && fluids.canPick(fluid)) {
				hit = fluid.getShape(minecraft.level, pos).clip(from, to, pos);
			}
			if (hit != null) {
				return hit;
			} else {
				Vec3 delta = to.subtract(from);
				return BlockHitResult.miss(to, Direction.getApproximateNearest(delta.x, delta.y, delta.z), BlockPos.containing(to));
			}
		}
	}

	public static EntityHitResult entities(Rotation rotation, double range, Predicate<Entity> predicate) {
		Minecraft minecraft = Minecraft.getInstance();
		if (minecraft.player != null && minecraft.level != null) {
			Vec3 eyes = minecraft.player.getEyePosition();
			Vec3 direction = rotation.direction();
			Vec3 end = eyes.add(direction.scale(range));
			return ProjectileUtil.getEntityHitResult(minecraft.player, eyes, end, minecraft.player.getBoundingBox().expandTowards(direction.scale(range)).inflate(1.0), predicate, range * range);
		} else {
			return null;
		}
	}
}
