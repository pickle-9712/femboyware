package dev.femboyware.mixin;

import dev.femboyware.module.effects.AstralArmorModule;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Astral Armor: 26.3 draws armour trims with a render type of their own from a texture made for
 * each trim, so they're known by where they come from rather than by texture name. (Older versions
 * have no such method; there the trim atlas's name gives them away.)
 */
@Mixin(RenderTypes.class)
public class AstralTrimMixin {
	@Inject(method = "armorTrim", at = @At("RETURN"), require = 0)
	private static void femboyware$trim(CallbackInfoReturnable<RenderType> cir) {
		AstralArmorModule.markTrim(cir.getReturnValue());
	}
}
