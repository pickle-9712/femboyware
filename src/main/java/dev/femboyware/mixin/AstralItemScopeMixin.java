package dev.femboyware.mixin;

import dev.femboyware.module.effects.AstralArmorModule;
import net.minecraft.client.renderer.item.ItemStackRenderState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Astral Items: marks an item being handed in to be drawn, so its models know whether to go void. */
@Mixin(ItemStackRenderState.class)
public class AstralItemScopeMixin {
	@Inject(method = "submit", at = @At("HEAD"))
	private void femboyware$astralBegin(CallbackInfo ci) {
		AstralArmorModule.beginItem();
	}

	@Inject(method = "submit", at = @At("RETURN"))
	private void femboyware$astralEnd(CallbackInfo ci) {
		AstralArmorModule.end();
	}
}
