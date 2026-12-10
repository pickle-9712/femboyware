package dev.femboyware.module.effects;

import dev.femboyware.module.Category;
import dev.femboyware.setting.BoolSetting;
import dev.femboyware.setting.ColorSetting;
import dev.femboyware.setting.EnumSetting;
import dev.femboyware.setting.NumberSetting;
import dev.femboyware.util.VoidRender;
import net.minecraft.client.renderer.entity.state.AvatarRenderState;
import net.minecraft.client.renderer.entity.state.EntityRenderState;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.resources.Identifier;
import org.joml.Matrix4f;

import java.awt.Color;

/**
 * Players' armour (and elytra) is cut out of the world and filled with a moving void: deep
 * space, an end portal, a spiral galaxy, neon wireframe, falling code or flat colour, in your colours.
 * Skins, held items and every other entity stay as they are. The void is fixed to the screen, not
 * the body, so the armour reads as a window into somewhere else as they move. Its shape is kept
 * exactly, and the armour's own seams can glow faintly through as lines. Your screen only.
 */
public class AstralArmorModule extends FxModule {
	public enum Style { VOID, PORTAL, GALAXY, NEON, DIGITAL, SOLID }

	private final EnumSetting<Style> style = add(new EnumSetting<>("Style", "Void: deep space. Portal: end portal layers. Galaxy: a spiral galaxy. Neon: black with glowing lines. Digital: falling code. Solid: flat colour", Style.VOID));
	private final ColorSetting color = add(new ColorSetting("Color", "The void's main colour", 0xFF8A2BFF));
	private final ColorSetting second = add(new ColorSetting("Second Color", "The colour it swirls into", 0xFF20D8FF));
	private final BoolSetting rainbow = add(new BoolSetting("Rainbow", "Cycle the colours round the rainbow", false));
	private final NumberSetting rainbowSpeed = add(new NumberSetting("Rainbow Speed", "How fast the colours cycle", 0.3, 0.05, 2, 0.05)).visibleWhen(rainbow::get);
	private final NumberSetting detail = add(new NumberSetting("Detail", "How much of the armour's own features glow through as lines", 0.25, 0, 1, 0.05));
	private final ColorSetting detailColor = add(new ColorSetting("Detail Color", "The colour of those lines", 0xFFD9C8FF)).visibleWhen(() -> detail.get() > 0);
	private final NumberSetting stars = add(new NumberSetting("Stars", "How many stars glint in it", 0.6, 0, 1, 0.05));
	private final NumberSetting scale = add(new NumberSetting("Scale", "How big the pattern is", 1, 0.3, 3, 0.05));
	private final NumberSetting speed = add(new NumberSetting("Speed", "How fast it moves", 1, 0, 4, 0.05));
	private final NumberSetting brightness = add(new NumberSetting("Brightness", "How bright the void is", 1, 0.2, 2, 0.05));

	private final BoolSetting players = add(new BoolSetting("Players", "Other players' armour", true));
	private final BoolSetting self = add(new BoolSetting("Yourself", "Your own armour, in third person and the inventory", true));

	private static AstralArmorModule instance;
	/** Render types the game made for armour trims (26.3, see AstralTrimMixin). */
	private static final java.util.Set<RenderType> TRIMS = java.util.Collections.newSetFromMap(new java.util.WeakHashMap<>());

	public static void markTrim(RenderType type) {
		if (type == null) return;
		synchronized (TRIMS) {
			TRIMS.add(type);
		}
	}

	/** Who's being drawn right now: nobody covered, another player, you, or a dropped item. */
	public static final int NOBODY = 0, OTHER = 1, SELF = 2, DROPPED = 3;
	private static int who;
	/** Whether an item they hold (or the dropped item) is being drawn, and goes void (Astral Items). */
	private static boolean item;
	private static final int[] savedWho = new int[32];
	private static final boolean[] savedItem = new boolean[32];
	private static int depth;

	public AstralArmorModule() {
		super("Astral Armor", "Players' armour becomes a moving void in your colours", Category.EFFECTS);
		instance = this;
		VoidRender.setParams(this::params);
	}

	@Override
	public String getInfo() {
		return style.getDisplayName();
	}

	@Override
	protected void onDisable() {
	}

	private static boolean on() {
		return instance != null && instance.isEnabled() && mc.player != null;
	}

	public static void beginEntity(EntityRenderState state) {
		int kind = NOBODY;
		if (mc.player != null) {
			if (state instanceof AvatarRenderState avatar) kind = avatar.id == mc.player.getId() ? SELF : OTHER;
			else if (state instanceof net.minecraft.client.renderer.entity.state.ItemEntityRenderState) kind = DROPPED;
		}
		push(kind, false);
	}

	/** Your hands and what's in them, in first person. */
	public static void beginFirstPerson() {
		push(mc.player != null ? SELF : NOBODY, false);
	}

	/** An item being drawn, by whoever's being drawn now. */
	public static void beginItem() {
		push(who, AstralItemsModule.covers(who));
	}

	public static void end() {
		if (depth > 0) {
			depth--;
			who = savedWho[depth];
			item = savedItem[depth];
		} else {
			who = NOBODY;
			item = false;
		}
	}

	private static void push(int kind, boolean isItem) {
		// Something threw mid-draw and never ended: start clean rather than overflow
		if (depth >= savedWho.length) depth = 0;
		savedWho[depth] = who;
		savedItem[depth] = item;
		depth++;
		who = kind;
		item = isItem;
	}

	/** Whether an item being drawn right now goes void. */
	public static boolean itemScoped() {
		return item;
	}

	/** Whether the player being drawn has their armour covered. */
	private static boolean armorScoped() {
		if (!on() || item) return false;
		return who == SELF ? instance.self.get() : who == OTHER && instance.players.get();
	}

	/** Called for every model handed in to be drawn: the void version for armour while a covered player is drawing. */
	public static RenderType swap(RenderType type) {
		if (type == null || !item && !armorScoped()) return type;
		Identifier texture = VoidRender.textureOf(type);
		if (texture == null) return type;
		// Items go void whole; on a player only the armour does, not their skin
		if (!item && !isArmor(texture.getPath())) return type;
		return VoidRender.type(texture);
	}

	/** Worn equipment layers: armour, and elytra. */
	private static boolean isArmor(String path) {
		return path.contains("/equipment/");
	}

	/**
	 * Whether this model is an armour trim on a covered player: those aren't drawn at all, so the
	 * void goes over them and the armour reads as one piece.
	 */
	public static boolean hides(RenderType type) {
		if (type == null || !armorScoped()) return false;
		synchronized (TRIMS) {
			if (TRIMS.contains(type)) return true;
		}
		Identifier texture = VoidRender.textureOf(type);
		// 1.21.11 draws them from the armor_trims atlas, 26.x from a texture of their own under trims/
		return texture != null && texture.getPath().contains("trim");
	}

	/**
	 * The shader's settings, packed into the texture matrix column by column:
	 * colour + style, second colour + speed, detail colour + detail, then stars, scale, brightness, time.
	 */
	private Matrix4f params() {
		int a = color.get(), b = second.get();
		float time = (float) (time() % 3600.0);
		if (rainbow.get()) {
			float shift = (float) (time() * rainbowSpeed.get() * 0.1);
			a = hueShift(a, shift);
			b = hueShift(b, shift);
		}
		int d = detailColor.get();
		return new Matrix4f(
			r(a), g(a), bl(a), style.get().ordinal(),
			r(b), g(b), bl(b), speed.getFloat(),
			r(d), g(d), bl(d), detail.getFloat(),
			stars.getFloat(), scale.getFloat(), brightness.getFloat(), time);
	}

	private static int hueShift(int argb, float shift) {
		float[] hsb = Color.RGBtoHSB((argb >> 16) & 0xFF, (argb >> 8) & 0xFF, argb & 0xFF, null);
		return Color.HSBtoRGB(hsb[0] + shift, hsb[1], hsb[2]);
	}

	private static float r(int argb) {
		return ((argb >> 16) & 0xFF) / 255f;
	}

	private static float g(int argb) {
		return ((argb >> 8) & 0xFF) / 255f;
	}

	private static float bl(int argb) {
		return (argb & 0xFF) / 255f;
	}
}
