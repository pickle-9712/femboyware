package dev.femboyware.module.render;

import com.mojang.blaze3d.buffers.Std140Builder;
import com.mojang.blaze3d.pipeline.RenderTarget;
import dev.femboyware.FemboyWare;
import dev.femboyware.mixin.LevelRendererAccessor;
import dev.femboyware.module.Category;
import dev.femboyware.module.Module;
import dev.femboyware.setting.ColorSetting;
import dev.femboyware.setting.NumberSetting;
import java.util.Map;
import java.util.Set;
import net.minecraft.client.renderer.PostChain;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import org.lwjgl.system.MemoryStack;

/**
 * Other players turn to tinted glass with glowing edges, like Glass Items does to your hand. They're
 * made to glow, and the game's glow silhouettes say where the glass goes (so it shows through walls).
 */
public class GlassPlayersModule extends Module {
	private static final Identifier EFFECT = Identifier.fromNamespaceAndPath("femboyware", "glass_players");
	private static final Identifier MASK = Identifier.fromNamespaceAndPath("femboyware", "players_mask");
	private static final long STARTED = System.nanoTime();

	private final ColorSetting color = add(new ColorSetting("Color", "The glass's colour", 0xFFD9DEEB));
	private final NumberSetting tint = add(new NumberSetting("Tint", "How coloured the glass is (lower is clearer)", 0.6, 0, 1, 0.05));
	private final NumberSetting edges = add(new NumberSetting("Edges", "How bright the glowing edges are", 1, 0, 2, 0.05));
	private final NumberSetting glow = add(new NumberSetting("Glow", "How far the glow spills round them", 0.6, 0, 2, 0.05));
	private final NumberSetting distance = add(new NumberSetting("Distance", "Furthest player turned to glass", 64, 8, 256, 4));

	public GlassPlayersModule() {
		super("Glass Players", "Other players turn to glowing glass", Category.COSMETIC);
	}

	public static GlassPlayersModule active() {
		if (FemboyWare.getModules() == null) return null;
		GlassPlayersModule module = FemboyWare.getModules().get(GlassPlayersModule.class);
		return module != null && module.isEnabled() ? module : null;
	}

	/** The glow colour for {@code entity}, or 0 when it isn't glass. */
	public int glow(Entity entity) {
		if (!(entity instanceof Player player) || entity == mc.player || player.isSpectator() || mc.player == null) return 0;
		double max = distance.get();
		if (entity.distanceToSqr(mc.player) > max * max) return 0;
		return color.get() | 0xFF000000;
	}

	/** Once the glow silhouettes are drawn: glass where they are. {@code fromOutline} is the 26.3 hook. */
	public void apply(boolean fromOutline) {
		//? if >=26.3 {
		/*if (!fromOutline) return;
		*///?} else {
		if (fromOutline) return;
		//?}
		if (!isEnabled() || mc.level == null) return;
		RenderTarget mask = ((LevelRendererAccessor) mc.levelRenderer).femboyware$getEntityOutlineTarget();
		if (mask == null) return;
		PostChain effect = PostFx.chain(EFFECT, Set.of(PostChain.MAIN_TARGET_ID, MASK));
		if (effect == null) return;
		int c = color.get();
		float time = (float) (((System.nanoTime() - STARTED) / 1e9) % 3600);
		try (MemoryStack stack = MemoryStack.stackPush()) {
			PostFx.uniforms(effect, "GlassConfig", Std140Builder.onStack(stack, 32)
				.putVec4(((c >> 16) & 0xFF) / 255f, ((c >> 8) & 0xFF) / 255f, (c & 0xFF) / 255f, 1)
				.putVec4(tint.getFloat(), edges.getFloat(), glow.getFloat(), time)
				.get());
		}
		PostFx.run(effect, Map.of(MASK, mask));
	}
}
