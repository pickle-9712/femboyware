package dev.femboyware.mixin;

import dev.femboyware.FemboyWare;
import dev.femboyware.module.utility.NoRenderModule;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.state.EntityRenderState;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** No Render's Entity Fire: burning players and mobs are drawn without their flames. */
@Mixin(EntityRenderer.class)
public class NoRenderEntityFireMixin {
	@Inject(method = "extractRenderState", at = @At("TAIL"))
	private void femboyware$noEntityFire(Entity entity, EntityRenderState state, float tickDelta, CallbackInfo ci) {
		if (FemboyWare.getModules() != null && FemboyWare.getModules().get(NoRenderModule.class).entityFire()) state.displayFireAnimation = false;
	}
}
