package dev.femboyware.module.themes;

import dev.femboyware.event.Render3DEvent;
import dev.femboyware.module.effects.FirefliesModule;
import dev.femboyware.module.effects.FogModule;
import dev.femboyware.module.effects.PetalRainModule;
import dev.femboyware.module.render.PinkSkyModule;
import dev.femboyware.module.theme.WallpaperModule;
import dev.femboyware.setting.BoolSetting;
import dev.femboyware.setting.NumberSetting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.resources.Identifier;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.LeavesBlock;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import dev.femboyware.module.effects.GroundTops;
import dev.femboyware.module.effects.Noise;
import dev.femboyware.module.larp.LarpLight;
import dev.femboyware.util.FxRender;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.Vec3;
import java.util.List;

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
	private final BoolSetting floatingPetals = add(new BoolSetting("Floating Petals", "Petals collecting on the water and drifting", true));
	private final BoolSetting lanterns = add(new BoolSetting("Lanterns", "Paper lanterns hanging from the trees, lit at night", true));

	/** A paper lantern hanging from the underside of the leaves: where it's tied, how far it hangs, its colour. */
	private record Lantern(float x, float y, float z, float drop, int colour, float light) {
	}

	private static final Identifier LANTERN = Identifier.fromNamespaceAndPath("femboyware", "textures/sky/lantern.png");
	private static final int[] PAPER = {0xFFFFD6E6, 0xFFFF9FB8, 0xFFFFF1D8, 0xFFFF8A8A};
	/** A pentatonic scale, as note block notes, for the chimes. */
	private static final int[] SCALE = {6, 8, 10, 13, 15, 18, 20, 22};

	private final ColumnScan<Lantern> lanternScan = new ColumnScan<>(22, 20);
	private final GroundLitter floating = new GroundLitter(GroundTops.Mode.WATER, PETAL, PINKS, 40, 1.2f, 1.2f, 0.075f, 0.05f);
	private int phrase, phraseAt;

	private final GroundLitter fallen = new GroundLitter(PETAL, PINKS, 24, 0.6f, 4.5f, 0.075f, 0.05f);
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
	protected ThemeBlocks.Look blocks() {
		return cherryTrees.get() ? ThemeBlocks.Look.SAKURA : ThemeBlocks.Look.NONE;
	}

	@Override
	protected void onDisable() {
		fallen.clear();
		floating.clear();
		lanternScan.clear();
		super.onDisable();
	}

	@Override
	public void onTick() {
		super.onTick();
		if (fallingLeaves.get()) dropBlossom();
		if (lanterns.get()) lanternScan.tick(this::findLantern);
	}

	/** Now and then a column under the trees has a lantern hanging from the leaves, with room below it. */
	private void findLantern(int x, int z, List<Lantern> found) {
		if (Noise.hash(x * 23 + 5, z * 31 + 9) > 0.07f) return;
		int py = mc.player.getBlockY();
		int top = mc.level.getHeight(Heightmap.Types.MOTION_BLOCKING, x, z) - 1;
		BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
		for (int y = Math.min(top, py + 18); y >= py - 10; y--) {
			if (!(mc.level.getBlockState(pos.set(x, y, z)).getBlock() instanceof LeavesBlock)) continue;
			// The bottom of the canopy, with at least three blocks of air under it
			if (!mc.level.getBlockState(pos.set(x, y - 1, z)).isAir()) continue;
			if (!mc.level.getBlockState(pos.set(x, y - 2, z)).isAir() || !mc.level.getBlockState(pos.set(x, y - 3, z)).isAir()) return;
			float h = Noise.hash(x * 7, z * 13);
			found.add(new Lantern(x + 0.5f, y, z + 0.5f, 0.7f + h * 0.6f, PAPER[(int) (h * 97) % PAPER.length], LarpLight.at(x + 0.5, y - 1, z + 0.5)));
			return;
		}
	}

	@Override
	protected void sounds(ThemeSounds sounds) {
		double t = mc.level.getGameTime() / 20.0;
		float breeze = (float) Math.max(0, Math.sin(t * 0.13) * 0.6 + Math.sin(t * 0.37 + 1) * 0.4);
		boolean open = mc.level.canSeeSky(mc.player.blockPosition().above());
		// A soft breeze, and wind chimes stirring in it
		sounds.loop(SoundEvents.ELYTRA_FLYING, open ? 0.03f + 0.05f * breeze : 0.015f, 0.65f + 0.08f * breeze);
		if (sounds.every(1.2 + (1 - breeze) * 4)) sounds.around(SoundEvents.AMETHYST_BLOCK_CHIME, 0.25f + 0.25f * breeze, 0.9f + sounds.random().nextFloat() * 0.5f, 6);
		// Now and then a few notes, rising and falling on a pentatonic scale
		int tick = (int) mc.level.getGameTime();
		if (phrase == 0 && sounds.every(40)) {
			phrase = 4 + sounds.random().nextInt(4);
			phraseAt = tick;
		}
		if (phrase > 0 && tick - phraseAt >= 6) {
			phraseAt = tick;
			phrase--;
			int note = SCALE[sounds.random().nextInt(SCALE.length)];
			sounds.around(SoundEvents.NOTE_BLOCK_CHIME.value(), 0.22f, ThemeSounds.note(note), 4);
		}
		// Footsteps through the petals
		if (sounds.stepped()) {
			BlockState under = mc.level.getBlockState(mc.player.blockPosition().below());
			if (under.is(BlockTags.DIRT) || under.is(net.minecraft.world.level.block.Blocks.GRASS_BLOCK))
				sounds.at(SoundEvents.CHERRY_LEAVES_STEP, mc.player.getX(), mc.player.getY(), mc.player.getZ(), 0.35f, 0.9f + sounds.random().nextFloat() * 0.2f);
		}
		// Crickets at night
		if (LarpLight.night() > 0.5f && sounds.every(8)) sounds.around(SoundEvents.FIREFLY_BUSH_IDLE, 0.3f, 0.95f + sounds.random().nextFloat() * 0.2f, 12);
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
		if (fallenPetals.get()) fallen.render(event, petalAmount.getFloat());
		if (floatingPetals.get()) floating.render(event, 1);
		if (lanterns.get()) lanterns(event);
	}

	/** The lanterns swinging gently on their strings, then (at night) their glow, each in its own batch. */
	private void lanterns(Render3DEvent event) {
		List<Lantern> list = lanternScan.found();
		if (list.isEmpty()) return;
		Vec3 cam = event.camera().pos;
		PoseStack.Pose pose = event.matrices().last();
		double t = System.nanoTime() / 1e9;
		float night = LarpLight.night();
		float[] sway = new float[list.size() * 2];
		for (int i = 0; i < list.size(); i++) {
			Lantern l = list.get(i);
			sway[i * 2] = (float) Math.sin(t * 1.1 + l.x() * 0.7) * 0.06f;
			sway[i * 2 + 1] = (float) Math.cos(t * 0.9 + l.z() * 0.7) * 0.06f;
		}
		VertexConsumer strings = FxRender.lines(event);
		for (int i = 0; i < list.size(); i++) {
			Lantern l = list.get(i);
			float x = (float) (l.x() - cam.x), y = (float) (l.y() - cam.y), z = (float) (l.z() - cam.z);
			FxRender.line(strings, pose, x, y, z, x + sway[i * 2], y - l.drop() + 0.25f, z + sway[i * 2 + 1], LarpLight.shade(0xFF3A2A22, l.light()), 1.5f);
		}
		VertexConsumer paper = FxRender.textured(event, LANTERN, false, false);
		for (int i = 0; i < list.size(); i++) {
			Lantern l = list.get(i);
			int lit = night > 0.2f ? FxRender.mix(LarpLight.shade(l.colour(), l.light()), 0xFFFFE7B8, night) : LarpLight.shade(l.colour(), l.light());
			FxRender.billboard(event, paper, (float) (l.x() + sway[i * 2] - cam.x), (float) (l.y() - l.drop() - cam.y), (float) (l.z() + sway[i * 2 + 1] - cam.z), 0.28f, sway[i * 2] * 1.5f, lit);
		}
		if (night <= 0.2f) return;
		VertexConsumer glow = FxRender.textured(event, FxRender.GLOW, true, false);
		for (int i = 0; i < list.size(); i++) {
			Lantern l = list.get(i);
			FxRender.billboard(event, glow, (float) (l.x() + sway[i * 2] - cam.x), (float) (l.y() - l.drop() - cam.y), (float) (l.z() + sway[i * 2 + 1] - cam.z), 1.1f, 0,
				FxRender.fade(FxRender.mix(l.colour(), 0xFFFFB45A, 0.6f), 0.4f * night));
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
