package dev.femboyware.mixin;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import dev.femboyware.module.themes.ThemeModule;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Leaves with a fixed colour rather than the biome's (birch, spruce): themes can change it too, so
 * Autumn's birches turn yellow. Vanilla and Sodium both get their colour here.
 */
//? if >=26.1 {
/*@Mixin(net.minecraft.client.color.block.BlockTintSources.class)
public class BirchColorMixin {
	@ModifyReturnValue(method = "lambda$constant$0", at = @At("RETURN"))
	private static int femboyware$fixedLeafColor(int color) {
		return ThemeModule.fixedLeafColor(color);
	}
}
*///?} else {
@Mixin(net.minecraft.client.color.block.BlockColors.class)
public class BirchColorMixin {
	/** Birch leaves' colour. */
	@ModifyReturnValue(method = "method_1687", at = @At("RETURN"))
	private static int femboyware$fixedLeafColor(int color) {
		return ThemeModule.fixedLeafColor(color);
	}
}
//?}
