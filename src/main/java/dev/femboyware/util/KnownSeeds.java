package dev.femboyware.util;

import dev.femboyware.FemboyWare;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Seeds other people have already cracked: the public list SeedcrackerX's users fill in. It is only
 * ever downloaded; nothing about you, the server or what Seed Cracker finds is sent.
 */
public final class KnownSeeds {
	/** What the list has for DonutSMP itself. The first was sent in 38 times, February 2024 to December 2025. */
	public static final List<Long> DONUT = List.of(6608149111735331168L, 772447886366159497L, 1234567L, 1373359142587935003L, 95768354L);

	private static final URI LIST = URI.create("https://docs.google.com/spreadsheets/d/1tuQiE-0leW88em9OHbZnH-RFNhVqgoHhIt9WQbeqqWw/export?format=csv&gid=0");
	private static final HttpClient HTTP = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).followRedirects(HttpClient.Redirect.NORMAL).build();
	private static final Map<Long, Long> BY_HASH = new ConcurrentHashMap<>();
	private static boolean asked;

	static {
		for (long seed : DONUT) BY_HASH.put(SeedSolver.hash(seed), seed);
	}

	private KnownSeeds() {
	}

	/** The seed with this hash, or null. */
	public static Long byHash(long hash) {
		return BY_HASH.get(hash);
	}

	/** Gets the list in the background, once per launch. */
	public static void download() {
		if (asked) return;
		asked = true;
		HttpRequest request = HttpRequest.newBuilder(LIST).timeout(Duration.ofSeconds(30)).GET().build();
		HTTP.sendAsync(request, HttpResponse.BodyHandlers.ofLines()).thenAccept(response -> {
			if (response.statusCode() == 200) response.body().forEach(KnownSeeds::read);
			else FemboyWare.LOGGER.warn("Seed Cracker couldn't get the public seed list: {}", response.statusCode());
		}).exceptionally(e -> {
			FemboyWare.LOGGER.warn("Seed Cracker couldn't get the public seed list", e);
			return null;
		});
	}

	/** Address, dimension, seed with an L after it, version, user, date, hash. Anyone can add to it, so the hash is worked out again here. */
	private static void read(String line) {
		String[] row = line.split(",", 4);
		if (row.length < 4 || !row[2].endsWith("L")) return;
		try {
			long seed = Long.parseLong(row[2].substring(0, row[2].length() - 1));
			BY_HASH.put(SeedSolver.hash(seed), seed);
		} catch (NumberFormatException ignored) {
			// The heading, or a broken row
		}
	}
}
