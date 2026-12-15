package dev.femboyware.mixin;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.DeathScreen;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Draws Death Recap's card over the death screen. */
@Mixin(DeathScreen.class)
public abstract class DeathScreenRecapMixin {
	//? if >=26.1 {
	/*@Inject(method = "extractRenderState", at = @At("TAIL"), require = 0)
	*///?} else {
	@Inject(method = "render", at = @At("TAIL"), require = 0)
	//?}
	private void femboyware$deathRecap(GuiGraphics context, int mouseX, int mouseY, float deltaTicks, CallbackInfo ci) {
		dev.femboyware.module.utility.DeathRecapModule.drawOnDeathScreen(context);
	}
}
