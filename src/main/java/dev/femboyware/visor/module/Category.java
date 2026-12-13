package dev.femboyware.visor.module;

/** Module categories, in the order they appear in the sidebar. */
public enum Category {
	PVP("Pvp", "sword", "Attack, Legit and Protect", 0xFFF43F5E),
	MOVEMENT("Movement", "sneaker-move", "Basic and Rage movement", 0xFF22C55E),
	VISUAL("Visual", "eye", "Cosmetic, Esp and Larp", 0xFF8B5CF6),
	UTILITY("Utility", "wrench", "World, Auto, Build, Equip, Player and Misc", 0xFFF59E0B),
	HUD("HUD Elements", "monitor", "Everything drawn on your screen", 0xFF0EA5E9),
	CLICKGUI("ClickGUI", "squares-four", "The menu itself and its background", 0xFFEC4899),
	CUSTOMIZE("Customize", "palette", "Theme, Targets, Effects, Sky and Themes", 0xFF14B8A6);

	private final String displayName;
	private final String icon;
	private final String description;
	private final int color;

	Category(String displayName, String icon, String description, int color) {
		this.displayName = displayName;
		this.icon = icon;
		this.description = description;
		this.color = color;
	}

	public String displayName() {
		return this.displayName;
	}

	public String icon() {
		return this.icon;
	}

	public String description() {
		return this.description;
	}

	/** Identity colour of the category (icon tiles, subtle tints). */
	public int color() {
		return this.color;
	}
}
