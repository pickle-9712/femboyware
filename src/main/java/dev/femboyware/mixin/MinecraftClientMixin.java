package dev.femboyware.mixin;

import dev.femboyware.FemboyWare;
import dev.femboyware.module.combat.BodyguardModule;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.GameRenderer;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(Minecraft.class)
public class MinecraftClientMixin {
	@Shadow
	public LocalPlayer player;
	@Shadow
	public ClientLevel level;
	@Shadow
	@Final
	public GameRenderer gameRenderer;
	//? if >=26.1 {
	/*@Shadow
	@Final
	private DeltaTracker.Timer deltaTracker;
	@Shadow
	private void pick(float partialTicks) {
	}
	*///?} else {
	@Shadow
	@Final
	private DeltaTracker.Timer deltaTracker;
	//?}

	/**
	 * Every frame, just before it's drawn (or would be): modules turn the camera. In Bodyguard's low
	 * power mode the world isn't drawn, which is where the game normally works out what's under the
	 * crosshair, so that's done here instead for Legit Aura to hit with.
	 */
	//? if >=26.1 {
	/*@Inject(method = "runTick", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/Minecraft;renderFrame(Z)V"))
	*///?} else {
	@Inject(method = "runTick", at = @At(value = "INVOKE_STRING", target = "Lnet/minecraft/util/profiling/ProfilerFiller;push(Ljava/lang/String;)V", args = "ldc=gameRenderer"))
	//?}
	private void femboyware$frame(boolean tick, CallbackInfo ci) {
		if (player == null || level == null || FemboyWare.getModules() == null) return;
		FemboyWare.getModules().onFrame();
		//? if >=26.1 {
		/*if (BodyguardModule.lowPower()) pick(deltaTracker.getGameTimeDeltaPartialTick(true));
		*///?} else {
		if (BodyguardModule.lowPower()) gameRenderer.pick(deltaTracker.getGameTimeDeltaPartialTick(true));
		//?}
	}

	/**
	 * Your profile with its skin: the launch fetch is often rate limited (HTTP 429) and leaves the
	 * menus showing the default skin; FreshProfile retries in the background and this hands out the
	 * fetched copy (same account, now with textures) once it's in.
	 */
	/** Arch's manual use filter: while GrimAnchor holds the hotbar for a click, your own right click waits. */
	@Inject(method = "startUseItem", at = @At("HEAD"), cancellable = true)
	private void femboyware$archManualUse(CallbackInfo ci) {
		if (FemboyWare.getModules() == null) return;
		dev.femboyware.module.combat.GrimAnchorModule anchor = FemboyWare.getModules().get(dev.femboyware.module.combat.GrimAnchorModule.class);
		if (anchor != null && anchor.isEnabled() && !anchor.allowManualUse((Minecraft) (Object) this)) ci.cancel();
	}

	@Inject(method = "getGameProfile", at = @At("RETURN"), cancellable = true)
	private void femboyware$freshProfile(org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable<com.mojang.authlib.GameProfile> cir) {
		cir.setReturnValue(dev.femboyware.util.FreshProfile.of(cir.getReturnValue()));
	}

	/** Fake FPS: every FPS counter reads this. */
	@com.llamalad7.mixinextras.injector.ModifyReturnValue(method = "getFps", at = @At("RETURN"))
	private int femboyware$fakeFps(int fps) {
		return dev.femboyware.FemboyWare.getModules() == null ? fps : dev.femboyware.FemboyWare.getModules().get(dev.femboyware.module.utility.FakeFpsModule.class).adjust(fps);
	}

	/**
	 * The account switcher: once you switch to another account, every part of the game that asks who
	 * you are (your name and UUID, and the access token it joins online servers with) gets the
	 * switched account. Only active when you've switched and the Session Login mod isn't handling it.
	 */
	@Inject(method = "getUser", at = @At("HEAD"), cancellable = true)
	private void femboyware$switchedUser(org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable<net.minecraft.client.User> cir) {
		if (dev.femboyware.account.SessionSwitch.overriding()) cir.setReturnValue(dev.femboyware.account.SessionSwitch.activeUser());
	}

	/**
	 * While switched, don't sign chat with the launcher account's keys (they belong to a different
	 * account and the server would reject them); hand back the empty manager so chat just goes unsigned.
	 */
	@Inject(method = "getProfileKeyPairManager", at = @At("HEAD"), cancellable = true)
	private void femboyware$switchedKeys(org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable<net.minecraft.client.multiplayer.ProfileKeyPairManager> cir) {
		if (dev.femboyware.account.SessionSwitch.overriding()) cir.setReturnValue(net.minecraft.client.multiplayer.ProfileKeyPairManager.EMPTY_KEY_MANAGER);
	}
}
