package dev.femboyware.module.client;

import dev.femboyware.FemboyWare;
import dev.femboyware.manager.ConfigManager;
import dev.femboyware.manager.ConfigMarket;
import dev.femboyware.module.Category;
import dev.femboyware.module.Module;
import dev.femboyware.setting.ButtonSetting;
import dev.femboyware.setting.StringSetting;
import dev.femboyware.util.ChatUtil;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

/**
 * Configs other femboyware users posted on femboyware.xyz, shown in the ClickGUI as a grid of cards
 * with an Equip button each. Posting sends yours with passwords left out. Not something to turn on:
 * its card (and the Marketplace entry in the sidebar) opens the page.
 */
public class MarketplaceModule extends Module {
	private final StringSetting postName = add(new StringSetting("Post Name", "What to call your config on the marketplace", ""));
	private final StringSetting postDescription = add(new StringSetting("Post Description", "A line about it for other people, like what it's good for", ""));
	private final ButtonSetting post = add(new ButtonSetting("Post My Config", "Posts everything as it is now for other femboyware users to equip (passwords left out)", this::postConfig));
	private final ButtonSetting refresh = add(new ButtonSetting("Refresh", "Gets the newest list of configs", this::refresh));

	private volatile List<ConfigMarket.Listing> listings = List.of();
	private volatile String status = "Loading...";
	private volatile boolean fetching;
	private long fetchedAt;

	public MarketplaceModule() {
		super("Marketplace", "Configs other femboyware users posted: equip one with a click, or post yours", Category.MISC);
	}

	@Override
	protected void onEnable() {
		setEnabled(false);
	}

	@Override
	public boolean persistsEnabled() {
		return false;
	}

	public List<ConfigMarket.Listing> listings() {
		return listings;
	}

	/** Shown in place of the cards while there are none: loading, empty, or what went wrong. */
	public String status() {
		return status;
	}

	/** Called when the page is shown: fetches the list unless it's fresh. */
	public void opened() {
		if (System.currentTimeMillis() - fetchedAt > 30_000) refresh();
	}

	public void refresh() {
		if (fetching) return;
		fetching = true;
		fetchedAt = System.currentTimeMillis();
		if (listings.isEmpty()) status = "Loading...";
		ConfigMarket.list().whenComplete((found, error) -> mc.execute(() -> {
			fetching = false;
			if (error != null) {
				status = "Couldn't get the marketplace: " + ConfigMarket.reason(error);
				return;
			}
			listings = found;
			status = found.isEmpty() ? "Nobody has posted a config yet. Be the first: fill in Post Name and press Post My Config" : "";
		}));
	}

	public boolean mine(ConfigMarket.Listing listing) {
		return ConfigMarket.mine(listing.id());
	}

	/** Downloads it, keeps it as one of your configs, and switches to it (yours is backed up first). */
	public void equip(ConfigMarket.Listing listing) {
		ChatUtil.info("Downloading " + listing.name() + "...");
		ConfigMarket.download(listing.id()).whenComplete((json, error) -> mc.execute(() -> {
			if (error != null) {
				ChatUtil.info("Couldn't download " + listing.name() + ": " + ConfigMarket.reason(error));
				return;
			}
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
			String problem = FemboyWare.getConfig().importFrom(path);
			if (problem != null) {
				ChatUtil.info(problem);
				try {
					Files.deleteIfExists(path);
				} catch (java.io.IOException ignored) {
				}
				return;
			}
			FemboyWare.getConfig().save();
			ChatUtil.info("Equipped " + listing.name() + " by " + listing.author() + " (yours is in configs/backups, and it's in your Configs as " + name + ")");
			fetchedAt = 0;
		}));
	}

	public void delete(ConfigMarket.Listing listing) {
		ConfigMarket.delete(listing.id()).whenComplete((ok, error) -> mc.execute(() -> {
			if (error != null) ChatUtil.info("Couldn't delete " + listing.name() + ": " + ConfigMarket.reason(error));
			else {
				ChatUtil.info("Took " + listing.name() + " off the marketplace");
				refresh();
			}
		}));
	}

	private void postConfig() {
		String name = postName.get().trim();
		if (name.isEmpty()) {
			ChatUtil.info("Type a name in Post Name first");
			return;
		}
		String author = mc.getUser() != null ? mc.getUser().getName() : "someone";
		ConfigMarket.post(name, author, postDescription.get().trim(), FemboyWare.getConfig().snapshot(true)).whenComplete((id, error) -> mc.execute(() -> {
			if (error != null) {
				ChatUtil.info("Couldn't post " + name + ": " + ConfigMarket.reason(error));
				return;
			}
			postName.set("");
			postDescription.set("");
			ChatUtil.info("Posted " + name + " to the marketplace");
			fetching = false;
			refresh();
		}));
	}
}
