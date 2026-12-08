package dev.femboyware.module.themes;

import dev.femboyware.module.effects.AuroraModule;
import dev.femboyware.module.effects.FogModule;
import dev.femboyware.module.effects.PetalRainModule;
import dev.femboyware.module.effects.SnowGroundModule;
import dev.femboyware.module.render.PinkSkyModule;
import dev.femboyware.module.theme.WallpaperModule;
import dev.femboyware.setting.BoolSetting;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;

/**
 * Winter: snow lying in drifts and falling all round, frosted grass and leaves, icy water, a cold
 * blue sky with a low mist, northern lights at night, and everyone's breath clouding in the cold.
 */
public class WinterThemeModule extends ThemeModule {
	private final BoolSetting breath = add(new BoolSetting("Frosty Breath", "Everyone breathes little clouds in the cold", true));
	private final BoolSetting aurora = add(new BoolSetting("Aurora", "Northern lights at night", true));
	private final BoolSetting mist = add(new BoolSetting("Mist", "A cold mist in the distance", true));

	public WinterThemeModule() {
		super("Winter", "Snow on the ground and falling, frosted plants, an icy sky and water, northern lights at night");
	}

	@Override
	protected void build(Preset preset) {
		preset.on(SnowGroundModule.class).set("Radius", 32).set("Depth", 0.12).set("Drifts", 1.3).set("Cover", 1).set("Glints", true).set("Snowfall", true);
		preset.on(PetalRainModule.class).set("Mode", PetalRainModule.Mode.SNOW).set("Amount", 700).set("Radius", 26).set("Fall Speed", 0.6).set("Size", 0.8).set("Outdoors Only", true);
		preset.on(PinkSkyModule.class).set("Color", 0xFFC4DCF5).set("Strength", tinted(0.6))
			.set("Everything", true).set("Everything Strength", tinted(0.22))
			.set("Sky", true).set("Fog", true).set("Clouds", true).set("Sunset", true).set("Water Fog", true)
			.set("World Tint", true).set("World Strength", tinted(0.25));
		if (mist.get()) preset.on(FogModule.class).set("Color", 0xFFE3ECF6).set("Start", 10).set("End", 110).set("Density", 0.5).set("Height", 30).set("Darker At Night", true);
		if (aurora.get()) preset.on(AuroraModule.class).set("Bands", 3).set("Brightness", 0.85).set("Night Only", true);
		if (menu.get()) preset.on(WallpaperModule.class).set("Preset", WallpaperModule.Preset.WINTER);
	}

	@Override
	protected Tint grass() {
		return new Tint(0xFFF0F5F8, 0.78f);
	}

	@Override
	protected Tint foliage() {
		return new Tint(0xFFD2E3EE, 0.72f);
	}

	@Override
	protected Tint water() {
		return new Tint(0xFFA8DDF5, 0.55f);
	}

	@Override
	public void onTick() {
		super.onTick();
		if (breath.get()) breathe();
	}

	/** Every couple of seconds each player near you breathes out a few puffs in front of their face. */
	private void breathe() {
		long time = mc.level.getGameTime();
		for (Player player : mc.level.players()) {
			if (player.isInvisible() || player.isUnderWater() || player.distanceToSqr(mc.player) > 32 * 32) continue;
			// Each player on their own rhythm, out for a few ticks then a pause
			long phase = (time + player.getId() * 13L) % 50;
			if (phase >= 8 || phase % 2 != 0) continue;
			if (player == mc.player && mc.options.getCameraType().isFirstPerson()) continue;
			Vec3 look = player.getViewVector(1);
			Vec3 mouth = player.getEyePosition().add(look.scale(0.35)).add(0, -0.12, 0);
			mc.level.addParticle(ParticleTypes.WHITE_SMOKE, mouth.x, mouth.y, mouth.z, look.x * 0.02, 0.008, look.z * 0.02);
		}
	}
}
