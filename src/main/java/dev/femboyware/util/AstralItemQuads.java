package dev.femboyware.util;

/**
 * Astral Items on 26.x, where an item's render type rides on each of its quads: copies of the quads
 * with the void render type instead, made once per quad and kept.
 */
public final class AstralItemQuads {
	private AstralItemQuads() {
	}

	//? if >=26.1 {
	/*private static final java.util.Map<Object, Object> MADE = new java.util.IdentityHashMap<>();

	private static boolean on() {
		return dev.femboyware.module.effects.AstralArmorModule.itemScoped();
	}

	public static java.util.List<net.minecraft.client.resources.model.geometry.BakedQuad> swap(java.util.List<net.minecraft.client.resources.model.geometry.BakedQuad> quads) {
		if (!on() || quads == null || quads.isEmpty()) return quads;
		return list(quads);
	}

	@SuppressWarnings("unchecked")
	private static java.util.List<net.minecraft.client.resources.model.geometry.BakedQuad> list(java.util.List<net.minecraft.client.resources.model.geometry.BakedQuad> quads) {
		synchronized (MADE) {
			Object made = MADE.get(quads);
			if (made != null) return (java.util.List<net.minecraft.client.resources.model.geometry.BakedQuad>) made;
		}
		java.util.List<net.minecraft.client.resources.model.geometry.BakedQuad> out = new java.util.ArrayList<>(quads.size());
		for (var quad : quads) out.add(quad(quad));
		remember(quads, out);
		return out;
	}

	private static net.minecraft.client.resources.model.geometry.BakedQuad quad(net.minecraft.client.resources.model.geometry.BakedQuad q) {
		var m = q.materialInfo();
		net.minecraft.resources.Identifier texture = VoidRender.textureOf(m.itemRenderType());
		if (texture == null) return q;
		return new net.minecraft.client.resources.model.geometry.BakedQuad(q.position0(), q.position1(), q.position2(), q.position3(),
			q.packedUV0(), q.packedUV1(), q.packedUV2(), q.packedUV3(), q.direction(), info(m, dev.femboyware.module.effects.AstralItemsModule.type(texture)));
	}

	private static void remember(Object from, Object to) {
		synchronized (MADE) {
			// Models are reloaded with resource packs; don't keep old ones forever
			if (MADE.size() > 8192) MADE.clear();
			MADE.put(from, to);
		}
	}
	*///?}

	//? if >=26.3 {
	/*public static net.minecraft.client.resources.model.geometry.ItemQuads swap(net.minecraft.client.resources.model.geometry.ItemQuads quads) {
		if (!on() || quads == null || quads.isEmpty()) return quads;
		synchronized (MADE) {
			Object made = MADE.get(quads);
			if (made != null) return (net.minecraft.client.resources.model.geometry.ItemQuads) made;
		}
		var swapped = new net.minecraft.client.resources.model.geometry.ItemQuads(list(quads.all()), list(quads.solid()), list(quads.translucent()));
		remember(quads, swapped);
		return swapped;
	}

	private static net.minecraft.client.resources.model.geometry.BakedQuad.MaterialInfo info(net.minecraft.client.resources.model.geometry.BakedQuad.MaterialInfo m, net.minecraft.client.renderer.rendertype.RenderType type) {
		return new net.minecraft.client.resources.model.geometry.BakedQuad.MaterialInfo(m.sprite(), m.layer(), type, m.itemGlintRenderType(), m.itemGlintSpecialRenderType(), m.tintIndex(), m.shadeDirectionOverride(), m.lightEmission());
	}
	*///?} else if >=26.1 {
	/*private static net.minecraft.client.resources.model.geometry.BakedQuad.MaterialInfo info(net.minecraft.client.resources.model.geometry.BakedQuad.MaterialInfo m, net.minecraft.client.renderer.rendertype.RenderType type) {
		return new net.minecraft.client.resources.model.geometry.BakedQuad.MaterialInfo(m.sprite(), m.layer(), type, m.tintIndex(), m.shade(), m.lightEmission());
	}
	*///?}
}
