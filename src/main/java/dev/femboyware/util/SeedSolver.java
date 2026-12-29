package dev.femboyware.util;

import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Random;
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
 * <p>Each structure's chunk comes from random numbers that use only the seed's lower 48 bits. Where
 * the range is a multiple of a power of two, the remainder depends on the lowest 20 bits alone, so
 * those are found first, then the 28 above them, then the top 16 from the hash. The End's pillars
 * give 16 bits of their own. Plain Java: nothing here touches the game.
 */
public final class SeedSolver {
	/** Bits known about the seed's lowest 20 before it's worth trying without the End's pillars. */
	private static final int LOW_NEEDED = 13;
	/** Bits known altogether before it's worth trying: fewer leave too many lower halves to hash. */
	private static final double BITS_NEEDED = 36;
	/** With this many bits, one 48-bit answer is no accident even without the hash. */
	private static final double BITS_SURE = 58;
	/** Bits beyond the list's own size to recognise a seed on it: a wrong one fits by chance once in 16,000. */
	private static final double BITS_KNOWN = 14;
	/** Lower halves worth trying every top half of; more than this and it waits for another find. */
	private static final int MOST_HASHED = 15_000;
	/** Lowest parts worth searching above; each takes a second or so of one core. */
	private static final int MOST_LOWS = 200;
	/** The same when it's trying again without one of the finds. */
	private static final int MOST_LOWS_AGAIN = 24;

	private static final long MULTIPLIER = 0x5DEECE66DL;
	private static final long MASK = (1L << 48) - 1;
	private static final int LOW_BITS = 20;
	private static final int SLICE_BITS = 21;
	/** Buried treasure is in one chunk of a hundred. */
	private static final int TREASURE = (int) (0.01F * (1 << 24));

	private enum Shape {
		/** Anywhere in its part of the region. */
		LINEAR,
		/** The middle of two tries, so more often near the middle. */
		TRIANGULAR,
		/** Any chunk, by chance. */
		CHANCE,
		/** Not a structure: the order of the End's ten pillar heights, kept as two halves of five digits. */
		PILLARS
	}

	/** What it can use: how far apart they are, in chunks, and their salt. Same on every version we build for. */
	public enum Kind {
		DESERT_TEMPLE("Desert temple", 32, 8, 14357617),
		IGLOO("Igloo", 32, 8, 14357618),
		JUNGLE_TEMPLE("Jungle temple", 32, 8, 14357619),
		SWAMP_HUT("Swamp hut", 32, 8, 14357620),
		SHIPWRECK("Shipwreck", 24, 4, 165745295),
		OCEAN_RUIN("Ocean ruin", 20, 8, 14357621),
		OUTPOST("Pillager outpost", 32, 8, 165745296),
		VILLAGE("Village", 34, 8, 10387312),
		ABANDONED_CAMP("Abandoned camp", 37, 8, 91231127),
		RUINED_PORTAL("Ruined portal", 40, 15, 34222645),
		ANCIENT_CITY("Ancient city", 24, 8, 20083232),
		TRAIL_RUINS("Trail ruins", 34, 8, 83469867),
		TRIAL_CHAMBERS("Trial chambers", 34, 12, 94251327),
		/** Fortresses and bastions share one grid. */
		NETHER_COMPLEX("Fortress or bastion", 27, 4, 30084232),
		MONUMENT("Ocean monument", 32, 5, 10387313, Shape.TRIANGULAR),
		MANSION("Woodland mansion", 80, 20, 10387319, Shape.TRIANGULAR),
		END_CITY("End city", 20, 11, 10387313, Shape.TRIANGULAR),
		BURIED_TREASURE("Buried treasure", 1, 0, 10387320, Shape.CHANCE),
		END_PILLARS("End pillars", 1, 0, 0, Shape.PILLARS);

		public final String label;
		final int spacing;
		final int bound;
		final int salt;
		final Shape shape;
		/** The bound's power of two: what the lowest 20 bits decide. */
		final int step;

		Kind(String label, int spacing, int separation, int salt) {
			this(label, spacing, separation, salt, Shape.LINEAR);
		}

		Kind(String label, int spacing, int separation, int salt, Shape shape) {
			this.label = label;
			this.spacing = spacing;
			this.bound = spacing - separation;
			this.salt = salt;
			this.shape = shape;
			// A bound that is itself a power of two is read from the top bits instead
			this.step = shape != Shape.LINEAR || Integer.bitCount(bound) == 1 ? 1 : Integer.lowestOneBit(bound);
		}

		int lowBits() {
			return shape == Shape.PILLARS ? 4 : 2 * Integer.numberOfTrailingZeros(step);
		}

		/** How many bits of the seed one gives away. */
		double bits() {
			return switch (shape) {
				case LINEAR -> 2 * Math.log(bound) / Math.log(2);
				case TRIANGULAR -> 2 * Math.log(bound) / Math.log(2) - 0.6;
				case CHANCE -> 6.6;
				case PILLARS -> 16;
			};
		}

		/** Whether one can start in this chunk at all: each leaves a gap at the end of its region. */
		public boolean fits(int chunkX, int chunkZ) {
			return Math.floorMod(chunkX, spacing) < Math.max(1, bound) && Math.floorMod(chunkZ, spacing) < Math.max(1, bound);
		}

		/** Whether two of these can't both be real: a region has only one. */
		public boolean sameRegion(Found a, Found b) {
			if (a.kind != this || b.kind != this) return false;
			if (shape == Shape.PILLARS) return true;
			return Math.floorDiv(a.chunkX, spacing) == Math.floorDiv(b.chunkX, spacing) && Math.floorDiv(a.chunkZ, spacing) == Math.floorDiv(b.chunkZ, spacing);
		}
	}

	public record Found(Kind kind, int chunkX, int chunkZ) {
		/** How rare it is for a seed to put it just here, in bits: a spot near the middle of a triangular region says less. */
		double bitsHere() {
			if (kind.shape != Shape.TRIANGULAR) return kind.bits();
			return -log2(triangular(Math.floorMod(chunkX, kind.spacing))) - log2(triangular(Math.floorMod(chunkZ, kind.spacing)));
		}

		/** The chance two tries averaged land on {@code at}. */
		private double triangular(int at) {
			int bound = kind.bound;
			int ways = 0;
			for (int a = 0; a < bound; a++) for (int b = 0; b < bound; b++) if ((a + b) / 2 == at) ways++;
			return Math.max(1, ways) / (double) (bound * bound);
		}

		private static double log2(double value) {
			return Math.log(value) / Math.log(2);
		}

		/** {@code order}: which of the ten heights, shortest 0, each pillar has. */
		public static Found pillars(int[] order) {
			int[] halves = new int[2];
			for (int i = 0; i < 10; i++) halves[i / 5] = halves[i / 5] * 10 + order[i];
			return new Found(Kind.END_PILLARS, halves[0], halves[1]);
		}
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

	private static double bits(Collection<Found> found) {
		double bits = 0;
		for (Found f : found) bits += f.kind.bits();
		return bits;
	}

	private static int lowBits(Collection<Found> found) {
		int bits = 0;
		for (Found f : found) bits += f.kind.lowBits();
		return bits;
	}

	private static boolean hasPillars(Collection<Found> found) {
		return found.stream().anyMatch(f -> f.kind == Kind.END_PILLARS);
	}

	/** Whether these are worth trying, though it may take another. */
	public static boolean enough(Collection<Found> found) {
		return bits(found) >= BITS_NEEDED && !needsLow(found);
	}

	/** Whether it's short of the kinds that say something about the lowest bits. */
	public static boolean needsLow(Collection<Found> found) {
		return !hasPillars(found) && lowBits(found) < LOW_NEEDED;
	}

	/** How much of what it needs these give it, 0 to 1. */
	public static float share(Collection<Found> found) {
		double low = hasPillars(found) ? 1 : Math.min(1, lowBits(found) / (double) LOW_NEEDED);
		return (float) ((low + Math.min(1, bits(found) / BITS_NEEDED)) / 2);
	}

	public void cancel() {
		cancelled = true;
	}

	/** How far through the current search it is, 0 to 1. */
	public float progress() {
		return Math.min(1, done.get() / (float) total);
	}

	/** The one of {@code seeds} these structures come from, or null. Quick: no search. */
	public static Long recognise(Collection<Found> found, Collection<Long> seeds) {
		List<Long> distinct = seeds.stream().distinct().toList();
		if (distinct.isEmpty()) return null;
		// One in five may be a player's copy, so those don't count towards being sure
		int wrong = found.size() / 5;
		double[] each = found.stream().mapToDouble(Found::bitsHere).sorted().toArray();
		double sure = 0;
		for (int i = 0; i < each.length - wrong; i++) sure += each[i];
		if (sure < BITS_KNOWN + Math.log(distinct.size()) / Math.log(2)) return null;
		return match(found, distinct, wrong);
	}

	private static Long match(Collection<Found> found, List<Long> seeds, int wrong) {
		List<Puzzle> each = found.stream().map(f -> new Puzzle(List.of(f))).toList();
		for (long seed : seeds) {
			int misses = 0;
			for (Puzzle one : each) if (!one.matches(seed)) misses++;
			if (misses <= wrong) return seed;
		}
		return null;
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
			Result result = search(pool, found, MOST_LOWS);
			// One find may be a player's copy, or from another world: try without each
			if (result.outcome == Outcome.NO_FIT) {
				for (Found out : found) {
					List<Found> rest = new ArrayList<>(found);
					rest.remove(out);
					if (cancelled || !enough(rest)) continue;
					Result without = search(pool, rest, MOST_LOWS_AGAIN);
					if (without.outcome == Outcome.SOLVED || without.outcome == Outcome.LOWER_ONLY) {
						result = new Result(without.outcome, without.seed, out);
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

	private Result search(ExecutorService pool, List<Found> found, int mostLows) throws InterruptedException {
		for (Found f : found) if (!f.kind.fits(f.chunkX, f.chunkZ)) return Result.of(Outcome.NO_FIT);
		Puzzle puzzle = new Puzzle(found);

		int[] lows = new int[1 << LOW_BITS];
		int lowCount = 0;
		for (int low = 0; low < 1 << LOW_BITS; low++) if (puzzle.lowMatches(low)) lows[lowCount++] = low;
		if (lowCount == 0) return Result.of(Outcome.NO_FIT);

		List<Long> fitting = Collections.synchronizedList(new ArrayList<>());
		AtomicInteger count = new AtomicInteger();
		List<Runnable> tasks = new ArrayList<>();
		if (puzzle.pillars != null) {
			// The pillars settle 16 of the lowest 32 bits, which leaves few enough to try them all
			for (int i = 0; i < lowCount; i += 64) {
				int[] some = Arrays.copyOfRange(lows, i, Math.min(lowCount, i + 64));
				tasks.add(() -> {
					for (int low : some) {
						if (cancelled || count.get() > MOST_HASHED) return;
						for (long middle = 0; middle < 1 << 32 - LOW_BITS; middle++) {
							long lower = middle << LOW_BITS | low;
							if (!puzzle.pillarsMatch(lower)) continue;
							for (long high = 0; high < 1 << 16; high++) keep(puzzle, high << 32 | lower, fitting, count);
						}
					}
				});
			}
		} else {
			if (lowCount > mostLows) return Result.of(Outcome.NEED_MORE);
			// The 28 bits above those
			for (int i = 0; i < lowCount; i++) {
				int low = lows[i];
				for (long slice = 0; slice < 1 << 48 - LOW_BITS - SLICE_BITS; slice++) {
					long first = slice << SLICE_BITS;
					tasks.add(() -> {
						for (long high = first; high < first + (1L << SLICE_BITS); high++) {
							if ((high & 0xFFFF) == 0 && (cancelled || count.get() > MOST_HASHED)) return;
							keep(puzzle, high << LOW_BITS | low, fitting, count);
						}
					});
				}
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
		if (fitting.size() == 1 && bits(found) >= BITS_SURE) return new Result(Outcome.LOWER_ONLY, fitting.get(0), null);
		return Result.of(Outcome.NEED_MORE);
	}

	private static void keep(Puzzle puzzle, long seed, List<Long> fitting, AtomicInteger count) {
		if (puzzle.matches(seed) && count.incrementAndGet() <= MOST_HASHED) fitting.add(seed);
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

	/** The finds laid out for checking millions of seeds a second. */
	private static final class Puzzle {
		private final int size;
		private final Shape[] shape;
		private final long[] base;
		private final int[] bound;
		private final int[] step;
		private final int[] wantX;
		private final int[] wantZ;
		/** Which of the 65536 pillar seeds give the heights seen, or null without the pillars. */
		private final boolean[] pillars;
		private final boolean[] pillarsLow = new boolean[16];

		Puzzle(List<Found> all) {
			// The pickiest first, so most seeds fail at once
			List<Found> found = all.stream().filter(f -> f.kind.shape != Shape.PILLARS)
				.sorted(Comparator.comparingInt((Found f) -> f.kind.shape.ordinal()).thenComparingInt(f -> -f.kind.bound)).toList();
			size = found.size();
			shape = new Shape[size];
			base = new long[size];
			bound = new int[size];
			step = new int[size];
			wantX = new int[size];
			wantZ = new int[size];
			for (int i = 0; i < size; i++) {
				Found f = found.get(i);
				Kind kind = f.kind;
				shape[i] = kind.shape;
				base[i] = Math.floorDiv(f.chunkX, kind.spacing) * 341873128712L + Math.floorDiv(f.chunkZ, kind.spacing) * 132897987541L + kind.salt;
				bound[i] = kind.bound;
				step[i] = kind.step - 1;
				wantX[i] = Math.floorMod(f.chunkX, kind.spacing);
				wantZ[i] = Math.floorMod(f.chunkZ, kind.spacing);
			}
			Found seen = all.stream().filter(f -> f.kind.shape == Shape.PILLARS).findFirst().orElse(null);
			pillars = seen == null ? null : new boolean[1 << 16];
			if (seen == null) return;
			for (int seed = 0; seed < 1 << 16; seed++) {
				List<Integer> order = new ArrayList<>(List.of(0, 1, 2, 3, 4, 5, 6, 7, 8, 9));
				Collections.shuffle(order, new Random(seed));
				if (!Found.pillars(order.stream().mapToInt(Integer::intValue).toArray()).equals(seen)) continue;
				pillars[seed] = true;
				pillarsLow[seed & 15] = true;
			}
		}

		boolean lowMatches(long low) {
			if (pillars != null && !pillarsLow[pillarSeed(low) & 15]) return false;
			for (int i = 0; i < size; i++) {
				if (step[i] == 0) continue;
				long state = ((low + base[i]) ^ MULTIPLIER) * MULTIPLIER + 0xB;
				if (((state >>> 17) & step[i]) != (wantX[i] & step[i])) return false;
				state = state * MULTIPLIER + 0xB;
				if (((state >>> 17) & step[i]) != (wantZ[i] & step[i])) return false;
			}
			return true;
		}

		/** Needs only the seed's lowest 32 bits. */
		boolean pillarsMatch(long seed) {
			return pillars[pillarSeed(seed)];
		}

		private static int pillarSeed(long seed) {
			long state = (seed ^ MULTIPLIER) * MULTIPLIER + 0xB;
			return (int) ((state * MULTIPLIER + 0xB) >>> 16) & 0xFFFF;
		}

		boolean matches(long seed) {
			for (int i = 0; i < size; i++) {
				long state = next((seed + base[i]) ^ MULTIPLIER);
				if (shape[i] == Shape.CHANCE) {
					if (state >>> 24 > TREASURE) return false;
					continue;
				}
				int x = upTo(state, bound[i]);
				if (shape[i] == Shape.TRIANGULAR) {
					state = next(state);
					x = (x + upTo(state, bound[i])) / 2;
				}
				if (x != wantX[i]) return false;
				state = next(state);
				int z = upTo(state, bound[i]);
				if (shape[i] == Shape.TRIANGULAR) z = (z + upTo(next(state), bound[i])) / 2;
				if (z != wantZ[i]) return false;
			}
			return pillars == null || pillarsMatch(seed);
		}

		private static long next(long state) {
			return (state * MULTIPLIER + 0xB) & MASK;
		}

		/** Random.nextInt(bound), which reads a power of two from the top bits. */
		private static int upTo(long state, int bound) {
			int value = (int) (state >>> 17);
			return (bound & bound - 1) == 0 ? (int) ((long) bound * value >> 31) : value % bound;
		}
	}

	private static MessageDigest sha256() {
		try {
			return MessageDigest.getInstance("SHA-256");
		} catch (NoSuchAlgorithmException e) {
			throw new IllegalStateException(e);
		}
	}

	/** The hash a server with this seed sends. */
	public static long hash(long seed) {
		return hash(sha256(), seed);
	}

	/** The first 8 bytes of the seed's SHA-256, lowest byte first both ways. */
	private static long hash(MessageDigest sha, long seed) {
		byte[] bytes = new byte[8];
		for (int i = 0; i < 8; i++) bytes[i] = (byte) (seed >>> (8 * i));
		byte[] out = sha.digest(bytes);
		long value = 0;
		for (int i = 7; i >= 0; i--) value = value << 8 | (out[i] & 0xFF);
		return value;
	}
}
