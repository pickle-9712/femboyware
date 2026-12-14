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
	public enum ColorMode {
		STATIC, RAINBOW, PULSE, TEAM
	}

	private final dev.femboyware.setting.EnumSetting<ColorMode> colorMode = add(new dev.femboyware.setting.EnumSetting<>("Color Mode",
		"Static: the tint colour. Rainbow: cycles through every colour. Pulse: breathes between the tint and white. Team: each player's team or rank colour (from their name), the tint if they have none",
		ColorMode.STATIC));
	private final NumberSetting speed = add(new NumberSetting("Speed", "How fast Rainbow and Pulse change", 1, 0.1, 5, 0.1))
		.visibleWhen(() -> colorMode.get() == ColorMode.RAINBOW || colorMode.get() == ColorMode.PULSE);
	private final dev.femboyware.setting.BoolSetting friendsOwn = add(new dev.femboyware.setting.BoolSetting("Friends Color", "Your friends get their own glass colour", false));
	private final ColorSetting friendColor = add(new ColorSetting("Friend Glass Color", "The glass colour for friends", 0xFF55FF88)).visibleWhen(friendsOwn::get);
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
		if (entity == mc.player) return yourself.get() ? colorFor(player) : 0;
		// Invisible players (vanished staff, potions) would otherwise show as a glowing outline of nothing
		if (player.isInvisibleTo(mc.player)) return 0;
		double max = distance.get();
		if (entity.distanceToSqr(mc.player) > max * max) return 0;
		if (!throughWalls.get() && !mc.player.hasLineOfSight(entity)) return 0;
		return colorFor(player);
	}

	/** Whether players can each have their own colour (the shader then reads it from the glow buffer). */
	private boolean perPlayer() {
		return colorMode.get() == ColorMode.TEAM || friendsOwn.get();
	}

	private int colorFor(Player player) {
		if (friendsOwn.get() && player != mc.player && FemboyWare.getFriends() != null && FemboyWare.getFriends().isFriend(player)) return friendColor.get() | 0xFF000000;
		if (colorMode.get() == ColorMode.TEAM) {
			int team = teamColor(player);
			if (team != 0) return team;
		}
		return current();
	}

	/** The glass colour right now, for everyone without a colour of their own. */
	private int current() {
		int c = color.get() | 0xFF000000;
		float t = (float) ((System.nanoTime() - STARTED) / 1e9) * speed.getFloat();
		return switch (colorMode.get()) {
			case RAINBOW -> hsv((t * 0.15f) % 1f, 0.7f, 1f);
			case PULSE -> {
				float k = 0.5f + 0.5f * (float) Math.sin(t * 2.5);
				yield mix(c, 0xFFFFFFFF, k * 0.55f);
			}
			default -> c;
		};
	}

	/** The rank or team colour at the start of their name in the tab list or chat (their name carries the team colour); 0 if none. */
	private int teamColor(Player player) {
		net.minecraft.network.chat.Component name = null;
		if (mc.getConnection() != null) {
			var info = mc.getConnection().getPlayerInfo(player.getUUID());
			if (info != null) name = info.getTabListDisplayName();
		}
		int c = firstColor(name);
		if (c == 0) c = firstColor(player.getDisplayName());
		return c;
	}

	private static int firstColor(net.minecraft.network.chat.Component text) {
		if (text == null) return 0;
		for (net.minecraft.network.chat.Component part : text.toFlatList()) {
			var color = part.getStyle().getColor();
			if (color == null || part.getString().isBlank()) continue;
			int rgb = color.getValue() & 0xFFFFFF;
			// Plain white names have no rank colour
			if (rgb == 0xFFFFFF) return 0;
			return rgb | 0xFF000000;
		}
		return 0;
	}

	private static int hsv(float h, float s, float v) {
		float r = Math.abs(h * 6 - 3) - 1, g = 2 - Math.abs(h * 6 - 2), b = 2 - Math.abs(h * 6 - 4);
		r = v * (1 - s + s * Math.clamp(r, 0, 1));
		g = v * (1 - s + s * Math.clamp(g, 0, 1));
		b = v * (1 - s + s * Math.clamp(b, 0, 1));
		return 0xFF000000 | Math.round(r * 255) << 16 | Math.round(g * 255) << 8 | Math.round(b * 255);
	}

	private static int mix(int a, int b, float t) {
		int r = Math.round(((a >> 16) & 255) * (1 - t) + ((b >> 16) & 255) * t);
		int g = Math.round(((a >> 8) & 255) * (1 - t) + ((b >> 8) & 255) * t);
		int bl = Math.round((a & 255) * (1 - t) + (b & 255) * t);
		return 0xFF000000 | r << 16 | g << 8 | bl;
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
		int c = current();
		float time = (float) (((System.nanoTime() - STARTED) / 1e9) % 3600);
		try (MemoryStack stack = MemoryStack.stackPush()) {
			PostFx.uniforms(effect, "GlassConfig", Std140Builder.onStack(stack, 32)
				.putVec4(((c >> 16) & 0xFF) / 255f, ((c >> 8) & 0xFF) / 255f, (c & 0xFF) / 255f, perPlayer() ? 0 : 1)
				.putVec4(tint.getFloat(), edges.getFloat(), glow.getFloat(), time)
				.get());
		}
		PostFx.run(effect, Map.of(MASK, mask));
	}

	private static final Identifier MENU = Identifier.fromNamespaceAndPath("femboyware", "menu_glass");
	/** Set while the main menu shows its player model this frame, so that model (and no other) turns to glass. */
	public static boolean menuModel;
	private static WrappedTarget menuTarget;

	//? if >=26.3 {
	/*// The main menu's player model, just drawn on its own: the same glass shader as players in
	// game, with the menu showing through it instead of a guess at what's behind.
	public static void glassMenuModel(com.mojang.renderpearl.api.textures.GpuTexture texture, com.mojang.renderpearl.api.textures.GpuTextureView view) {
		if (!menuModel || texture == null || view == null) return;
		menuModel = false;
		GlassPlayersModule glass = active();
		if (glass == null) return;
		PostChain effect = PostFx.chain(MENU, Set.of(PostChain.MAIN_TARGET_ID));
		if (effect == null) return;
		if (menuTarget == null) menuTarget = new WrappedTarget();
		menuTarget.wrap(texture, view);
		int c = glass.glassColor();
		float time = (float) (((System.nanoTime() - STARTED) / 1e9) % 3600);
		try (MemoryStack stack = MemoryStack.stackPush()) {
			PostFx.uniforms(effect, "GlassConfig", Std140Builder.onStack(stack, 32)
				.putVec4(((c >> 16) & 0xFF) / 255f, ((c >> 8) & 0xFF) / 255f, (c & 0xFF) / 255f, 1)
				.putVec4(glass.tint.getFloat(), glass.edges.getFloat(), glass.glow.getFloat(), time)
				.get());
		}
		PostFx.runOn(effect, menuTarget, Map.of());
	}
	*///?}
}
