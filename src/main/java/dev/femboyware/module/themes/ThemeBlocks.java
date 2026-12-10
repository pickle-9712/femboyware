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
		WINTER_TREES,
		/** Neon edges glowing on the leaves. */
		SYNTHWAVE,
		/** Every solid block in twinkling nebula. */
		ASTRAL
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
		SNOW_TOPPED,
		/** A snowy Christmas tree in place of a cactus: one layer of branches per block. */
		CHRISTMAS_TREE,
		/** With glowing neon lines round the top edges (Synthwave's leaves). */
		NEON_EDGED,
		/** Every face in one of the Astral nebula textures, glowing faintly. */
		ASTRAL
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
			case SYNTHWAVE -> block instanceof LeavesBlock ? new Swap(state, Kind.NEON_EDGED) : NONE;
			// Whole opaque cubes only: plants, glass and the like keep their shapes and see-through bits
			case ASTRAL -> state.isSolidRender() ? new Swap(state, Kind.ASTRAL) : NONE;
			case NONE -> NONE;
		};
	}

	/** Overworld woods, longest first so dark oak isn't taken for oak. */
	private static final String[] WOODS = {"dark_oak", "pale_oak", "mangrove", "spruce", "jungle", "acacia", "birch", "oak"};

	private static Swap sakura(BlockState state, Block block) {
		if (block instanceof LeavesBlock) return block == Blocks.CHERRY_LEAVES ? NONE : new Swap(Blocks.CHERRY_LEAVES.defaultBlockState(), Kind.UNTINTED);
		// Every wooden block is its cherry version: logs, planks, stairs, slabs, fences, doors, trapdoors...
		String path = BuiltInRegistries.BLOCK.getKey(block).getPath();
		if (path.contains("cherry") || path.contains("sign")) return NONE;
		for (String wood : WOODS) {
			int at = path.indexOf(wood);
			if (at < 0 || at > 0 && path.charAt(at - 1) != '_' || at + wood.length() < path.length() && path.charAt(at + wood.length()) != '_') continue;
			var id = net.minecraft.resources.Identifier.withDefaultNamespace(path.substring(0, at) + "cherry" + path.substring(at + wood.length()));
			if (!BuiltInRegistries.BLOCK.containsKey(id)) return NONE;
			Block to = BuiltInRegistries.BLOCK.getValue(id);
			if (to == Blocks.AIR) return NONE;
			return new Swap(sameShape(state, to.defaultBlockState()), Kind.AS_IS);
		}
		return NONE;
	}

	/** A vanilla block by its name, for blocks whose field name differs between versions. */
	private static BlockState named(String name) {
		return BuiltInRegistries.BLOCK.getValue(net.minecraft.resources.Identifier.withDefaultNamespace(name)).defaultBlockState();
	}

	/** {@code to} turned, opened, stacked and shaped the same way as {@code from}. */
	@SuppressWarnings({"unchecked", "rawtypes"})
	private static BlockState sameShape(BlockState from, BlockState to) {
		for (net.minecraft.world.level.block.state.properties.Property property : from.getProperties()) {
			net.minecraft.world.level.block.state.properties.Property match = to.getBlock().getStateDefinition().getProperty(property.getName());
			if (match == null) continue;
			Comparable value = from.getValue(property);
			if (match.getPossibleValues().contains(value)) to = to.setValue(match, value);
		}
		return to;
	}

	private static Swap winter(BlockState state, Block block) {
		if (block instanceof LeavesBlock) return new Swap(state, Kind.SNOW_CAPPED);
		// Grass, podzol and mycelium: snowy sides and a top of snow
		if (look != Look.WINTER) return NONE;
		if (state.hasProperty(BlockStateProperties.SNOWY)) return new Swap(Blocks.GRASS_BLOCK.defaultBlockState().setValue(BlockStateProperties.SNOWY, true), Kind.SNOW_TOPPED);
		// Deserts under snow: sand becomes snow, and every cactus a Christmas tree
		if (block == Blocks.SAND || block == Blocks.RED_SAND || block == Blocks.SUSPICIOUS_SAND) return new Swap(Blocks.SNOW_BLOCK.defaultBlockState(), Kind.AS_IS);
		if (block == Blocks.CACTUS) return new Swap(state, Kind.CHRISTMAS_TREE);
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
				case CHRISTMAS_TREE -> {
					Map<Direction, Object> snow = templates(lookup.apply(Blocks.SNOW_BLOCK.defaultBlockState()));
					Map<Direction, Object> needles = templates(lookup.apply(Blocks.AZALEA_LEAVES.defaultBlockState()));
					List<Object> tree = christmasTree(needles, snow);
					yield new Edited(base, (side, quads) -> side == null ? tree : new ArrayList<>());
				}
				case ASTRAL -> {
					int variant = astralVariant(original);
					TextureAtlasSprite sky = astralSprite(variant);
					if (sky == null) yield base;
					yield new Connected(new Edited(base, (side, quads) -> {
						List<Object> out = new ArrayList<>(quads.size());
						for (Object quad : quads) out.add(astral(quad, sky));
						return out;
					}), sky, variant);
				}
				case NEON_EDGED -> {
					Map<Direction, Object> magenta = templates(lookup.apply(named("magenta_concrete")));
					Map<Direction, Object> cyan = templates(lookup.apply(named("cyan_concrete")));
					yield new Edited(base, (side, quads) -> neonEdges(side, quads, magenta, cyan));
				}
			};
		} finally {
			MAKING.set(false);
		}
		MODELS.put(original, made);
		return (T) made;
	}

	// ---------------------------------------------------------------- Astral's nebula blocks

	private static final String[] ASTRAL_TEXTURES = {"astral_void", "astral_nebula", "astral_cosmic"};
	/** How bright Astral blocks glow of their own accord (of 15), so the nebula shows in the dark. */
	private static final int ASTRAL_GLOW = 5;
	/**
	 * How many blocks the nebula picture takes to repeat. Every spot in the world has its own place
	 * in it (see {@code connect}), so the nebula runs on from block to block and round every corner.
	 */
	private static final int ASTRAL_SPAN = 6;
	/** How many blocks across one nebula sheet is: the picture, plus room for a face that starts near its edge. */
	private static final int ASTRAL_SHEET = 8;
	/** The colour of each kind of nebula (deep void, nebula, cosmic): the Astral theme sets them. */
	private static volatile int[] astralColors = {0xFF8C5AFF, 0xFFDC64FF, 0xFF4696FF};

	/** Sets the Astral blocks' colours; true if they changed (the chunks then need building again to show it). */
	public static boolean astralColors(int deepVoid, int nebula, int cosmic) {
		int[] now = astralColors;
		if (now[0] == deepVoid && now[1] == nebula && now[2] == cosmic) return false;
		astralColors = new int[] {deepVoid, nebula, cosmic};
		return true;
	}

	/**
	 * Which nebula a block gets, from its colour on a map: greys and blacks the deep void, greens
	 * purple nebula with reds, oranges and yellows, blues, purples and pinks the blue one.
	 */
	private static int astralVariant(BlockState state) {
		int c = state.getBlock().defaultMapColor().col;
		float[] hsb = java.awt.Color.RGBtoHSB((c >> 16) & 0xFF, (c >> 8) & 0xFF, c & 0xFF, null);
		if (hsb[1] < 0.22f) return 0;
		float hue = hsb[0] * 360;
		return hue >= 170 ? 2 : 1;
	}

	private static TextureAtlasSprite astralSprite(int variant) {
		try {
			var atlas = net.minecraft.client.Minecraft.getInstance().getAtlasManager().getAtlasOrThrow(net.minecraft.data.AtlasIds.BLOCKS);
			TextureAtlasSprite sprite = atlas.getSprite(net.minecraft.resources.Identifier.fromNamespaceAndPath("femboyware", "block/" + ASTRAL_TEXTURES[variant]));
			return sprite == atlas.missingSprite() ? null : sprite;
		} catch (RuntimeException e) {
			return null;
		}
	}

	/**
	 * A texture spot on one sprite moved to the same spot on one block's share of a nebula picture
	 * (its top-left corner). Blocks in the world are then given their own share by {@link Connected};
	 * this is what shows where a block is drawn with no place in the world (breaking, falling).
	 */
	private static long remap(long uv, TextureAtlasSprite from, TextureAtlasSprite to) {
		float u = (UVPair.unpackU(uv) - from.getU0()) / (from.getU1() - from.getU0());
		float v = (UVPair.unpackV(uv) - from.getV0()) / (from.getV1() - from.getV0());
		return UVPair.pack(to.getU(Math.max(0, Math.min(1, u)) / ASTRAL_SHEET), to.getV(Math.max(0, Math.min(1, v)) / ASTRAL_SHEET));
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
			out.add(face(template, side, 0, 1, 0, 1, false));
			return out;
		}
		// Three ragged columns hanging down from the top edge
		int shift = side.ordinal() * 3;
		for (int c = 0; c < 3; c++) {
			float hang = HANG[(c + shift) % HANG.length] / 16f;
			out.add(face(template, side, c / 3f, (c + 1) / 3f, 0, hang, false));
		}
		return out;
	}

	/**
	 * Part of one face of the block, {@code s} across it and {@code t} down it (0 at the top), lifted
	 * off the face a hair, drawn with the template quad's texture.
	 */
	private static Object face(Object template, Direction side, float s0, float s1, float t0, float t1, boolean glow) {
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
		return quad(template, side, corners, uvs, glow);
	}

	// ---------------------------------------------------------------- Synthwave's neon leaves

	/** How wide the neon lines are. */
	private static final float NEON = 1 / 16f;

	/** Magenta round the top of each leaf block and cyan along the top of its sides, glowing in the dark. */
	private static List<Object> neonEdges(Direction side, List<?> quads, Map<Direction, Object> magenta, Map<Direction, Object> cyan) {
		List<Object> out = new ArrayList<>(quads);
		if (side == null || side == Direction.DOWN) return out;
		if (side == Direction.UP) {
			Object t = magenta.get(Direction.UP);
			if (t == null) return out;
			out.add(face(t, side, 0, 1, 0, NEON, true));
			out.add(face(t, side, 0, 1, 1 - NEON, 1, true));
			out.add(face(t, side, 0, NEON, NEON, 1 - NEON, true));
			out.add(face(t, side, 1 - NEON, 1, NEON, 1 - NEON, true));
			return out;
		}
		Object t = cyan.get(side);
		if (t != null) out.add(face(t, side, 0, 1, 0, NEON, true));
		return out;
	}

	// ---------------------------------------------------------------- Winter's Christmas trees

	/**
	 * One layer of a Christmas tree, standing where a cactus block is: a square cone of needles
	 * wider than the block at its foot and narrow at its top, which rises into the layer above so a
	 * stack of them reads as one tree, with snow along the bottom edge of each layer. The lights and
	 * the star are drawn by Winter itself.
	 */
	private static List<Object> christmasTree(Map<Direction, Object> needles, Map<Direction, Object> snow) {
		List<Object> out = new ArrayList<>();
		Object green = needles.get(Direction.UP), white = snow.get(Direction.UP);
		if (green == null) return out;
		float bottom = 0.78f, top = 0.22f, height = 1.3f, snowLine = 0.2f;
		for (Direction side : Direction.Plane.HORIZONTAL) {
			Object g = needles.getOrDefault(side, green), w = snow.getOrDefault(side, white);
			out.add(slope(g, side, bottom, top, 0, height, 0));
			// Snow resting on the layer's lower edge, standing a hair proud of the needles
			if (w != null) out.add(slope(w, side, bottom, bottom + (top - bottom) * snowLine / height, 0, snowLine, 0.01f));
		}
		// The underside, so it isn't hollow from below
		Vector3f[] under = {new Vector3f(0.5f - bottom, 0, 0.5f + bottom), new Vector3f(0.5f - bottom, 0, 0.5f - bottom),
			new Vector3f(0.5f + bottom, 0, 0.5f - bottom), new Vector3f(0.5f + bottom, 0, 0.5f + bottom)};
		out.add(quadAt(needles.getOrDefault(Direction.DOWN, green), Direction.DOWN, under, new float[][] {{0, 0}, {0, 1}, {1, 1}, {1, 0}}, false));
		return out;
	}

	/** One sloping side of a layer: {@code foot} wide (from the middle) at {@code y0}, {@code tip} wide at {@code y1}. */
	private static Object slope(Object template, Direction side, float foot, float tip, float y0, float y1, float lift) {
		float nx = side.getStepX(), nz = side.getStepZ();
		// Rightwards along the side as you face it from outside, matching vanilla's corner order
		float rx = side == Direction.SOUTH ? 1 : side == Direction.NORTH ? -1 : 0;
		float rz = side == Direction.WEST ? 1 : side == Direction.EAST ? -1 : 0;
		float f = foot + lift, t = tip + lift;
		Vector3f[] corners = {
			new Vector3f(0.5f + nx * t - rx * t, y1, 0.5f + nz * t - rz * t),
			new Vector3f(0.5f + nx * f - rx * f, y0, 0.5f + nz * f - rz * f),
			new Vector3f(0.5f + nx * f + rx * f, y0, 0.5f + nz * f + rz * f),
			new Vector3f(0.5f + nx * t + rx * t, y1, 0.5f + nz * t + rz * t)};
		float inset = (1 - tip / foot) / 2;
		return quadAt(template, side, corners, new float[][] {{inset, 0}, {0, 1}, {1, 1}, {1 - inset, 0}}, false);
	}

	/** A quad with these corners, textured with the template's texture at these spots (0 to 1 across it). */
	private static Object quadAt(Object template, Direction side, Vector3f[] corners, float[][] st, boolean glow) {
		TextureAtlasSprite sprite = sprite(template);
		long[] uvs = new long[4];
		for (int i = 0; i < 4; i++) uvs[i] = UVPair.pack(sprite.getU(st[i][0]), sprite.getV(st[i][1]));
		return quad(template, side, corners, uvs, glow);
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

	// An Astral block's model: in the world, each face shows the piece of the nebula picture for where the block is.
	private record Connected(Edited inner, TextureAtlasSprite sprite, int variant) implements net.minecraft.client.renderer.block.dispatch.BlockStateModel {
		@Override
		public void collectParts(RandomSource random, List<net.minecraft.client.renderer.block.dispatch.BlockStateModelPart> out) {
			inner.collectParts(random, out);
		}

		@Override
		public net.minecraft.client.resources.model.sprite.Material.Baked particleMaterial() {
			return inner.particleMaterial();
		}

		@Override
		public int materialFlags() {
			return inner.materialFlags();
		}

		@Override
		public void emitQuads(net.fabricmc.fabric.api.client.renderer.v1.mesh.QuadEmitter emitter, net.minecraft.client.renderer.block.BlockAndTintGetter view, net.minecraft.core.BlockPos pos, BlockState state, RandomSource random, java.util.function.Predicate<Direction> cull) {
			int x = pos.getX(), y = pos.getY(), z = pos.getZ();
			int color = astralColors[variant];
			emitter.pushTransform(quad -> connect(quad, x, y, z, sprite, color));
			try {
				inner.emitQuads(emitter, view, pos, state, random, cull);
			} finally {
				emitter.popTransform();
			}
		}
	}

	// One face of the Astral block at x, y, z given its piece of the nebula picture.
	private static boolean connect(net.fabricmc.fabric.api.client.renderer.v1.mesh.MutableQuadView quad, int x, int y, int z, TextureAtlasSprite sprite, int color) {
		// The world looked at along its diagonal: a spot's place in the picture is (x - z, z - y). That
		// is one sum over the whole world, so two faces meeting at an edge agree all along it.
		int bu = Math.floorMod(x - z, ASTRAL_SPAN), bv = Math.floorMod(z - y, ASTRAL_SPAN);
		float minU = Float.MAX_VALUE, minV = Float.MAX_VALUE;
		for (int i = 0; i < 4; i++) {
			minU = Math.min(minU, bu + quad.x(i) - quad.z(i));
			minV = Math.min(minV, bv + quad.z(i) - quad.y(i));
		}
		// The face moved a whole picture's worth so it starts on the sheet; the picture repeats, so it looks the same.
		float su = (float) Math.floor(minU / ASTRAL_SPAN) * ASTRAL_SPAN, sv = (float) Math.floor(minV / ASTRAL_SPAN) * ASTRAL_SPAN;
		for (int i = 0; i < 4; i++) {
			float u = (bu + quad.x(i) - quad.z(i) - su) / ASTRAL_SHEET, v = (bv + quad.z(i) - quad.y(i) - sv) / ASTRAL_SHEET;
			quad.uv(i, sprite.getU(Math.max(0, Math.min(1, u))), sprite.getV(Math.max(0, Math.min(1, v))));
			// The sheets are grey: this kind of nebula's colour, from the theme
			quad.color(i, color);
		}
		// Every side lit like the top, so no face is darker than the one beside it
		unshaded(quad);
		return true;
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

	private static Object quad(Object template, Direction side, Vector3f[] p, long[] uv, boolean glow) {
		var t = (net.minecraft.client.resources.model.geometry.BakedQuad) template;
		var m = t.materialInfo();
		return new net.minecraft.client.resources.model.geometry.BakedQuad(p[0], p[1], p[2], p[3], uv[0], uv[1], uv[2], uv[3], side, glow ? info(m, m.tintIndex(), 15) : m);
	}

	private static Object astral(Object object, TextureAtlasSprite to) {
		var q = (net.minecraft.client.resources.model.geometry.BakedQuad) object;
		var m = q.materialInfo();
		var from = m.sprite();
		return new net.minecraft.client.resources.model.geometry.BakedQuad(q.position0(), q.position1(), q.position2(), q.position3(),
			remap(q.packedUV0(), from, to), remap(q.packedUV1(), from, to), remap(q.packedUV2(), from, to), remap(q.packedUV3(), from, to),
			q.direction(), astralInfo(m, to, Math.max(m.lightEmission(), ASTRAL_GLOW)));
	}

	private static Object untinted(Object object) {
		var quad = (net.minecraft.client.resources.model.geometry.BakedQuad) object;
		var m = quad.materialInfo();
		if (m.tintIndex() < 0) return quad;
		return new net.minecraft.client.resources.model.geometry.BakedQuad(quad.position0(), quad.position1(), quad.position2(), quad.position3(),
			quad.packedUV0(), quad.packedUV1(), quad.packedUV2(), quad.packedUV3(), quad.direction(), info(m, -1, m.lightEmission()));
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

	/** An Astral block's model: in the world, each face shows the piece of the nebula picture for where the block is. */
	private record Connected(Edited inner, TextureAtlasSprite sprite, int variant) implements net.minecraft.client.renderer.block.model.BlockStateModel {
		@Override
		public void collectParts(RandomSource random, List<net.minecraft.client.renderer.block.model.BlockModelPart> out) {
			inner.collectParts(random, out);
		}

		@Override
		public TextureAtlasSprite particleIcon() {
			return inner.particleIcon();
		}

		@Override
		public void emitQuads(net.fabricmc.fabric.api.renderer.v1.mesh.QuadEmitter emitter, net.minecraft.world.level.BlockAndTintGetter view, net.minecraft.core.BlockPos pos, BlockState state, RandomSource random, java.util.function.Predicate<Direction> cull) {
			int x = pos.getX(), y = pos.getY(), z = pos.getZ();
			int color = astralColors[variant];
			emitter.pushTransform(quad -> connect(quad, x, y, z, sprite, color));
			try {
				inner.emitQuads(emitter, view, pos, state, random, cull);
			} finally {
				emitter.popTransform();
			}
		}
	}

	/** One face of the Astral block at x, y, z given its piece of the nebula picture. */
	private static boolean connect(net.fabricmc.fabric.api.renderer.v1.mesh.MutableQuadView quad, int x, int y, int z, TextureAtlasSprite sprite, int color) {
		// The world looked at along its diagonal: a spot's place in the picture is (x - z, z - y). That
		// is one sum over the whole world, so two faces meeting at an edge agree all along it.
		int bu = Math.floorMod(x - z, ASTRAL_SPAN), bv = Math.floorMod(z - y, ASTRAL_SPAN);
		float minU = Float.MAX_VALUE, minV = Float.MAX_VALUE;
		for (int i = 0; i < 4; i++) {
			minU = Math.min(minU, bu + quad.x(i) - quad.z(i));
			minV = Math.min(minV, bv + quad.z(i) - quad.y(i));
		}
		// The face moved a whole picture's worth so it starts on the sheet; the picture repeats, so it looks the same.
		float su = (float) Math.floor(minU / ASTRAL_SPAN) * ASTRAL_SPAN, sv = (float) Math.floor(minV / ASTRAL_SPAN) * ASTRAL_SPAN;
		for (int i = 0; i < 4; i++) {
			float u = (bu + quad.x(i) - quad.z(i) - su) / ASTRAL_SHEET, v = (bv + quad.z(i) - quad.y(i) - sv) / ASTRAL_SHEET;
			quad.uv(i, sprite.getU(Math.max(0, Math.min(1, u))), sprite.getV(Math.max(0, Math.min(1, v))));
			// The sheets are grey: this kind of nebula's colour, from the theme
			quad.color(i, color);
		}
		// Every side lit like the top, so no face is darker than the one beside it
		quad.diffuseShade(false);
		return true;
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

	private static Object quad(Object template, Direction side, Vector3f[] p, long[] uv, boolean glow) {
		var t = (net.minecraft.client.renderer.block.model.BakedQuad) template;
		return new net.minecraft.client.renderer.block.model.BakedQuad(p[0], p[1], p[2], p[3], uv[0], uv[1], uv[2], uv[3], -1, side, t.sprite(), t.shade(), glow ? 15 : t.lightEmission());
	}

	private static Object astral(Object object, TextureAtlasSprite to) {
		var q = (net.minecraft.client.renderer.block.model.BakedQuad) object;
		var from = q.sprite();
		return new net.minecraft.client.renderer.block.model.BakedQuad(q.position0(), q.position1(), q.position2(), q.position3(),
			remap(q.packedUV0(), from, to), remap(q.packedUV1(), from, to), remap(q.packedUV2(), from, to), remap(q.packedUV3(), from, to),
			-1, q.direction(), to, q.shade(), Math.max(q.lightEmission(), ASTRAL_GLOW));
	}

	private static Object untinted(Object object) {
		var quad = (net.minecraft.client.renderer.block.model.BakedQuad) object;
		if (quad.tintIndex() < 0) return quad;
		return new net.minecraft.client.renderer.block.model.BakedQuad(quad.position0(), quad.position1(), quad.position2(), quad.position3(),
			quad.packedUV0(), quad.packedUV1(), quad.packedUV2(), quad.packedUV3(), -1, quad.direction(), quad.sprite(), quad.shade(), quad.lightEmission());
	}
	//?}

	//? if >=26.3 {
	/*private static net.minecraft.client.resources.model.geometry.BakedQuad.MaterialInfo info(net.minecraft.client.resources.model.geometry.BakedQuad.MaterialInfo m, int tint, int emission) {
		return new net.minecraft.client.resources.model.geometry.BakedQuad.MaterialInfo(m.sprite(), m.layer(), m.itemRenderType(), m.itemGlintRenderType(), m.itemGlintSpecialRenderType(), tint, m.shadeDirectionOverride(), emission);
	}

	private static net.minecraft.client.resources.model.geometry.BakedQuad.MaterialInfo astralInfo(net.minecraft.client.resources.model.geometry.BakedQuad.MaterialInfo m, TextureAtlasSprite sprite, int emission) {
		return new net.minecraft.client.resources.model.geometry.BakedQuad.MaterialInfo(sprite, m.layer(), m.itemRenderType(), m.itemGlintRenderType(), m.itemGlintSpecialRenderType(), -1, m.shadeDirectionOverride(), emission);
	}

	private static void unshaded(net.fabricmc.fabric.api.client.renderer.v1.mesh.MutableQuadView quad) {
		quad.shadeDirectionOverride(Direction.UP);
	}
	*///?} else if >=26.1 {
	/*private static void unshaded(net.fabricmc.fabric.api.client.renderer.v1.mesh.MutableQuadView quad) {
		quad.diffuseShade(false);
	}

	private static net.minecraft.client.resources.model.geometry.BakedQuad.MaterialInfo info(net.minecraft.client.resources.model.geometry.BakedQuad.MaterialInfo m, int tint, int emission) {
		return new net.minecraft.client.resources.model.geometry.BakedQuad.MaterialInfo(m.sprite(), m.layer(), m.itemRenderType(), tint, m.shade(), emission);
	}

	private static net.minecraft.client.resources.model.geometry.BakedQuad.MaterialInfo astralInfo(net.minecraft.client.resources.model.geometry.BakedQuad.MaterialInfo m, TextureAtlasSprite sprite, int emission) {
		return new net.minecraft.client.resources.model.geometry.BakedQuad.MaterialInfo(sprite, m.layer(), m.itemRenderType(), -1, m.shade(), emission);
	}
	*///?}
}
