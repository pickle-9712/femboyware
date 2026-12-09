package dev.femboyware.mixin;

import dev.femboyware.FemboyWare;
import dev.femboyware.module.utility.NoRenderModule;
import net.minecraft.client.particle.Particle;
import net.minecraft.client.particle.ParticleEngine;
import net.minecraft.core.particles.ParticleOptions;
import net.minecraft.core.particles.ParticleTypes;
import dev.femboyware.module.themes.ThemeBlocks;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(ParticleEngine.class)
public class ParticleManagerMixin {
	/** Themed trees: leaves falling off a tree fall as cherry petals (Sakura) or snowflakes (Winter). */
	@ModifyVariable(method = "createParticle(Lnet/minecraft/core/particles/ParticleOptions;DDDDDD)Lnet/minecraft/client/particle/Particle;", at = @At("HEAD"), argsOnly = true)
	private ParticleOptions femboyware$cherryPetals(ParticleOptions options) {
		ThemeBlocks.Look look = ThemeBlocks.look;
		if (look != ThemeBlocks.Look.SAKURA && look != ThemeBlocks.Look.WINTER && look != ThemeBlocks.Look.WINTER_TREES) return options;
		if (options.getType() == ParticleTypes.TINTED_LEAVES || options.getType() == ParticleTypes.PALE_OAK_LEAVES)
			return look == ThemeBlocks.Look.SAKURA ? ParticleTypes.CHERRY_LEAVES : ParticleTypes.SNOWFLAKE;
		return options;
	}

	@Inject(method = "createParticle(Lnet/minecraft/core/particles/ParticleOptions;DDDDDD)Lnet/minecraft/client/particle/Particle;", at = @At("HEAD"), cancellable = true)
	private void femboyware$noRenderParticles(ParticleOptions parameters, double x, double y, double z, double velocityX, double velocityY, double velocityZ,
											  CallbackInfoReturnable<Particle> cir) {
		if (FemboyWare.getModules() != null && FemboyWare.getModules().get(NoRenderModule.class).hidesParticle(parameters.getType())) cir.setReturnValue(null);
	}
}
