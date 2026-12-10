package dev.femboyware.mixin;

import dev.femboyware.FemboyWare;
import dev.femboyware.module.utility.NoRenderModule;
import net.minecraft.client.multiplayer.ClientLevel;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** No Render's Block Particles: no bits fly off a block breaking or being mined. */
@Mixin(ClientLevel.class)
public class NoRenderBlockParticlesMixin {
	//? if >=26.3 {
	/*private static final String CRACK = "addBreakingBlockEffects";
	*///?} else {
	private static final String CRACK = "addBreakingBlockEffect";
	//?}

	@Inject(method = {"addDestroyBlockEffect", CRACK}, at = @At("HEAD"), cancellable = true)
	private void femboyware$noBlockParticles(CallbackInfo ci) {
		if (FemboyWare.getModules() != null && FemboyWare.getModules().get(NoRenderModule.class).blockParticles()) ci.cancel();
	}
}
