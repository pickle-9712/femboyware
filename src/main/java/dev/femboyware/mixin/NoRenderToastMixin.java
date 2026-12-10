package dev.femboyware.mixin;

import dev.femboyware.FemboyWare;
import dev.femboyware.module.utility.NoRenderModule;
import net.minecraft.client.gui.components.toasts.AdvancementToast;
import net.minecraft.client.gui.components.toasts.RecipeToast;
import net.minecraft.client.gui.components.toasts.Toast;
import net.minecraft.client.gui.components.toasts.ToastManager;
import net.minecraft.client.gui.components.toasts.TutorialToast;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** No Render's Toasts: advancement, recipe and tutorial pop-ups never show; system ones still do. */
@Mixin(ToastManager.class)
public class NoRenderToastMixin {
	@Inject(method = "addToast", at = @At("HEAD"), cancellable = true)
	private void femboyware$noToasts(Toast toast, CallbackInfo ci) {
		if (!(toast instanceof AdvancementToast || toast instanceof RecipeToast || toast instanceof TutorialToast)) return;
		if (FemboyWare.getModules() != null && FemboyWare.getModules().get(NoRenderModule.class).toasts()) ci.cancel();
	}
}
