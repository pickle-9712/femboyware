package dev.femboyware.mixin;

import com.mojang.blaze3d.vertex.PoseStack;
import dev.femboyware.module.effects.VoidEntitiesModule;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.entity.EntityRenderDispatcher;
import net.minecraft.client.renderer.entity.state.EntityRenderState;
import net.minecraft.client.renderer.state.CameraRenderState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Void theme: marks which entity is being handed in to be drawn, so its models know whether to go void. */
@Mixin(EntityRenderDispatcher.class)
public class VoidEntityScopeMixin {
	@Inject(method = "submit", at = @At("HEAD"))
	private void femboyware$voidBegin(EntityRenderState state, CameraRenderState camera, double x, double y, double z, PoseStack poseStack, SubmitNodeCollector collector, CallbackInfo ci) {
		VoidEntitiesModule.beginEntity(state);
	}

	@Inject(method = "submit", at = @At("RETURN"))
	private void femboyware$voidEnd(EntityRenderState state, CameraRenderState camera, double x, double y, double z, PoseStack poseStack, SubmitNodeCollector collector, CallbackInfo ci) {
		VoidEntitiesModule.end();
	}
}
