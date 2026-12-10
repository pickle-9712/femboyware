package dev.femboyware.module.effects;

import dev.femboyware.module.Category;
import dev.femboyware.setting.BoolSetting;

/**
 * Items as the Astral void: whatever players hold (and your own hands' items in first person), and
 * items lying on the ground, in a look of their own. Their shape is kept exactly; only what's inside
 * them becomes moving space. Your screen only.
 */
public class AstralItemsModule extends FxModule {
	private final BoolSetting players = add(new BoolSetting("Players", "What other players are holding", true));
	private final BoolSetting self = add(new BoolSetting("Yourself", "What you're holding, in first and third person", true));
	private final BoolSetting dropped = add(new BoolSetting("Dropped Items", "Items lying on the ground", true));
	private final AstralLook look = new AstralLook("items", this::add, 0xFF8A2BFF, 0xFF20D8FF, false);

	private static AstralItemsModule instance;

	public AstralItemsModule() {
		super("Astral Items", "Held and dropped items become the Astral void, in their own colours", Category.EFFECTS);
		instance = this;
	}

	@Override
	public String getInfo() {
		return look.style.getDisplayName();
	}

	/** {@code texture}'s item model as the void, in Astral Items' look. */
	public static net.minecraft.client.renderer.rendertype.RenderType type(net.minecraft.resources.Identifier texture) {
		return instance.look.type(texture);
	}

	/** Whether items drawn for {@code who} (see AstralArmorModule) go void. */
	static boolean covers(int who) {
		if (instance == null || !instance.isEnabled() || mc.player == null) return false;
		return switch (who) {
			case AstralArmorModule.OTHER -> instance.players.get();
			case AstralArmorModule.SELF -> instance.self.get();
			case AstralArmorModule.DROPPED -> instance.dropped.get();
			default -> false;
		};
	}
}
