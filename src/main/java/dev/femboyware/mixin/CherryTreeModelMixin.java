package dev.femboyware.mixin;

import dev.femboyware.module.themes.CherryTrees;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Sakura's cherry trees: when a tree's leaves or logs are asked for their model (by the chunk
 * builder, Sodium's too), the cherry tree's is given instead. The world's blocks don't change.
 */
//? if >=26.1 {
/*@Mixin(net.minecraft.client.renderer.block.BlockStateModelSet.class)
public abstract class CherryTreeModelMixin {
	@Shadow
	public abstract net.minecraft.client.renderer.block.dispatch.BlockStateModel get(BlockState state);

	@Inject(method = "get", at = @At("HEAD"), cancellable = true)
	private void femboyware$cherryTrees(BlockState state, CallbackInfoReturnable<net.minecraft.client.renderer.block.dispatch.BlockStateModel> cir) {
		BlockState cherry = CherryTrees.swap(state);
		if (cherry != null) cir.setReturnValue(CherryTrees.model(cherry, get(cherry)));
	}
}
*///?} else {
@Mixin(net.minecraft.client.renderer.block.BlockModelShaper.class)
public abstract class CherryTreeModelMixin {
	@Shadow
	public abstract net.minecraft.client.renderer.block.model.BlockStateModel getBlockModel(BlockState state);

	@Inject(method = "getBlockModel", at = @At("HEAD"), cancellable = true)
	private void femboyware$cherryTrees(BlockState state, CallbackInfoReturnable<net.minecraft.client.renderer.block.model.BlockStateModel> cir) {
		BlockState cherry = CherryTrees.swap(state);
		if (cherry != null) cir.setReturnValue(CherryTrees.model(cherry, getBlockModel(cherry)));
	}
}
//?}
