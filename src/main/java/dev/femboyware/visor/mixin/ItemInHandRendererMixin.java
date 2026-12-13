package dev.femboyware.visor.mixin;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import dev.femboyware.visor.VisorController;
import dev.femboyware.visor.headset.FirstPersonHeadset;
import net.minecraft.client.renderer.SubmitNodeCollector;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
//? if >=26.3 {
/*import net.minecraft.client.renderer.FirstPersonHandsAndItemsRenderer;
import net.minecraft.client.renderer.state.level.FirstPersonHandsAndItemsRenderState;
import net.minecraft.client.renderer.state.level.PlayerRenderState;
*///?} else {
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.ItemInHandRenderer;
import net.minecraft.util.Mth;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Shadow;
//?}

/**
 * While the headset is involved the normal first person hands are replaced: by the arms that carry
 * the headset during the animations, and by the ghost hands (drawn later) while it is on.
 */
//? if >=26.3 {
/*@Mixin(FirstPersonHandsAndItemsRenderer.class)
abstract class ItemInHandRendererMixin {
	@Inject(method = "submitHandsWithItems", at = @At("HEAD"), cancellable = true)
	private void visor$replaceHands(float partialTick, PoseStack poseStack, SubmitNodeCollector collector, PlayerRenderState player,
									FirstPersonHandsAndItemsRenderState hands, CallbackInfo ci) {
		VisorController controller = VisorController.get();
		VisorController.State state = controller.state();
		if (state == VisorController.State.OFF) {
			return;
		}
		ci.cancel();
		if (state == VisorController.State.ON) {
			return;
		}
		// Same subtle lag as vanilla's arms when turning, so the headset feels held.
		poseStack.pushPose();
		poseStack.rotate(Axis.XP.rotationDegrees((hands.viewXRot - hands.xBob) * 0.1F));
		poseStack.rotate(Axis.YP.rotationDegrees((hands.viewYRot - hands.yBob) * 0.1F));
		int light = player.avatarRenderState != null ? player.avatarRenderState.lightCoords : 0xF000F0;
		FirstPersonHeadset.render((float) controller.stateTime(), state == VisorController.State.REMOVING, poseStack, collector, light);
		poseStack.popPose();
		// The game draws what was submitted for the hands right after this.
	}
}
*///?} else {
@Mixin(ItemInHandRenderer.class)
abstract class ItemInHandRendererMixin {
	@Shadow
	@Final
	private Minecraft minecraft;

	@Inject(method = "renderHandsWithItems", at = @At("HEAD"), cancellable = true)
	private void visor$replaceHands(float partialTick, PoseStack poseStack, SubmitNodeCollector collector, LocalPlayer player, int light, CallbackInfo ci) {
		VisorController controller = VisorController.get();
		VisorController.State state = controller.state();
		if (state == VisorController.State.OFF) {
			return;
		}
		ci.cancel();
		if (state == VisorController.State.ON) {
			return;
		}
		// Same subtle lag as vanilla's arms when turning, so the headset feels held.
		float xBob = Mth.lerp(partialTick, player.xBobO, player.xBob);
		float yBob = Mth.lerp(partialTick, player.yBobO, player.yBob);
		poseStack.pushPose();
		poseStack.mulPose(Axis.XP.rotationDegrees((player.getViewXRot(partialTick) - xBob) * 0.1F));
		poseStack.mulPose(Axis.YP.rotationDegrees((player.getViewYRot(partialTick) - yBob) * 0.1F));
		FirstPersonHeadset.render((float) controller.stateTime(), state == VisorController.State.REMOVING, poseStack, collector, light);
		poseStack.popPose();
		// Vanilla flushes the hand pass here while the camera transform is still active; so must we.
		this.minecraft.gameRenderer.getFeatureRenderDispatcher().renderAllFeatures();
		this.minecraft.renderBuffers().bufferSource().endBatch();
	}
}
//?}
