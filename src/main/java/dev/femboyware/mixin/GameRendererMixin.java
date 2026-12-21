package dev.femboyware.mixin;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import com.mojang.blaze3d.vertex.PoseStack;
import dev.femboyware.FemboyWare;
import dev.femboyware.module.combat.BodyguardModule;
import dev.femboyware.module.render.TotemAnimationModule;
import dev.femboyware.module.utility.NoRenderModule;
import dev.femboyware.module.utility.ZoomModule;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(GameRenderer.class)
public class GameRendererMixin {
	/** The ClickGUI's world screen: drawn into its own texture after the normal GUI. */
	@Inject(method = "render", at = @At("TAIL"))
	private void femboyware$worldGui(CallbackInfo ci) {
		dev.femboyware.gui.WorldGui.renderPass();
		// The laptop you've put down: its screen, working
		dev.femboyware.module.larp.LaptopWorld.renderPass();
		if (FemboyWare.getModules() != null) FemboyWare.getModules().get(dev.femboyware.module.render.GlassPlayersModule.class).endFrame();
	}

	/** FBI Raid: no hand in front of the camera while it films you being walked out. */
	@Inject(method = "renderItemInHand", at = @At("HEAD"), cancellable = true, require = 0)
	private void femboyware$raidHand(CallbackInfo ci) {
		if (FemboyWare.getModules() != null && FemboyWare.getModules().get(dev.femboyware.module.larp.FbiRaidModule.class).hidesHand() || dev.femboyware.module.effects.KillCamModule.playing()) ci.cancel();
	}

	/** Glass Items: keep the frame just before the hand draws, so what the hand changes can become glass. */
	//? if >=26.3 {
	/*@Inject(method = "renderItemInHand", at = @At("HEAD"))
	private void femboyware$glassBefore(net.minecraft.client.renderer.state.level.CameraRenderState camera, net.minecraft.client.renderer.state.level.PlayerRenderState player,
										com.mojang.renderpearl.api.textures.GpuTextureView depth, CallbackInfo ci) {
		dev.femboyware.module.render.GlassItemsModule.handDepthView = depth;
		if (FemboyWare.getModules() != null) FemboyWare.getModules().get(dev.femboyware.module.render.GlassItemsModule.class).beforeHand();
	}
	*///?} else {
	@Inject(method = "renderItemInHand", at = @At("HEAD"))
	private void femboyware$glassBefore(CallbackInfo ci) {
		if (FemboyWare.getModules() != null) FemboyWare.getModules().get(dev.femboyware.module.render.GlassItemsModule.class).beforeHand();
	}
	//?}

	//? if >=26.1 {
	/*@Inject(method = "renderItemInHand", at = @At("TAIL"))
	private void femboyware$glassAfter(CallbackInfo ci) {
		if (FemboyWare.getModules() != null) FemboyWare.getModules().get(dev.femboyware.module.render.GlassItemsModule.class).afterHand();
	}
	*///?} else {
	// The hand is queued in renderItemInHand and only drawn with the screen effects, at this endBatch
	@Inject(method = "renderLevel", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/MultiBufferSource$BufferSource;endBatch()V", shift = At.Shift.AFTER))
	private void femboyware$glassAfter(CallbackInfo ci) {
		if (FemboyWare.getModules() != null) FemboyWare.getModules().get(dev.femboyware.module.render.GlassItemsModule.class).afterHand();
	}
	//?}

	/** Bodyguard's low power: don't draw the world at all, so the screen is just the HUD on black. */
	@Inject(method = "renderLevel", at = @At("HEAD"), cancellable = true)
	//? if >=26.3 {
	/*private void femboyware$lowPower(CallbackInfo ci) {
	*///?} else {
	private void femboyware$lowPower(DeltaTracker tickCounter, CallbackInfo ci) {
	//?}
		if (BodyguardModule.lowPower()) ci.cancel();
	}

	//? if >=26.1 {
	/*@Inject(method = "bobHurt", at = @At("HEAD"), cancellable = true)
	private void femboyware$noHurtCam(net.minecraft.client.renderer.state.level.CameraRenderState camera, PoseStack matrices, CallbackInfo ci) {
		if (FemboyWare.getModules().get(NoRenderModule.class).hurtCam()) ci.cancel();
	}
	*///?} else {
	@ModifyReturnValue(method = "getFov", at = @At("RETURN"))
	private float femboyware$zoom(float fov, @com.llamalad7.mixinextras.sugar.Local(argsOnly = true) boolean changingFov) {
		if (changingFov) fov = dev.femboyware.module.render.CustomFovModule.apply(fov);
		return FemboyWare.getModules().get(ZoomModule.class).modifyFov(fov);
	}

	@Inject(method = "bobHurt", at = @At("HEAD"), cancellable = true)
	private void femboyware$noHurtCam(PoseStack matrices, float tickProgress, CallbackInfo ci) {
		if (FemboyWare.getModules().get(NoRenderModule.class).hurtCam()) ci.cancel();
	}
	//?}

	//? if <26.3 {
	@Inject(method = "displayItemActivation", at = @At("HEAD"), cancellable = true)
	private void femboyware$hideTotem(ItemStack floatingItem, CallbackInfo ci) {
		if (floatingItem.is(Items.TOTEM_OF_UNDYING) && FemboyWare.getModules().get(TotemAnimationModule.class).hide()) ci.cancel();
	}
	//?}
}
