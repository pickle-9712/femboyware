package dev.femboyware.module.themes;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import dev.femboyware.event.Render3DEvent;
import dev.femboyware.module.effects.AuroraModule;
import dev.femboyware.module.effects.Noise;
import dev.femboyware.module.larp.LarpLight;
import dev.femboyware.util.FxRender;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LeavesBlock;
import net.minecraft.resources.Identifier;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;
import java.util.ArrayList;
import java.util.List;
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
 * Winter: snow lying on the trees, the grass and in drifts, snow falling all round, icicles hanging
 * from the trees and roofs, icy water, a cold blue sky with a low mist, northern lights at night,
 * and everyone's breath clouding in the cold.
 */
public class WinterThemeModule extends ThemeModule {
	/** An icicle: where its root is, how long it hangs, how thick it is, and how lit. */
	private record Icicle(float x, float y, float z, float length, float width, float light) {
	}

	/** A Christmas tree (a cactus): its column, the top block's height and how many blocks tall it is. */
	private record Tree(int x, int z, int top, int height, float light) {
	}

	private static final Identifier SPARKLE = Identifier.fromNamespaceAndPath("femboyware", "textures/sky/sparkle.png");
	/** Christmas lights. */
	private static final int[] BULBS = {0xFFFF3B3B, 0xFFFFD24A, 0xFF4AA8FF, 0xFF5CFF7A, 0xFFFF6FD0};

	private final BoolSetting snowyTrees = add(new BoolSetting("Snowy Trees", "Snow lying on top of the leaves and hanging down their sides", true));
	private final BoolSetting snowyGrass = add(new BoolSetting("Snowy Grass", "Grass blocks covered in snow", true));
	private final BoolSetting icicles = add(new BoolSetting("Icicles", "Icicles hanging from the trees and roof edges", true));
	private final BoolSetting frozenWater = add(new BoolSetting("Frozen Water", "Lakes and rivers round you frozen over with ice", true));
	private final BoolSetting christmasLights = add(new BoolSetting("Christmas Lights", "Twinkling lights and a star on the Christmas trees (cacti, with Snowy Grass on)", true));
	private final BoolSetting breath = add(new BoolSetting("Frosty Breath", "Everyone breathes little clouds in the cold", true));
	private final BoolSetting aurora = add(new BoolSetting("Aurora", "Northern lights at night", true));
	private final BoolSetting mist = add(new BoolSetting("Mist", "A cold mist in the distance", true));

	public WinterThemeModule() {
		super("Winter", "Snow on the ground and falling, frosted plants, an icy sky and water, northern lights at night");
	}

	@Override
	protected void build(Preset preset) {
		preset.on(SnowGroundModule.class).set("Radius", 72).set("Depth", 0.12).set("Drifts", 1.3).set("Cover", 1).set("Glints", true).set("Snowfall", false);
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
	protected ThemeBlocks.Look blocks() {
		if (snowyGrass.get()) return ThemeBlocks.Look.WINTER;
		return snowyTrees.get() ? ThemeBlocks.Look.WINTER_TREES : ThemeBlocks.Look.NONE;
	}

	@Override
	protected Tint grass() {
		return new Tint(0xFFF0F5F8, 0.78f);
	}

	@Override
	protected Tint foliage() {
		// Under snow the leaves stay a cold dark green, so the snow on them stands out
		return snowyTrees.get() ? new Tint(0xFF5F8A7C, 0.45f) : new Tint(0xFFD2E3EE, 0.72f);
	}

	@Override
	protected Tint water() {
		return new Tint(0xFFA8DDF5, 0.55f);
	}

	@Override
	public void onTick() {
		super.onTick();
		if (breath.get()) breathe();
		if (icicles.get() || christmasLights.get()) scan.tick(this::visit);
	}

	@Override
	protected void onDisable() {
		scan.clear();
		ice.clear();
		super.onDisable();
	}

	// ---------------------------------------------------------------- sounds

	@Override
	protected void sounds(ThemeSounds sounds) {
		// Wind: gusting, much louder out in the open and higher up than in shelter
		double t = mc.level.getGameTime() / 20.0;
		float gust = (float) Math.max(0, Math.sin(t * 0.13) * 0.6 + Math.sin(t * 0.37 + 1.7) * 0.4);
		boolean open = mc.level.canSeeSky(mc.player.blockPosition().above());
		float height = (float) Math.max(0, Math.min(1, (mc.player.getY() - 62) / 60));
		float wind = open ? 0.12f + 0.2f * gust + 0.12f * height : 0.04f + 0.03f * gust;
		sounds.loop(SoundEvents.ELYTRA_FLYING, wind, 0.5f + 0.12f * gust);
		// Snow crunching underfoot
		if (sounds.stepped()) {
			BlockState under = mc.level.getBlockState(mc.player.blockPosition().below());
			boolean snowy = open || under.is(Blocks.GRASS_BLOCK) || under.is(Blocks.SAND) || under.is(Blocks.SNOW_BLOCK) || under.is(Blocks.SNOW);
			if (snowy) sounds.at(SoundEvents.SNOW_STEP, mc.player.getX(), mc.player.getY(), mc.player.getZ(), 0.35f, 0.85f + sounds.random().nextFloat() * 0.25f);
		}
		// Now and then snow sliding off a branch somewhere near
		if (sounds.every(14)) sounds.around(SoundEvents.POWDER_SNOW_STEP, 0.25f, 0.7f + sounds.random().nextFloat() * 0.3f, 10);
	}

	// ---------------------------------------------------------------- icicles and Christmas trees

	private final ColumnScan<Object> scan = new ColumnScan<>(22, 20);
	private final WaterLook ice = new WaterLook(WaterLook.Style.ICE, 56);

	/**
	 * One column round you: icicles under leaves with open air beneath them and under the edges of
	 * roofs (not every spot gets one), and Christmas trees where cacti stand.
	 */
	private void visit(int x, int z, List<Object> found) {
		BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
		int py = mc.player.getBlockY();
		int top = mc.level.getHeight(Heightmap.Types.MOTION_BLOCKING, x, z) - 1;
		for (int y = Math.min(top, py + 24); y >= py - 12; y--) {
			pos.set(x, y, z);
			BlockState state = mc.level.getBlockState(pos);
			if (state.isAir()) continue;
			if (state.is(Blocks.CACTUS)) {
				int height = 1;
				while (height < 12 && mc.level.getBlockState(pos.set(x, y - height, z)).is(Blocks.CACTUS)) height++;
				found.add(new Tree(x, z, y, height, LarpLight.at(x + 0.5, y + 1.5, z + 0.5)));
				return;
			}
			boolean leaves = state.getBlock() instanceof LeavesBlock;
			boolean roof = y == top && state.isFaceSturdy(mc.level, pos, Direction.DOWN);
			if (!leaves && !roof) {
				// Under a solid roof nothing more hangs in the open
				if (!state.getCollisionShape(mc.level, pos).isEmpty()) return;
				continue;
			}
			pos.setY(y - 1);
			if (!mc.level.getBlockState(pos).isAir()) continue;
			// A roof only grows icicles along its open edges, not across its underside
			List<Direction> edges = new ArrayList<>();
			if (roof && !leaves) {
				for (Direction side : Direction.Plane.HORIZONTAL) {
					pos.set(x + side.getStepX(), y, z + side.getStepZ());
					if (mc.level.getBlockState(pos).getCollisionShape(mc.level, pos).isEmpty()) edges.add(side);
				}
				if (edges.isEmpty()) return;
			}
			float light = LarpLight.at(x + 0.5, y - 0.5, z + 0.5);
			for (int k = 0; k < 3; k++) {
				float h = Noise.hash(x * 7 + k * 31 + y * 3, z * 11 - k * 17 + y);
				if (h > (leaves ? 0.22f : 0.55f)) continue;
				float ix = x + 0.15f + 0.7f * Noise.hash(x + k * 5, z * 3 + y), iz = z + 0.15f + 0.7f * Noise.hash(z + k * 9, x * 5 - y);
				if (!edges.isEmpty()) {
					// Just in from the edge it hangs off
					Direction edge = edges.get((int) (Noise.hash(x * 3 - k, z + k * 7) * edges.size()) % edges.size());
					if (edge.getStepX() != 0) ix = x + (edge.getStepX() > 0 ? 0.9f : 0.1f);
					if (edge.getStepZ() != 0) iz = z + (edge.getStepZ() > 0 ? 0.9f : 0.1f);
				}
				float length = (leaves ? 0.18f : 0.3f) + Noise.hash(x * 3 + k, z * 13 + y) * (leaves ? 0.35f : 0.7f);
				found.add(new Icicle(ix, y, iz, length, 0.035f + 0.04f * h, light));
			}
			if (roof && !leaves) return;
		}
	}

	@Override
	public void onRender3D(Render3DEvent event) {
		if (frozenWater.get()) ice.render(event);
		List<Object> found = scan.found();
		if (found.isEmpty()) return;
		Vec3 cam = event.camera().pos;
		PoseStack.Pose pose = event.matrices().last();
		if (christmasLights.get() && snowyGrass.get()) lights(event, found, cam);
		if (!icicles.get()) return;
		VertexConsumer quads = FxRender.quads(event, false, false);
		for (Object thing : found) {
			if (!(thing instanceof Icicle icicle)) continue;
			float x = (float) (icicle.x() - cam.x), y = (float) (icicle.y() - cam.y) - 0.002f, z = (float) (icicle.z() - cam.z);
			float w = icicle.width(), tip = y - icicle.length();
			// Clear ice at the root fading to a bright tip, lit like where it hangs
			int root = LarpLight.shade(0xC8BFE0F5, icicle.light()), point = LarpLight.shade(0xE6F4FBFF, icicle.light());
			int dark = LarpLight.shade(0xC89AC3E0, icicle.light());
			// Four faces narrowing to a point
			FxRender.quad(quads, pose, x - w, y, z - w, root, x + w, y, z - w, root, x, tip, z, point, x, tip, z, point);
			FxRender.quad(quads, pose, x + w, y, z - w, dark, x + w, y, z + w, dark, x, tip, z, point, x, tip, z, point);
			FxRender.quad(quads, pose, x + w, y, z + w, root, x - w, y, z + w, root, x, tip, z, point, x, tip, z, point);
			FxRender.quad(quads, pose, x - w, y, z + w, dark, x - w, y, z - w, dark, x, tip, z, point, x, tip, z, point);
		}
	}

	/**
	 * Lights strung round each Christmas tree, twinkling one by one in red, gold, blue, green and
	 * pink, and a star shining on top.
	 */
	private void lights(Render3DEvent event, List<Object> found, Vec3 cam) {
		VertexConsumer glow = FxRender.textured(event, FxRender.GLOW, true, false);
		double t = System.nanoTime() / 1e9;
		float night = LarpLight.night();
		for (Object thing : found) {
			if (!(thing instanceof Tree tree)) continue;
			int bottom = tree.top() - tree.height() + 1;
			for (int layer = 0; layer < tree.height(); layer++) {
				for (int k = 0; k < 7; k++) {
					float h1 = Noise.hash(tree.x() * 13 + layer * 7 + k * 31, tree.z() * 5 - k);
					float h2 = Noise.hash(tree.z() * 11 + k * 17, tree.x() * 3 + layer * 13);
					// Somewhere on the layer's sloping sides
					float up = 0.12f + h1 * 0.9f, half = 0.78f + (0.22f - 0.78f) * up / 1.3f + 0.04f;
					double around = h2 * 4;
					int side = (int) around;
					float along = (float) (around - side) * 2 - 1;
					float lx = side == 0 ? along * half : side == 1 ? half : side == 2 ? -along * half : -half;
					float lz = side == 0 ? half : side == 1 ? -along * half : side == 2 ? -half : along * half;
					float x = (float) (tree.x() + 0.5 + lx - cam.x), y = (float) (bottom + layer + up - cam.y), z = (float) (tree.z() + 0.5 + lz - cam.z);
					float twinkle = 0.45f + 0.55f * (float) Math.max(0, Math.sin(t * (1.5 + h1 * 2) + h2 * 30));
					int colour = BULBS[(int) (h2 * 997) % BULBS.length];
					FxRender.billboard(event, glow, x, y, z, 0.07f, 0, FxRender.fade(colour, twinkle));
					FxRender.billboard(event, glow, x, y, z, 0.2f, 0, FxRender.fade(colour, twinkle * (0.2f + 0.35f * night)));
				}
			}
			// The star's glow
			FxRender.billboard(event, glow, (float) (tree.x() + 0.5 - cam.x), (float) (tree.top() + 1.42 - cam.y), (float) (tree.z() + 0.5 - cam.z), 0.6f, 0,
				FxRender.fade(0xFFFFD24A, 0.35f + 0.35f * night));
		}
		// The stars themselves, in a batch of their own
		VertexConsumer star = FxRender.textured(event, SPARKLE, true, false);
		for (Object thing : found) {
			if (!(thing instanceof Tree tree)) continue;
			float pulse = 0.8f + 0.2f * (float) Math.sin(t * 2.4 + tree.x());
			FxRender.billboard(event, star, (float) (tree.x() + 0.5 - cam.x), (float) (tree.top() + 1.42 - cam.y), (float) (tree.z() + 0.5 - cam.z),
				0.32f * pulse, (float) (t * 0.4), 0xFFFFE27A);
		}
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
