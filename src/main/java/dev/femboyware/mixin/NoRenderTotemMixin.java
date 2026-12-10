package dev.femboyware.mixin;

import dev.femboyware.FemboyWare;
import dev.femboyware.module.utility.NoRenderModule;
//? if >=26.3 {
/*import net.minecraft.client.player.LocalPlayer;
*///?} else {
import net.minecraft.client.renderer.GameRenderer;
//?}
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** No Render's Totem Animation: a popped totem doesn't fly up the screen. */
//? if >=26.3 {
/*// The animation moved onto the player
@Mixin(LocalPlayer.class)
*///?} else {
@Mixin(GameRenderer.class)
//?}
public class NoRenderTotemMixin {
	@Inject(method = "displayItemActivation", at = @At("HEAD"), cancellable = true)
	private void femboyware$noTotemAnimation(ItemStack stack, CallbackInfo ci) {
		if (FemboyWare.getModules() != null && FemboyWare.getModules().get(NoRenderModule.class).totemAnimation()) ci.cancel();
	}
}
