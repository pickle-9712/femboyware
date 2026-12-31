package dev.femboyware.mixin;

import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.world.entity.Avatar;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(Avatar.class)
public interface AvatarAccessor {
	/** Which outer skin layers show (hat, jacket, sleeves, trouser legs, cape), one bit each. */
	@Accessor("DATA_PLAYER_MODE_CUSTOMISATION")
	static EntityDataAccessor<Byte> femboyware$modelParts() {
		throw new AssertionError();
	}
}
