package dev.femboyware.module.larp;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.blaze3d.platform.NativeImage;
import dev.femboyware.FemboyWare;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.File;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.WebSocket;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import javax.imageio.ImageIO;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.resources.Identifier;

/**
 * Your real Brave, on the laptop. The laptop talks to Brave the way its developer tools do: the tab
 * you're on streams its page as pictures, and your clicks, scrolling and typing on the laptop go
 * back into that tab.
 * <p>
 * With Main Brave on it's your everyday Brave, signed in to everything: tick "Allow remote
 * debugging" once at brave://inspect/#remote-debugging and Brave writes where to reach it into its
 * profile (DevToolsActivePort), and asks you to allow the laptop when it connects. Otherwise the
 * laptop starts a separate Brave with a profile of its own. Either way only this computer can
 * connect. While nothing on the laptop shows Brave the stream stops and the page goes back to its
 * own size; the link to Brave stays open so you aren't asked again.
 */
public final class BrowserMirror {
	/** The port the separate Brave is started on. */
	static final int PORT = 9333;
	static final Identifier TEXTURE = Identifier.fromNamespaceAndPath("femboyware", "dynamic/brave_mirror");

	enum State {
		STARTING,
		/** Brave isn't installed. */
		NOT_INSTALLED,
		/** Main Brave: not running, or running without remote debugging allowed. */
		MAIN_CLOSED, MAIN_NOT_ALLOWED,
		/** Separate Brave: not running. */
		CLOSED,
		LAUNCHING,
		/** Connecting; with the main Brave, waiting on you to click Allow in it. */
		CONNECTING,
		LIVE
	}

	record Tab(String id, String title, String url) {
	}

	private static final HttpClient HTTP = HttpClient.newBuilder().connectTimeout(Duration.ofMillis(1500)).build();
	private static final AtomicInteger IDS = new AtomicInteger();

	/** Whether to use your everyday Brave (set from the Phone module's Main Brave). */
	static volatile boolean main = true;

	private static volatile State state = State.STARTING;
	/** Brave's tabs, as it tells us about them, in the order they opened. */
	private static final Map<String, Tab> TARGETS = new LinkedHashMap<>();
	private static volatile List<Tab> tabs = List.of();
	/** The tab being shown (and its session on the link), and the one you picked in the Brave window. */
	private static volatile String attached, session, chosen;
	private static volatile String wantHost, wantOpen;
	private static volatile int wantW, wantH, appliedW, appliedH;
	private static volatile long wantedAt, launchedAt, newTabAt, connectStarted;
	private static volatile WebSocket socket;
	private static volatile boolean socketMain;
	private static CompletableFuture<WebSocket> connecting;
	private static CompletableFuture<?> sending = CompletableFuture.completedFuture(null);
	private static final Map<Integer, CompletableFuture<JsonObject>> REPLIES = new ConcurrentHashMap<>();
	private static Thread loop;

	/** The newest picture from Brave, decoded off the render thread; uploaded when drawn. */
	private static int[] framePixels;
	private static int frameW, frameH;
	private static volatile boolean fresh;
	/** The page's size in CSS pixels, for turning a spot on the picture into one on the page. */
	private static volatile float cssW = 1, cssH = 1;
	private static DynamicTexture texture;
	private static int texW, texH;
	private static volatile boolean showing;

	private BrowserMirror() {
	}

	// ---------------------------------------------------------------- what the laptop asks for

	/**
	 * Called every frame something on the laptop shows Brave, {@code w} by {@code h} CSS pixels:
	 * with a {@code host}, that site's tab (opening {@code open} if there isn't one), else your pick.
	 */
	static void want(String host, String open, int w, int h) {
		wantHost = host;
		wantOpen = open;
		wantW = Math.max(320, w);
		wantH = Math.max(240, h);
		wantedAt = System.currentTimeMillis();
		synchronized (BrowserMirror.class) {
			if (loop == null) {
				loop = new Thread(BrowserMirror::run, "femboyware-brave");
				loop.setDaemon(true);
				loop.start();
			}
		}
	}

	static State state() {
		return state;
	}

	static List<Tab> tabs() {
		return tabs;
	}

	static String attached() {
		return attached;
	}

	static Tab current() {
		String id = attached != null ? attached : chosen;
		for (Tab tab : tabs) if (tab.id().equals(id)) return tab;
		return null;
	}

	/** Uploads the newest picture if there is one; whether there's a picture of the tab to draw. */
	static boolean ready() {
		if (fresh) upload();
		return showing && session != null && texture != null;
	}

	static int width() {
		return texW;
	}

	static int height() {
		return texH;
	}

	// ---------------------------------------------------------------- the link to Brave

	private static void run() {
		while (true) {
			try {
				if (System.currentTimeMillis() - wantedAt > 2000) {
					if (session != null) detach();
					Thread.sleep(300);
					continue;
				}
				if (connected()) pick();
				Thread.sleep(200);
			} catch (InterruptedException e) {
				return;
			} catch (Exception e) {
				FemboyWare.LOGGER.debug("Brave mirror", e);
				try {
					Thread.sleep(1000);
				} catch (InterruptedException ignored) {
					return;
				}
			}
		}
	}

	/** Whether the link to Brave is up, connecting it if it can be. */
	private static boolean connected() throws Exception {
		if (socket != null && socketMain != main) disconnect();
		if (socket != null) {
			state = State.LIVE;
			return true;
		}
		if (connecting != null) {
			if (!connecting.isDone()) {
				state = State.CONNECTING;
				return false;
			}
			WebSocket ws = null;
			try {
				ws = connecting.getNow(null);
			} catch (Exception ignored) {
			}
			connecting = null;
			if (ws == null) return false;
			socket = ws;
			socketMain = main;
			sending = CompletableFuture.completedFuture(null);
			synchronized (TARGETS) {
				TARGETS.clear();
			}
			JsonObject discover = new JsonObject();
			discover.addProperty("discover", true);
			call("Target.setDiscoverTargets", discover, null);
			state = State.LIVE;
			return true;
		}
		if (bravePath() == null) {
			state = State.NOT_INSTALLED;
			return false;
		}
		String endpoint = main ? endpoint(mainProfile()) : separateEndpoint();
		if (endpoint == null) {
			boolean launching = System.currentTimeMillis() - launchedAt < 20000;
			state = launching ? State.LAUNCHING : !main ? State.CLOSED : braveRunning() ? State.MAIN_NOT_ALLOWED : State.MAIN_CLOSED;
			return false;
		}
		// Brave asks you to allow it, so the handshake can take as long as you do
		connectStarted = System.currentTimeMillis();
		state = State.CONNECTING;
		connecting = HTTP.newWebSocketBuilder().connectTimeout(Duration.ofSeconds(60)).buildAsync(URI.create(endpoint), new Listener());
		return false;
	}

	/** Where Brave says it can be reached, from the DevToolsActivePort file in its profile; null if it isn't listening. */
	private static String endpoint(File profile) {
		File file = new File(profile, "DevToolsActivePort");
		if (!file.isFile()) return null;
		try {
			List<String> lines = Files.readAllLines(file.toPath());
			if (lines.size() < 2) return null;
			int port = Integer.parseInt(lines.get(0).trim());
			// A file left from before Brave closed points nowhere: check something's listening
			try (java.net.Socket probe = new java.net.Socket()) {
				probe.connect(new java.net.InetSocketAddress("127.0.0.1", port), 400);
			}
			return "ws://127.0.0.1:" + port + lines.get(1).trim();
		} catch (Exception e) {
			return null;
		}
	}

	/** The separate Brave's address, asked of it on its port (it doesn't always write DevToolsActivePort). */
	private static String separateEndpoint() {
		String file = endpoint(separateProfile());
		if (file != null) return file;
		try {
			var request = java.net.http.HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + PORT + "/json/version")).timeout(Duration.ofSeconds(2)).GET().build();
			var response = HTTP.send(request, java.net.http.HttpResponse.BodyHandlers.ofString());
			if (response.statusCode() != 200) return null;
			return str(JsonParser.parseString(response.body()).getAsJsonObject(), "webSocketDebuggerUrl");
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
			return null;
		} catch (Exception e) {
			return null;
		}
	}

	private static void disconnect() {
		WebSocket ws = socket;
		socket = null;
		session = null;
		attached = null;
		showing = false;
		appliedW = appliedH = 0;
		if (ws != null) ws.sendClose(WebSocket.NORMAL_CLOSURE, "bye");
	}

	/** Shows the tab that's wanted, opening one if it has to. */
	private static void pick() throws Exception {
		List<Tab> list = tabs;
		String host = wantHost;
		Tab target = null;
		if (host != null) {
			for (Tab tab : list) if (tab.url().contains(host)) {
				target = tab;
				break;
			}
			if (target == null && System.currentTimeMillis() - newTabAt > 8000) open(wantOpen);
		} else {
			for (Tab tab : list) if (tab.id().equals(chosen)) target = tab;
			if (target == null) for (Tab tab : list) if (tab.id().equals(attached)) target = tab;
			if (target == null && !list.isEmpty()) target = list.get(list.size() - 1);
			if (target == null && System.currentTimeMillis() - newTabAt > 8000) open("https://search.brave.com/");
			if (target != null) chosen = target.id();
		}
		if (target != null && (!target.id().equals(attached) || session == null)) attach(target);
		if (session != null && (wantW != appliedW || wantH != appliedH)) viewport();
	}

	private static void attach(Tab tab) throws Exception {
		if (session != null) detach();
		JsonObject id = new JsonObject();
		id.addProperty("targetId", tab.id());
		call("Target.activateTarget", id, null);
		JsonObject attach = new JsonObject();
		attach.addProperty("targetId", tab.id());
		attach.addProperty("flatten", true);
		JsonObject result = call("Target.attachToTarget", attach, null).get(5, TimeUnit.SECONDS);
		if (result == null || !result.has("sessionId")) return;
		showing = false;
		session = result.get("sessionId").getAsString();
		attached = tab.id();
		viewport();
	}

	/** Lays the page out at the laptop window's size and streams it at that size. */
	private static void viewport() {
		int w = wantW, h = wantH;
		String s = session;
		JsonObject metrics = new JsonObject();
		metrics.addProperty("width", w);
		metrics.addProperty("height", h);
		metrics.addProperty("deviceScaleFactor", 1);
		metrics.addProperty("mobile", false);
		call("Emulation.setDeviceMetricsOverride", metrics, s);
		call("Page.stopScreencast", new JsonObject(), s);
		JsonObject cast = new JsonObject();
		cast.addProperty("format", "jpeg");
		cast.addProperty("quality", 80);
		cast.addProperty("maxWidth", w);
		cast.addProperty("maxHeight", h);
		cast.addProperty("everyNthFrame", 1);
		call("Page.startScreencast", cast, s);
		appliedW = w;
		appliedH = h;
	}

	/** Stops showing the tab: no stream, the page back at its own size, and off the tab. */
	private static void detach() {
		String s = session;
		if (s == null) return;
		call("Page.stopScreencast", new JsonObject(), s);
		call("Emulation.clearDeviceMetricsOverride", new JsonObject(), s);
		JsonObject p = new JsonObject();
		p.addProperty("sessionId", s);
		call("Target.detachFromTarget", p, null);
		session = null;
		attached = null;
		showing = false;
		appliedW = appliedH = 0;
	}

	private static void open(String url) {
		newTabAt = System.currentTimeMillis();
		JsonObject p = new JsonObject();
		p.addProperty("url", url);
		call("Target.createTarget", p, null).thenAccept(result -> {
			if (result != null && result.has("targetId")) chosen = result.get("targetId").getAsString();
		});
	}

	private static final class Listener implements WebSocket.Listener {
		private final StringBuilder text = new StringBuilder();

		@Override
		public CompletionStage<?> onText(WebSocket ws, CharSequence data, boolean last) {
			text.append(data);
			if (last) {
				String message = text.toString();
				text.setLength(0);
				try {
					handle(ws, message);
				} catch (Exception e) {
					FemboyWare.LOGGER.debug("Brave mirror message", e);
				}
			}
			ws.request(1);
			return null;
		}

		@Override
		public CompletionStage<?> onClose(WebSocket ws, int status, String reason) {
			lost(ws);
			return null;
		}

		@Override
		public void onError(WebSocket ws, Throwable error) {
			lost(ws);
		}
	}

	private static void lost(WebSocket ws) {
		if (socket != ws) return;
		socket = null;
		session = null;
		attached = null;
		showing = false;
		appliedW = appliedH = 0;
	}

	private static void handle(WebSocket ws, String message) throws Exception {
		JsonObject o = JsonParser.parseString(message).getAsJsonObject();
		if (o.has("id")) {
			CompletableFuture<JsonObject> reply = REPLIES.remove(o.get("id").getAsInt());
			if (reply != null) reply.complete(o.has("result") ? o.getAsJsonObject("result") : null);
			return;
		}
		String method = str(o, "method");
		JsonObject params = o.has("params") ? o.getAsJsonObject("params") : new JsonObject();
		switch (method) {
			case "Target.targetCreated", "Target.targetInfoChanged" -> target(params.getAsJsonObject("targetInfo"));
			case "Target.targetDestroyed" -> {
				synchronized (TARGETS) {
					TARGETS.remove(str(params, "targetId"));
					tabs = List.copyOf(TARGETS.values());
				}
			}
			case "Target.detachedFromTarget" -> {
				if (str(params, "sessionId").equals(session)) {
					session = null;
					attached = null;
					showing = false;
				}
			}
			case "Page.screencastFrame" -> frame(o, params);
			default -> {
			}
		}
	}

	private static void target(JsonObject info) {
		if (info == null || !"page".equals(str(info, "type"))) return;
		String url = str(info, "url");
		if (url.startsWith("devtools://") || url.startsWith("chrome-extension://")) return;
		synchronized (TARGETS) {
			TARGETS.put(str(info, "targetId"), new Tab(str(info, "targetId"), str(info, "title"), url));
			tabs = List.copyOf(TARGETS.values());
		}
	}

	private static void frame(JsonObject o, JsonObject params) throws Exception {
		String from = str(o, "sessionId");
		JsonObject ack = new JsonObject();
		ack.addProperty("sessionId", params.get("sessionId").getAsInt());
		call("Page.screencastFrameAck", ack, from);
		if (!from.equals(session)) return;
		JsonObject meta = params.getAsJsonObject("metadata");
		BufferedImage image = ImageIO.read(new ByteArrayInputStream(Base64.getDecoder().decode(params.get("data").getAsString())));
		if (image == null) return;
		int w = image.getWidth(), h = image.getHeight();
		int[] pixels = image.getRGB(0, 0, w, h, null, 0, w);
		cssW = meta.get("deviceWidth").getAsFloat();
		cssH = meta.get("deviceHeight").getAsFloat();
		synchronized (BrowserMirror.class) {
			framePixels = pixels;
			frameW = w;
			frameH = h;
			fresh = true;
		}
	}

	private static void upload() {
		int[] pixels;
		int w, h;
		synchronized (BrowserMirror.class) {
			pixels = framePixels;
			w = frameW;
			h = frameH;
			fresh = false;
		}
		if (pixels == null) return;
		Minecraft mc = Minecraft.getInstance();
		if (texture == null || texW != w || texH != h) {
			if (texture != null) mc.getTextureManager().release(TEXTURE);
			texture = new DynamicTexture(() -> "femboyware brave mirror", new NativeImage(w, h, false));
			mc.getTextureManager().register(TEXTURE, texture);
			texW = w;
			texH = h;
		}
		NativeImage image = texture.getPixels();
		if (image == null) return;
		for (int y = 0, i = 0; y < h; y++) for (int x = 0; x < w; x++, i++) image.setPixel(x, y, pixels[i] | 0xFF000000);
		texture.upload();
		showing = true;
	}

	/** Sends a command, on a tab's session or to Brave itself; its result when it answers. */
	private static CompletableFuture<JsonObject> call(String method, JsonObject params, String onSession) {
		WebSocket ws = socket;
		CompletableFuture<JsonObject> reply = new CompletableFuture<>();
		if (ws == null) {
			reply.complete(null);
			return reply;
		}
		int id = IDS.incrementAndGet();
		JsonObject message = new JsonObject();
		message.addProperty("id", id);
		message.addProperty("method", method);
		message.add("params", params);
		if (onSession != null) message.addProperty("sessionId", onSession);
		REPLIES.put(id, reply);
		reply.orTimeout(10, TimeUnit.SECONDS).whenComplete((r, e) -> REPLIES.remove(id));
		String text = message.toString();
		synchronized (BrowserMirror.class) {
			sending = sending.handle((a, b) -> null).thenCompose(x -> ws.sendText(text, true));
		}
		return reply;
	}

	/** A command for the tab being shown. */
	private static void send(String method, JsonObject params) {
		String s = session;
		if (s != null) call(method, params, s);
	}

	// ---------------------------------------------------------------- your input, into the tab

	/** A mouse event at {@code u, v} across the picture (0 to 1). */
	static void mouse(String type, double u, double v, String button, int buttons, int clicks) {
		JsonObject p = new JsonObject();
		p.addProperty("type", type);
		p.addProperty("x", u * cssW);
		p.addProperty("y", v * cssH);
		p.addProperty("button", button);
		p.addProperty("buttons", buttons);
		p.addProperty("clickCount", clicks);
		send("Input.dispatchMouseEvent", p);
	}

	static void wheel(double u, double v, double up) {
		JsonObject p = new JsonObject();
		p.addProperty("type", "mouseWheel");
		p.addProperty("x", u * cssW);
		p.addProperty("y", v * cssH);
		p.addProperty("deltaX", 0);
		p.addProperty("deltaY", -up * 100);
		send("Input.dispatchMouseEvent", p);
	}

	/** A key that isn't text (Enter, Backspace, arrows, shortcuts), pressed and let go. */
	static void key(String key, String code, int vk, int modifiers, String text, String command) {
		JsonObject down = new JsonObject();
		down.addProperty("type", text != null ? "keyDown" : "rawKeyDown");
		down.addProperty("key", key);
		down.addProperty("code", code);
		down.addProperty("windowsVirtualKeyCode", vk);
		down.addProperty("modifiers", modifiers);
		if (text != null) {
			down.addProperty("text", text);
			down.addProperty("unmodifiedText", text);
		}
		if (command != null) {
			JsonArray commands = new JsonArray();
			commands.add(command);
			down.add("commands", commands);
		}
		send("Input.dispatchKeyEvent", down);
		JsonObject up = new JsonObject();
		up.addProperty("type", "keyUp");
		up.addProperty("key", key);
		up.addProperty("code", code);
		up.addProperty("windowsVirtualKeyCode", vk);
		up.addProperty("modifiers", modifiers);
		send("Input.dispatchKeyEvent", up);
	}

	/** Text typed on the laptop, a character at a time, the way a keyboard would. */
	static void type(String text) {
		JsonObject down = new JsonObject();
		down.addProperty("type", "keyDown");
		down.addProperty("key", text);
		down.addProperty("text", text);
		down.addProperty("unmodifiedText", text);
		send("Input.dispatchKeyEvent", down);
		JsonObject up = new JsonObject();
		up.addProperty("type", "keyUp");
		up.addProperty("key", text);
		send("Input.dispatchKeyEvent", up);
	}

	/** What's typed in the address bar: an address, or else a Brave Search. */
	static void go(String typed) {
		String t = typed.trim();
		if (t.isEmpty()) return;
		String url;
		if (t.matches("(?i)[a-z][a-z0-9+.-]*://.*")) url = t;
		else if (!t.contains(" ") && (t.contains(".") || t.startsWith("localhost"))) url = "https://" + t;
		else url = "https://search.brave.com/search?q=" + URLEncoder.encode(t, StandardCharsets.UTF_8);
		JsonObject p = new JsonObject();
		p.addProperty("url", url);
		send("Page.navigate", p);
	}

	static void back() {
		script("history.back()");
	}

	static void forward() {
		script("history.forward()");
	}

	static void reload() {
		send("Page.reload", new JsonObject());
	}

	private static void script(String js) {
		JsonObject p = new JsonObject();
		p.addProperty("expression", js);
		send("Runtime.evaluate", p);
	}

	static void select(String id) {
		chosen = id;
	}

	static void newTab() {
		open("https://search.brave.com/");
	}

	static void close(String id) {
		JsonObject p = new JsonObject();
		p.addProperty("targetId", id);
		call("Target.closeTarget", p, null);
	}

	// ---------------------------------------------------------------- starting Brave

	/** Your everyday Brave's profile folder. */
	static File mainProfile() {
		String os = System.getProperty("os.name", "").toLowerCase(Locale.ROOT);
		String home = System.getProperty("user.home");
		if (os.contains("win")) return new File(System.getenv("LOCALAPPDATA"), "BraveSoftware/Brave-Browser/User Data");
		if (os.contains("mac")) return new File(home, "Library/Application Support/BraveSoftware/Brave-Browser");
		return new File(home, ".config/BraveSoftware/Brave-Browser");
	}

	static File separateProfile() {
		return new File(Minecraft.getInstance().gameDirectory, "femboyware/brave-profile");
	}

	/** Starts (or, if it's running, opens a tab in) your everyday Brave at {@code url}. */
	static void openMain(String url) {
		File brave = bravePath();
		if (brave == null) return;
		try {
			new ProcessBuilder(brave.getAbsolutePath(), url).redirectErrorStream(true).redirectOutput(ProcessBuilder.Redirect.DISCARD).start();
			launchedAt = System.currentTimeMillis();
		} catch (Exception e) {
			FemboyWare.LOGGER.warn("Couldn't open Brave", e);
		}
	}

	/** Starts the separate Brave with its port open and its own profile, in the game folder; it opens {@code url}. */
	static void launch(String url) {
		File brave = bravePath();
		if (brave == null) {
			state = State.NOT_INSTALLED;
			return;
		}
		File profile = separateProfile();
		profile.mkdirs();
		List<String> command = new ArrayList<>(List.of(brave.getAbsolutePath(),
			"--remote-debugging-port=" + PORT,
			"--user-data-dir=" + profile.getAbsolutePath(),
			"--no-first-run", "--no-default-browser-check",
			// Keep painting while the game covers its window, or the mirror would freeze
			"--disable-backgrounding-occluded-windows", "--disable-renderer-backgrounding",
			"--disable-background-timer-throttling", "--disable-features=CalculateNativeWinOcclusion"));
		if (url != null) command.add(url);
		try {
			new ProcessBuilder(command).redirectErrorStream(true).redirectOutput(ProcessBuilder.Redirect.DISCARD).start();
			launchedAt = System.currentTimeMillis();
			newTabAt = launchedAt;
			state = State.LAUNCHING;
		} catch (Exception e) {
			FemboyWare.LOGGER.warn("Couldn't start Brave", e);
		}
	}

	/** Whether Brave's running at all (its main profile is locked while it is). */
	private static boolean braveRunning() {
		try {
			return ProcessHandle.allProcesses().anyMatch(p -> p.info().command().map(c -> c.toLowerCase(Locale.ROOT).endsWith("brave.exe") || c.endsWith("/brave") || c.contains("Brave Browser")).orElse(false));
		} catch (Exception e) {
			return false;
		}
	}

	static File bravePath() {
		List<String> paths = new ArrayList<>();
		String os = System.getProperty("os.name", "").toLowerCase(Locale.ROOT);
		if (os.contains("win")) {
			for (String env : new String[]{"ProgramFiles", "ProgramFiles(x86)", "LOCALAPPDATA"}) {
				String base = System.getenv(env);
				if (base != null) paths.add(base + "\\BraveSoftware\\Brave-Browser\\Application\\brave.exe");
			}
		} else if (os.contains("mac")) {
			paths.add("/Applications/Brave Browser.app/Contents/MacOS/Brave Browser");
		} else {
			paths.addAll(List.of("/usr/bin/brave-browser", "/usr/bin/brave", "/snap/bin/brave", "/opt/brave.com/brave/brave"));
		}
		for (String path : paths) {
			File file = new File(path);
			if (file.isFile()) return file;
		}
		return null;
	}

	private static String str(JsonObject o, String key) {
		JsonElement e = o.get(key);
		return e == null || e.isJsonNull() ? "" : e.getAsString();
	}
}
