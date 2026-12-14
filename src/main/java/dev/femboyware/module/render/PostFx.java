package dev.femboyware.module.render;

import com.mojang.blaze3d.buffers.GpuBuffer;
import com.mojang.blaze3d.framegraph.FrameGraphBuilder;
import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.pipeline.TextureTarget;
import com.mojang.blaze3d.resource.ResourceHandle;
import com.mojang.blaze3d.systems.RenderSystem;
import dev.femboyware.mixin.GameRendererAccessor;
import dev.femboyware.mixin.PostEffectPassAccessor;
import dev.femboyware.mixin.PostEffectProcessorAccessor;
import dev.femboyware.util.Mc;
import java.nio.ByteBuffer;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.PostChain;
import net.minecraft.client.renderer.PostPass;
import net.minecraft.resources.Identifier;

/** Runs our own post effects over the main framebuffer, with extra framebuffers of our own as inputs. */
final class PostFx {
	private PostFx() {
	}

	/** A framebuffer of our own the size of the screen (made or resized as needed). */
	static RenderTarget screenTarget(RenderTarget target, String name) {
		RenderTarget main = Mc.mainRenderTarget();
		int w = main.width, h = main.height;
		if (target == null) {
			//? if >=26.3 {
			/*target = new TextureTarget(name, w, h, com.mojang.renderpearl.api.GpuFormat.RGBA8_UNORM, com.mojang.renderpearl.api.GpuFormat.D32_FLOAT);
			*///?} else if >=26.1 {
			/*target = new TextureTarget(name, w, h, true, com.mojang.blaze3d.GpuFormat.RGBA8_UNORM);
			*///?} else {
			target = new TextureTarget(name, w, h, true);
			//?}
		} else if (target.width != w || target.height != h) target.resize(w, h);
		return target;
	}

	/** Writes {@code data} into the first pass's uniform block {@code block}. */
	static void uniforms(PostChain effect, String block, ByteBuffer data) {
		PostPass pass = ((PostEffectProcessorAccessor) effect).femboyware$getPasses().get(0);
		GpuBuffer config = ((PostEffectPassAccessor) pass).femboyware$getUniformBuffers().get(block);
		if (config != null) RenderSystem.getDevice().createCommandEncoder().writeToBuffer(config.slice(), data);
	}

	static PostChain chain(Identifier id, Set<Identifier> externals) {
		return Minecraft.getInstance().getShaderManager().getPostChain(id, externals);
	}

	/** Runs {@code effect} over the main framebuffer; {@code extra} are other framebuffers it reads or writes. */
	static void run(PostChain effect, Map<Identifier, RenderTarget> extra) {
		runOn(effect, Mc.mainRenderTarget(), extra);
	}

	/** Runs {@code effect} with {@code main} standing in for the main framebuffer. */
	static void runOn(PostChain effect, RenderTarget main, Map<Identifier, RenderTarget> extra) {
		FrameGraphBuilder graph = new FrameGraphBuilder();
		Map<Identifier, ResourceHandle<RenderTarget>> handles = new HashMap<>();
		handles.put(PostChain.MAIN_TARGET_ID, graph.importExternal("main", main));
		extra.forEach((id, target) -> handles.put(id, graph.importExternal(id.getPath(), target)));
		PostChain.TargetBundle targets = new PostChain.TargetBundle() {
			@Override
			public void replace(Identifier id, ResourceHandle<RenderTarget> handle) {
				handles.put(id, handle);
			}

			@Override
			public ResourceHandle<RenderTarget> get(Identifier id) {
				return handles.get(id);
			}
		};
		effect.addToFrame(graph, main.width, main.height, targets);
		graph.execute(((GameRendererAccessor) Minecraft.getInstance().gameRenderer).femboyware$getPool());
	}
}
