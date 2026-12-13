package dev.femboyware.visor.mixin;

import dev.femboyware.visor.VisorController;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.gui.GuiGraphics;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

//? if >=26.3 {
/*@Mixin(net.minecraft.client.gui.Hud.class)
*///?} else {
@Mixin(net.minecraft.client.gui.Gui.class)
//?}
abstract class GuiMixin {
	//? if >=26.3 {
	/*private static final String RENDER = "extractRenderState";
	*///?} else {
	private static final String RENDER = "render";
	//?}

	/** The normal HUD (hotbar, crosshair, hearts) is replaced by the headset view. */
	@Inject(method = RENDER, at = @At("HEAD"), cancellable = true)
	private void visor$hideHud(GuiGraphics graphics, DeltaTracker deltaTracker, CallbackInfo ci) {
		if (VisorController.get().active()) {
			ci.cancel();
		}
	}
}
