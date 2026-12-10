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

import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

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

	/** The void render types, by look (each look's settings ride in its texture transform) and texture. */
	private static final Map<TextureTransform, Map<Identifier, RenderType>> TYPES = new ConcurrentHashMap<>();
	/** Each render type's texture, or empty for ones that aren't textured entity models. */
	private static final Map<RenderType, Optional<Identifier>> TEXTURES = new ConcurrentHashMap<>();

	/** The void version of {@code texture}'s render type, in the look whose settings {@code look} carries. */
	public static RenderType type(Identifier texture, TextureTransform look) {
		return TYPES.computeIfAbsent(look, l -> new ConcurrentHashMap<>()).computeIfAbsent(texture, t -> RenderType.create("femboyware_void", RenderSetup.builder(PIPELINE)
			.withTexture("Sampler0", t)
			.useLightmap()
			.useOverlay()
			.setTextureTransform(look)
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
