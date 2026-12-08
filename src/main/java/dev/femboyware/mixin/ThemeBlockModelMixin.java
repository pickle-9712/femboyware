package dev.femboyware.mixin;

import dev.femboyware.module.themes.ThemeBlocks;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Themes that change blocks (Sakura's cherry trees, Winter's snowy leaves and grass): when a block
 * is asked for its model (by the chunk builder, Sodium's too), the theme's model is given instead.
 * The world's blocks don't change.
 */
//? if >=26.1 {
/*@Mixin(net.minecraft.client.renderer.block.BlockStateModelSet.class)
public abstract class ThemeBlockModelMixin {
	@Shadow
	public abstract net.minecraft.client.renderer.block.dispatch.BlockStateModel get(BlockState state);

	@Inject(method = "get", at = @At("HEAD"), cancellable = true)
	private void femboyware$themeBlocks(BlockState state, CallbackInfoReturnable<net.minecraft.client.renderer.block.dispatch.BlockStateModel> cir) {
		ThemeBlocks.Swap swap = ThemeBlocks.swap(state);
		if (swap != null) cir.setReturnValue(ThemeBlocks.model(this, state, swap, this::get));
	}
}
*///?} else {
@Mixin(net.minecraft.client.renderer.block.BlockModelShaper.class)
public abstract class ThemeBlockModelMixin {
	@Shadow
	public abstract net.minecraft.client.renderer.block.model.BlockStateModel getBlockModel(BlockState state);

	@Inject(method = "getBlockModel", at = @At("HEAD"), cancellable = true)
	private void femboyware$themeBlocks(BlockState state, CallbackInfoReturnable<net.minecraft.client.renderer.block.model.BlockStateModel> cir) {
		ThemeBlocks.Swap swap = ThemeBlocks.swap(state);
		if (swap != null) cir.setReturnValue(ThemeBlocks.model(this, state, swap, this::getBlockModel));
	}

	/** Resource packs reloaded: the models made from the old ones go. */
	@Inject(method = "replaceCache", at = @At("HEAD"))
	private void femboyware$modelsReloaded(CallbackInfo ci) {
		ThemeBlocks.modelsReloaded();
	}
}
//?}
