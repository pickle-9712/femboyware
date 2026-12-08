package dev.femboyware.mixin;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import dev.femboyware.module.themes.ThemeModule;
import net.minecraft.world.level.biome.Biome;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Themes: grass, leaves and water take the theme's colours. Hooked on the biome itself rather than
 * vanilla's colour blending, because Sodium does its own blending but still asks the biome.
 */
@Mixin(Biome.class)
public class BiomeColorMixin {
	@ModifyReturnValue(method = "getGrassColor", at = @At("RETURN"))
	private int femboyware$themeGrass(int original) {
		return ThemeModule.grassColor(original);
	}

	@ModifyReturnValue(method = {"getFoliageColor", "getDryFoliageColor"}, at = @At("RETURN"))
	private int femboyware$themeFoliage(int original) {
		return ThemeModule.foliageColor(original);
	}

	@ModifyReturnValue(method = "getWaterColor", at = @At("RETURN"))
	private int femboyware$themeWater(int original) {
		return ThemeModule.waterColor(original);
	}
}
