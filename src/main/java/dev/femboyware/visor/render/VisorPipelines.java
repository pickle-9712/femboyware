package dev.femboyware.visor.render;

import com.mojang.blaze3d.pipeline.BlendFunction;
import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.VertexFormat;
import dev.femboyware.util.Pipelines;
import dev.femboyware.visor.VisorClient;
import net.minecraft.client.renderer.RenderPipelines;
//? if >=26.1 {
/*import com.mojang.blaze3d.GpuFormat;
import com.mojang.blaze3d.PrimitiveTopology;
import com.mojang.blaze3d.pipeline.BindGroupLayout;
import com.mojang.blaze3d.shaders.UniformType;
import net.minecraft.client.renderer.BindGroupLayouts;
*///?} else {
import com.mojang.blaze3d.shaders.UniformType;
import com.mojang.blaze3d.vertex.VertexFormatElement;
//?}

/**
 * Render pipelines and the vertex format used by the Visor renderer.
 *
 * <p>The UI is drawn by a single "uber" shader: every quad carries its own shape description
 * (rounded rectangle, border, soft shadow, SDF glyph, image or procedural gradient), so a whole
 * panel - backgrounds, text, icons and pictures - goes to the GPU in a handful of draw calls while
 * keeping exact painter's order.</p>
 */
public final class VisorPipelines {
	// 26.3 links shader stages by location and uses #include, so it has its own copies of the shaders
	//? if >=26.3 {
	/*static final String SHADER_SUFFIX = "_sso";
	*///?} else {
	static final String SHADER_SUFFIX = "";
	//?}

	//? if >=26.1 {
	/*public static final VertexFormat UI_FORMAT = VertexFormat.builder(0)
		.addAttribute("Position", GpuFormat.RGB32_FLOAT)
		.addAttribute("Color", GpuFormat.RGBA8_UNORM)
		.addAttribute("UV0", GpuFormat.RG32_FLOAT)
		.addAttribute("Local", GpuFormat.RG32_FLOAT)
		.addAttribute("Shape", GpuFormat.RGBA32_FLOAT)
		.addAttribute("Extra", GpuFormat.RGBA32_FLOAT)
		.build();
	*///?} else {
	// Local pixel position relative to the shape centre (vec2).
	public static final VertexFormatElement LOCAL = registerElement(3, 2);
	// halfWidth, halfHeight, cornerRadius, stroke width / blur radius (vec4).
	public static final VertexFormatElement SHAPE = registerElement(4, 4);
	// mode, param1, param2, param3 (vec4).
	public static final VertexFormatElement EXTRA = registerElement(5, 4);

	public static final VertexFormat UI_FORMAT = VertexFormat.builder()
		.add("Position", VertexFormatElement.POSITION)
		.add("Color", VertexFormatElement.COLOR)
		.add("UV0", VertexFormatElement.UV0)
		.add("Local", LOCAL)
		.add("Shape", SHAPE)
		.add("Extra", EXTRA)
		.build();
	//?}

	/** Panels, text and icons, in world space (curved surfaces) or screen space. */
	public static final RenderPipeline UI = ui("ui", false);
	/** Same as {@link #UI} but hidden behind closer world geometry; used in third person. */
	public static final RenderPipeline UI_DEPTH = ui("ui_depth", true);
	/** Hand-tracking style "ghost hands", evaluated per pixel from a list of capsules. */
	public static final RenderPipeline HANDS = screen("hands", "hands", "HandData", null);
	/** Full screen headset effects: lens vignette, blackout and the lens mask while putting it on. */
	public static final RenderPipeline FX = screen("fx", "fx", "FxData", null);
	/** A VR video all around the player (see vr.fsh), drawn over the whole screen instead of the world. */
	public static final RenderPipeline VR = screen("vr", "vr", "VrData", "Sampler0");

	private VisorPipelines() {
	}

	private static RenderPipeline ui(String name, boolean depthTest) {
		//? if >=26.1 {
		/*RenderPipeline.Builder builder = RenderPipeline.builder()
			.withLocation(VisorClient.id("pipeline/" + name))
			.withVertexShader(VisorClient.id("core/ui" + SHADER_SUFFIX))
			.withFragmentShader(VisorClient.id("core/ui" + SHADER_SUFFIX))
			.withBindGroupLayout(BindGroupLayouts.DYNAMIC_TRANSFORMS)
			.withBindGroupLayout(BindGroupLayouts.PROJECTION)
			.withBindGroupLayout(layout(new String[]{"Sampler0", "Sampler1"}, "VisorUi"))
			.withCull(false)
			.withVertexBinding(0, UI_FORMAT)
			.withPrimitiveTopology(PrimitiveTopology.QUADS);
		Pipelines.blend(builder, BlendFunction.TRANSLUCENT);
		if (depthTest) {
			Pipelines.depth(builder, true, false);
		}
		return RenderPipelines.register(builder.build());
		*///?} else {
		RenderPipeline.Builder builder = RenderPipeline.builder(RenderPipelines.MATRICES_PROJECTION_SNIPPET)
			.withLocation(VisorClient.id("pipeline/" + name))
			.withVertexShader(VisorClient.id("core/ui"))
			.withFragmentShader(VisorClient.id("core/ui"))
			.withSampler("Sampler0")
			.withSampler("Sampler1")
			.withUniform("VisorUi", UniformType.UNIFORM_BUFFER)
			.withCull(false)
			.withVertexFormat(UI_FORMAT, VertexFormat.Mode.QUADS);
		return Pipelines.depth(Pipelines.blend(builder, BlendFunction.TRANSLUCENT), depthTest, false).build();
		//?}
	}

	/** A pipeline that draws quads already in normalized device coordinates, with one uniform block. */
	private static RenderPipeline screen(String name, String fragment, String uniform, String sampler) {
		//? if >=26.1 {
		/*RenderPipeline.Builder builder = RenderPipeline.builder()
			.withLocation(VisorClient.id("pipeline/" + name))
			.withVertexShader(VisorClient.id("core/screen_quad" + SHADER_SUFFIX))
			.withFragmentShader(VisorClient.id("core/" + fragment + SHADER_SUFFIX))
			.withBindGroupLayout(layout(sampler == null ? new String[0] : new String[]{sampler}, uniform))
			.withCull(false)
			.withVertexBinding(0, DefaultVertexFormat.POSITION)
			.withPrimitiveTopology(PrimitiveTopology.QUADS);
		Pipelines.blend(builder, BlendFunction.TRANSLUCENT);
		return RenderPipelines.register(builder.build());
		*///?} else {
		RenderPipeline.Builder builder = RenderPipeline.builder()
			.withLocation(VisorClient.id("pipeline/" + name))
			.withVertexShader(VisorClient.id("core/screen_quad"))
			.withFragmentShader(VisorClient.id("core/" + fragment))
			.withUniform(uniform, UniformType.UNIFORM_BUFFER)
			.withCull(false)
			.withVertexFormat(DefaultVertexFormat.POSITION, VertexFormat.Mode.QUADS);
		if (sampler != null) {
			builder.withSampler(sampler);
		}
		return Pipelines.depth(Pipelines.blend(builder, BlendFunction.TRANSLUCENT), false, false).build();
		//?}
	}

	//? if >=26.3 {
	/*// Textures and a uniform block of our own
	private static BindGroupLayout layout(String[] samplers, String uniform) {
		BindGroupLayout.Builder builder = BindGroupLayout.builder();
		for (String sampler : samplers) {
			builder.withUniform(sampler, UniformType.COMBINED_IMAGE_SAMPLER);
		}
		return builder.withUniform(uniform, UniformType.UNIFORM_BUFFER).build();
	}
	*///?} else if >=26.1 {
	/*// Textures and a uniform block of our own
	private static BindGroupLayout layout(String[] samplers, String uniform) {
		BindGroupLayout.Builder builder = BindGroupLayout.builder();
		for (String sampler : samplers) {
			builder.withSampler(sampler);
		}
		return builder.withUniform(uniform, UniformType.UNIFORM_BUFFER).build();
	}
	*///?} else {
	// Registers an extra float vertex attribute. Other mods (shader loaders in particular) also add
	// elements, so the id is picked from the free slots instead of being hard coded.
	private static VertexFormatElement registerElement(int uvIndex, int count) {
		for (int id = VertexFormatElement.MAX_COUNT - 1; id > 6; id--) {
			if (VertexFormatElement.byId(id) == null) {
				return VertexFormatElement.register(id, uvIndex, VertexFormatElement.Type.FLOAT, VertexFormatElement.Usage.UV, count);
			}
		}
		throw new IllegalStateException("No free vertex format element id left for Visor");
	}
	//?}

	/** Forces class initialisation (and with it the element registration) at a predictable time. */
	public static void init() {
	}
}
