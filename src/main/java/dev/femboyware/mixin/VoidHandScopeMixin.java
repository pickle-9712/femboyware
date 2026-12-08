package dev.femboyware.mixin;

import dev.femboyware.module.effects.VoidEntitiesModule;
import net.minecraft.client.renderer.entity.player.AvatarRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Void theme: your own arm in first person, when Hand is on. */
@Mixin(AvatarRenderer.class)
public class VoidHandScopeMixin {
	@Inject(method = "renderHand", at = @At("HEAD"), require = 0)
	private void femboyware$voidBegin(CallbackInfo ci) {
		VoidEntitiesModule.beginHand();
	}

	@Inject(method = "renderHand", at = @At("RETURN"), require = 0)
	private void femboyware$voidEnd(CallbackInfo ci) {
		VoidEntitiesModule.end();
	}
}
