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
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import dev.femboyware.module.effects.GroundTops;
import dev.femboyware.module.larp.LarpLight;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.Vec3;
import java.util.List;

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
	private final BoolSetting pumpkins = add(new BoolSetting("Pumpkins", "Pumpkins at the foot of trees, some lit as jack-o'-lanterns at night", true));
	private final BoolSetting morningMist = add(new BoolSetting("Morning Mist", "Mist lying low over the ground at dawn", true));
	private final BoolSetting floatingLeaves = add(new BoolSetting("Floating Leaves", "Fallen leaves drifting on the water", true));

	/** A pumpkin: where it sits, how big, which way it's turned, how lit, and whether it's carved. */
	private record Pumpkin(float x, float y, float z, float size, float yaw, float light, boolean carved) {
	}

	private static final Identifier PUMPKIN_SIDE = Identifier.withDefaultNamespace("textures/block/pumpkin_side.png");
	private static final Identifier PUMPKIN_TOP = Identifier.withDefaultNamespace("textures/block/pumpkin_top.png");
	private static final Identifier JACK = Identifier.withDefaultNamespace("textures/block/jack_o_lantern.png");
	private final ColumnScan<Pumpkin> pumpkinScan = new ColumnScan<>(24, 20);
	private final GroundLitter floating = new GroundLitter(GroundTops.Mode.WATER, LITTER, FALLEN, 40, 0.9f, 0.9f, 0.16f, 0.1f);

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
	protected int fixedLeaf(int color) {
		// Birches turn gold
		return color == BIRCH ? 0xFFF2C440 : color;
	}

	@Override
	public void onTick() {
		super.onTick();
		if (fallingLeaves.get()) dropLeaves();
		if (fallenLeaves.get()) kickLeaves();
		if (pumpkins.get()) pumpkinScan.tick(this::findPumpkin);
	}

	/** Walking through the fallen leaves kicks a few up round your feet. */
	private void kickLeaves() {
		if (mc.player == null || !mc.player.onGround() || mc.isPaused()) return;
		double speed = Math.hypot(mc.player.getDeltaMovement().x, mc.player.getDeltaMovement().z);
		if (speed < 0.06 || random.nextFloat() > Math.min(0.9, speed * 4)) return;
		BlockState under = mc.level.getBlockState(mc.player.blockPosition().below());
		if (!under.is(BlockTags.DIRT) && !under.is(net.minecraft.world.level.block.Blocks.GRASS_BLOCK)) return;
		for (int i = 0; i < 2; i++) {
			int colour = FALLEN[random.nextInt(FALLEN.length)];
			mc.level.addParticle(ColorParticleOption.create(ParticleTypes.TINTED_LEAVES, colour),
				mc.player.getX() + (random.nextDouble() - 0.5) * 0.9, mc.player.getY() + 0.3 + random.nextDouble() * 0.6, mc.player.getZ() + (random.nextDouble() - 0.5) * 0.9, 0, 0, 0);
		}
	}

	/** A pumpkin beside some of the trees round you, on open ground at the foot of the trunk. */
	private void findPumpkin(int x, int z, List<Pumpkin> found) {
		if (Noise.hash(x * 17 + 3, z * 29 - 7) > 0.35f) return;
		int py = mc.player.getBlockY();
		BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
		int top = mc.level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z) - 1;
		for (int y = Math.min(top, py + 16); y >= py - 12; y--) {
			BlockState state = mc.level.getBlockState(pos.set(x, y, z));
			if (!state.is(BlockTags.LOGS)) continue;
			// The trunk's foot: a log standing on the ground
			BlockState ground = mc.level.getBlockState(pos.set(x, y - 1, z));
			if (ground.is(BlockTags.LOGS) || !(ground.is(BlockTags.DIRT) || ground.is(net.minecraft.world.level.block.Blocks.GRASS_BLOCK))) continue;
			int side = (int) (Noise.hash(x * 3, z * 7) * 4) % 4;
			int sx = x + (side == 0 ? 1 : side == 1 ? -1 : 0), sz = z + (side == 2 ? 1 : side == 3 ? -1 : 0);
			if (!mc.level.getBlockState(pos.set(sx, y, sz)).isAir() || mc.level.getBlockState(pos.set(sx, y - 1, sz)).getCollisionShape(mc.level, pos).isEmpty()) return;
			float h = Noise.hash(x * 11, z * 13);
			found.add(new Pumpkin(sx + 0.5f + (h - 0.5f) * 0.3f, y, sz + 0.5f + (Noise.hash(z, x) - 0.5f) * 0.3f, 0.45f + h * 0.25f, h * 6.28f,
				LarpLight.at(sx + 0.5, y + 0.5, sz + 0.5), Noise.hash(x * 5 + 1, z * 3 + 2) < 0.4f));
			return;
		}
	}

	@Override
	protected void sounds(ThemeSounds sounds) {
		double t = mc.level.getGameTime() / 20.0;
		float gust = (float) Math.max(0, Math.sin(t * 0.11) * 0.7 + Math.sin(t * 0.29 + 2) * 0.3);
		boolean open = mc.level.canSeeSky(mc.player.blockPosition().above());
		// A light breeze through the trees, and leaves rustling with it
		sounds.loop(SoundEvents.ELYTRA_FLYING, open ? 0.05f + 0.09f * gust : 0.02f, 0.7f + 0.1f * gust);
		if (sounds.every(open ? 3 + (1 - gust) * 4 : 12)) sounds.around(SoundEvents.LEAF_LITTER_BREAK, 0.18f + 0.15f * gust, 0.8f + sounds.random().nextFloat() * 0.35f, 8);
		// Crunching through the leaves
		if (sounds.stepped()) {
			BlockState under = mc.level.getBlockState(mc.player.blockPosition().below());
			if (under.is(BlockTags.DIRT) || under.is(net.minecraft.world.level.block.Blocks.GRASS_BLOCK))
				sounds.at(SoundEvents.LEAF_LITTER_STEP, mc.player.getX(), mc.player.getY(), mc.player.getZ(), 0.45f, 0.9f + sounds.random().nextFloat() * 0.2f);
		}
		// Crickets at night
		if (LarpLight.night() > 0.5f && sounds.every(7)) sounds.around(SoundEvents.FIREFLY_BUSH_IDLE, 0.3f, 0.9f + sounds.random().nextFloat() * 0.2f, 12);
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
		if (floatingLeaves.get()) floating.render(event, 1);
		if (pumpkins.get()) pumpkins(event);
		if (morningMist.get()) mist(event);
	}

	/** Pumpkins, drawn side by side then tops then (at night) the carved faces, each a batch. */
	private void pumpkins(Render3DEvent event) {
		List<Pumpkin> list = pumpkinScan.found();
		if (list.isEmpty()) return;
		Vec3 cam = event.camera().pos;
		PoseStack.Pose pose = event.matrices().last();
		float night = LarpLight.night();
		VertexConsumer sides = FxRender.textured(event, PUMPKIN_SIDE, false, false);
		for (Pumpkin p : list) {
			int shade = LarpLight.shade(0xFFFFFFFF, p.light());
			for (int face = 0; face < 4; face++) {
				if (p.carved() && face == 0 && night > 0.3f) continue;
				box(sides, pose, p, cam, face, shade);
			}
		}
		VertexConsumer tops = FxRender.textured(event, PUMPKIN_TOP, false, false);
		for (Pumpkin p : list) box(tops, pose, p, cam, 4, LarpLight.shade(0xFFFFFFFF, p.light()));
		if (night <= 0.3f) return;
		// Jack-o'-lanterns glowing from inside
		VertexConsumer faces = FxRender.textured(event, JACK, false, false);
		for (Pumpkin p : list) if (p.carved()) box(faces, pose, p, cam, 0, 0xFFFFFFFF);
		VertexConsumer glow = FxRender.textured(event, FxRender.GLOW, true, false);
		for (Pumpkin p : list) {
			if (p.carved()) FxRender.billboard(event, glow, (float) (p.x() - cam.x), (float) (p.y() + p.size() * 0.5 - cam.y), (float) (p.z() - cam.z), 0.9f, 0, FxRender.fade(0xFFFF9A2A, 0.35f * night));
		}
	}

	/** One face of a pumpkin: 0 to 3 its sides (0 the front), 4 its top. */
	private static void box(VertexConsumer consumer, PoseStack.Pose pose, Pumpkin p, Vec3 cam, int face, int colour) {
		float h = p.size(), w = h * 0.55f;
		float cos = (float) Math.cos(p.yaw()), sin = (float) Math.sin(p.yaw());
		float cx = (float) (p.x() - cam.x), cy = (float) (p.y() - cam.y), cz = (float) (p.z() - cam.z);
		float[][] local;
		if (face == 4) local = new float[][] {{-w, h, -w}, {-w, h, w}, {w, h, w}, {w, h, -w}};
		else {
			// Each side: its outward direction, turned with the pumpkin
			float nx = face == 0 ? 0 : face == 1 ? 1 : face == 2 ? 0 : -1, nz = face == 0 ? 1 : face == 1 ? 0 : face == 2 ? -1 : 0;
			float rx = nz, rz = -nx;
			local = new float[][] {{nx * w - rx * w, h, nz * w - rz * w}, {nx * w - rx * w, 0, nz * w - rz * w}, {nx * w + rx * w, 0, nz * w + rz * w}, {nx * w + rx * w, h, nz * w + rz * w}};
		}
		float[][] uv = {{0, 0}, {0, 1}, {1, 1}, {1, 0}};
		for (int i = 0; i < 4; i++) {
			float lx = local[i][0], lz = local[i][2];
			FxRender.textured(consumer, pose, cx + lx * cos - lz * sin, cy + local[i][1], cz + lx * sin + lz * cos, uv[i][0], uv[i][1], colour);
		}
	}

	/** Soft banks of mist lying low over the ground round you around dawn, drifting slowly. */
	private void mist(Render3DEvent event) {
		long day = dev.femboyware.util.Mc.dayTime() % 24000;
		// Thickest at sunrise, gone by mid-morning
		float dawn = day > 21500 ? (day - 21500) / 2500f : day < 3500 ? 1 - day / 3500f : 0;
		if (dawn <= 0.01f) return;
		Vec3 cam = event.camera().pos;
		VertexConsumer glow = FxRender.textured(event, FxRender.GLOW, false, false);
		double time = System.nanoTime() / 1e9;
		float box = 30, side = box * 2;
		for (int i = 0; i < 70; i++) {
			float hx = Noise.hash(i, 41), hz = Noise.hash(i, 87), hs = Noise.hash(i, 5);
			double wx = hx * side + time * 0.15, wz = hz * side + Math.sin(time * 0.05 + i) * 2;
			float rx = (float) (net.minecraft.util.Mth.positiveModulo(wx - cam.x, side) - box), rz = (float) (net.minecraft.util.Mth.positiveModulo(wz - cam.z, side) - box);
			int ground = mc.level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, net.minecraft.util.Mth.floor(cam.x + rx), net.minecraft.util.Mth.floor(cam.z + rz));
			float edge = Math.min(1, (box - Math.max(Math.abs(rx), Math.abs(rz))) / 8);
			if (edge <= 0) continue;
			FxRender.billboard(event, glow, rx, (float) (ground + 0.4 + hs * 0.8 - cam.y), rz, 3 + hs * 3, 0, FxRender.fade(0xFFF6EBDC, 0.2f * dawn * edge));
		}
	}

	@Override
	protected void onDisable() {
		fallen.clear();
		floating.clear();
		pumpkinScan.clear();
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
