package dev.femboyware.mixin;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import dev.femboyware.FemboyWare;
import dev.femboyware.module.utility.NoRenderModule;
import net.minecraft.client.renderer.fog.FogRenderer;
import net.minecraft.world.level.material.FogType;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** No Render's Liquid Fog: the camera counts as in open air, so water, lava and powder snow get the land's fog. */
@Mixin(FogRenderer.class)
public class NoRenderFogMixin {
	@ModifyReturnValue(method = "getFogType", at = @At("RETURN"))
	private FogType femboyware$noLiquidFog(FogType type) {
		if (type != FogType.WATER && type != FogType.LAVA && type != FogType.POWDER_SNOW) return type;
		return FemboyWare.getModules() != null && FemboyWare.getModules().get(NoRenderModule.class).liquidFog() ? FogType.ATMOSPHERIC : type;
	}
}
