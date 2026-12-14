package dev.femboyware.mixin;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import net.minecraft.client.model.Model;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.resources.Identifier;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * The main menu's glass player: drawn see-through with the back of each part hidden, so you see
 * through the glass to the menu behind it, not to the inside of the box.
 */
@Mixin(Model.class)
public class GlassSkinModelMixin {
	@ModifyReturnValue(method = "renderType(Lnet/minecraft/resources/Identifier;)Lnet/minecraft/client/renderer/rendertype/RenderType;", at = @At("RETURN"))
	private RenderType femboyware$glassCull(RenderType type, Identifier texture) {
		if (!dev.femboyware.gui.GlassSkin.isGlass(texture)) return type;
		//? if >=26.3 {
		/*return RenderTypes.entityTranslucentCull(texture);
		*///?} else if >=26.1 {
		/*return type;
		*///?} else {
		return RenderTypes.itemEntityTranslucentCull(texture);
		//?}
	}
}
