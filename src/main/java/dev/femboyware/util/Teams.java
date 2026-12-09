package dev.femboyware.util;

import java.util.Optional;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.Style;
import net.minecraft.network.chat.TextColor;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.core.component.DataComponents;
import net.minecraft.world.item.component.DyedItemColor;

/**
 * Team Check for the PvP modules: whether a player is on your team. Same scoreboard team (what
 * minigames like Bedwars use), the same name colour, or the same dyed leather helmet.
 */
public final class Teams {
	private static final Minecraft mc = Minecraft.getInstance();
	private static final TextColor WHITE = TextColor.fromLegacyFormat(ChatFormatting.WHITE);

	private Teams() {
	}

	public static boolean isTeammate(Entity entity) {
		if (!(entity instanceof Player player) || mc.player == null || player == mc.player) return false;
		if (mc.player.getTeam() != null && mc.player.isAlliedTo(player)) return true;
		TextColor mine = nameColor(mc.player.getDisplayName()), theirs = nameColor(player.getDisplayName());
		if (mine != null && mine.equals(theirs)) return true;
		Integer myHelmet = helmetColor(mc.player), theirHelmet = helmetColor(player);
		return myHelmet != null && myHelmet.equals(theirHelmet);
	}

	/**
	 * Bedwars teams, where rank colours ([MVP+] in gold and so on) make plain name colours useless:
	 * first the team-dyed leather armour everyone's given (any leather piece, chestplate first, since
	 * leggings and boots get upgraded), and if either of you has none showing (invisibility hides it),
	 * the colour of the very first letter of the name, which is the team letter ("R", "B"...) that
	 * Bedwars servers put in front. White is a team there too.
	 */
	public static boolean isBedwarsTeammate(Entity entity) {
		if (!(entity instanceof Player player) || mc.player == null || player == mc.player) return false;
		Integer myArmor = armorColor(mc.player), theirArmor = armorColor(player);
		if (myArmor != null && theirArmor != null) return myArmor.equals(theirArmor);
		// The scoreboard team's own colour, when the server sets one
		if (mc.player.getTeam() != null && player.getTeam() != null) {
			// A ChatFormatting (RESET for none) before 26.x, an Optional after
			Object mine = mc.player.getTeam().getColor(), theirs = player.getTeam().getColor();
			if (teamColorSet(mine) && teamColorSet(theirs)) return mine.equals(theirs);
		}
		TextColor mine = firstLetterColor(mc.player.getDisplayName()), theirs = firstLetterColor(player.getDisplayName());
		return mine != null && mine.equals(theirs);
	}

	private static boolean teamColorSet(Object color) {
		return color != null && color != ChatFormatting.RESET && !(color instanceof Optional<?> optional && optional.isEmpty());
	}

	/** The colour of the first dyed leather armour piece: chestplate, helmet, leggings, boots. */
	private static Integer armorColor(Player player) {
		for (EquipmentSlot slot : new EquipmentSlot[] {EquipmentSlot.CHEST, EquipmentSlot.HEAD, EquipmentSlot.LEGS, EquipmentSlot.FEET}) {
			ItemStack piece = player.getItemBySlot(slot);
			if (!piece.is(Items.LEATHER_CHESTPLATE) && !piece.is(Items.LEATHER_HELMET) && !piece.is(Items.LEATHER_LEGGINGS) && !piece.is(Items.LEATHER_BOOTS)) continue;
			DyedItemColor dyed = piece.get(DataComponents.DYED_COLOR);
			if (dyed != null) return dyed.rgb() & 0xFFFFFF;
		}
		return null;
	}

	/** The colour the first visible letter of a name is drawn in, § codes included; white counts. */
	private static TextColor firstLetterColor(Component name) {
		if (name == null) return null;
		return name.visit((Style style, String text) -> {
			TextColor legacy = null;
			for (int i = 0; i < text.length(); i++) {
				char c = text.charAt(i);
				if (c == '§' && i + 1 < text.length()) {
					ChatFormatting format = ChatFormatting.getByCode(text.charAt(++i));
					// The 16 colours come first in ChatFormatting
					if (format != null && format.ordinal() < 16) legacy = TextColor.fromLegacyFormat(format);
					else if (format == ChatFormatting.RESET) legacy = null;
					continue;
				}
				if (Character.isWhitespace(c)) continue;
				TextColor color = legacy != null ? legacy : style.getColor();
				return Optional.ofNullable(color);
			}
			return Optional.<TextColor>empty();
		}, Style.EMPTY).orElse(null);
	}

	/** The first real colour in a name, white and uncoloured not counting as a team. */
	private static TextColor nameColor(Component name) {
		if (name == null) return null;
		return name.visit((Style style, String text) -> {
			TextColor color = style.getColor();
			if (text.isBlank()) return Optional.<TextColor>empty();
			if (color != null && !color.equals(WHITE)) return Optional.of(color);
			// Legacy § codes written into the text itself
			int i = text.indexOf('§');
			if (i >= 0 && i + 1 < text.length()) {
				ChatFormatting format = ChatFormatting.getByCode(text.charAt(i + 1));
				TextColor legacy = format == null || format == ChatFormatting.WHITE ? null : TextColor.fromLegacyFormat(format);
				if (legacy != null) return Optional.of(legacy);
			}
			return Optional.<TextColor>empty();
		}, Style.EMPTY).orElse(null);
	}

	private static Integer helmetColor(Player player) {
		ItemStack helmet = player.getItemBySlot(EquipmentSlot.HEAD);
		if (!helmet.is(Items.LEATHER_HELMET)) return null;
		DyedItemColor dyed = helmet.get(DataComponents.DYED_COLOR);
		return dyed == null ? null : dyed.rgb();
	}
}
