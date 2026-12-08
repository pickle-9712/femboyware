package dev.femboyware.module.themes;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import dev.femboyware.event.Render3DEvent;
import dev.femboyware.module.effects.FirefliesModule;
import dev.femboyware.module.effects.FogModule;
import dev.femboyware.module.effects.GroundTops;
import dev.femboyware.module.effects.Noise;
import dev.femboyware.module.effects.PetalRainModule;
import dev.femboyware.module.larp.LarpLight;
import dev.femboyware.module.render.PinkSkyModule;
import dev.femboyware.module.theme.WallpaperModule;
import dev.femboyware.setting.BoolSetting;
import dev.femboyware.setting.NumberSetting;
import dev.femboyware.util.FxRender;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.resources.Identifier;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.LeavesBlock;
import net.minecraft.world.phys.Vec3;

/**
 * Sakura: every tree turned into a cherry tree, blossom drifting off the trees and lying in drifts of
 * petals on the ground beneath, petals on the breeze, fresh spring grass, clear turquoise water, a
 * soft pink sky and haze, and fireflies at dusk.
 */
public class SakuraThemeModule extends ThemeModule {
	private static final Identifier PETAL = Identifier.fromNamespaceAndPath("femboyware", "textures/sky/petal.png");
	/** The pinks fallen petals come in, from fresh to pale. */
	private static final int[] PINKS = {0xFFFFB3D6, 0xFFFF9CCB, 0xFFFFC9E2, 0xFFFFDDEC, 0xFFF58BBE};

	private final BoolSetting cherryTrees = add(new BoolSetting("Cherry Trees", "Every tree is a cherry tree: cherry blossom leaves and cherry bark", true));
	private final BoolSetting fallenPetals = add(new BoolSetting("Fallen Petals", "Petals lying on the ground, thickest under the trees", true));
	private final NumberSetting petalAmount = add(new NumberSetting("Petal Amount", "How thickly petals lie on the ground", 1, 0.2, 3, 0.1)).visibleWhen(fallenPetals::get);
	private final BoolSetting fallingLeaves = add(new BoolSetting("Falling Leaves", "Blossom drifting down off the trees", true));
	private final NumberSetting leafAmount = add(new NumberSetting("Leaf Amount", "How much blossom falls off the trees", 1, 0.2, 4, 0.1)).visibleWhen(fallingLeaves::get);
	private final BoolSetting petals = add(new BoolSetting("Petals", "Cherry petals on the breeze all round you", true));
	private final BoolSetting fireflies = add(new BoolSetting("Fireflies", "Fireflies come out at night", true));
	private final BoolSetting haze = add(new BoolSetting("Haze", "A soft pink haze in the distance", true));

	private final GroundTops ground = new GroundTops(true);
	private final RandomSource random = RandomSource.create();

	public SakuraThemeModule() {
		super("Sakura", "Every tree a cherry tree, blossom falling and lying on the ground, a soft pink sky and fireflies at night");
	}

	@Override
	protected void build(Preset preset) {
		if (petals.get()) preset.on(PetalRainModule.class).set("Mode", PetalRainModule.Mode.SAKURA).set("Amount", 500).set("Radius", 22).set("Fall Speed", 0.8).set("Size", 1.1).set("Outdoors Only", true);
		preset.on(PinkSkyModule.class).set("Color", 0xFFFFB6D9).set("Strength", tinted(0.5))
			.set("Everything", true).set("Everything Strength", tinted(0.18))
			.set("Sky", true).set("Fog", true).set("Clouds", true).set("Sunset", true).set("Water Fog", false)
			.set("World Tint", true).set("World Strength", tinted(0.18));
		if (haze.get()) preset.on(FogModule.class).set("Color", 0xFFFFDDEB).set("Start", 16).set("End", 140).set("Density", 0.35).set("Height", 40).set("Darker At Night", true);
		if (fireflies.get()) preset.on(FirefliesModule.class).set("Count", 90).set("Size", 1.4).set("Night Only", true);
		if (menu.get()) preset.on(WallpaperModule.class).set("Preset", WallpaperModule.Preset.SAKURA);
	}

	@Override
	protected void onEnable() {
		CherryTrees.set(cherryTrees.get());
		super.onEnable();
	}

	@Override
	protected void onDisable() {
		CherryTrees.set(false);
		ground.clear();
		super.onDisable();
	}

	@Override
	public void onTick() {
		// Swapping trees means every chunk has to be built again; the theme does that when the plants change
		if (CherryTrees.on != cherryTrees.get()) {
			CherryTrees.set(cherryTrees.get());
			plantsChanged();
		}
		super.onTick();
		if (fallingLeaves.get()) dropBlossom();
	}

	/**
	 * Blossom coming off the trees round you: leaves with open air under them now and then let go
	 * of a cherry petal, the way cherry trees do (and more often than ordinary trees shed leaves).
	 */
	private void dropBlossom() {
		if (mc.level == null || mc.player == null || mc.isPaused()) return;
		BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
		BlockPos.MutableBlockPos below = new BlockPos.MutableBlockPos();
		int px = mc.player.getBlockX(), py = mc.player.getBlockY(), pz = mc.player.getBlockZ();
		float chance = 0.12f * leafAmount.getFloat();
		for (int i = 0; i < 500; i++) {
			pos.set(px + random.nextInt(33) - 16, py + random.nextInt(25) - 8, pz + random.nextInt(33) - 16);
			if (!(mc.level.getBlockState(pos).getBlock() instanceof LeavesBlock)) continue;
			below.set(pos.getX(), pos.getY() - 1, pos.getZ());
			if (!mc.level.getBlockState(below).isAir() || random.nextFloat() > chance) continue;
			mc.level.addParticle(ParticleTypes.CHERRY_LEAVES, pos.getX() + random.nextDouble(), pos.getY() - 0.05, pos.getZ() + random.nextDouble(), 0, 0, 0);
		}
	}

	@Override
	public void onRender3D(Render3DEvent event) {
		if (fallenPetals.get()) fallenPetals(event);
	}

	/**
	 * Petals lying on the ground round you, in drifts: thick under the trees, scattered thinly in the
	 * open, each its own pink and turned its own way, lit like the ground it lies on.
	 */
	private void fallenPetals(Render3DEvent event) {
		int r = 24;
		var tops = ground.around(r);
		if (tops.isEmpty()) return;
		Vec3 cam = event.camera().pos;
		PoseStack.Pose pose = event.matrices().last();
		VertexConsumer consumer = FxRender.textured(event, PETAL, false, false);
		double px = mc.player.getX(), pz = mc.player.getZ();
		float amount = petalAmount.getFloat();
		for (GroundTops.Top top : tops) {
			double dx = top.x() + 0.5 - px, dz = top.z() + 0.5 - pz;
			float edge = (float) Math.min(1, (r - Math.sqrt(dx * dx + dz * dz)) / 4);
			if (edge <= 0) continue;
			// Drifts: some patches gather more than others, and under the trees most of all
			float drift = Noise.fbm(top.x() + 0.5, top.z() + 0.5, 3.5);
			float density = (top.underLeaves() ? 4.5f : 0.6f) * (0.35f + drift * 1.3f) * amount;
			int count = (int) density;
			if (Noise.hash(top.x() * 5 + 17, top.z() * 3 - 9) < density - count) count++;
			if (count <= 0) continue;
			float base = (float) (top.y() - cam.y);
			for (int k = 0; k < Math.min(count, 14); k++) {
				float h1 = Noise.hash(top.x() * 31 + k * 7, top.z() * 17 - k * 13);
				float h2 = Noise.hash(top.x() * 13 - k * 11, top.z() * 29 + k * 5);
				float h3 = Noise.hash(top.x() * 7 + k * 23, top.z() * 11 + k * 3);
				float x = (float) (top.x() + 0.08 + h1 * 0.84 - cam.x), z = (float) (top.z() + 0.08 + h2 * 0.84 - cam.z);
				// Stacked a hair apart so overlapping petals don't flicker
				float y = base + 0.004f + k * 0.0015f;
				float half = 0.075f + h3 * 0.05f;
				double angle = h1 * 40 + h2 * 13;
				float cos = (float) Math.cos(angle) * half, sin = (float) Math.sin(angle) * half;
				int color = FxRender.fade(LarpLight.shade(PINKS[(int) (h3 * PINKS.length) % PINKS.length], top.light()), edge);
				FxRender.textured(consumer, pose, x - cos + sin, y, z - sin - cos, 0, 1, color);
				FxRender.textured(consumer, pose, x - cos - sin, y, z - sin + cos, 0, 0, color);
				FxRender.textured(consumer, pose, x + cos - sin, y, z + sin + cos, 1, 0, color);
				FxRender.textured(consumer, pose, x + cos + sin, y, z + sin - cos, 1, 1, color);
			}
		}
	}

	@Override
	protected Tint grass() {
		return new Tint(0xFF8FD46A, 0.35f);
	}

	@Override
	protected Tint foliage() {
		// Cherry blossom is pink already; only tint the leaves pink when they're still the old trees
		return cherryTrees.get() ? null : new Tint(0xFFFFB4DC, 0.95f);
	}

	@Override
	protected Tint water() {
		return new Tint(0xFF6FE0E0, 0.45f);
	}
}
