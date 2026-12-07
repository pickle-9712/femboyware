package dev.femboyware.mixin;

import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.inventory.CreativeModeInventoryScreen;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** The creative menu's search box isn't one of the screen's widgets, so it never shows as focused. */
@Mixin(CreativeModeInventoryScreen.class)
public interface CreativeSearchAccessor {
	@Accessor("searchBox")
	EditBox femboyware$searchBox();
}
