package dev.femboyware.manager;

import com.google.gson.Gson;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.femboyware.FemboyWare;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;

/**
 * The config marketplace on femboyware.xyz: configs femboyware users posted for everyone else.
 * Posting sends {@link ConfigManager#snapshot(boolean)} with sharing on, so passwords stay home.
 * Each post comes back with a delete token, kept in femboyware/market-posts.json, so only the
 * poster can take it down. Every call runs off the game thread.
 */
public final class ConfigMarket {
	private static final String BASE = System.getProperty("femboyware.configs", "https://femboyware.xyz/configs");
	private static final int MAX_BODY = 512 * 1024;
	private static final Gson GSON = new Gson();
	private static final HttpClient HTTP = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(8)).build();

	public record Listing(String id, String name, String author, String description, int downloads) {
		public String label() {
			String text = name + " by " + author + " (" + downloads + (downloads == 1 ? " use" : " uses") + ")";
			if (!description.isEmpty()) text += " - " + (description.length() > 50 ? description.substring(0, 47) + "..." : description);
			return text;
		}
	}

	private ConfigMarket() {
	}

	private static HttpRequest.Builder request(String path) {
		return HttpRequest.newBuilder(URI.create(BASE + path)).timeout(Duration.ofSeconds(15)).header("User-Agent", "femboyware");
	}

	private static String check(HttpResponse<String> res) {
		if (res.statusCode() / 100 != 2) throw new IllegalStateException(res.body() == null || res.body().isBlank() ? "the site said " + res.statusCode() : res.body());
		if (res.body() != null && res.body().length() > MAX_BODY * 2) throw new IllegalStateException("the reply was too big");
		return res.body();
	}

	/** What's posted, most used first. */
	public static CompletableFuture<List<Listing>> list() {
		return HTTP.sendAsync(request("").GET().build(), HttpResponse.BodyHandlers.ofString()).thenApply(res -> {
			List<Listing> out = new ArrayList<>();
			for (JsonElement e : JsonParser.parseString(check(res)).getAsJsonArray()) {
				JsonObject o = e.getAsJsonObject();
				out.add(new Listing(str(o, "id"), str(o, "name"), str(o, "author"), str(o, "description"), o.has("downloads") ? o.get("downloads").getAsInt() : 0));
			}
			return out;
		});
	}

	/** One posted config, as a config.json-style object. */
	public static CompletableFuture<JsonObject> download(String id) {
		return HTTP.sendAsync(request("/" + id).GET().build(), HttpResponse.BodyHandlers.ofString())
			.thenApply(res -> JsonParser.parseString(check(res)).getAsJsonObject());
	}

	/** Posts {@code config} for everyone; the future gives the new post's id. */
	public static CompletableFuture<String> post(String name, String author, String description, JsonObject config) {
		JsonObject body = new JsonObject();
		body.addProperty("name", name);
		body.addProperty("author", author);
		body.addProperty("description", description);
		body.add("config", config);
		String json = GSON.toJson(body);
		if (json.length() > MAX_BODY) return CompletableFuture.failedFuture(new IllegalStateException("your config is too big to post"));
		HttpRequest req = request("").header("Content-Type", "application/json").POST(HttpRequest.BodyPublishers.ofString(json)).build();
		return HTTP.sendAsync(req, HttpResponse.BodyHandlers.ofString()).thenApply(res -> {
			JsonObject reply = JsonParser.parseString(check(res)).getAsJsonObject();
			String id = str(reply, "id");
			JsonObject tokens = tokens();
			tokens.addProperty(id, str(reply, "token"));
			saveTokens(tokens);
			return id;
		});
	}

	/** Whether this is one you posted (so you can delete it). */
	public static boolean mine(String id) {
		return tokens().has(id);
	}

	public static CompletableFuture<Void> delete(String id) {
		JsonObject tokens = tokens();
		if (!tokens.has(id)) return CompletableFuture.failedFuture(new IllegalStateException("that isn't one you posted"));
		HttpRequest req = request("/" + id).header("X-Delete-Token", tokens.get(id).getAsString()).DELETE().build();
		return HTTP.sendAsync(req, HttpResponse.BodyHandlers.ofString()).thenAccept(res -> {
			if (res.statusCode() != 404) check(res);
			JsonObject now = tokens();
			now.remove(id);
			saveTokens(now);
		});
	}

	/** Why a call failed, in a few words. */
	public static String reason(Throwable t) {
		while (t.getCause() != null && (t instanceof java.util.concurrent.CompletionException || t instanceof java.util.concurrent.ExecutionException)) t = t.getCause();
		if (t instanceof java.net.ConnectException || t instanceof java.net.http.HttpTimeoutException) return "couldn't reach femboyware.xyz";
		String message = t.getMessage();
		return message == null || message.isBlank() ? t.getClass().getSimpleName() : message;
	}

	private static String str(JsonObject o, String key) {
		return o.has(key) && !o.get(key).isJsonNull() ? o.get(key).getAsString() : "";
	}

	private static Path tokenFile() {
		return ConfigManager.profiles().getParent().resolve("market-posts.json");
	}

	private static synchronized JsonObject tokens() {
		try {
			if (Files.exists(tokenFile())) {
				JsonElement e = JsonParser.parseString(Files.readString(tokenFile()));
				if (e.isJsonObject()) return e.getAsJsonObject();
			}
		} catch (Exception e) {
			FemboyWare.LOGGER.warn("Couldn't read market-posts.json", e);
		}
		return new JsonObject();
	}

	private static synchronized void saveTokens(JsonObject tokens) {
		try {
			Files.createDirectories(tokenFile().getParent());
			Files.writeString(tokenFile(), GSON.toJson(tokens));
		} catch (Exception e) {
			FemboyWare.LOGGER.warn("Couldn't save market-posts.json", e);
		}
	}
}
