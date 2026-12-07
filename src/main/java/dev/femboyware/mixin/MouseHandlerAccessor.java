package dev.femboyware.mixin;

import net.minecraft.client.MouseHandler;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** Orbit GUI: locks the mouse again without grabMouse(), which would close the screen. */
@Mixin(MouseHandler.class)
public interface MouseHandlerAccessor {
	@Accessor("mouseGrabbed")
	void femboyware$setMouseGrabbed(boolean grabbed);

	@Accessor("ignoreFirstMove")
	void femboyware$setIgnoreFirstMove(boolean ignore);
}
