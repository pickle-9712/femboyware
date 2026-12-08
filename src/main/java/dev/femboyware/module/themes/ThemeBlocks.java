package dev.femboyware.module.themes;

import net.minecraft.client.model.geom.builders.UVPair;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.tags.BlockTags;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LeavesBlock;
import net.minecraft.world.level.block.RotatedPillarBlock;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.BlockState;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;

/**
 * How a theme changes the blocks themselves, on your screen only: Sakura draws every tree as a
 * cherry tree, Winter lays snow on the leaves and the grass. The world keeps its real blocks; when
 * the chunk builder (Sodium's too) asks for a block's model, ThemeBlockModelMixin hands it the
 * theme's one instead.
 */
public final class ThemeBlocks {
	private ThemeBlocks() {
	}

	public enum Look {
		NONE, SAKURA,
		/** Snow on the trees and the grass. */
		WINTER,
		/** Snow on the trees only. */
		WINTER_TREES
	}

	/** What's done to the model a block is drawn with. */
	public enum Kind {
		/** Drawn as it is. */
		AS_IS,
		/** Without the tint the original block would give it (cherry blossom on an oak). */
		UNTINTED,
		/** With snow lying on top and hanging a little way down the sides (leaves). */
		SNOW_CAPPED,
		/** With a top of snow (snowy grass). */
		SNOW_TOPPED
	}

	/** A block's stand-in: the block whose model is drawn, and what's done to it. */
	public record Swap(BlockState state, Kind kind) {
	}

	/** The theme's look. Read from the chunk builder threads. */
	public static volatile Look look = Look.NONE;

	private static final Swap NONE = new Swap(null, Kind.AS_IS);
	private static final Map<BlockState, Swap> SWAPS = new ConcurrentHashMap<>();
	/** The finished model for each swapped block, for the model set it came from. */
	private static final Map<BlockState, Object> MODELS = new ConcurrentHashMap<>();
	private static volatile Object modelsFrom;
	/** Set while a model is being made, so the look-ups it makes get the real models. */
	private static final ThreadLocal<Boolean> MAKING = ThreadLocal.withInitial(() -> false);

	public static void set(Look value) {
		if (look == value) return;
		look = value;
		SWAPS.clear();
		MODELS.clear();
	}

	/** Models were reloaded (resource packs): the ones made from the old ones are stale. */
	public static void modelsReloaded() {
		MODELS.clear();
	}

	/** What a block is drawn as, or null to draw it as itself. */
	public static Swap swap(BlockState state) {
		if (look == Look.NONE) return null;
		Swap swap = SWAPS.computeIfAbsent(state, ThemeBlocks::choose);
		if (swap == NONE || MAKING.get()) return null;
		return swap;
	}

	private static Swap choose(BlockState state) {
		Block block = state.getBlock();
		return switch (look) {
			case SAKURA -> sakura(state, block);
			case WINTER, WINTER_TREES -> winter(state, block);
			case NONE -> NONE;
		};
	}

	private static Swap sakura(BlockState state, Block block) {
		if (block instanceof LeavesBlock) return block == Blocks.CHERRY_LEAVES ? NONE : new Swap(Blocks.CHERRY_LEAVES.defaultBlockState(), Kind.UNTINTED);
		if (!state.is(BlockTags.LOGS)) return NONE;
		String path = BuiltInRegistries.BLOCK.getKey(block).getPath();
		// Cherry already, or a nether fungus stem
		if (path.contains("cherry") || path.endsWith("_stem") || path.endsWith("_hyphae")) return NONE;
		boolean stripped = path.contains("stripped"), wood = path.endsWith("_wood");
		Block to = stripped ? (wood ? Blocks.STRIPPED_CHERRY_WOOD : Blocks.STRIPPED_CHERRY_LOG) : (wood ? Blocks.CHERRY_WOOD : Blocks.CHERRY_LOG);
		BlockState result = to.defaultBlockState();
		if (state.hasProperty(RotatedPillarBlock.AXIS)) result = result.setValue(RotatedPillarBlock.AXIS, state.getValue(RotatedPillarBlock.AXIS));
		return new Swap(result, Kind.AS_IS);
	}

	private static Swap winter(BlockState state, Block block) {
		if (block instanceof LeavesBlock) return new Swap(state, Kind.SNOW_CAPPED);
		// Grass, podzol and mycelium: snowy sides and a top of snow
		if (state.hasProperty(BlockStateProperties.SNOWY) && look == Look.WINTER) return new Swap(Blocks.GRASS_BLOCK.defaultBlockState().setValue(BlockStateProperties.SNOWY, true), Kind.SNOW_TOPPED);
		return NONE;
	}

	/** The model to draw for a swapped block, made once; {@code lookup} gives the real models. */
	@SuppressWarnings("unchecked")
	public static <T> T model(Object from, BlockState original, Swap swap, Function<BlockState, T> lookup) {
		if (from != modelsFrom) {
			modelsFrom = from;
			MODELS.clear();
		}
		Object made = MODELS.get(original);
		if (made != null) return (T) made;
		MAKING.set(true);
		try {
			T base = lookup.apply(swap.state());
			if (base == null) return null;
			made = switch (swap.kind()) {
				case AS_IS -> base;
				case UNTINTED -> new Edited(base, (side, quads) -> {
					List<Object> out = new ArrayList<>(quads.size());
					for (Object quad : quads) out.add(untinted(quad));
					return out;
				});
				case SNOW_CAPPED -> {
					Map<Direction, Object> snow = templates(lookup.apply(Blocks.SNOW_BLOCK.defaultBlockState()));
					yield new Edited(base, (side, quads) -> snowCap(side, quads, snow));
				}
				case SNOW_TOPPED -> {
					Map<Direction, Object> snow = templates(lookup.apply(Blocks.SNOW_BLOCK.defaultBlockState()));
					yield new Edited(base, (side, quads) -> side == Direction.UP && snow.containsKey(Direction.UP) ? List.of(snow.get(Direction.UP)) : new ArrayList<>(quads));
				}
			};
		} finally {
			MAKING.set(false);
		}
		MODELS.put(original, made);
		return (T) made;
	}

	// ---------------------------------------------------------------- snow on leaves

	/** How far snow stands off the leaves, so the two never flicker through each other. */
	private static final float LIFT = 0.003f;
	/** How far snow hangs down each side, column by column, in sixteenths: ragged, not a straight line. */
	private static final float[] HANG = {3, 2, 4, 2.5f, 3.5f, 1.5f, 3, 2};

	private static List<Object> snowCap(Direction side, List<?> quads, Map<Direction, Object> snow) {
		List<Object> out = new ArrayList<>(quads);
		if (side == null || side == Direction.DOWN) return out;
		Object template = snow.get(side);
		if (template == null) return out;
		if (side == Direction.UP) {
			out.add(face(template, side, 0, 1, 0, 1));
			return out;
		}
		// Three ragged columns hanging down from the top edge
		int shift = side.ordinal() * 3;
		for (int c = 0; c < 3; c++) {
			float hang = HANG[(c + shift) % HANG.length] / 16f;
			out.add(face(template, side, c / 3f, (c + 1) / 3f, 0, hang));
		}
		return out;
	}

	/**
	 * Part of one face of the block, {@code s} across it and {@code t} down it (0 at the top), lifted
	 * off the face a hair, drawn with the template quad's texture.
	 */
	private static Object face(Object template, Direction side, float s0, float s1, float t0, float t1) {
		// Each face: its top-left corner, the way across and the way down, matching vanilla's corner order
		Vector3f origin, across, down;
		switch (side) {
			case UP -> { origin = new Vector3f(0, 1, 0); across = new Vector3f(1, 0, 0); down = new Vector3f(0, 0, 1); }
			case NORTH -> { origin = new Vector3f(1, 1, 0); across = new Vector3f(-1, 0, 0); down = new Vector3f(0, -1, 0); }
			case SOUTH -> { origin = new Vector3f(0, 1, 1); across = new Vector3f(1, 0, 0); down = new Vector3f(0, -1, 0); }
			case WEST -> { origin = new Vector3f(0, 1, 0); across = new Vector3f(0, 0, 1); down = new Vector3f(0, -1, 0); }
			case EAST -> { origin = new Vector3f(1, 1, 1); across = new Vector3f(0, 0, -1); down = new Vector3f(0, -1, 0); }
			default -> { origin = new Vector3f(0, 0, 1); across = new Vector3f(1, 0, 0); down = new Vector3f(0, 0, -1); }
		}
		Vector3f lift = new Vector3f(side.getStepX(), side.getStepY(), side.getStepZ()).mul(LIFT);
		float[][] st = {{s0, t0}, {s0, t1}, {s1, t1}, {s1, t0}};
		Vector3f[] corners = new Vector3f[4];
		long[] uvs = new long[4];
		TextureAtlasSprite sprite = sprite(template);
		for (int i = 0; i < 4; i++) {
			corners[i] = new Vector3f(origin).add(new Vector3f(across).mul(st[i][0])).add(new Vector3f(down).mul(st[i][1])).add(lift);
			uvs[i] = UVPair.pack(sprite.getU(st[i][0]), sprite.getV(st[i][1]));
		}
		return quad(template, corners, uvs);
	}

	/** One quad per face of a model (the snow block's), to borrow its texture and material from. */
	private static Map<Direction, Object> templates(Object model) {
		Map<Direction, Object> found = new EnumMap<>(Direction.class);
		if (model == null) return found;
		for (Object part : parts(model)) {
			for (Direction side : SIDES) {
				List<?> quads = quads(part, side);
				if (!quads.isEmpty()) found.putIfAbsent(side, quads.get(0));
			}
		}
		return found;
	}

	// ---------------------------------------------------------------- the model wrapper, per version

	/** Changes the quads of one side (null: the ones on no side) of a model part. */
	private interface Edit {
		List<Object> apply(Direction side, List<?> quads);
	}

	private static final Direction[] SIDES = Direction.values();

	//? if >=26.1 {
	/*private record Edited(net.minecraft.client.renderer.block.dispatch.BlockStateModel model, Edit edit, Map<Object, Part> parts) implements net.minecraft.client.renderer.block.dispatch.BlockStateModel {
		Edited(Object model, Edit edit) {
			this((net.minecraft.client.renderer.block.dispatch.BlockStateModel) model, edit, new ConcurrentHashMap<>());
		}

		@Override
		public void collectParts(RandomSource random, List<net.minecraft.client.renderer.block.dispatch.BlockStateModelPart> out) {
			List<net.minecraft.client.renderer.block.dispatch.BlockStateModelPart> original = new ArrayList<>();
			model.collectParts(random, original);
			for (var part : original) out.add(parts.computeIfAbsent(part, p -> new Part((net.minecraft.client.renderer.block.dispatch.BlockStateModelPart) p, edit)));
		}

		@Override
		public net.minecraft.client.resources.model.sprite.Material.Baked particleMaterial() {
			return model.particleMaterial();
		}

		@Override
		public int materialFlags() {
			return model.materialFlags();
		}
	}

	private static final class Part implements net.minecraft.client.renderer.block.dispatch.BlockStateModelPart {
		private final net.minecraft.client.renderer.block.dispatch.BlockStateModelPart part;
		private final List<net.minecraft.client.resources.model.geometry.BakedQuad>[] quads;

		@SuppressWarnings("unchecked")
		Part(net.minecraft.client.renderer.block.dispatch.BlockStateModelPart part, Edit edit) {
			this.part = part;
			quads = new List[SIDES.length + 1];
			for (int i = 0; i <= SIDES.length; i++) {
				Direction side = i < SIDES.length ? SIDES[i] : null;
				quads[i] = (List<net.minecraft.client.resources.model.geometry.BakedQuad>) (List<?>) edit.apply(side, part.getQuads(side));
			}
		}

		@Override
		public List<net.minecraft.client.resources.model.geometry.BakedQuad> getQuads(Direction side) {
			return quads[side == null ? SIDES.length : side.ordinal()];
		}

		@Override
		public boolean useAmbientOcclusion() {
			return part.useAmbientOcclusion();
		}

		@Override
		public net.minecraft.client.resources.model.sprite.Material.Baked particleMaterial() {
			return part.particleMaterial();
		}

		@Override
		public int materialFlags() {
			return part.materialFlags();
		}
	}

	private static List<?> parts(Object model) {
		List<net.minecraft.client.renderer.block.dispatch.BlockStateModelPart> parts = new ArrayList<>();
		((net.minecraft.client.renderer.block.dispatch.BlockStateModel) model).collectParts(RandomSource.create(42), parts);
		return parts;
	}

	private static List<?> quads(Object part, Direction side) {
		return ((net.minecraft.client.renderer.block.dispatch.BlockStateModelPart) part).getQuads(side);
	}

	private static TextureAtlasSprite sprite(Object quad) {
		return ((net.minecraft.client.resources.model.geometry.BakedQuad) quad).materialInfo().sprite();
	}

	private static Object quad(Object template, Vector3f[] p, long[] uv) {
		var t = (net.minecraft.client.resources.model.geometry.BakedQuad) template;
		return new net.minecraft.client.resources.model.geometry.BakedQuad(p[0], p[1], p[2], p[3], uv[0], uv[1], uv[2], uv[3], t.direction(), t.materialInfo());
	}

	private static Object untinted(Object object) {
		var quad = (net.minecraft.client.resources.model.geometry.BakedQuad) object;
		var m = quad.materialInfo();
		if (m.tintIndex() < 0) return quad;
		return new net.minecraft.client.resources.model.geometry.BakedQuad(quad.position0(), quad.position1(), quad.position2(), quad.position3(),
			quad.packedUV0(), quad.packedUV1(), quad.packedUV2(), quad.packedUV3(), quad.direction(), info(m));
	}
	*///?} else {
	private record Edited(net.minecraft.client.renderer.block.model.BlockStateModel model, Edit edit, Map<Object, Part> parts) implements net.minecraft.client.renderer.block.model.BlockStateModel {
		Edited(Object model, Edit edit) {
			this((net.minecraft.client.renderer.block.model.BlockStateModel) model, edit, new ConcurrentHashMap<>());
		}

		@Override
		public void collectParts(RandomSource random, List<net.minecraft.client.renderer.block.model.BlockModelPart> out) {
			List<net.minecraft.client.renderer.block.model.BlockModelPart> original = new ArrayList<>();
			model.collectParts(random, original);
			for (var part : original) out.add(parts.computeIfAbsent(part, p -> new Part((net.minecraft.client.renderer.block.model.BlockModelPart) p, edit)));
		}

		@Override
		public TextureAtlasSprite particleIcon() {
			return model.particleIcon();
		}
	}

	private static final class Part implements net.minecraft.client.renderer.block.model.BlockModelPart {
		private final net.minecraft.client.renderer.block.model.BlockModelPart part;
		private final List<net.minecraft.client.renderer.block.model.BakedQuad>[] quads;

		@SuppressWarnings("unchecked")
		Part(net.minecraft.client.renderer.block.model.BlockModelPart part, Edit edit) {
			this.part = part;
			quads = new List[SIDES.length + 1];
			for (int i = 0; i <= SIDES.length; i++) {
				Direction side = i < SIDES.length ? SIDES[i] : null;
				quads[i] = (List<net.minecraft.client.renderer.block.model.BakedQuad>) (List<?>) edit.apply(side, part.getQuads(side));
			}
		}

		@Override
		public List<net.minecraft.client.renderer.block.model.BakedQuad> getQuads(Direction side) {
			return quads[side == null ? SIDES.length : side.ordinal()];
		}

		@Override
		public boolean useAmbientOcclusion() {
			return part.useAmbientOcclusion();
		}

		@Override
		public TextureAtlasSprite particleIcon() {
			return part.particleIcon();
		}
	}

	private static List<?> parts(Object model) {
		List<net.minecraft.client.renderer.block.model.BlockModelPart> parts = new ArrayList<>();
		((net.minecraft.client.renderer.block.model.BlockStateModel) model).collectParts(RandomSource.create(42), parts);
		return parts;
	}

	private static List<?> quads(Object part, Direction side) {
		return ((net.minecraft.client.renderer.block.model.BlockModelPart) part).getQuads(side);
	}

	private static TextureAtlasSprite sprite(Object quad) {
		return ((net.minecraft.client.renderer.block.model.BakedQuad) quad).sprite();
	}

	private static Object quad(Object template, Vector3f[] p, long[] uv) {
		var t = (net.minecraft.client.renderer.block.model.BakedQuad) template;
		return new net.minecraft.client.renderer.block.model.BakedQuad(p[0], p[1], p[2], p[3], uv[0], uv[1], uv[2], uv[3], -1, t.direction(), t.sprite(), t.shade(), t.lightEmission());
	}

	private static Object untinted(Object object) {
		var quad = (net.minecraft.client.renderer.block.model.BakedQuad) object;
		if (quad.tintIndex() < 0) return quad;
		return new net.minecraft.client.renderer.block.model.BakedQuad(quad.position0(), quad.position1(), quad.position2(), quad.position3(),
			quad.packedUV0(), quad.packedUV1(), quad.packedUV2(), quad.packedUV3(), -1, quad.direction(), quad.sprite(), quad.shade(), quad.lightEmission());
	}
	//?}

	//? if >=26.3 {
	/*private static net.minecraft.client.resources.model.geometry.BakedQuad.MaterialInfo info(net.minecraft.client.resources.model.geometry.BakedQuad.MaterialInfo m) {
		return new net.minecraft.client.resources.model.geometry.BakedQuad.MaterialInfo(m.sprite(), m.layer(), m.itemRenderType(), m.itemGlintRenderType(), m.itemGlintSpecialRenderType(), -1, m.shadeDirectionOverride(), m.lightEmission());
	}
	*///?} else if >=26.1 {
	/*private static net.minecraft.client.resources.model.geometry.BakedQuad.MaterialInfo info(net.minecraft.client.resources.model.geometry.BakedQuad.MaterialInfo m) {
		return new net.minecraft.client.resources.model.geometry.BakedQuad.MaterialInfo(m.sprite(), m.layer(), m.itemRenderType(), -1, m.shade(), m.lightEmission());
	}
	*///?}
}
