package dev.femboyware.mixin;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import dev.femboyware.FemboyWare;
import dev.femboyware.module.utility.NoRenderModule;
import net.minecraft.client.renderer.fog.environment.MobEffectFogEnvironment;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** No Render's Effect Fog: blindness and darkness never close the fog in. */
@Mixin(MobEffectFogEnvironment.class)
public class NoRenderEffectFogMixin {
	@ModifyReturnValue(method = "isApplicable", at = @At("RETURN"))
	private boolean femboyware$noEffectFog(boolean applies) {
		return applies && !(FemboyWare.getModules() != null && FemboyWare.getModules().get(NoRenderModule.class).effectFog());
	}
}
