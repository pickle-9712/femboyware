package dev.femboyware.visor.render;

import com.mojang.blaze3d.buffers.GpuBuffer;
import com.mojang.blaze3d.buffers.GpuBufferSlice;
import com.mojang.blaze3d.buffers.Std140Builder;
import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.systems.CommandEncoder;
import com.mojang.blaze3d.systems.GpuDevice;
import com.mojang.blaze3d.systems.RenderPass;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.textures.GpuSampler;
import com.mojang.blaze3d.textures.GpuTexture;
import com.mojang.blaze3d.textures.GpuTextureView;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.VertexFormat;
import dev.femboyware.visor.VisorClient;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.OptionalDouble;
import java.util.Set;
import org.joml.Matrix4f;
import org.joml.Matrix4fc;
import org.joml.Vector3f;
import org.joml.Vector4f;
import org.jspecify.annotations.Nullable;
import org.lwjgl.system.MemoryUtil;
//? if >=26.1 {
/*import java.util.Optional;
import net.minecraft.client.renderer.Projection;
import net.minecraft.client.renderer.ProjectionMatrixBuffer;
*///?} else {
import net.minecraft.client.renderer.DynamicUniformStorage;
import com.mojang.blaze3d.textures.TextureFormat;
import java.util.OptionalInt;
import net.minecraft.client.renderer.CachedOrthoProjectionMatrixBuffer;
import net.minecraft.client.renderer.PerspectiveProjectionMatrixBuffer;
//?}

/**
 * Shared GPU plumbing: uniform buffers, projection buffers, textures and small draw helpers. Every
 * call that is spelled differently between game versions lives here, so the rest of the renderer
 * is the same on all of them.
 */
public final class VisorGpu {
	private static VisorGpu instance;

	final Uniforms uiUniforms = new Uniforms("Visor UI UBO", 2, 8);
	final Uniforms handUniforms = new Uniforms("Visor hands UBO", GhostHands.UBO_VEC4S, 2);
	final Uniforms fxUniforms = new Uniforms("Visor fx UBO", 4, 2);
	final Uniforms vrUniforms = new Uniforms("Visor VR UBO", 10, 2);
	//? if >=26.1 {
	/*private final ProjectionMatrixBuffer worldProjection = new ProjectionMatrixBuffer("visor world");
	private final ProjectionMatrixBuffer screenProjection = new ProjectionMatrixBuffer("visor screen");
	private final Projection screen = new Projection();
	*///?} else {
	private final PerspectiveProjectionMatrixBuffer worldProjection = new PerspectiveProjectionMatrixBuffer("visor world");
	private final CachedOrthoProjectionMatrixBuffer screenProjection = new CachedOrthoProjectionMatrixBuffer("visor screen", -1000.0F, 1000.0F, true);
	//?}
	private final ByteBuffer quadScratch = MemoryUtil.memAlloc(4 * 3 * 4 * 8).order(ByteOrder.nativeOrder());
	private final Set<RenderPipeline> failedPipelines = new HashSet<>();
	/** Buffers made for this frame's draws, closed once the next frame starts. */
	private final List<GpuBuffer> frameBuffers = new ArrayList<>();

	private VisorGpu() {
	}

	public static VisorGpu get() {
		if (instance == null) {
			instance = new VisorGpu();
		}
		return instance;
	}

	public void endFrame() {
		this.uiUniforms.endFrame();
		this.handUniforms.endFrame();
		this.fxUniforms.endFrame();
		this.vrUniforms.endFrame();
		for (GpuBuffer buffer : this.frameBuffers) {
			buffer.close();
		}
		this.frameBuffers.clear();
	}

	/** False (and logged once) when a pipeline's shaders failed to compile on this driver. */
	public boolean usable(RenderPipeline pipeline) {
		if (this.failedPipelines.contains(pipeline)) {
			return false;
		}
		//? if >=26.3 {
		/*boolean valid = RenderSystem.getCompiledPipelineNullable(pipeline) != null;
		*///?} else {
		boolean valid = RenderSystem.getDevice().precompilePipeline(pipeline).isValid();
		//?}
		if (!valid) {
			this.failedPipelines.add(pipeline);
			VisorClient.LOGGER.error("Visor pipeline {} failed to compile; that layer will not be drawn", pipeline.getLocation());
			return false;
		}
		return true;
	}

	public void resetPipelineState() {
		this.failedPipelines.clear();
	}

	GpuBufferSlice transforms(Matrix4fc modelView) {
		return RenderSystem.getDynamicUniforms().writeTransform(new Matrix4f(modelView), new Vector4f(1.0F, 1.0F, 1.0F, 1.0F), new Vector3f(), new Matrix4f());
	}

	/** The projection uniform for surfaces in the world. */
	GpuBufferSlice worldProjection(Matrix4f projection) {
		return this.worldProjection.getBuffer(projection);
	}

	/** The projection uniform for surfaces in screen pixels, (0, 0) top left. */
	GpuBufferSlice screenProjection(int width, int height) {
		//? if >=26.1 {
		/*this.screen.setupOrtho(-1000.0F, 1000.0F, width, height, true);
		return this.screenProjection.getBuffer(this.screen);
		*///?} else {
		return this.screenProjection.getBuffer(width, height);
		//?}
	}

	/** Uploads vertex data for draws of this frame. */
	GpuBuffer vertices(VertexFormat format, ByteBuffer data) {
		//? if >=26.1 {
		/*GpuBuffer buffer = RenderSystem.getDevice().createBuffer(() -> "Visor vertices", GpuBuffer.USAGE_VERTEX, data);
		this.frameBuffers.add(buffer);
		return buffer;
		*///?} else {
		return format.uploadImmediateVertexBuffer(data);
		//?}
	}

	/** Index buffer that turns every four vertices into a quad. */
	static RenderSystem.AutoStorageIndexBuffer quadIndices() {
		//? if >=26.3 {
		/*return RenderSystem.getSequentialBuffer(com.mojang.renderpearl.api.pipeline.PrimitiveTopology.QUADS);
		*///?} else if >=26.1 {
		/*return RenderSystem.getSequentialBuffer(com.mojang.blaze3d.PrimitiveTopology.QUADS);
		*///?} else {
		return RenderSystem.getSequentialBuffer(VertexFormat.Mode.QUADS);
		//?}
	}

	/** A render pass onto {@code target} (depth tested against {@code depth} when given) with {@code pipeline} set. */
	static RenderPass openPass(String label, RenderPipeline pipeline, GpuTextureView target, @Nullable GpuTextureView depth) {
		CommandEncoder encoder = RenderSystem.getDevice().createCommandEncoder();
		//? if >=26.1 {
		/*RenderPass pass = depth != null
			? encoder.createRenderPass(() -> label, target, Optional.empty(), depth, OptionalDouble.empty())
			: encoder.createRenderPass(() -> label, target, Optional.empty());
		*///?} else {
		RenderPass pass = encoder.createRenderPass(() -> label, target, OptionalInt.empty(), depth, OptionalDouble.empty());
		//?}
		//? if >=26.3 {
		/*pass.setPipeline(RenderSystem.getCompiledPipeline(pipeline));
		*///?} else {
		pass.setPipeline(pipeline);
		//?}
		return pass;
	}

	static void bindTexture(RenderPass pass, String name, GpuTextureView texture, GpuSampler sampler) {
		//? if >=26.3 {
		/*pass.setUniform(name, texture, sampler);
		*///?} else {
		pass.bindTexture(name, texture, sampler);
		//?}
	}

	static void setVertices(RenderPass pass, GpuBuffer vertices) {
		//? if >=26.1 {
		/*pass.setVertexBuffer(0, vertices.slice());
		*///?} else {
		pass.setVertexBuffer(0, vertices);
		//?}
	}

	/** Draws {@code indexCount} indices from {@code firstIndex} of the bound quad index buffer. */
	static void drawIndexed(RenderPass pass, int firstIndex, int indexCount) {
		//? if >=26.3 {
		/*pass.drawIndexed(indexCount, 1, firstIndex, 0, 0);
		*///?} else {
		pass.drawIndexed(0, firstIndex, indexCount, 1);
		//?}
	}

	/** An RGBA texture that can be written to and sampled. */
	static GpuTexture createTexture(String label, int width, int height, int mipLevels) {
		GpuDevice device = RenderSystem.getDevice();
		int usage = GpuTexture.USAGE_COPY_DST | GpuTexture.USAGE_TEXTURE_BINDING;
		//? if >=26.1 {
		/*return device.createTexture(() -> label, usage, com.mojang.blaze3d.GpuFormat.RGBA8_UNORM, width, height, 1, mipLevels);
		*///?} else {
		return device.createTexture(() -> label, usage, TextureFormat.RGBA8, width, height, 1, mipLevels);
		//?}
	}

	/** Writes a whole image into mip level {@code level} of {@code texture}. */
	static void writeImage(GpuTexture texture, NativeImage image, int level) {
		CommandEncoder encoder = RenderSystem.getDevice().createCommandEncoder();
		//? if >=26.1 {
		/*encoder.writeToTexture(texture, image, level, 0, 0, 0);
		*///?} else {
		if (level == 0) {
			encoder.writeToTexture(texture, image);
		} else {
			encoder.writeToTexture(texture, image, level, 0, 0, 0, image.getWidth(), image.getHeight(), 0, 0);
		}
		//?}
	}

	/** Writes tightly packed RGBA pixels over the top left {@code width} x {@code height} of {@code texture}. */
	static void writePixels(GpuTexture texture, ByteBuffer pixels, int width, int height) {
		CommandEncoder encoder = RenderSystem.getDevice().createCommandEncoder();
		//? if >=26.1 {
		/*encoder.writeToTexture(texture, pixels, 0, 0, 0, 0, width, height);
		*///?} else {
		encoder.writeToTexture(texture, pixels, NativeImage.Format.RGBA, 0, 0, 0, 0, width, height);
		//?}
	}

	/** The strongest anisotropic filtering the graphics card offers. */
	public static int maxAnisotropy() {
		GpuDevice device = RenderSystem.getDevice();
		//? if >=26.1 {
		/*return device.getDeviceInfo().limits().maxAnisotropy();
		*///?} else {
		return device.getMaxSupportedAnisotropy();
		//?}
	}

	/**
	 * Draws axis aligned quads given in normalized device coordinates (x0, y0, x1, y1 each) with a
	 * screen-space pipeline and one uniform block.
	 */
	void drawScreenQuads(RenderPipeline pipeline, GpuTextureView target, String uniformName, GpuBufferSlice uniform, float[] rects) {
		this.drawScreenQuads(pipeline, target, uniformName, uniform, rects, null, null, null);
	}

	/** Like {@link #drawScreenQuads(RenderPipeline, GpuTextureView, String, GpuBufferSlice, float[])}, with one texture bound. */
	void drawScreenQuads(
		RenderPipeline pipeline, GpuTextureView target, String uniformName, GpuBufferSlice uniform, float[] rects,
		@Nullable String samplerName, @Nullable GpuTextureView texture, @Nullable GpuSampler sampler
	) {
		int quads = rects.length / 4;
		if (quads == 0) {
			return;
		}
		ByteBuffer data = this.quadScratch.clear();
		for (int q = 0; q < quads; q++) {
			float x0 = rects[q * 4];
			float y0 = rects[q * 4 + 1];
			float x1 = rects[q * 4 + 2];
			float y1 = rects[q * 4 + 3];
			data.putFloat(x0).putFloat(y0).putFloat(0.0F);
			data.putFloat(x0).putFloat(y1).putFloat(0.0F);
			data.putFloat(x1).putFloat(y1).putFloat(0.0F);
			data.putFloat(x1).putFloat(y0).putFloat(0.0F);
		}
		data.flip();
		GpuBuffer vertices = this.vertices(DefaultVertexFormat.POSITION, data);
		RenderSystem.AutoStorageIndexBuffer indices = quadIndices();
		GpuBuffer indexBuffer = indices.getBuffer(quads * 6);
		try (RenderPass pass = openPass("Visor " + uniformName, pipeline, target, null)) {
			pass.setUniform(uniformName, uniform);
			if (samplerName != null && texture != null && sampler != null) {
				bindTexture(pass, samplerName, texture, sampler);
			}
			setVertices(pass, vertices);
			pass.setIndexBuffer(indexBuffer, indices.type());
			drawIndexed(pass, 0, quads * 6);
		}
	}

	/** Uniform blocks written from a flat list of vec4s, valid for the frame they were written in. */
	final class Uniforms {
		private final int size;
		//? if >=26.3 {
		/*private final String label;
		*///?} else {
		private final DynamicUniformStorage<RawUniform> storage;
		//?}

		Uniforms(String label, int vec4s, int perFrame) {
			this.size = vec4s * 16;
			//? if >=26.3 {
			/*this.label = label;
			*///?} else {
			this.storage = new DynamicUniformStorage<>(label, this.size, perFrame);
			//?}
		}

		GpuBufferSlice write(float[] vec4s) {
			//? if >=26.3 {
			/*ByteBuffer data = MemoryUtil.memCalloc(this.size).order(ByteOrder.nativeOrder());
			try {
				for (int i = 0; i < vec4s.length && i * 4 < this.size; i++) {
					data.putFloat(i * 4, vec4s[i]);
				}
				GpuBuffer buffer = RenderSystem.getDevice().createBuffer(() -> this.label, GpuBuffer.USAGE_UNIFORM, data);
				VisorGpu.this.frameBuffers.add(buffer);
				return buffer.slice();
			} finally {
				MemoryUtil.memFree(data);
			}
			*///?} else {
			return this.storage.writeUniform(new RawUniform(vec4s.clone()));
			//?}
		}

		void endFrame() {
			//? if <26.3 {
			this.storage.endFrame();
			//?}
		}
	}

	//? if <26.3 {
	// A uniform block written from a flat list of vec4s.
	public record RawUniform(float[] vec4s) implements DynamicUniformStorage.DynamicUniform {
		@Override
		public void write(ByteBuffer buffer) {
			Std140Builder builder = Std140Builder.intoBuffer(buffer);
			for (int i = 0; i + 3 < this.vec4s.length; i += 4) {
				builder.putVec4(this.vec4s[i], this.vec4s[i + 1], this.vec4s[i + 2], this.vec4s[i + 3]);
			}
		}

		@Override
		public boolean equals(Object other) {
			return this == other;
		}

		@Override
		public int hashCode() {
			return System.identityHashCode(this);
		}
	}
	//?}
}
