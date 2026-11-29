package dev.femboyware.manager;

import com.google.gson.JsonParser;
import dev.femboyware.FemboyWare;
import dev.femboyware.util.Toasts;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.*;
import java.time.Duration;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Checks femboyware.xyz on startup. If a newer version is available:
 *  - downloads it while the game is loading
 *  - if still at the main menu: exits, swaps the jar, and relaunches Minecraft automatically
 *  - if in a world: shows a toast and swaps the jar on the next normal exit
 *
 * No signature check; the site can only be deployed from the owner's Cloudflare account.
 * Relaunch uses a PowerShell script that waits for this JVM's PID to exit, swaps the jars,
 * then calls Start-Process with the exact same command line Minecraft was launched with.
 *
 * <p>Gated by {@code .minecraft/femboyware/update.key}: auto-update only runs when that file
 * contains {@link #UPDATE_KEY}. The file is created with the default key on first run and is
 * never touched again, so changing or clearing it permanently turns auto-update off.
 */
public final class AutoUpdateManager {
	private static final String VERSION_URL = "https://femboyware.xyz/version";
	private static final String DOWNLOAD_URL = "https://femboyware.xyz/download/";
	/** The key that must be in update.key for auto-update to run. */
	private static final String UPDATE_KEY = "1029384756";
	private static final HttpClient HTTP = HttpClient.newBuilder()
			.connectTimeout(Duration.ofSeconds(10))
			.followRedirects(HttpClient.Redirect.NORMAL)
			.build();
	private static final AtomicBoolean hookRegistered = new AtomicBoolean(false);

	private AutoUpdateManager() {}

	/** Kick off the async version check; called from {@link FemboyWare#onInitializeClient()}. */
	public static void init() {
		CompletableFuture.runAsync(AutoUpdateManager::checkAndApply);
	}

	private static void checkAndApply() {
		try {
			// 0. the key gate: only auto-update if update.key holds the right key
			if (!keyMatches()) return;

			// 1. ask the site what the latest version is
			HttpRequest req = HttpRequest.newBuilder(URI.create(VERSION_URL))
					.timeout(Duration.ofSeconds(10)).GET().build();
			String body = HTTP.send(req, HttpResponse.BodyHandlers.ofString()).body();
			String latest = JsonParser.parseString(body).getAsJsonObject().get("version").getAsString();

			if (!isNewer(latest, FemboyWare.VERSION)) return;

			// 2. MC slot from the full mod version string, e.g. "1.0.177+1.21.11" → "1.21.11"
			String fullVer = FabricLoader.getInstance().getModContainer(FemboyWare.NAME)
					.get().getMetadata().getVersion().getFriendlyString();
			String mc = fullVer.contains("+") ? fullVer.substring(fullVer.indexOf('+') + 1) : "1.21.11";

			// 3. download (or reuse a previous download of the same version)
			Path pendingDir = FabricLoader.getInstance().getGameDir()
					.resolve("femboyware").resolve("pending-update");
			Path pending = pendingDir.resolve("femboyware-" + latest + "+" + mc + ".jar");

			// clean up any older pending jars for a different version
			if (Files.isDirectory(pendingDir)) {
				try (DirectoryStream<Path> ds = Files.newDirectoryStream(pendingDir, "*.jar")) {
					for (Path old : ds) if (!old.equals(pending)) Files.deleteIfExists(old);
				}
			}

			if (!Files.exists(pending)) {
				Files.createDirectories(pendingDir);
				Path tmp = pending.resolveSibling(pending.getFileName() + ".tmp");
				try {
					HTTP.send(HttpRequest.newBuilder(URI.create(DOWNLOAD_URL + mc))
							.timeout(Duration.ofSeconds(90)).GET().build(),
							HttpResponse.BodyHandlers.ofFile(tmp));
					Files.move(tmp, pending, StandardCopyOption.REPLACE_EXISTING);
				} catch (Exception e) {
					Files.deleteIfExists(tmp);
					throw e;
				}
			}

			// 4. decide: auto-restart (not in a world) or toast + swap-on-exit (in a world)
			final Path pendingFinal = pending;
			final String latestFinal = latest;
			Minecraft minecraft = Minecraft.getInstance();
			if (minecraft != null) {
				minecraft.execute(() -> {
					if (minecraft.level == null) {
						// At main menu: collect launch info, register hook, and restart now.
						// ProcessHandle info must be read on the main thread while still healthy.
						scheduleInstall(pendingFinal, collectRelaunchInfo());
						System.exit(0);
					} else {
						// In a world: swap quietly after the user exits naturally.
						scheduleInstall(pendingFinal, null);
						Toasts.show("femboyware update ready",
								latestFinal + " will install on next launch");
					}
				});
			} else {
				scheduleInstall(pendingFinal, null);
			}

		} catch (Exception e) {
			FemboyWare.LOGGER.debug("Auto-update check failed: {}", e.getMessage());
		}
	}

	/** Snapshot the current process's java exe + all JVM arguments for the relaunch script. */
	private static String[] collectRelaunchInfo() {
		ProcessHandle.Info info = ProcessHandle.current().info();
		String exe = info.command().orElse(null);
		String[] args = info.arguments().orElse(null);
		if (exe == null || args == null || args.length == 0) return null;
		String[] result = new String[1 + args.length];
		result[0] = exe;
		System.arraycopy(args, 0, result, 1, args.length);
		return result;
	}

	/**
	 * Register a JVM shutdown hook that writes a PowerShell script and launches it detached.
	 * The script waits for this JVM's PID to die, swaps the jars, then optionally relaunches
	 * Minecraft using the same command line ({@code relaunchCmd[0]} = java exe,
	 * {@code relaunchCmd[1..]} = args; pass {@code null} to skip the relaunch).
	 */
	private static void scheduleInstall(Path pending, String[] relaunchCmd) {
		if (!hookRegistered.compareAndSet(false, true)) return;

		Path currentJar = FabricLoader.getInstance().getModContainer(FemboyWare.NAME)
				.get().getOrigin().getPaths().get(0).toAbsolutePath();
		Path newJar = currentJar.getParent().resolve(pending.getFileName());
		Path script = FabricLoader.getInstance().getGameDir()
				.resolve("femboyware").resolve("install-update.ps1");
		long pid = ProcessHandle.current().pid();

		Runtime.getRuntime().addShutdownHook(new Thread(() -> {
			try {
				StringBuilder ps = new StringBuilder();
				ps.append("$ErrorActionPreference = 'SilentlyContinue'\n");
				// wait until this JVM is fully gone (file locks released)
				ps.append("while (Get-Process -Id ").append(pid)
				  .append(" -EA SilentlyContinue) { Start-Sleep -Milliseconds 500 }\n");
				// swap jars
				ps.append("Copy-Item '").append(ps1q(pending.toAbsolutePath()))
				  .append("' '").append(ps1q(newJar)).append("' -Force\n");
				ps.append("Remove-Item '").append(ps1q(currentJar)).append("' -Force\n");
				ps.append("Remove-Item '").append(ps1q(pending.toAbsolutePath())).append("' -Force\n");
				// relaunch Minecraft with the original command line
				if (relaunchCmd != null) {
					ps.append("Start-Process '").append(ps1q(relaunchCmd[0])).append("'");
					if (relaunchCmd.length > 1) {
						ps.append(" -ArgumentList @(");
						for (int i = 1; i < relaunchCmd.length; i++) {
							if (i > 1) ps.append(", ");
							ps.append("'").append(ps1q(relaunchCmd[i])).append("'");
						}
						ps.append(")");
					}
					ps.append("\n");
				}
				ps.append("Remove-Item $MyInvocation.MyCommand.Path -Force -EA SilentlyContinue\n");

				Files.writeString(script, ps.toString());
				new ProcessBuilder("powershell.exe",
						"-WindowStyle", "Hidden",
						"-NonInteractive",
						"-ExecutionPolicy", "Bypass",
						"-File", script.toString())
						.start();
			} catch (IOException e) {
				FemboyWare.LOGGER.warn("Auto-update: couldn't write install script", e);
			}
		}, "femboyware-update-install"));
	}

	/** Escape a path/string for inside a single-quoted PowerShell string literal. */
	private static String ps1q(Object s) {
		return s.toString().replace("'", "''");
	}

	/**
	 * True if {@code femboyware/update.key} holds {@link #UPDATE_KEY}. Creates the file with the
	 * default key on first run (so a fresh install auto-updates); after that it is never written to,
	 * so a user who changes or empties it stays opted out for good.
	 */
	private static boolean keyMatches() {
		Path keyFile = FabricLoader.getInstance().getGameDir()
				.resolve("femboyware").resolve("update.key");
		try {
			if (!Files.exists(keyFile)) {
				Files.createDirectories(keyFile.getParent());
				Files.writeString(keyFile, UPDATE_KEY);
				return true;
			}
			return UPDATE_KEY.equals(Files.readString(keyFile).trim());
		} catch (IOException e) {
			FemboyWare.LOGGER.debug("Auto-update: couldn't read {}: {}", keyFile, e.getMessage());
			return false;
		}
	}

	/** Returns true if version string {@code a} is strictly newer than {@code b} (both "1.0.177" style). */
	static boolean isNewer(String a, String b) {
		try {
			String[] pa = a.split("\\.");
			String[] pb = b.split("\\.");
			int len = Math.max(pa.length, pb.length);
			for (int i = 0; i < len; i++) {
				int ia = i < pa.length ? Integer.parseInt(pa[i]) : 0;
				int ib = i < pb.length ? Integer.parseInt(pb[i]) : 0;
				if (ia != ib) return ia > ib;
			}
			return false;
		} catch (NumberFormatException e) {
			return false;
		}
	}
}
