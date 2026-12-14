package dev.femboyware.mixin;

import net.minecraft.client.gui.render.pip.PictureInPictureRenderer;
import org.spongepowered.asm.mixin.Mixin;

/**
 * Glass Players on the main menu: once the menu's player model is drawn on its own, and before
 * it's put on screen, turn it to glass with the same shader as players in game.
 */
@Mixin(PictureInPictureRenderer.class)
public abstract class PictureInPictureGlassMixin {
	//? if >=26.3 {
	/*@org.spongepowered.asm.mixin.Shadow
	private com.mojang.renderpearl.api.textures.GpuTexture texture;
	@org.spongepowered.asm.mixin.Shadow
	private com.mojang.renderpearl.api.textures.GpuTextureView textureView;

	@org.spongepowered.asm.mixin.injection.Inject(method = "prepare", at = @org.spongepowered.asm.mixin.injection.At(value = "INVOKE",
		target = "Lnet/minecraft/client/gui/render/pip/PictureInPictureRenderer;blitTexture(Lnet/minecraft/client/renderer/state/gui/pip/PictureInPictureRenderState;Lnet/minecraft/client/renderer/state/gui/GuiRenderState;)V",
		ordinal = 1))
	private void femboyware$glassMenuModel(org.spongepowered.asm.mixin.injection.callback.CallbackInfo ci) {
		if ((Object) this instanceof net.minecraft.client.gui.render.pip.GuiSkinRenderer)
			dev.femboyware.module.render.GlassPlayersModule.glassMenuModel(texture, textureView);
	}
	*///?}
}
