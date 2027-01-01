package dev.femboyware.account;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import net.fabricmc.loader.api.FabricLoader;

/**
 * Reads the accounts you're signed in to in the Modrinth App, from its database on this PC. Only runs
 * when you click the button in the account switcher, only reads, and sends nothing anywhere.
 */
public final class ModrinthAccounts {
	private ModrinthAccounts() {
	}

	/** The Modrinth App's database, or null if it isn't on this PC. */
	private static Path database() {
		List<Path> places = new ArrayList<>();
		// A Modrinth profile runs in <app folder>/profiles/<name>, which also finds a moved app folder
		Path game = FabricLoader.getInstance().getGameDir().toAbsolutePath().normalize();
		if (game.getParent() != null && game.getParent().getParent() != null) places.add(game.getParent().getParent());
		String os = System.getProperty("os.name", "").toLowerCase(Locale.ROOT);
		Path home = Path.of(System.getProperty("user.home", "."));
		if (os.startsWith("windows")) {
			String appData = System.getenv("APPDATA");
			places.add((appData != null ? Path.of(appData) : home.resolve("AppData/Roaming")).resolve("ModrinthApp"));
		} else if (os.startsWith("mac")) {
			places.add(home.resolve("Library/Application Support/ModrinthApp"));
		} else {
			String data = System.getenv("XDG_DATA_HOME");
			places.add((data != null && !data.isBlank() ? Path.of(data) : home.resolve(".local/share")).resolve("ModrinthApp"));
			places.add(home.resolve(".var/app/com.modrinth.ModrinthApp/data/ModrinthApp"));
		}
		for (Path place : places) {
			Path file = place.resolve("app.db");
			if (Files.isRegularFile(file)) return file;
		}
		return null;
	}

	/** Every account signed in to the Modrinth App. Reads files, so call it off the main thread. */
	public static List<Account> read() throws MsAuth.AuthException {
		Path file = database();
		if (file == null) throw new MsAuth.AuthException("Couldn't find the Modrinth App on this PC");
		List<Account> accounts;
		try {
			accounts = read(file);
		} catch (IOException | RuntimeException e) {
			dev.femboyware.FemboyWare.LOGGER.warn("Couldn't read the Modrinth App's accounts: {}", e.getMessage());
			throw new MsAuth.AuthException("Couldn't read Modrinth's accounts. Close the Modrinth App and try again");
		}
		if (accounts.isEmpty()) throw new MsAuth.AuthException("No accounts are signed in to the Modrinth App");
		return accounts;
	}

	static List<Account> read(Path file) throws IOException {
		List<Account> accounts = new ArrayList<>();
		for (Map<String, Object> row : SqliteReader.rows(file, "minecraft_users")) {
			if (!(row.get("uuid") instanceof String uuid) || !(row.get("username") instanceof String name)
				|| !(row.get("refresh_token") instanceof String refresh) || refresh.isBlank()) continue;
			String token = row.get("access_token") instanceof String s && !s.isBlank() ? s : null;
			long expires = row.get("expires") instanceof Long seconds ? seconds * 1000L : 0;
			// Modrinth signs in as the Minecraft Launcher, so its refresh tokens belong to that app
			Account account = Account.microsoft(name, MsAuth.dashUuid(uuid), MsAuth.LAUNCHER_CLIENT, refresh, token, expires);
			// A real Microsoft sign-in, just done in Modrinth: kept out of exports like the ones done here
			account.viaMicrosoft = true;
			accounts.add(account);
		}
		return accounts;
	}
}
