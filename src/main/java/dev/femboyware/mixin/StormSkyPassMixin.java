package dev.femboyware.mixin;

import net.minecraft.client.renderer.LevelRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * On 26.x Storm Sky paints straight after the sky, before the world: everything drawn after it
 * (terrain, water, see-through effects like Sky Lanterns) then sits on top of the storm instead of
 * being painted over as sky.
 */
@Mixin(LevelRenderer.class)
public abstract class StormSkyPassMixin {
	@Inject(method = "lambda$addSkyPass$0", at = @At("TAIL"), require = 0, remap = false)
	private void femboyware$stormUnderWorld(CallbackInfo ci) {
		//? if >=26.1 {
		/*dev.femboyware.FemboyWare.getModules().get(dev.femboyware.module.render.StormSkyModule.class).applyUnderWorld();
		*///?}
	}
}
