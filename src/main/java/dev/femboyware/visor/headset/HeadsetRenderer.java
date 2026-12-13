package dev.femboyware.visor.headset;

import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexFormat;
import dev.femboyware.visor.VisorClient;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.rendertype.RenderSetup;
import net.minecraft.client.renderer.rendertype.RenderType;

/** Submits the smooth headset mesh with its glossy material shader. */
public final class HeadsetRenderer {
	//? if >=26.3 {
	/*public static final RenderPipeline PIPELINE = RenderPipelines.register(dev.femboyware.util.Pipelines.depth(RenderPipeline.builder()
		.withLocation(VisorClient.id("pipeline/headset"))
		.withVertexShader(VisorClient.id("core/headset_sso"))
		.withFragmentShader(VisorClient.id("core/headset_sso"))
		.withBindGroupLayout(net.minecraft.client.renderer.BindGroupLayouts.DYNAMIC_TRANSFORMS)
		.withBindGroupLayout(net.minecraft.client.renderer.BindGroupLayouts.PROJECTION)
		.withBindGroupLayout(net.minecraft.client.renderer.BindGroupLayouts.FOG)
		.withBindGroupLayout(net.minecraft.client.renderer.BindGroupLayouts.LIGHTING)
		.withBindGroupLayout(net.minecraft.client.renderer.BindGroupLayouts.SAMPLER2)
		.withVertexBinding(0, DefaultVertexFormat.ENTITY)
		.withPrimitiveTopology(com.mojang.renderpearl.api.pipeline.PrimitiveTopology.QUADS)
		.withColorTargetState(com.mojang.renderpearl.api.pipeline.ColorTargetState.DEFAULT)
		.withCull(false), true, true)
		.build());

	public static final RenderType RENDER_TYPE = RenderType.create(
		"visor_headset", RenderSetup.builder(PIPELINE).useLightmap().createRenderSetup()
	);
	*///?} else {
	public static final RenderPipeline PIPELINE = RenderPipeline.builder(RenderPipelines.MATRICES_FOG_LIGHT_DIR_SNIPPET)
		.withLocation(VisorClient.id("pipeline/headset"))
		.withVertexShader(VisorClient.id("core/headset"))
		.withFragmentShader(VisorClient.id("core/headset"))
		.withSampler("Sampler2")
		.withVertexFormat(DefaultVertexFormat.NEW_ENTITY, VertexFormat.Mode.QUADS)
		.withCull(false)
		.build();

	public static final RenderType RENDER_TYPE = RenderType.create(
		"visor_headset", RenderSetup.builder(PIPELINE).useLightmap().bufferSize(262144).createRenderSetup()
	);
	//?}

	private HeadsetRenderer() {
	}

	/**
	 * @param worn true for the version with the full strap around the head
	 */
	public static void submit(PoseStack poseStack, SubmitNodeCollector collector, int light, boolean worn) {
		HeadsetMesh mesh = worn ? HeadsetMesh.worn() : HeadsetMesh.held();
		collector.submitCustomGeometry(poseStack, RENDER_TYPE, (pose, consumer) -> mesh.emit(pose, consumer, light));
	}
}
