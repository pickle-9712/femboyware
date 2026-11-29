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
 * Checks femboyware.xyz on startup and auto-installs the latest jar on the next launch.
 * Downloads to .minecraft/femboyware/pending-update/; a .cmd shutdown script swaps it in
 * after the JVM exits on Windows (deletes old jar, moves new jar into mods folder).
 * No signature check: the site can only be deployed by the owner's Cloudflare account.
 */
public final class AutoUpdateManager {
	private static final String VERSION_URL = "https://femboyware.xyz/version";
	private static final String DOWNLOAD_URL = "https://femboyware.xyz/download/";
	private static final HttpClient HTTP = HttpClient.newBuilder()
			.connectTimeout(Duration.ofSeconds(10))
			.followRedirects(HttpClient.Redirect.NORMAL)
			.build();
	/** Guard so we only register one shutdown hook even if init() is called more than once. */
	private static final AtomicBoolean hookRegistered = new AtomicBoolean(false);

	private AutoUpdateManager() {}

	/** Kick off the async version check. Called from {@link FemboyWare#onInitializeClient()}. */
	public static void init() {
		CompletableFuture.runAsync(AutoUpdateManager::checkAndQueue);
	}

	private static void checkAndQueue() {
		try {
			// 1. ask the site what the latest version is
			HttpRequest req = HttpRequest.newBuilder(URI.create(VERSION_URL))
					.timeout(Duration.ofSeconds(10)).GET().build();
			String body = HTTP.send(req, HttpResponse.BodyHandlers.ofString()).body();
			String latest = JsonParser.parseString(body).getAsJsonObject().get("version").getAsString();

			if (!isNewer(latest, FemboyWare.VERSION)) return;

			// 2. MC slot from the full mod version string, e.g. "1.0.176+1.21.11" → "1.21.11"
			String fullVer = FabricLoader.getInstance().getModContainer(FemboyWare.NAME)
					.get().getMetadata().getVersion().getFriendlyString();
			String mc = fullVer.contains("+") ? fullVer.substring(fullVer.indexOf('+') + 1) : "1.21.11";

			// 3. where the downloaded jar will live
			Path pendingDir = FabricLoader.getInstance().getGameDir()
					.resolve("femboyware").resolve("pending-update");
			Path pending = pendingDir.resolve("femboyware-" + latest + "+" + mc + ".jar");

			// clean up any older pending jars for a different version
			if (Files.isDirectory(pendingDir)) {
				try (DirectoryStream<Path> ds = Files.newDirectoryStream(pendingDir, "*.jar")) {
					for (Path old : ds) {
						if (!old.equals(pending)) Files.deleteIfExists(old);
					}
				}
			}

			if (!Files.exists(pending)) {
				Files.createDirectories(pendingDir);
				HttpRequest dl = HttpRequest.newBuilder(URI.create(DOWNLOAD_URL + mc))
						.timeout(Duration.ofSeconds(60)).GET().build();
				Path tmp = pending.resolveSibling(pending.getFileName() + ".tmp");
				try {
					HTTP.send(dl, HttpResponse.BodyHandlers.ofFile(tmp));
					Files.move(tmp, pending, StandardCopyOption.REPLACE_EXISTING);
				} catch (Exception e) {
					Files.deleteIfExists(tmp);
					throw e;
				}
			}

			scheduleInstall(pending);
			notifyReady(latest);
		} catch (Exception e) {
			FemboyWare.LOGGER.debug("Auto-update check failed: {}", e.getMessage());
		}
	}

	/**
	 * Registers a JVM shutdown hook that writes a detached Windows .cmd script.
	 * The script waits for this JVM's PID to exit, then moves the pending jar
	 * into the mods folder and deletes the old one.
	 */
	private static void scheduleInstall(Path pending) {
		if (!hookRegistered.compareAndSet(false, true)) return;

		// current mod jar — first path of the mod's origin (the .jar in the mods folder)
		Path currentJar = FabricLoader.getInstance().getModContainer(FemboyWare.NAME)
				.get().getOrigin().getPaths().get(0).toAbsolutePath();
		Path modsDir = currentJar.getParent();
		Path newJar = modsDir.resolve(pending.getFileName());
		Path script = FabricLoader.getInstance().getGameDir()
				.resolve("femboyware").resolve("install-update.cmd");

		Runtime.getRuntime().addShutdownHook(new Thread(() -> {
			try {
				long pid = ProcessHandle.current().pid();
				// script: wait until this PID is gone, then swap the jar
				String cmd = "@echo off\r\n"
						+ ":wait\r\n"
						+ "tasklist /FI \"PID eq " + pid + "\" 2>NUL | find \"" + pid + "\" >NUL\r\n"
						+ "if not errorlevel 1 (timeout /t 1 /nobreak >NUL & goto wait)\r\n"
						+ "copy /Y \"" + pending.toAbsolutePath() + "\" \"" + newJar + "\"\r\n"
						+ "del \"" + currentJar + "\"\r\n"
						+ "del \"" + pending.toAbsolutePath() + "\"\r\n"
						+ "del \"%~f0\"\r\n";
				Files.writeString(script, cmd);
				// launch the script detached and minimised so it survives after the JVM exits
				new ProcessBuilder("cmd.exe", "/c", "start", "/min", "", script.toString()).start();
			} catch (IOException e) {
				FemboyWare.LOGGER.warn("Auto-update: couldn't write install script", e);
			}
		}, "femboyware-update-install"));
	}

	private static void notifyReady(String latest) {
		Minecraft mc = Minecraft.getInstance();
		if (mc != null) {
			mc.execute(() -> Toasts.show("femboyware update ready",
					latest + " will install on next launch"));
		}
	}

	/** Returns true if version string {@code a} is strictly newer than {@code b} (both "1.0.176" style). */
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
