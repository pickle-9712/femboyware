package dev.femboyware.module.render;

import com.mojang.blaze3d.pipeline.RenderTarget;

/**
 * A framebuffer around a texture something else owns (the menu's player model), so a post effect
 * can read and write it. It never makes or frees the texture itself.
 */
final class WrappedTarget extends RenderTarget {
	WrappedTarget() {
		//? if >=26.3 {
		/*super("femboyware wrapped", com.mojang.renderpearl.api.GpuFormat.RGBA8_UNORM, null);
		*///?} else if >=26.1 {
		/*super("femboyware wrapped", false, com.mojang.blaze3d.GpuFormat.RGBA8_UNORM);
		*///?} else {
		super("femboyware wrapped", false);
		//?}
	}

	//? if >=26.3 {
	/*void wrap(com.mojang.renderpearl.api.textures.GpuTexture texture, com.mojang.renderpearl.api.textures.GpuTextureView view) {
		this.colorTexture = texture;
		this.colorTextureView = view;
		this.width = texture.getWidth(0);
		this.height = texture.getHeight(0);
	}
	*///?}

	@Override
	public void destroyBuffers() {
		// Not ours to free
	}

	@Override
	public void resize(int width, int height) {
	}

	@Override
	public void createBuffers(int width, int height) {
	}
}
