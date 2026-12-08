package dev.femboyware.mixin;

import dev.femboyware.module.effects.VoidEntitiesModule;
import net.minecraft.client.renderer.SubmitNodeCollection;
import net.minecraft.client.renderer.rendertype.RenderType;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

/** Void theme: every model an entity hands in to be drawn gets the void render type instead. */
@Mixin(SubmitNodeCollection.class)
public class VoidSubmitMixin {
	@ModifyVariable(method = "submitModel", at = @At("HEAD"), argsOnly = true)
	private RenderType femboyware$voidModel(RenderType type) {
		return VoidEntitiesModule.swap(type);
	}

	/** 1.21.11 draws loose model parts (a hand, a shield) through their own method. */
	@ModifyVariable(method = "submitModelPart", at = @At("HEAD"), argsOnly = true, require = 0)
	private RenderType femboyware$voidModelPart(RenderType type) {
		return VoidEntitiesModule.swap(type);
	}
}
