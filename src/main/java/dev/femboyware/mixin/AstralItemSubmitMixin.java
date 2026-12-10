package dev.femboyware.mixin;

import net.minecraft.client.renderer.SubmitNodeCollection;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

/**
 * Astral Items: an item handed in to be drawn while it should go void is drawn with the void render
 * type. 1.21.11 hands the render type in; 26.x keeps it on each quad, so the quads are swapped.
 */
@Mixin(SubmitNodeCollection.class)
public class AstralItemSubmitMixin {
	//? if >=26.3 {
	/*@ModifyVariable(method = "submitItem", at = @At("HEAD"), argsOnly = true)
	private net.minecraft.client.resources.model.geometry.ItemQuads femboyware$astralItem(net.minecraft.client.resources.model.geometry.ItemQuads quads) {
		return dev.femboyware.util.AstralItemQuads.swap(quads);
	}
	*///?} else if >=26.1 {
	/*@ModifyVariable(method = "submitItem", at = @At("HEAD"), argsOnly = true)
	private java.util.List<net.minecraft.client.resources.model.geometry.BakedQuad> femboyware$astralItem(java.util.List<net.minecraft.client.resources.model.geometry.BakedQuad> quads) {
		return dev.femboyware.util.AstralItemQuads.swap(quads);
	}
	*///?} else {
	@ModifyVariable(method = "submitItem", at = @At("HEAD"), argsOnly = true)
	private net.minecraft.client.renderer.rendertype.RenderType femboyware$astralItem(net.minecraft.client.renderer.rendertype.RenderType type) {
		return dev.femboyware.module.effects.AstralArmorModule.itemScoped() ? dev.femboyware.module.effects.AstralArmorModule.swap(type) : type;
	}
	//?}
}
