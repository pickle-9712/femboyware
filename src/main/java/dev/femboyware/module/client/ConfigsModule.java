package dev.femboyware.module.client;

import com.google.gson.JsonElement;
import dev.femboyware.FemboyWare;
import dev.femboyware.manager.CommandManager;
import dev.femboyware.manager.ConfigManager;
import dev.femboyware.manager.ConfigMarket;
import dev.femboyware.module.Category;
import dev.femboyware.module.Module;
import dev.femboyware.setting.ButtonSetting;
import dev.femboyware.setting.ChoiceSetting;
import dev.femboyware.setting.StringSetting;
import dev.femboyware.util.ChatUtil;
import dev.femboyware.util.FilePicker;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

/**
 * Your configs: everything (modules on or off, binds, settings) saved under a name to switch between,
 * imported from a file someone sent, or exported to one. Switching backs up what you had first, to
 * femboyware/configs/backups. Not something to turn on: its card opens these settings.
 * {@code .config} does the same from chat.
 */
public class ConfigsModule extends Module {
	private static final String NONE = "(none)";
	private List<String> names = List.of(NONE);

	private final Profile profile = add(new Profile());
	private final ButtonSetting load = add(new ButtonSetting("Load", "Switch to the config picked above (what you have now is backed up first)", this::loadPicked));
	private final StringSetting saveName = add(new StringSetting("Save As", "Name to save everything as it is now under; empty saves over the config picked above", ""));
	private final ButtonSetting save = add(new ButtonSetting("Save", "Saves everything as it is now, under Save As or over the picked config", this::savePicked));
	private final ButtonSetting delete = add(new ButtonSetting("Delete", "Deletes the config picked above (not what you're using now)", this::deletePicked));
	private final ButtonSetting importFile = add(new ButtonSetting("Import...", "Pick a config file from your computer, like one a friend sent, and use it. Your passwords and saved larp money stay yours", this::importFile));
	private final ButtonSetting export = add(new ButtonSetting("Export...", "Save everything as it is now to a file to keep or send (passwords left out)", this::exportFile));
	private final ButtonSetting folder = add(new ButtonSetting("Open Folder", "Opens femboyware/configs, with your configs and the backups", ConfigsModule::openFolder));

	// Marketplace: configs other femboyware users posted on femboyware.xyz
	private static final String LOADING = "(press Browse)";
	private List<String> marketNames = List.of(LOADING);
	private List<ConfigMarket.Listing> listings = List.of();
	private boolean fetching;
	private final MarketPick market = add(new MarketPick());
	private final ButtonSetting browse = add(new ButtonSetting("Browse Marketplace", "Gets the configs other femboyware users posted, most used first", this::browse));
	private final ButtonSetting use = add(new ButtonSetting("Use From Marketplace", "Downloads the marketplace config picked above and switches to it (what you have now is backed up first, and your passwords and larp money stay yours)", this::useListing));
	private final StringSetting postName = add(new StringSetting("Post Name", "What to call your config on the marketplace", ""));
	private final StringSetting postDescription = add(new StringSetting("Post Description", "A line about it for other people, like what server it's for", ""));
	private final ButtonSetting post = add(new ButtonSetting("Post To Marketplace", "Posts everything as it is now for other femboyware users to use, under Post Name (passwords left out)", this::postConfig));
	private final ButtonSetting unpost = add(new ButtonSetting("Delete My Post", "Takes the marketplace config picked above down, if you posted it", this::deleteListing));

	public ConfigsModule() {
		super("Configs", "Save, switch, import and export your whole setup", Category.MISC);
	}

	/** Never stays on: it isn't something that runs. */
	@Override
	protected void onEnable() {
		setEnabled(false);
	}

	@Override
	public String getInfo() {
		return profile.get().equals(NONE) ? null : profile.get();
	}

	private final class Profile extends ChoiceSetting {
		Profile() {
			super("Config", "A saved config to load, save over or delete", NONE, () -> names);
		}

		@Override
		public List<String> optionNames() {
			refresh();
			return names;
		}

		@Override
		public void fromJson(JsonElement element) {
			value = element.getAsString();
		}
	}

	private final class MarketPick extends ChoiceSetting {
		MarketPick() {
			super("Marketplace", "Configs other femboyware users posted; press Browse Marketplace to get them", LOADING, () -> marketNames);
		}

		@Override
		public List<String> optionNames() {
			return marketNames;
		}

		@Override
		public void fromJson(JsonElement element) {
			// What was posted changes; start from the list each time
		}

		@Override
		public JsonElement toJson() {
			return new com.google.gson.JsonPrimitive(LOADING);
		}
	}

	private ConfigMarket.Listing picked() {
		int index = marketNames.indexOf(market.get());
		return index >= 0 && index < listings.size() ? listings.get(index) : null;
	}

	private void browse() {
		if (fetching) return;
		fetching = true;
		ConfigMarket.list().whenComplete((found, error) -> mc.execute(() -> {
			fetching = false;
			if (error != null) {
				ChatUtil.info("Couldn't get the marketplace: " + ConfigMarket.reason(error));
				return;
			}
			listings = found;
			marketNames = found.isEmpty() ? List.of("(nothing posted yet)") : found.stream().map(l -> (ConfigMarket.mine(l.id()) ? "[yours] " : "") + l.label()).toList();
			market.set(marketNames.getFirst());
			ChatUtil.info(found.isEmpty() ? "Nobody has posted a config yet: be the first with Post To Marketplace" : found.size() + " configs on the marketplace");
		}));
	}

	private void useListing() {
		ConfigMarket.Listing listing = picked();
		if (listing == null) {
			ChatUtil.info("Press Browse Marketplace and pick a config first");
			return;
		}
		ConfigMarket.download(listing.id()).whenComplete((json, error) -> mc.execute(() -> {
			if (error != null) {
				ChatUtil.info("Couldn't download " + listing.name() + ": " + ConfigMarket.reason(error));
				return;
			}
			// Kept as a config of your own too, so you can come back to it
			String name = ConfigManager.clean(listing.name() + " by " + listing.author());
			if (name.isEmpty()) name = "marketplace " + listing.id();
			Path path = ConfigManager.profiles().resolve(name + ".json");
			try {
				Files.createDirectories(path.getParent());
				Files.writeString(path, json.toString());
			} catch (java.io.IOException e) {
				ChatUtil.info("Couldn't save " + listing.name() + ": " + e.getMessage());
				return;
			}
			String problem = config().importFrom(path);
			if (problem != null) {
				ChatUtil.info(problem);
				try {
					Files.deleteIfExists(path);
				} catch (java.io.IOException ignored) {
				}
				return;
			}
			refresh();
			profile.set(name);
			config().save();
			ChatUtil.info("Now using " + listing.name() + " by " + listing.author() + " (what you had is in configs/backups)");
		}));
	}

	private void postConfig() {
		String name = postName.get().trim();
		if (name.isEmpty()) name = profile.get().equals(NONE) ? "" : profile.get();
		if (name.isEmpty()) {
			ChatUtil.info("Type a name in Post Name first");
			return;
		}
		String author = mc.getUser() != null ? mc.getUser().getName() : "someone";
		String posted = name;
		ConfigMarket.post(name, author, postDescription.get().trim(), config().snapshot(true)).whenComplete((id, error) -> mc.execute(() -> {
			if (error != null) {
				ChatUtil.info("Couldn't post " + posted + ": " + ConfigMarket.reason(error));
				return;
			}
			postName.set("");
			postDescription.set("");
			ChatUtil.info("Posted " + posted + " to the marketplace");
			browse();
		}));
	}

	private void deleteListing() {
		ConfigMarket.Listing listing = picked();
		if (listing == null) {
			ChatUtil.info("Press Browse Marketplace and pick one of your posts first");
			return;
		}
		if (!ConfigMarket.mine(listing.id())) {
			ChatUtil.info("You can only delete configs you posted from this PC");
			return;
		}
		ConfigMarket.delete(listing.id()).whenComplete((ok, error) -> mc.execute(() -> {
			if (error != null) ChatUtil.info("Couldn't delete " + listing.name() + ": " + ConfigMarket.reason(error));
			else {
				ChatUtil.info("Took " + listing.name() + " off the marketplace");
				browse();
			}
		}));
	}

	private static ConfigManager config() {
		return FemboyWare.getConfig();
	}

	private void refresh() {
		List<String> found = config().profileNames();
		names = found.isEmpty() ? List.of(NONE) : found;
	}

	private void loadPicked() {
		String name = profile.get();
		if (name.equals(NONE)) {
			ChatUtil.info("Pick a config first, or Import one");
			return;
		}
		load(name);
	}

	public void load(String name) {
		String error = config().loadProfile(name);
		if (error != null) ChatUtil.info(error);
		else {
			profile.set(ConfigManager.clean(name));
			// Saved again so a restart opens on this config's name too
			config().save();
			ChatUtil.info("Loaded " + name + " (what you had is in configs/backups)");
		}
	}

	private void savePicked() {
		String name = ConfigManager.clean(saveName.get());
		if (name.isEmpty()) name = profile.get().equals(NONE) ? "" : profile.get();
		if (name.isEmpty()) {
			ChatUtil.info("Type a name in Save As first");
			return;
		}
		save(name);
		saveName.set("");
	}

	public void save(String name) {
		name = ConfigManager.clean(name);
		if (!config().saveProfile(name)) {
			ChatUtil.info("Couldn't save " + name);
			return;
		}
		refresh();
		profile.set(name);
		ChatUtil.info("Saved your config as " + name);
	}

	private void deletePicked() {
		String name = profile.get();
		if (name.equals(NONE)) return;
		if (config().deleteProfile(name)) ChatUtil.info("Deleted " + name);
		refresh();
		profile.set(names.getFirst());
	}

	public void importFile() {
		FilePicker.pick("Choose a femboyware config", "Configs", List.of("json"), path -> {
			String error = config().importFrom(path);
			if (error != null) {
				ChatUtil.info(error);
				return;
			}
			// Kept as a config of its own too, so you can come back to it
			String name = ConfigManager.clean(path.getFileName().toString().replaceAll("(?i)\\.json$", ""));
			if (!name.isEmpty() && !name.equalsIgnoreCase("config")) {
				FilePicker.copyInto(path, ConfigManager.profiles(), name + ".json");
				refresh();
				profile.set(name);
			}
			ChatUtil.info("Imported " + path.getFileName() + " (what you had is in configs/backups)");
		});
	}

	public void exportFile() {
		String suggested = profile.get().equals(NONE) ? "femboyware config" : profile.get();
		FilePicker.saveAs("Export your femboyware config", "femboyware configs", "json", suggested + ".json", path -> {
			if (config().exportTo(path)) ChatUtil.info("Exported your config to " + path);
			else ChatUtil.info("Couldn't write " + path);
		});
	}

	public static void openFolder() {
		Path dir = ConfigManager.profiles();
		try {
			Files.createDirectories(dir);
			//? if >=26.3 {
			/*com.mojang.blaze3d.Blaze3D.openPath(dir);
			*///?} else {
			net.minecraft.util.Util.getPlatform().openPath(dir);
			//?}
		} catch (Exception e) {
			ChatUtil.info("Your configs: " + dir);
		}
	}

	/** {@code .config [list|save <name>|load <name>|delete <name>|import|export|folder]}. */
	public void command(String[] args) {
		String sub = args.length > 1 ? args[1].toLowerCase(java.util.Locale.ROOT) : "list";
		String rest = args.length > 2 ? String.join(" ", java.util.Arrays.copyOfRange(args, 2, args.length)) : "";
		switch (sub) {
			case "list", "ls" -> {
				List<String> all = config().profileNames();
				ChatUtil.info(all.isEmpty() ? "No saved configs yet: " + CommandManager.PREFIX + "config save <name>" : "Configs: " + String.join(", ", all));
			}
			case "save" -> {
				if (rest.isBlank()) ChatUtil.info("Usage: " + CommandManager.PREFIX + "config save <name>");
				else save(rest);
			}
			case "load", "use" -> {
				if (rest.isBlank()) ChatUtil.info("Usage: " + CommandManager.PREFIX + "config load <name>");
				else load(rest);
			}
			case "delete", "remove" -> {
				if (config().deleteProfile(rest)) ChatUtil.info("Deleted " + rest);
				else ChatUtil.info("There's no config called " + rest);
				refresh();
			}
			case "import" -> importFile();
			case "export" -> exportFile();
			case "folder", "dir", "open" -> openFolder();
			default -> ChatUtil.info("Usage: " + CommandManager.PREFIX + "config [list|save <name>|load <name>|delete <name>|import|export|folder]");
		}
	}
}
