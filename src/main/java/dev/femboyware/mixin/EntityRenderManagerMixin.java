package dev.femboyware.mixin;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import dev.femboyware.FemboyWare;
import dev.femboyware.module.utility.NoRenderModule;
import net.minecraft.client.renderer.entity.EntityRenderDispatcher;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * No Render: entities you've chosen to hide, like dropped items, are never drawn. Nametags: a
 * server's own nametags (text displays riding a player) go along with the vanilla ones.
 */
@Mixin(EntityRenderDispatcher.class)
public class EntityRenderManagerMixin {
	@ModifyReturnValue(method = "shouldRender", at = @At("RETURN"))
	private boolean femboyware$noRenderEntities(boolean render, Entity entity) {
		if (!render || FemboyWare.getModules() == null) return render;
		// Kill Cam's replay: only its stand-ins, not the players as they are now
		if (dev.femboyware.module.effects.KillCamModule.hides(entity)) return false;
		if (FemboyWare.isEnabled(dev.femboyware.module.render.NametagsModule.class) && dev.femboyware.module.render.NametagsModule.isServerNametag(entity)) return false;
		return !FemboyWare.getModules().get(NoRenderModule.class).hidesEntity(entity);
	}
}
