package dev.femboyware.module.larp;

import dev.femboyware.FemboyWare;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.stream.Collectors;
import net.minecraft.client.Minecraft;

/**
 * Websites on the TV: opens the page in its own Edge or Chrome window (a separate profile, parked
 * off screen so it never covers the game) and hands that window to the TV to mirror. One page at
 * a time; going somewhere new replaces it.
 */
public final class TvBrowser {
	private static final List<String> EXES = List.of(
		"C:\\Program Files (x86)\\Microsoft\\Edge\\Application\\msedge.exe",
		"C:\\Program Files\\Microsoft\\Edge\\Application\\msedge.exe",
		"C:\\Program Files\\Google\\Chrome\\Application\\chrome.exe",
		"C:\\Program Files (x86)\\Google\\Chrome\\Application\\chrome.exe",
		System.getenv().getOrDefault("LOCALAPPDATA", "") + "\\Google\\Chrome\\Application\\chrome.exe",
		"C:\\Program Files\\BraveSoftware\\Brave-Browser\\Application\\brave.exe");

	private static Process process;
	private static final List<String> history = new ArrayList<>();
	private static String current;

	static {
		// Don't leave the hidden browser running after the game closes
		Runtime.getRuntime().addShutdownHook(new Thread(TvBrowser::close, "femboyware-tv-browser-close"));
	}

	private TvBrowser() {
	}

	/** Turns what you typed into a page: a link as it is, a bare domain with https, anything else a Google search. */
	public static String toUrl(String typed) {
		String t = typed.trim();
		if (t.isEmpty()) return null;
		if (t.matches("(?i)https?://\\S+")) return t;
		if (!t.contains(" ") && t.matches("[^/\\s]+\\.[a-zA-Z]{2,}(/\\S*)?")) return "https://" + t;
		return "https://www.google.com/search?q=" + URLEncoder.encode(t, StandardCharsets.UTF_8);
	}

	private static Path exe() {
		for (String path : EXES) {
			Path p = Path.of(path);
			if (Files.isRegularFile(p)) return p;
		}
		return null;
	}

	public static boolean open() {
		return process != null && process.isAlive();
	}

	public static String current() {
		return current;
	}

	public static boolean canGoBack() {
		return history.size() > 1;
	}

	/** Opens {@code url} on the TV. Null if it's on its way, or why not. */
	public static String go(String url, boolean remember) {
		if (!WindowMirror.supported()) return "Websites on the TV need Windows";
		Path exe = exe();
		if (exe == null) return "Couldn't find Edge or Chrome";
		close();
		try {
			Path profile = TvModule.folder().resolve("browser");
			Files.createDirectories(profile);
			process = new ProcessBuilder(exe.toString(),
				"--user-data-dir=" + profile.toAbsolutePath(),
				"--app=" + url,
				"--window-size=1280,720",
				"--window-position=-3000,0",
				"--no-first-run",
				"--no-default-browser-check",
				"--disable-features=CalculateNativeWinOcclusion",
				"--disable-backgrounding-occluded-windows",
				"--disable-renderer-backgrounding",
				"--autoplay-policy=no-user-gesture-required").start();
		} catch (Exception e) {
			FemboyWare.LOGGER.warn("Couldn't start the TV browser", e);
			return "Couldn't start the browser";
		}
		current = url;
		if (remember && (history.isEmpty() || !history.get(history.size() - 1).equals(url))) history.add(url);
		Process started = process;
		com.sun.jna.platform.win32.WinDef.HWND game = com.sun.jna.platform.win32.User32.INSTANCE.GetForegroundWindow();
		Thread waiter = new Thread(() -> waitForWindow(started, url, game), "femboyware-tv-browser");
		waiter.setDaemon(true);
		waiter.start();
		return null;
	}

	/** The page before this one. Null if it went, or why not. */
	public static String back() {
		if (history.size() < 2) return "Nothing to go back to";
		history.remove(history.size() - 1);
		return go(history.get(history.size() - 1), false);
	}

	public static String reload() {
		return current == null ? "No website open" : go(current, false);
	}

	/** Closes the browser window and forgets where it was. */
	public static void close() {
		if (process != null) {
			process.descendants().forEach(ProcessHandle::destroy);
			process.destroy();
		}
		process = null;
	}

	public static void forget() {
		close();
		history.clear();
		current = null;
	}

	/** Waits for the browser's window to show, then puts it on the TV and gives the game its focus back. */
	private static void waitForWindow(Process started, String url, com.sun.jna.platform.win32.WinDef.HWND game) {
		long until = System.currentTimeMillis() + 15000;
		while (System.currentTimeMillis() < until && started == process && started.isAlive()) {
			Set<Long> pids = started.descendants().map(ProcessHandle::pid).collect(Collectors.toSet());
			pids.add(started.pid());
			for (WindowMirror.Found found : WindowMirror.windows()) {
				if (!pids.contains((long) new WindowMirror(found.hwnd()).pid())) continue;
				Minecraft mc = Minecraft.getInstance();
				mc.execute(() -> {
					if (started != process) return;
					FemboyWare.getModules().get(TvModule.class).mirrorWindow(found, host(url));
					if (game != null) com.sun.jna.platform.win32.User32.INSTANCE.SetForegroundWindow(game);
				});
				return;
			}
			try {
				Thread.sleep(200);
			} catch (InterruptedException e) {
				return;
			}
		}
		if (started == process) Minecraft.getInstance().execute(() -> dev.femboyware.util.Mc.actionBar("The website didn't open"));
	}

	/** A short name for the page: its site, without www. */
	public static String host(String url) {
		try {
			String h = java.net.URI.create(url).getHost();
			if (h == null) return url;
			h = h.toLowerCase(Locale.ROOT);
			return h.startsWith("www.") ? h.substring(4) : h;
		} catch (IllegalArgumentException e) {
			return url;
		}
	}
}
