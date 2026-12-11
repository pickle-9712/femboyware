package dev.femboyware.mixin;

import dev.femboyware.FemboyWare;
import dev.femboyware.module.utility.NoRenderModule;
import net.minecraft.client.renderer.blockentity.AbstractSignRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** No Render's Sign Text: signs are drawn without their writing. */
@Mixin(AbstractSignRenderer.class)
public class SignTextMixin {
	@Inject(method = "submitSignText", at = @At("HEAD"), cancellable = true)
	private void femboyware$hideSignText(CallbackInfo ci) {
		if (FemboyWare.getModules() != null && FemboyWare.getModules().get(NoRenderModule.class).signText()) ci.cancel();
	}
}
