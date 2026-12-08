package dev.femboyware.mixin;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import dev.femboyware.module.themes.ThemeModule;
import net.minecraft.client.renderer.BiomeColors;
import net.minecraft.world.level.biome.Biome;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Themes whose trees change colour from place to place (Autumn's orange, red and gold): the leaf
 * colour the biome gives, at each spot. Both vanilla and Sodium blend leaf colours through this.
 */
@Mixin(BiomeColors.class)
public class FoliageColorMixin {
	//? if >=26.1 {
	/*@ModifyReturnValue(method = "lambda$static$0", at = @At("RETURN"))
	*///?} else {
	@ModifyReturnValue(method = "method_23791", at = @At("RETURN"))
	//?}
	private static int femboyware$foliageAt(int color, Biome biome, double x, double z) {
		return ThemeModule.foliageAt(color, x, z);
	}
}
