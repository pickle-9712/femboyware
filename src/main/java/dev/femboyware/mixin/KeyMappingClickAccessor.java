package dev.femboyware.mixin;

import net.minecraft.client.KeyMapping;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** Arch's KeyMappingAccessor: clicks of a key still waiting to be handled. */
@Mixin(KeyMapping.class)
public interface KeyMappingClickAccessor {
	@Accessor("clickCount")
	int femboyware$getPendingClicks();
}
