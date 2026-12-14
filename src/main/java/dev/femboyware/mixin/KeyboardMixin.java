package dev.femboyware.mixin;

import dev.femboyware.util.Mc;
import dev.femboyware.FemboyWare;
import net.minecraft.client.KeyboardHandler;
import net.minecraft.client.Minecraft;
import net.minecraft.client.input.KeyEvent;
import org.lwjgl.glfw.GLFW;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(KeyboardHandler.class)
public class KeyboardMixin {
	@Inject(method = "keyPress", at = @At("HEAD"))
	private void femboyware$onKey(long window, int action, KeyEvent input, CallbackInfo ci) {
		Minecraft mc = Minecraft.getInstance();
		if (FemboyWare.getModules() != null) FemboyWare.getModules().get(dev.femboyware.module.effects.CreamyKeysModule.class).onKeyAction(input.key(), action);
		if (action != GLFW.GLFW_PRESS) return;
		if (input.key() == GLFW.GLFW_KEY_UNKNOWN) return;
		net.minecraft.client.gui.screens.Screen screen = Mc.screen();
		// Out of a world, only on loading screens (joining, loading terrain, saving), where nothing's being typed
		if (mc.player == null && !loading(screen)) return;
		if (screen != null) {
			// Game menus toggle modules, but not our own screens or anywhere you're typing.
			if (screen.getClass().getName().startsWith("dev.femboyware.")) return;
			if (typing(screen)) return;
		}
		// In the VR headset keybinds do nothing; only moving, jumping, crouching and Escape get through
		if (screen == null && dev.femboyware.util.VrLock.active()) return;
		FemboyWare.getModules().onKey(input.key());
	}

	/** Connecting to a server, loading or saving a world, or anything else that's just a progress screen. */
	private static boolean loading(net.minecraft.client.gui.screens.Screen screen) {
		return screen instanceof net.minecraft.client.gui.screens.ConnectScreen
			|| screen instanceof net.minecraft.client.gui.screens.LevelLoadingScreen
			|| screen instanceof net.minecraft.client.gui.screens.ProgressScreen
			|| screen instanceof net.minecraft.client.gui.screens.GenericMessageScreen;
	}

	/** Whether keys in this screen are going into text: chat, signs, books, command blocks, creative search, any text box. */
	private static boolean typing(net.minecraft.client.gui.screens.Screen screen) {
		if (screen instanceof net.minecraft.client.gui.screens.ChatScreen
			|| screen instanceof net.minecraft.client.gui.screens.inventory.AbstractSignEditScreen
			|| screen instanceof net.minecraft.client.gui.screens.inventory.BookEditScreen
			|| screen instanceof net.minecraft.client.gui.screens.inventory.AbstractCommandBlockEditScreen) return true;
		if (screen instanceof net.minecraft.client.gui.screens.inventory.CreativeModeInventoryScreen creative) {
			net.minecraft.client.gui.components.EditBox search = ((dev.femboyware.mixin.CreativeSearchAccessor) creative).femboyware$searchBox();
			if (search != null && search.isVisible() && search.isFocused()) return true;
		}
		// Follow focus down through nested widget groups to whatever actually has it
		net.minecraft.client.gui.components.events.GuiEventListener focused = screen.getFocused();
		for (int depth = 0; focused != null && depth < 8; depth++) {
			if (focused instanceof net.minecraft.client.gui.components.EditBox || focused instanceof net.minecraft.client.gui.components.MultiLineEditBox) return true;
			focused = focused instanceof net.minecraft.client.gui.components.events.ContainerEventHandler container ? container.getFocused() : null;
		}
		return false;
	}
}
