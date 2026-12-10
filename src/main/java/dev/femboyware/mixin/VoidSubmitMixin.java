package dev.femboyware.mixin;

import dev.femboyware.module.effects.AstralArmorModule;
import net.minecraft.client.renderer.SubmitNodeCollection;
import net.minecraft.client.renderer.rendertype.RenderType;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Void theme: every model an entity hands in to be drawn gets the void render type instead. */
@Mixin(SubmitNodeCollection.class)
public class VoidSubmitMixin {
	/** Astral Armor: trims on a covered player's armour aren't drawn, so the void goes over them. */
	@Inject(method = "submitModel", at = @At("HEAD"), cancellable = true)
	private void femboyware$hideTrim(CallbackInfo ci, @com.llamalad7.mixinextras.sugar.Local(argsOnly = true) RenderType type) {
		if (AstralArmorModule.hides(type)) ci.cancel();
	}

	@ModifyVariable(method = "submitModel", at = @At("HEAD"), argsOnly = true)
	private RenderType femboyware$voidModel(RenderType type) {
		return AstralArmorModule.swap(type);
	}

	@Inject(method = "submitModelPart", at = @At("HEAD"), cancellable = true, require = 0)
	private void femboyware$hideTrimPart(CallbackInfo ci, @com.llamalad7.mixinextras.sugar.Local(argsOnly = true) RenderType type) {
		if (AstralArmorModule.hides(type)) ci.cancel();
	}

	/** 1.21.11 draws loose model parts (a hand, a shield) through their own method. */
	@ModifyVariable(method = "submitModelPart", at = @At("HEAD"), argsOnly = true, require = 0)
	private RenderType femboyware$voidModelPart(RenderType type) {
		return AstralArmorModule.swap(type);
	}
}
