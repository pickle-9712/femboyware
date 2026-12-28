package dev.femboyware.util;

import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Works a world's seed out from where its structures are and the hash of the seed the server sends.
 *
 * <p>Each structure's chunk comes from two random numbers that use only the seed's lower 48 bits.
 * Their remainders by 8 (or 4) depend on the lowest 20 bits alone, so those are found first, then
 * the 28 above them, then the top 16 from the hash. Plain Java: nothing here touches the game.
 */
public final class SeedSolver {
	/** Bits known about the seed's lowest 20 before it's worth trying. */
	public static final int LOW_NEEDED = 20;
	/** Leaving a find out only makes sense while the rest still pin the lowest 20 bits down. */
	private static final int LOW_WITHOUT_ONE = 24;
	/** With this many bits, one 48-bit answer is no accident even without the hash. */
	private static final int LOW_SURE = 36;
	/** Lower halves worth trying every top half of; more than this and it waits for another find. */
	private static final int MOST_HASHED = 15_000;
	/** Lowest halves worth searching above; each takes a second or so of one core. */
	private static final int MOST_LOWS = 24;

	private static final long MULTIPLIER = 0x5DEECE66DL;
	private static final long MASK = (1L << 48) - 1;
	private static final int LOW_BITS = 20;
	private static final int SLICE_BITS = 21;
	private static final int SLICES = 1 << (48 - LOW_BITS - SLICE_BITS);

	/** The structures it can use: how far apart they are, in chunks, and their salt. Same on every version we build for. */
	public enum Kind {
		DESERT_TEMPLE("Desert temple", 32, 8, 14357617),
		IGLOO("Igloo", 32, 8, 14357618),
		JUNGLE_TEMPLE("Jungle temple", 32, 8, 14357619),
		SWAMP_HUT("Swamp hut", 32, 8, 14357620),
		SHIPWRECK("Shipwreck", 24, 4, 165745295);

		public final String label;
		final int spacing;
		final int bound;
		final int salt;
		/** The bound's power of two: what the lowest 20 bits decide. */
		final int step;

		Kind(String label, int spacing, int separation, int salt) {
			this.label = label;
			this.spacing = spacing;
			this.bound = spacing - separation;
			this.salt = salt;
			this.step = Integer.lowestOneBit(bound);
		}

		public int lowBits() {
			return 2 * Integer.numberOfTrailingZeros(step);
		}

		/** Whether one can start in this chunk at all: each leaves a gap at the end of its region. */
		public boolean fits(int chunkX, int chunkZ) {
			return Math.floorMod(chunkX, spacing) < bound && Math.floorMod(chunkZ, spacing) < bound;
		}
	}

	public record Found(Kind kind, int chunkX, int chunkZ) {
	}

	public enum Outcome {
		/** The whole seed, checked against the hash. */
		SOLVED,
		/** Only the lower 48 bits: enough for structures, but the hash matched nothing (a server can send a made-up one). */
		LOWER_ONLY,
		/** Too many seeds still fit. */
		NEED_MORE,
		/** No seed fits: the server moved its structures, or several finds are wrong. */
		NO_FIT
	}

	/** {@code ignored} is a find that didn't fit with the others, or null. */
	public record Result(Outcome outcome, long seed, Found ignored) {
		static Result of(Outcome outcome) {
			return new Result(outcome, 0, null);
		}
	}

	private final List<Found> found;
	private final long hash;
	private final int threads;
	private final AtomicInteger done = new AtomicInteger();
	private volatile int total = 1;
	private volatile boolean cancelled;

	public SeedSolver(List<Found> found, long hash, int threads) {
		this.found = List.copyOf(found);
		this.hash = hash;
		this.threads = threads;
	}

	public static int lowBits(List<Found> found) {
		int bits = 0;
		for (Found f : found) bits += f.kind.lowBits();
		return bits;
	}

	public static boolean enough(List<Found> found) {
		return lowBits(found) >= LOW_NEEDED;
	}

	public void cancel() {
		cancelled = true;
	}

	/** How far through the current search it is, 0 to 1. */
	public float progress() {
		return Math.min(1, done.get() / (float) total);
	}

	/** Takes seconds: call it off the game's threads. Null when it was cancelled. */
	public Result solve() throws InterruptedException {
		ExecutorService pool = Executors.newFixedThreadPool(threads, task -> {
			Thread thread = new Thread(task, "femboyware seed cracker");
			thread.setDaemon(true);
			thread.setPriority(Thread.MIN_PRIORITY);
			return thread;
		});
		try {
			Result result = search(pool, found);
			// One find may be a player's copy, or from another world: try without each
			if (result.outcome == Outcome.NO_FIT) {
				for (Found out : found) {
					List<Found> rest = new ArrayList<>(found);
					rest.remove(out);
					if (cancelled || lowBits(rest) < LOW_WITHOUT_ONE) continue;
					Result without = search(pool, rest);
					if (without.outcome == Outcome.SOLVED) {
						result = new Result(Outcome.SOLVED, without.seed, out);
						break;
					}
					if (without.outcome == Outcome.NEED_MORE) result = without;
				}
			}
			return cancelled ? null : result;
		} finally {
			pool.shutdownNow();
			pool.awaitTermination(1, TimeUnit.SECONDS);
		}
	}

	private Result search(ExecutorService pool, List<Found> found) throws InterruptedException {
		int n = found.size();
		long[] base = new long[n];
		int[] bound = new int[n];
		int[] wantX = new int[n];
		int[] wantZ = new int[n];
		for (int i = 0; i < n; i++) {
			Found f = found.get(i);
			if (!f.kind.fits(f.chunkX, f.chunkZ)) return Result.of(Outcome.NO_FIT);
			int regionX = Math.floorDiv(f.chunkX, f.kind.spacing);
			int regionZ = Math.floorDiv(f.chunkZ, f.kind.spacing);
			base[i] = regionX * 341873128712L + regionZ * 132897987541L + f.kind.salt;
			bound[i] = f.kind.bound;
			wantX[i] = Math.floorMod(f.chunkX, f.kind.spacing);
			wantZ[i] = Math.floorMod(f.chunkZ, f.kind.spacing);
		}

		List<Integer> lows = new ArrayList<>();
		next:
		for (int low = 0; low < 1 << LOW_BITS; low++) {
			for (int i = 0; i < n; i++) {
				int step = found.get(i).kind.step - 1;
				long state = ((low + base[i]) ^ MULTIPLIER) * MULTIPLIER + 0xB;
				if (((state >>> 17) & step) != (wantX[i] & step)) continue next;
				state = state * MULTIPLIER + 0xB;
				if (((state >>> 17) & step) != (wantZ[i] & step)) continue next;
			}
			lows.add(low);
		}
		if (lows.isEmpty()) return Result.of(Outcome.NO_FIT);
		if (lows.size() > MOST_LOWS) return Result.of(Outcome.NEED_MORE);

		// The 28 bits above those
		List<Long> fitting = Collections.synchronizedList(new ArrayList<>());
		AtomicInteger count = new AtomicInteger();
		List<Runnable> tasks = new ArrayList<>();
		for (int low : lows) {
			for (int slice = 0; slice < SLICES; slice++) {
				long first = (long) slice << SLICE_BITS;
				tasks.add(() -> {
					for (long high = first; high < first + (1L << SLICE_BITS); high++) {
						if ((high & 0xFFFF) == 0 && (cancelled || count.get() > MOST_HASHED)) return;
						long seed = high << LOW_BITS | low;
						if (matches(seed, base, bound, wantX, wantZ) && count.incrementAndGet() <= MOST_HASHED) fitting.add(seed);
					}
				});
			}
		}
		run(pool, tasks);
		if (cancelled || count.get() > MOST_HASHED) return Result.of(Outcome.NEED_MORE);
		if (fitting.isEmpty()) return Result.of(Outcome.NO_FIT);

		// The top 16, from the hash
		AtomicReference<Long> answer = new AtomicReference<>();
		tasks.clear();
		for (long lower : fitting) {
			tasks.add(() -> {
				if (cancelled || answer.get() != null) return;
				MessageDigest sha = sha256();
				for (long top = 0; top < 1 << 16; top++) {
					if (hash(sha, top << 48 | lower) == hash) {
						answer.set(top << 48 | lower);
						return;
					}
				}
			});
		}
		run(pool, tasks);
		if (answer.get() != null) return new Result(Outcome.SOLVED, answer.get(), null);
		if (fitting.size() == 1 && lowBits(found) >= LOW_SURE) return new Result(Outcome.LOWER_ONLY, fitting.get(0), null);
		return Result.of(Outcome.NEED_MORE);
	}

	private void run(ExecutorService pool, List<Runnable> tasks) throws InterruptedException {
		done.set(0);
		total = Math.max(1, tasks.size());
		List<Future<?>> running = new ArrayList<>();
		for (Runnable task : tasks) {
			running.add(pool.submit(() -> {
				task.run();
				done.incrementAndGet();
			}));
		}
		for (Future<?> task : running) {
			try {
				task.get();
			} catch (ExecutionException e) {
				throw new IllegalStateException(e.getCause());
			}
		}
	}

	private static boolean matches(long seed, long[] base, int[] bound, int[] wantX, int[] wantZ) {
		for (int i = 0; i < base.length; i++) {
			long state = (((seed + base[i]) ^ MULTIPLIER) * MULTIPLIER + 0xB) & MASK;
			if ((int) (state >>> 17) % bound[i] != wantX[i]) return false;
			state = (state * MULTIPLIER + 0xB) & MASK;
			if ((int) (state >>> 17) % bound[i] != wantZ[i]) return false;
		}
		return true;
	}

	private static MessageDigest sha256() {
		try {
			return MessageDigest.getInstance("SHA-256");
		} catch (NoSuchAlgorithmException e) {
			throw new IllegalStateException(e);
		}
	}

	/** The hash the server sends: the first 8 bytes of the seed's SHA-256, lowest byte first both ways. */
	static long hash(MessageDigest sha, long seed) {
		byte[] bytes = new byte[8];
		for (int i = 0; i < 8; i++) bytes[i] = (byte) (seed >>> (8 * i));
		byte[] out = sha.digest(bytes);
		long value = 0;
		for (int i = 7; i >= 0; i--) value = value << 8 | (out[i] & 0xFF);
		return value;
	}
}
