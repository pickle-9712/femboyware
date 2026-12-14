package dev.femboyware.mixin;

import dev.femboyware.FemboyWare;
import dev.femboyware.util.Mc;
import net.minecraft.client.MouseHandler;
import net.minecraft.client.input.MouseButtonInfo;
import org.lwjgl.glfw.GLFW;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Keybinds on the middle and side mouse buttons: pressing one in game works like pressing a bound key. */
@Mixin(MouseHandler.class)
public class MouseBindMixin {
	@Inject(method = "onButton", at = @At("HEAD"))
	private void femboyware$mouseBind(long window, MouseButtonInfo button, int action, CallbackInfo ci) {
		if (action != 1 || FemboyWare.getModules() == null) return;
		int b = button.button();
		if (b == GLFW.GLFW_MOUSE_BUTTON_LEFT || b == GLFW.GLFW_MOUSE_BUTTON_RIGHT) return;
		if (net.minecraft.client.Minecraft.getInstance().player == null || Mc.screen() != null) return;
		if (dev.femboyware.util.VrLock.active()) return;
		FemboyWare.getModules().onKey(dev.femboyware.util.KeyUtil.mouseCode(b));
	}
}
