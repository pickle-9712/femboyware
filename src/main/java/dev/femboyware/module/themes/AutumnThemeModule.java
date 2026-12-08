package dev.femboyware.module.themes;

import dev.femboyware.event.Render3DEvent;
import dev.femboyware.module.effects.FogModule;
import dev.femboyware.module.effects.Noise;
import dev.femboyware.module.effects.PetalRainModule;
import dev.femboyware.module.render.PinkSkyModule;
import dev.femboyware.module.render.TimeChangerModule;
import dev.femboyware.module.theme.WallpaperModule;
import dev.femboyware.setting.BoolSetting;
import dev.femboyware.setting.NumberSetting;
import dev.femboyware.util.FxRender;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ColorParticleOption;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.resources.Identifier;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.LeavesBlock;

/**
 * Autumn: the trees turned orange, red and gold (each stand its own mix of them), leaves drifting
 * down off them and lying in drifts underneath, dry golden grass, a warm low sun and a soft amber
 * haze.
 */
public class AutumnThemeModule extends ThemeModule {
	private static final Identifier LITTER = Identifier.withDefaultNamespace("textures/block/leaf_litter.png");
	/** The leaves' colours across a wood, from deep red through orange to gold, with a last bit of green. */
	private static final int[] LEAVES = {0xFFC8341C, 0xFFE0561A, 0xFFF07E1C, 0xFFF4A526, 0xFFF2C93A, 0xFFB8B83A};
	/** Fallen leaves, a little browner than the ones still on the trees. */
	private static final int[] FALLEN = {0xFFC0461E, 0xFFDA6A22, 0xFFE89A30, 0xFFB5602A, 0xFFD9B044, 0xFF9E4A22};

	private final BoolSetting goldenHour = add(new BoolSetting("Golden Hour", "Keep the sun low and warm in the late afternoon", true));
	private final BoolSetting fallenLeaves = add(new BoolSetting("Fallen Leaves", "Leaves lying on the ground, thickest under the trees", true));
	private final NumberSetting fallenAmount = add(new NumberSetting("Fallen Amount", "How thickly leaves lie on the ground", 1, 0.2, 3, 0.1)).visibleWhen(fallenLeaves::get);
	private final BoolSetting fallingLeaves = add(new BoolSetting("Falling Leaves", "Leaves drifting down off the trees", true));
	private final NumberSetting fallingAmount = add(new NumberSetting("Falling Amount", "How many leaves fall off the trees", 1, 0.2, 4, 0.1)).visibleWhen(fallingLeaves::get);
	private final BoolSetting breeze = add(new BoolSetting("Breeze", "Leaves blowing past on the wind", true));
	private final BoolSetting haze = add(new BoolSetting("Haze", "A soft amber haze in the distance", true));

	private final GroundLitter fallen = new GroundLitter(LITTER, FALLEN, 24, 0.5f, 2.6f, 0.16f, 0.1f);
	private final RandomSource random = RandomSource.create();

	public AutumnThemeModule() {
		super("Autumn", "Orange, red and gold trees, leaves falling and lying on the ground, golden grass and a warm low sun");
	}

	@Override
	protected void build(Preset preset) {
		if (goldenHour.get()) preset.on(TimeChangerModule.class).set("Time", 11300);
		preset.on(PinkSkyModule.class).set("Color", 0xFFFFB070).set("Strength", tinted(0.45))
			.set("Everything", true).set("Everything Strength", tinted(0.14))
			.set("Sky", true).set("Fog", true).set("Clouds", true).set("Sunset", true).set("Water Fog", false)
			.set("World Tint", true).set("World Strength", tinted(0.14));
		if (haze.get()) preset.on(FogModule.class).set("Color", 0xFFF2C894).set("Start", 14).set("End", 130).set("Density", 0.4).set("Height", 35).set("Darker At Night", true);
		if (breeze.get()) preset.on(PetalRainModule.class).set("Mode", PetalRainModule.Mode.SAKURA).set("Amount", 220).set("Radius", 20).set("Fall Speed", 0.7).set("Size", 1.3)
			.set("Outdoors Only", true).set("Color", 0xFFF08A22).set("Second Color", 0xFFC8341C);
		if (menu.get()) preset.on(WallpaperModule.class).set("Preset", WallpaperModule.Preset.AUTUMN);
	}

	/** Each stand of trees its own mix: the colour drifts slowly across the wood, with a little from leaf to leaf. */
	@Override
	protected int foliageAt(int color, int x, int z) {
		float t = Noise.fbm(x + 0.5, z + 0.5, 9) * 0.85f + Noise.hash(x * 3, z * 5) * 0.15f;
		float scaled = Math.max(0, Math.min(0.9999f, (t - 0.2f) / 0.6f)) * (LEAVES.length - 1);
		int i = (int) scaled;
		return FxRender.mix(LEAVES[i], LEAVES[i + 1], scaled - i);
	}

	@Override
	public void onTick() {
		super.onTick();
		if (fallingLeaves.get()) dropLeaves();
	}

	/** Leaves with open air under them now and then let go, in the colour they are on the tree. */
	private void dropLeaves() {
		if (mc.level == null || mc.player == null || mc.isPaused()) return;
		BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
		BlockPos.MutableBlockPos below = new BlockPos.MutableBlockPos();
		int px = mc.player.getBlockX(), py = mc.player.getBlockY(), pz = mc.player.getBlockZ();
		float chance = 0.08f * fallingAmount.getFloat();
		for (int i = 0; i < 400; i++) {
			pos.set(px + random.nextInt(33) - 16, py + random.nextInt(25) - 8, pz + random.nextInt(33) - 16);
			if (!(mc.level.getBlockState(pos).getBlock() instanceof LeavesBlock)) continue;
			below.set(pos.getX(), pos.getY() - 1, pos.getZ());
			if (!mc.level.getBlockState(below).isAir() || random.nextFloat() > chance) continue;
			int colour = foliageAt(0, pos.getX(), pos.getZ());
			mc.level.addParticle(ColorParticleOption.create(ParticleTypes.TINTED_LEAVES, colour), pos.getX() + random.nextDouble(), pos.getY() - 0.05, pos.getZ() + random.nextDouble(), 0, 0, 0);
		}
	}

	@Override
	public void onRender3D(Render3DEvent event) {
		if (fallenLeaves.get()) fallen.render(event, fallenAmount.getFloat());
	}

	@Override
	protected void onDisable() {
		fallen.clear();
		super.onDisable();
	}

	@Override
	protected Tint grass() {
		return new Tint(0xFFC9A54E, 0.55f);
	}

	@Override
	protected Tint foliage() {
		// Leaves get their colour spot by spot (foliageAt); this is for vines and the like
		return new Tint(0xFFC98A3A, 0.5f);
	}

	@Override
	protected Tint water() {
		return new Tint(0xFF3F6F86, 0.3f);
	}
}
