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
 * made to glow, and the game's glow silhouettes say where the glass goes (through walls too, unless Through Walls is off).
 */
public class GlassPlayersModule extends Module {
	private static final Identifier EFFECT = Identifier.fromNamespaceAndPath("femboyware", "glass_players");
	private static final Identifier CLEAR = Identifier.fromNamespaceAndPath("femboyware", "clear_mask");
	private static final Identifier MASK = Identifier.fromNamespaceAndPath("femboyware", "players_mask");
	private static final long STARTED = System.nanoTime();

	private final ColorSetting color = add(new ColorSetting("Glass Tint Color", "The glass's colour (blue like the original)", 0xFF3D9BFF));
	private final NumberSetting tint = add(new NumberSetting("Tint", "How much of the body's shading shows (lower is clearer)", 0.5, 0, 1, 0.05));
	private final NumberSetting edges = add(new NumberSetting("Edges", "How bright the glowing edges are", 1, 0, 2, 0.05));
	private final NumberSetting glow = add(new NumberSetting("Glow", "How far the glow spills round them", 0.6, 0, 2, 0.05));
	private final dev.femboyware.setting.BoolSetting yourself = add(new dev.femboyware.setting.BoolSetting("Yourself", "You turn to glass too, in third person", false));
	private final dev.femboyware.setting.BoolSetting throughWalls = add(new dev.femboyware.setting.BoolSetting("Through Walls", "Show glass players behind walls too (off: only ones you can see)", true));
	private final NumberSetting distance = add(new NumberSetting("Distance", "Furthest player turned to glass", 64, 8, 256, 4));

	public GlassPlayersModule() {
		super("Glass Players", "Other players turn to glowing glass", Category.COSMETIC);
	}

	public static GlassPlayersModule active() {
		if (FemboyWare.getModules() == null) return null;
		GlassPlayersModule module = FemboyWare.getModules().get(GlassPlayersModule.class);
		return module != null && module.isEnabled() ? module : null;
	}

	/** The glass colour, for the main menu's glass skin. */
	public int glassColor() {
		return color.get();
	}

	/** When a glass player was last drawn: the glow buffer is only cleared on frames something glows, so without one it holds an old picture. */
	private volatile long lastGlass;

	/** The glow colour for {@code entity}, or 0 when it isn't glass. */
	public int glow(Entity entity) {
		int c = pick(entity);
		if (c != 0) lastGlass = System.nanoTime();
		return c;
	}

	private int pick(Entity entity) {
		if (!(entity instanceof Player player) || player.isSpectator() || mc.player == null) return 0;
		if (entity == mc.player) return yourself.get() ? color.get() | 0xFF000000 : 0;
		// Invisible players (vanished staff, potions) would otherwise show as a glowing outline of nothing
		if (player.isInvisibleTo(mc.player)) return 0;
		double max = distance.get();
		if (entity.distanceToSqr(mc.player) > max * max) return 0;
		if (!throughWalls.get() && !mc.player.hasLineOfSight(entity)) return 0;
		return color.get() | 0xFF000000;
	}

	/**
	 * End of each frame: wipe the glow buffer. The game only clears it on frames where something
	 * glows, so without this an old silhouette (you, after leaving third person) stays as a ghost.
	 */
	public void endFrame() {
		if (!isEnabled() || mc.level == null) return;
		RenderTarget mask = ((LevelRendererAccessor) mc.levelRenderer).femboyware$getEntityOutlineTarget();
		if (mask == null) return;
		PostChain effect = PostFx.chain(CLEAR, Set.of(PostChain.MAIN_TARGET_ID, MASK));
		if (effect != null) PostFx.run(effect, Map.of(MASK, mask));
	}

	/** Once the glow silhouettes are drawn: glass where they are. {@code fromOutline} is the 26.3 hook. */
	public void apply(boolean fromOutline) {
		//? if >=26.3 {
		/*if (!fromOutline) return;
		*///?} else {
		if (fromOutline) return;
		//?}
		if (!isEnabled() || mc.level == null) return;
		if (System.nanoTime() - lastGlass > 60_000_000L) return;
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
