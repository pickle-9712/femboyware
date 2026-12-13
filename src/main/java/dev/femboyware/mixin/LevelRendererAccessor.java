package dev.femboyware.mixin;

import com.mojang.blaze3d.pipeline.RenderTarget;
import net.minecraft.client.renderer.LevelRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(LevelRenderer.class)
public interface LevelRendererAccessor {
	/** Where glowing entities are drawn as flat silhouettes before their outline is made. */
	@Accessor("entityOutlineTarget")
	RenderTarget femboyware$getEntityOutlineTarget();
}
