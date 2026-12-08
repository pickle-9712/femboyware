package dev.femboyware.util;

import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import dev.femboyware.mixin.RenderSetupAccessor;
import dev.femboyware.mixin.RenderTypeAccessor;
import dev.femboyware.mixin.TextureBindingAccessor;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.renderer.rendertype.RenderSetup;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.client.renderer.rendertype.TextureTransform;
import net.minecraft.resources.Identifier;
import org.joml.Matrix4f;

import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Supplier;

/**
 * The Void theme's render types: an entity's own model and UVs, drawn with a shader that throws its
 * texture away and shows a moving void instead. The texture is still bound, only so its see-through
 * pixels stay holes (a player's hat layer, a chicken's wings). The look's colours and settings ride
 * in the texture matrix, which entity shaders otherwise leave alone.
 */
public final class VoidRender {
	private VoidRender() {
	}

	// 26.3 links shader stages by location and uses #include, so it has its own copy of the shader
	//? if >=26.3 {
	/*private static final String SHADER = "core/void_entity_sso";
	*///?} else {
	private static final String SHADER = "core/void_entity";
	//?}

	public static final RenderPipeline PIPELINE = RenderPipelines.register(
		//? if >=26.1 {
		/*RenderPipeline.builder(RenderPipelines.ENTITY_SNIPPET)
			.withLocation(Identifier.fromNamespaceAndPath("femboyware", "pipeline/void_entity"))
			.withFragmentShader(Identifier.fromNamespaceAndPath("femboyware", SHADER))
			.withBindGroupLayout(net.minecraft.client.renderer.BindGroupLayouts.SAMPLER1)
			.withCull(false)
			.withColorTargetState(com.mojang.blaze3d.pipeline.ColorTargetState.DEFAULT)
			.build()
		*///?} else {
		RenderPipeline.builder(RenderPipelines.ENTITY_SNIPPET, RenderPipelines.GLOBALS_SNIPPET)
			.withLocation(Identifier.fromNamespaceAndPath("femboyware", "pipeline/void_entity"))
			.withFragmentShader(Identifier.fromNamespaceAndPath("femboyware", SHADER))
			.withSampler("Sampler1")
			.withCull(false)
			.build()
		//?}
	);

	/** Where the shader's settings come from; set by the Void module. */
	private static Supplier<Matrix4f> params = Matrix4f::new;
	private static final TextureTransform PARAMS = new TextureTransform("femboyware_void", () -> params.get());

	private static final Map<Identifier, RenderType> TYPES = new ConcurrentHashMap<>();
	/** Each render type's texture, or empty for ones that aren't textured entity models. */
	private static final Map<RenderType, Optional<Identifier>> TEXTURES = new ConcurrentHashMap<>();

	public static void setParams(Supplier<Matrix4f> supplier) {
		params = supplier;
	}

	/** The void version of {@code texture}'s render type. */
	public static RenderType type(Identifier texture) {
		return TYPES.computeIfAbsent(texture, t -> RenderType.create("femboyware_void", RenderSetup.builder(PIPELINE)
			.withTexture("Sampler0", t)
			.useLightmap()
			.useOverlay()
			.setTextureTransform(PARAMS)
			.setOutline(RenderSetup.OutlineProperty.AFFECTS_OUTLINE)
			.createRenderSetup()));
	}

	/** The texture an entity-model render type draws with, or null if it isn't one (or is already void). */
	public static Identifier textureOf(RenderType type) {
		return TEXTURES.computeIfAbsent(type, VoidRender::findTexture).orElse(null);
	}

	private static Optional<Identifier> findTexture(RenderType type) {
		try {
			if (type.isOutline() || type.pipeline() == PIPELINE) return Optional.empty();
			//? if >=26.1 {
			/*if (type.format() != DefaultVertexFormat.ENTITY) return Optional.empty();
			*///?} else {
			if (type.format() != DefaultVertexFormat.NEW_ENTITY) return Optional.empty();
			//?}
			RenderSetup setup = ((RenderTypeAccessor) type).femboyware$getState();
			Object binding = ((RenderSetupAccessor) (Object) setup).femboyware$getTextures().get("Sampler0");
			if (binding == null) return Optional.empty();
			return Optional.ofNullable(((TextureBindingAccessor) binding).femboyware$getLocation());
		} catch (RuntimeException e) {
			return Optional.empty();
		}
	}
}
