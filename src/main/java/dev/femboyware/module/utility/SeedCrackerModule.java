package dev.femboyware.module.utility;

import dev.femboyware.FemboyWare;
import dev.femboyware.manager.CommandManager;
import dev.femboyware.manager.SeedStore;
import dev.femboyware.manager.WaypointManager;
import dev.femboyware.mixin.BiomeManagerAccessor;
import dev.femboyware.module.Category;
import dev.femboyware.module.Module;
import dev.femboyware.setting.BoolSetting;
import dev.femboyware.setting.ButtonSetting;
import dev.femboyware.setting.ChoiceSetting;
import dev.femboyware.util.ChatUtil;
import dev.femboyware.util.ChunkScanner;
import dev.femboyware.util.DonutGoliaths;
import dev.femboyware.util.DonutStaff;
import dev.femboyware.util.KnownSeeds;
import dev.femboyware.util.Mc;
import dev.femboyware.util.SeedSolver;
import dev.femboyware.util.SeedSolver.Found;
import dev.femboyware.util.SeedSolver.Kind;
import dev.femboyware.util.StructureSpotter;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import net.minecraft.ChatFormatting;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.world.level.Level;

/**
 * Works out the world's seed from the structures you load (see {@link SeedSolver}) and keeps it
 * per server, or per goliath on DonutSMP.
 */
public class SeedCrackerModule extends Module {
	private static final String NONE = "None yet";
	/** How sure a find saved by an earlier session counts as, against a new one in the same region. */
	private static final double SAVED_SCORE = 0.6;

	private final SeedStore store = new SeedStore();
	private final BoolSetting announce = add(new BoolSetting("Announce Finds", "Tell you about each structure it finds", true));
	private final ChoiceSetting saved = add(new ChoiceSetting("Saved Seeds", "Seeds it has cracked, by server and DonutSMP goliath", NONE, this::savedLabels));
	private final BoolSetting publicList = add(new BoolSetting("Public Seed List", "Download the list of server seeds other people have cracked and check it first. Nothing is sent", true));
	private final ButtonSetting copy = add(new ButtonSetting("Copy Seed", "Copy the seed picked above", this::copyPicked));

	private final Map<Found, Double> fresh = new HashMap<>();
	private final Map<Found, Double> scores = new HashMap<>();
	/** Finds in one region that fit equally well, so there's no telling which is real. */
	private final Set<Found> disputed = new HashSet<>();
	private final ChunkScanner<Boolean> scanner = new ChunkScanner<>(chunk -> {
		StructureSpotter.scan(chunk).forEach((found, score) -> fresh.merge(found, score, Math::max));
		return null;
	});
	private ClientLevel level;
	private SeedSolver solver;
	private SeedStore.World solving;
	/** How many structures each world had when it was last tried: no use trying again with the same ones. */
	private final Map<SeedStore.World, Integer> tried = new HashMap<>();

	public SeedCrackerModule() {
		super("Seed Cracker", "Works out the world's seed from the structures you fly past, in any dimension, even half broken ones. Temples, huts, igloos, outposts, shipwrecks and the End's pillars tell it most; in the End, end cities and the pillars. "
			+ CommandManager.PREFIX + "seed shows and copies them", Category.WORLD);
	}

	@Override
	public String getInfo() {
		if (solver != null) return "solving " + Math.round(solver.progress() * 100) + "%";
		SeedStore.World here = mc.level == null ? null : here();
		if (here == null) return null;
		return here.seed != null ? "cracked" : (int) (SeedSolver.share(here.found) * 100) + "%, " + here.found.size() + " found";
	}

	@Override
	protected void onDisable() {
		if (solver != null) solver.cancel();
		solver = null;
		if (solving != null) tried.remove(solving);
		solving = null;
		scanner.clear();
		fresh.clear();
		disputed.clear();
		level = null;
	}

	@Override
	public void onTick() {
		if (mc.level != level) {
			level = mc.level;
			scanner.clear();
		}
		if (publicList.get()) KnownSeeds.download();
		SeedStore.World here = here();
		if (here == null || here.seed == null) {
			Long known = store.known(hash());
			if (known == null) known = KnownSeeds.byHash(hash());
			if (known != null) cracked(world(), known, true, null);
		}
		scanner.tick(mc.options.getEffectiveRenderDistance(), 4, 20_000);
		if (mc.level.dimension() == Level.END && mc.player.tickCount % 20 == 0) {
			Found pillars = StructureSpotter.endPillars();
			if (pillars != null) fresh.put(pillars, 1.0);
		}
		fresh.forEach(this::add);
		fresh.clear();
		if (solver == null) solveNext();
	}

	/** Everything loaded belongs to the server you're on, so it goes under your place, even from just over a border. */
	private void add(Found found, double score) {
		SeedStore.World world = here();
		if (disputed.contains(found) || world != null && (world.seed != null || world.found.contains(found))) return;
		world = world();
		// Only one of a kind starts in each region: keep whichever is more complete
		Found rival = world.found.stream().filter(other -> found.kind().sameRegion(found, other)).findFirst().orElse(null);
		if (rival != null) {
			double known = scores.getOrDefault(rival, SAVED_SCORE);
			boolean tie = Math.abs(known - score) < 0.03;
			if (!tie && known > score) return;
			world.found.remove(rival);
			tried.remove(world);
			if (tie) {
				disputed.add(rival);
				disputed.add(found);
				store.save();
				return;
			}
		}
		scores.put(found, score);
		world.found.add(found);
		store.save();
		if (announce.get()) {
			ChatUtil.info("Seed Cracker: " + describe(found) + " (" + (world.place.isEmpty() ? "" : world.place + ": ") + progress(world) + ")");
		}
	}

	private static String describe(Found found) {
		String name = found.kind().label;
		return found.kind() == Kind.END_PILLARS ? name : name + " at " + ((found.chunkX() << 4) + 8) + ", " + ((found.chunkZ() << 4) + 8);
	}

	private static String progress(SeedStore.World world) {
		String progress = world.found.size() + " found, " + (int) (SeedSolver.share(world.found) * 100) + "% of what it needs";
		if (!SeedSolver.needsLow(world.found)) return progress;
		// End cities match a seed it already knows, but a new one needs the pillars as well
		if (world.found.stream().anyMatch(f -> f.kind() == Kind.END_CITY)) {
			return progress + ". More end cities match a seed it already knows; for a new one fly over the End's middle (0, 0) so it can read the pillars";
		}
		// Portals, villages and the like can fill the other half, but never this one
		return world.found.size() >= 4 ? progress + ", still short of temples, huts, igloos, outposts, shipwrecks or ocean ruins" : progress;
	}

	private void solveNext() {
		SeedStore.World world = here();
		if (world == null || world.seed != null || tried.getOrDefault(world, 0) == world.found.size()) return;
		List<Found> found = List.copyOf(world.found);
		Long known = SeedSolver.recognise(found, known());
		if (known != null) {
			cracked(world, known, true, null);
			return;
		}
		tried.put(world, found.size());
		if (!SeedSolver.enough(found)) return;
		int threads = Math.clamp(Runtime.getRuntime().availableProcessors() / 2, 1, 8);
		SeedSolver job = new SeedSolver(found, world.hash, threads);
		solver = job;
		solving = world;
		Thread thread = new Thread(() -> {
			SeedSolver.Result result = null;
			try {
				result = job.solve();
			} catch (InterruptedException | RuntimeException e) {
				FemboyWare.LOGGER.error("Seed Cracker failed", e);
			}
			SeedSolver.Result done = result;
			mc.execute(() -> finished(job, world, done, found.size()));
		}, "femboyware seed cracker");
		thread.setDaemon(true);
		thread.start();
	}

	/** Seeds worth checking before searching: every one saved, and DonutSMP's old ones there. */
	private List<Long> known() {
		List<Long> known = new ArrayList<>();
		for (SeedStore.World world : store.cracked()) if (world.full) known.add(world.seed);
		if (DonutStaff.onDonut()) known.addAll(KnownSeeds.DONUT);
		return known;
	}

	private void finished(SeedSolver job, SeedStore.World world, SeedSolver.Result result, int count) {
		if (solver != job) return;
		solver = null;
		solving = null;
		if (result == null) return;
		switch (result.outcome()) {
			case SOLVED -> cracked(world, result.seed(), true, result.ignored());
			case LOWER_ONLY -> cracked(world, result.seed(), false, result.ignored());
			case NEED_MORE -> {
				if (announce.get()) ChatUtil.info("Seed Cracker: " + count + " structures still fit too many seeds, find another");
			}
			case NO_FIT -> {
				if (announce.get()) ChatUtil.info("Seed Cracker: no seed fits these " + count + " structures. More may sort out a wrong one; if not, the server has moved its structures. "
					+ CommandManager.PREFIX + "seed forget starts over");
			}
		}
	}

	private void cracked(SeedStore.World world, long seed, boolean full, Found ignored) {
		store.crack(world, seed, full);
		saved.set(labels().entrySet().stream().filter(entry -> entry.getValue() == world).map(Map.Entry::getKey).findFirst().orElse(NONE));
		if (ignored != null) {
			ChatUtil.chat("Seed Cracker left out one that didn't fit: " + describe(ignored));
		}
		show(world.label(), world);
	}

	// ---------------------------------------------------------------- where we are

	private static long hash() {
		return ((BiomeManagerAccessor) mc.level.getBiomeManager()).femboyware$getSeedHash();
	}

	private static String server() {
		return DonutStaff.onDonut() ? "DonutSMP" : WaypointManager.currentWorld();
	}

	/** The goliath you're on. Its nether and end are other maps, so those go by their own names. */
	private static String place() {
		if (!DonutStaff.onDonut()) return "";
		if (mc.level.dimension() == Level.NETHER) return "Nether";
		if (mc.level.dimension() == Level.END) return "End";
		DonutGoliaths.Goliath goliath = DonutGoliaths.at(mc.player.getX(), mc.player.getZ());
		return goliath == null ? "outside the map" : goliath.label();
	}

	/** Null if there's nothing about this place yet. */
	private SeedStore.World here() {
		return mc.player == null ? null : store.find(server(), place(), hash());
	}

	/** A world's seed. Not full when only its lower 48 bits are known. */
	public record Seed(long value, boolean full) {}

	/** The seed of where you are, or null if nothing knows it; works with this turned off too. */
	public Seed seedHere() {
		SeedStore.World here = here();
		if (here != null && here.seed != null) return new Seed(here.seed, here.full);
		Long known = store.known(hash());
		if (known == null) known = KnownSeeds.byHash(hash());
		if (known != null) return new Seed(known, true);
		if (DonutStaff.onDonut()) {
			// Every goliath checked so far had the same one, but the End's is another
			return mc.level.getMinY() == -64 ? new Seed(KnownSeeds.DONUT.getFirst(), true) : null;
		}
		SeedStore.World before = store.lastHidden(server());
		return before == null ? null : new Seed(before.seed, before.full);
	}

	private SeedStore.World world() {
		return store.get(server(), place(), hash());
	}

	// ---------------------------------------------------------------- getting them back

	/** Cracked worlds by name, newest first; an older seed for the same place gets a number. */
	private Map<String, SeedStore.World> labels() {
		Map<String, SeedStore.World> labels = new java.util.LinkedHashMap<>();
		for (SeedStore.World world : store.cracked()) {
			String label = world.label();
			for (int i = 2; labels.containsKey(label); i++) label = world.label() + " (older " + i + ")";
			labels.put(label, world);
		}
		return labels;
	}

	private List<String> savedLabels() {
		return store.cracked().isEmpty() ? List.of(NONE) : List.copyOf(labels().keySet());
	}

	private void copyPicked() {
		SeedStore.World world = labels().get(saved.get());
		if (world == null) {
			ChatUtil.info("Seed Cracker: no seed picked");
			return;
		}
		mc.keyboardHandler.setClipboard(Long.toString(world.seed));
		ChatUtil.info("Copied the seed of " + saved.get());
	}

	/** One seed in chat; clicking it copies it. */
	private void show(String label, SeedStore.World world) {
		String seed = Long.toString(world.seed);
		Mc.addChat(Component.literal(label + ": ").withStyle(ChatFormatting.WHITE)
			.append(Component.literal(seed).withStyle(style -> style.withColor(ChatFormatting.GREEN).withUnderlined(true).withClickEvent(new ClickEvent.CopyToClipboard(seed))))
			.append(Component.literal(world.full ? "  (click to copy)" : "  (click to copy; right for structures, not biomes: the server hides the rest)").withStyle(ChatFormatting.GRAY)));
	}

	public void command(String[] args) {
		String action = args.length > 1 ? String.join(" ", List.of(args).subList(1, args.length)).toLowerCase(Locale.ROOT) : "";
		SeedStore.World here = mc.level == null ? null : here();
		switch (action) {
			case "" -> {
				if (here != null && here.seed != null) show(here.label(), here);
				else if (here != null) ChatUtil.info("Not cracked yet: " + progress(here) + " for " + here.label());
				else ChatUtil.info("Nothing found here yet. " + CommandManager.PREFIX + "seed list shows every saved seed");
			}
			case "forget" -> {
				if (here == null) {
					ChatUtil.info("Nothing saved here");
					return;
				}
				if (solving == here) {
					solver.cancel();
					solver = null;
					solving = null;
				}
				tried.remove(here);
				disputed.clear();
				store.forget(here);
				scanner.clear();
				ChatUtil.info("Forgot the seed and structures of " + here.label());
			}
			default -> {
				// "list", or part of a name: .seed eu west 3
				int shown = 0;
				for (Map.Entry<String, SeedStore.World> entry : labels().entrySet()) {
					if (!action.equals("list") && !entry.getKey().toLowerCase(Locale.ROOT).contains(action)) continue;
					show(entry.getKey(), entry.getValue());
					shown++;
				}
				if (shown == 0) ChatUtil.info(action.equals("list") ? "No seeds cracked yet" : "No saved seed for \"" + action + "\"");
			}
		}
	}
}
