package dev.femboyware.module.themes;

import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.tags.BlockTags;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LeavesBlock;
import net.minecraft.world.level.block.RotatedPillarBlock;
import net.minecraft.world.level.block.state.BlockState;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * The Sakura theme's cherry trees: while it's on, every tree is drawn with the cherry tree's own
 * blocks (cherry blossom leaves, cherry bark), on your screen only. The world keeps its real blocks;
 * only the model asked for is swapped (CherryTreeModelMixin). Cherry blossom is drawn without the
 * green tint the original leaves would get from the biome, so it stays its own pink.
 */
public final class CherryTrees {
	private CherryTrees() {
	}

	/** Whether trees are drawn as cherry trees. Read from the chunk builder threads. */
	public static volatile boolean on;

	/** Each block, and what it's drawn as; NONE when it's drawn as itself. */
	private static final Map<BlockState, BlockState> SWAPS = new ConcurrentHashMap<>();
	private static final BlockState NONE = Blocks.AIR.defaultBlockState();
	/** Each cherry blossom model, without its tint. */
	private static final Map<Object, Object> UNTINTED = new ConcurrentHashMap<>();

	public static void set(boolean value) {
		if (on == value) return;
		on = value;
		SWAPS.clear();
		UNTINTED.clear();
	}

	/** What a block is drawn as, or null to draw it as itself. */
	public static BlockState swap(BlockState state) {
		if (!on) return null;
		BlockState to = SWAPS.computeIfAbsent(state, CherryTrees::cherry);
		return to == NONE ? null : to;
	}

	private static BlockState cherry(BlockState state) {
		Block block = state.getBlock();
		if (block instanceof LeavesBlock) return block == Blocks.CHERRY_LEAVES ? NONE : Blocks.CHERRY_LEAVES.defaultBlockState();
		if (!state.is(BlockTags.LOGS)) return NONE;
		String path = BuiltInRegistries.BLOCK.getKey(block).getPath();
		// Cherry already, or a nether fungus stem
		if (path.contains("cherry") || path.endsWith("_stem") || path.endsWith("_hyphae")) return NONE;
		boolean stripped = path.contains("stripped"), wood = path.endsWith("_wood");
		Block to = stripped ? (wood ? Blocks.STRIPPED_CHERRY_WOOD : Blocks.STRIPPED_CHERRY_LOG) : (wood ? Blocks.CHERRY_WOOD : Blocks.CHERRY_LOG);
		BlockState result = to.defaultBlockState();
		if (state.hasProperty(RotatedPillarBlock.AXIS)) result = result.setValue(RotatedPillarBlock.AXIS, state.getValue(RotatedPillarBlock.AXIS));
		return result;
	}

	/** The model to draw for {@code cherry}: blossom loses its tint, bark is drawn as it is. */
	@SuppressWarnings("unchecked")
	public static <T> T model(BlockState cherry, T model) {
		if (!(cherry.getBlock() instanceof LeavesBlock) || model == null) return model;
		if (UNTINTED.size() > 64) UNTINTED.clear();
		return (T) UNTINTED.computeIfAbsent(model, Untinted::new);
	}

	private static final Direction[] SIDES = Direction.values();

	//? if >=26.1 {
	/*private interface Model extends net.minecraft.client.renderer.block.dispatch.BlockStateModel {
	}

	private record Untinted(net.minecraft.client.renderer.block.dispatch.BlockStateModel model, Map<Object, Part> parts) implements Model {
		Untinted(Object model) {
			this((net.minecraft.client.renderer.block.dispatch.BlockStateModel) model, new ConcurrentHashMap<>());
		}

		@Override
		public void collectParts(RandomSource random, List<net.minecraft.client.renderer.block.dispatch.BlockStateModelPart> out) {
			List<net.minecraft.client.renderer.block.dispatch.BlockStateModelPart> original = new ArrayList<>();
			model.collectParts(random, original);
			for (var part : original) out.add(parts.computeIfAbsent(part, p -> new Part((net.minecraft.client.renderer.block.dispatch.BlockStateModelPart) p)));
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
		Part(net.minecraft.client.renderer.block.dispatch.BlockStateModelPart part) {
			this.part = part;
			quads = new List[SIDES.length + 1];
			for (int i = 0; i <= SIDES.length; i++) {
				List<net.minecraft.client.resources.model.geometry.BakedQuad> list = new ArrayList<>();
				for (var quad : part.getQuads(i < SIDES.length ? SIDES[i] : null)) list.add(untinted(quad));
				quads[i] = list;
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

	private static net.minecraft.client.resources.model.geometry.BakedQuad untinted(net.minecraft.client.resources.model.geometry.BakedQuad quad) {
		var m = quad.materialInfo();
		if (m.tintIndex() < 0) return quad;
		var info = info(m);
		return new net.minecraft.client.resources.model.geometry.BakedQuad(quad.position0(), quad.position1(), quad.position2(), quad.position3(),
			quad.packedUV0(), quad.packedUV1(), quad.packedUV2(), quad.packedUV3(), quad.direction(), info);
	}
	*///?} else {
	private interface Model extends net.minecraft.client.renderer.block.model.BlockStateModel {
	}

	private record Untinted(net.minecraft.client.renderer.block.model.BlockStateModel model, Map<Object, Part> parts) implements Model {
		Untinted(Object model) {
			this((net.minecraft.client.renderer.block.model.BlockStateModel) model, new ConcurrentHashMap<>());
		}

		@Override
		public void collectParts(RandomSource random, List<net.minecraft.client.renderer.block.model.BlockModelPart> out) {
			List<net.minecraft.client.renderer.block.model.BlockModelPart> original = new ArrayList<>();
			model.collectParts(random, original);
			for (var part : original) out.add(parts.computeIfAbsent(part, p -> new Part((net.minecraft.client.renderer.block.model.BlockModelPart) p)));
		}

		@Override
		public net.minecraft.client.renderer.texture.TextureAtlasSprite particleIcon() {
			return model.particleIcon();
		}
	}

	private static final class Part implements net.minecraft.client.renderer.block.model.BlockModelPart {
		private final net.minecraft.client.renderer.block.model.BlockModelPart part;
		private final List<net.minecraft.client.renderer.block.model.BakedQuad>[] quads;

		@SuppressWarnings("unchecked")
		Part(net.minecraft.client.renderer.block.model.BlockModelPart part) {
			this.part = part;
			quads = new List[SIDES.length + 1];
			for (int i = 0; i <= SIDES.length; i++) {
				List<net.minecraft.client.renderer.block.model.BakedQuad> list = new ArrayList<>();
				for (var quad : part.getQuads(i < SIDES.length ? SIDES[i] : null)) list.add(untinted(quad));
				quads[i] = list;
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
		public net.minecraft.client.renderer.texture.TextureAtlasSprite particleIcon() {
			return part.particleIcon();
		}
	}

	private static net.minecraft.client.renderer.block.model.BakedQuad untinted(net.minecraft.client.renderer.block.model.BakedQuad quad) {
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
