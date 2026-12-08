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
import net.minecraft.world.level.block.LeavesBlock;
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

	private final BoolSetting snowyTrees = add(new BoolSetting("Snowy Trees", "Snow lying on top of the leaves and hanging down their sides", true));
	private final BoolSetting snowyGrass = add(new BoolSetting("Snowy Grass", "Grass blocks covered in snow", true));
	private final BoolSetting icicles = add(new BoolSetting("Icicles", "Icicles hanging from the trees and roof edges", true));
	private final BoolSetting breath = add(new BoolSetting("Frosty Breath", "Everyone breathes little clouds in the cold", true));
	private final BoolSetting aurora = add(new BoolSetting("Aurora", "Northern lights at night", true));
	private final BoolSetting mist = add(new BoolSetting("Mist", "A cold mist in the distance", true));

	public WinterThemeModule() {
		super("Winter", "Snow on the ground and falling, frosted plants, an icy sky and water, northern lights at night");
	}

	@Override
	protected void build(Preset preset) {
		preset.on(SnowGroundModule.class).set("Radius", 32).set("Depth", 0.12).set("Drifts", 1.3).set("Cover", 1).set("Glints", true).set("Snowfall", false);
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
		if (icicles.get() && (mc.level.getGameTime() % 30 == 0 || icicleList.isEmpty() && mc.level.getGameTime() % 5 == 0)) findIcicles();
	}

	@Override
	protected void onDisable() {
		icicleList = List.of();
		super.onDisable();
	}

	// ---------------------------------------------------------------- icicles

	private List<Icicle> icicleList = List.of();

	/**
	 * Finds where icicles hang round you: under leaves with open air beneath them, and under the
	 * edges of roofs (the topmost block of a column with air beneath it). Not every spot gets one.
	 */
	private void findIcicles() {
		List<Icicle> found = new ArrayList<>();
		BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
		int px = mc.player.getBlockX(), py = mc.player.getBlockY(), pz = mc.player.getBlockZ(), r = 18;
		for (int x = px - r; x <= px + r; x++) {
			for (int z = pz - r; z <= pz + r; z++) {
				if ((x - px) * (x - px) + (z - pz) * (z - pz) > r * r) continue;
				int top = mc.level.getHeight(Heightmap.Types.MOTION_BLOCKING, x, z) - 1;
				for (int y = Math.min(top, py + 20); y >= py - 10; y--) {
					pos.set(x, y, z);
					BlockState state = mc.level.getBlockState(pos);
					if (state.isAir()) continue;
					boolean leaves = state.getBlock() instanceof LeavesBlock;
					boolean roof = y == top && state.isFaceSturdy(mc.level, pos, Direction.DOWN);
					if (!leaves && !roof) {
						// Under a solid roof nothing more hangs in the open
						if (!state.getCollisionShape(mc.level, pos).isEmpty()) break;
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
						if (edges.isEmpty()) break;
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
					if (roof && !leaves) break;
				}
			}
		}
		icicleList = found;
	}

	@Override
	public void onRender3D(Render3DEvent event) {
		if (!icicles.get() || icicleList.isEmpty()) return;
		Vec3 cam = event.camera().pos;
		PoseStack.Pose pose = event.matrices().last();
		VertexConsumer quads = FxRender.quads(event, false, false);
		for (Icicle icicle : icicleList) {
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
