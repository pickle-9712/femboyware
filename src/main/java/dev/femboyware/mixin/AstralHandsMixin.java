package dev.femboyware.mixin;

import dev.femboyware.module.effects.AstralArmorModule;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Astral Items: your hands in first person are you, so what's in them follows Yourself. */
//? if >=26.3 {
/*@Mixin(net.minecraft.client.renderer.FirstPersonHandsAndItemsRenderer.class)
*///?} else {
@Mixin(net.minecraft.client.renderer.ItemInHandRenderer.class)
//?}
public class AstralHandsMixin {
	@Inject(method = {"renderHandsWithItems", "submitHandsWithItems"}, at = @At("HEAD"), require = 0)
	private void femboyware$astralBegin(CallbackInfo ci) {
		AstralArmorModule.beginFirstPerson();
	}

	@Inject(method = {"renderHandsWithItems", "submitHandsWithItems"}, at = @At("RETURN"), require = 0)
	private void femboyware$astralEnd(CallbackInfo ci) {
		AstralArmorModule.end();
	}
}
