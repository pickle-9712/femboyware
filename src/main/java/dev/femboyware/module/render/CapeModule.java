package dev.femboyware.module.render;

import dev.femboyware.FemboyWare;
import dev.femboyware.module.Category;
import dev.femboyware.module.Module;
import dev.femboyware.setting.BoolSetting;
import dev.femboyware.setting.ChoiceSetting;
import dev.femboyware.setting.StringSetting;
import dev.femboyware.util.AccountSkins;
import dev.femboyware.util.MinecraftCapes;
import net.minecraft.core.ClientAsset;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.player.PlayerSkin;

import java.util.List;
import java.util.stream.Stream;

/**
 * Wear the femboyware cape (pink, with a glowing heart), any official Minecraft cape, or whichever
 * one a player has on. Minecraft's own cape renderer draws it, so it waves and swings like a real
 * one, and turns into matching wings if you wear an elytra. Only you and other femboyware users
 * (through Client Sync) see it. Needs Cape turned on in Skin Customization.
 */
public class CapeModule extends Module {
	private static final ClientAsset.Texture CAPE = new ClientAsset.ResourceTexture(
		Identifier.fromNamespaceAndPath("femboyware", "cape"), Identifier.fromNamespaceAndPath("femboyware", "textures/cape.png"));

	private static final String FEMBOYWARE = "Femboyware", PLAYER = "A Player's";
	private static final List<String> OPTIONS = Stream.concat(Stream.of(FEMBOYWARE, PLAYER), MinecraftCapes.NAMES.stream()).toList();

	private final ChoiceSetting cape = add(new ChoiceSetting("Cape", "Which cape to wear: femboyware's, any Minecraft cape, or the one a player has on", FEMBOYWARE, () -> OPTIONS));
	private final StringSetting player = add(new StringSetting("Player", "Whose cape to wear (a player's name)", "")).visibleWhen(() -> cape.get().equals(PLAYER));
	private final BoolSetting friends = add(new BoolSetting("Friends", "Give your friends the cape too", false));
	private final BoolSetting replace = add(new BoolSetting("Replace Capes", "Show it even over a real Minecraft or OptiFine cape you have", true));

	public CapeModule() {
		super("Cape", "Wear the femboyware cape or any Minecraft cape (other femboyware users see it too)", Category.COSMETIC);
		// On by default; copies made for Client Sync come later and count as on anyway
		if (FemboyWare.getModules() == null) setEnabled(true);
	}

	@Override
	public String getInfo() {
		return cape.get().equals(PLAYER) ? player.get() : cape.get();
	}

	/** The cape picked in the settings, or null while it downloads or if the player hasn't got one. */
	private ClientAsset.Texture picked() {
		if (cape.get().equals(PLAYER)) {
			if (player.get().isBlank()) return null;
			PlayerSkin theirs = AccountSkins.get(player.get().trim());
			return theirs == null ? null : theirs.cape();
		}
		// Someone on a newer version could be wearing one this version doesn't know
		return MinecraftCapes.NAMES.contains(cape.get()) ? MinecraftCapes.get(cape.get()) : CAPE;
	}

	private PlayerSkin putOn(PlayerSkin textures) {
		ClientAsset.Texture picked = picked();
		if (picked == null) return textures;
		// A real cape can bring its own elytra, which would hide the picked cape's wings
		return new PlayerSkin(textures.body(), picked, null, textures.model(), textures.secure());
	}

	/** Called with the skin of the player called {@code name}: gives it the picked cape if it should have one. */
	public PlayerSkin apply(PlayerSkin textures, String name) {
		if (mc.player == null) return textures;
		// Another femboyware user wearing theirs, from Client Sync
		var theirs = FemboyWare.getModules().get(dev.femboyware.module.client.ClientSyncModule.class).wornCopy(CapeModule.class, name);
		if (theirs != null) return textures.cape() != null && !replace.get() ? textures : ((CapeModule) theirs).putOn(textures);
		if (!isEnabled()) return textures;
		boolean you = name.equalsIgnoreCase(mc.getUser().getName()) || name.equalsIgnoreCase(mc.player.getGameProfile().name());
		if (!you && !(friends.get() && FemboyWare.getFriends().isFriend(name))) return textures;
		if (textures.cape() != null && !replace.get()) return textures;
		return putOn(textures);
	}
}
