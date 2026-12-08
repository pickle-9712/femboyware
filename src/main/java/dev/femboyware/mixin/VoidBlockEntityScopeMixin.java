package dev.femboyware.mixin;

import com.mojang.blaze3d.vertex.PoseStack;
import dev.femboyware.module.effects.VoidEntitiesModule;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderDispatcher;
import net.minecraft.client.renderer.blockentity.state.BlockEntityRenderState;
import net.minecraft.client.renderer.state.CameraRenderState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Void theme: chests, signs, beds, banners and heads, when Block Entities is on. */
@Mixin(BlockEntityRenderDispatcher.class)
public class VoidBlockEntityScopeMixin {
	@Inject(method = "submit", at = @At("HEAD"))
	private void femboyware$voidBegin(BlockEntityRenderState state, PoseStack poseStack, SubmitNodeCollector collector, CameraRenderState camera, CallbackInfo ci) {
		VoidEntitiesModule.beginBlockEntity();
	}

	@Inject(method = "submit", at = @At("RETURN"))
	private void femboyware$voidEnd(BlockEntityRenderState state, PoseStack poseStack, SubmitNodeCollector collector, CameraRenderState camera, CallbackInfo ci) {
		VoidEntitiesModule.end();
	}
}
