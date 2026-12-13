package dev.femboyware.visor.mixin;

import dev.femboyware.visor.VisorController;
import net.minecraft.client.Minecraft;
import net.minecraft.client.MouseHandler;
import net.minecraft.client.input.MouseButtonInfo;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(MouseHandler.class)
abstract class MouseHandlerMixin {
	@Shadow
	@Final
	private Minecraft minecraft;

	@Shadow
	private boolean mouseGrabbed;

	/** True while the loading overlay covers the game (resource reloads). */
	private boolean loading() {
		//? if >=26.3 {
		/*return false;
		*///?} else {
		return this.minecraft.getOverlay() != null;
		//?}
	}

	/** Visor counts buttons the GLFW way (left 0, right 1, middle 2); 26.3's SDL counts them from 1. */
	private static int glfwButton(int button) {
		//? if >=26.3 {
		/*if (button == dev.femboyware.util.GLFW.GLFW_MOUSE_BUTTON_LEFT) return 0;
		if (button == dev.femboyware.util.GLFW.GLFW_MOUSE_BUTTON_RIGHT) return 1;
		if (button == dev.femboyware.util.GLFW.GLFW_MOUSE_BUTTON_MIDDLE) return 2;
		return button + 10;
		*///?} else {
		return button;
		//?}
	}

	/** Clicks go to the headset UI instead of attacking / using items. */
	@Inject(method = "onButton", at = @At("HEAD"), cancellable = true)
	private void visor$onButton(long window, MouseButtonInfo button, int action, CallbackInfo ci) {
		if (window != this.minecraft.getWindow().handle() || loading() || !this.mouseGrabbed) {
			return;
		}
		if (VisorController.get().onMouseButton(glfwButton(button.button()), action == 1)) {
			ci.cancel();
		}
	}

	/** Scrolling while pointing at a panel scrolls the panel, not the hotbar. */
	@Inject(method = "onScroll", at = @At("HEAD"), cancellable = true)
	private void visor$onScroll(long window, double horizontal, double vertical, CallbackInfo ci) {
		if (window != this.minecraft.getWindow().handle() || loading()) {
			return;
		}
		double amount = vertical != 0.0 ? vertical : horizontal;
		if (VisorController.get().onScroll(amount)) {
			ci.cancel();
		}
	}
}
