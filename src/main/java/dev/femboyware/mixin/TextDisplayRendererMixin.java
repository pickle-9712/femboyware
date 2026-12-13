package dev.femboyware.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.femboyware.FemboyWare;
import dev.femboyware.module.utility.NameProtectModule;
import net.minecraft.client.renderer.entity.DisplayRenderer;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.Display;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Name Protect for text displays, which servers use for nametags and holograms. Their lines are
 * split into character sequences that skip the string swap every other bit of text goes through,
 * so the names are swapped in the text before it's split. Lines with nothing to hide keep the
 * display's own cache.
 */
@Mixin(DisplayRenderer.TextDisplayRenderer.class)
public class TextDisplayRendererMixin {
	@WrapOperation(method = "extractRenderState(Lnet/minecraft/world/entity/Display$TextDisplay;Lnet/minecraft/client/renderer/entity/state/TextDisplayEntityRenderState;F)V",
		at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/Display$TextDisplay;cacheDisplay(Lnet/minecraft/world/entity/Display$TextDisplay$LineSplitter;)Lnet/minecraft/world/entity/Display$TextDisplay$CachedInfo;"))
	private Display.TextDisplay.CachedInfo femboyware$nameProtect(Display.TextDisplay display, Display.TextDisplay.LineSplitter splitter, Operation<Display.TextDisplay.CachedInfo> original) {
		Display.TextDisplay.TextRenderState state = display.textRenderState();
		if (state != null && FemboyWare.getModules() != null) {
			NameProtectModule protect = FemboyWare.getModules().get(NameProtectModule.class);
			Component text = state.text(), hidden = protect.protect(text);
			if (hidden != text) return splitter.split(hidden, state.lineWidth());
		}
		return original.call(display, splitter);
	}
}
