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
import dev.femboyware.util.Mc;
import dev.femboyware.util.SeedSolver;
import dev.femboyware.util.SeedSolver.Found;
import dev.femboyware.util.StructureSpotter;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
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
	/** What it usually takes; now and then one more. */
	private static final int USUALLY = 5;

	private final SeedStore store = new SeedStore();
	private final BoolSetting announce = add(new BoolSetting("Announce Finds", "Tell you about each structure it finds", true));
	private final ChoiceSetting saved = add(new ChoiceSetting("Saved Seeds", "Seeds it has cracked, by server and DonutSMP goliath", NONE, this::savedLabels));
	private final ButtonSetting copy = add(new ButtonSetting("Copy Seed", "Copy the seed picked above", this::copyPicked));

	private final List<Found> fresh = new ArrayList<>();
	private final ChunkScanner<Boolean> scanner = new ChunkScanner<>(chunk -> {
		fresh.addAll(StructureSpotter.scan(chunk));
		return null;
	});
	private ClientLevel level;
	private SeedSolver solver;
	private SeedStore.World solving;
	/** How many structures each world had when it was last tried: no use trying again with the same ones. */
	private final Map<SeedStore.World, Integer> tried = new HashMap<>();

	public SeedCrackerModule() {
		super("Seed Cracker", "Works out the world's seed from about 5 temples, shipwrecks, swamp huts or igloos you fly past. "
			+ CommandManager.PREFIX + "seed shows and copies them", Category.WORLD);
	}

	@Override
	public String getInfo() {
		if (solver != null) return Math.round(solver.progress() * 100) + "%";
		SeedStore.World here = mc.level == null || !overworld() ? null : here();
		if (here == null) return null;
		return here.seed != null ? "cracked" : here.found.size() + "/" + USUALLY;
	}

	@Override
	protected void onDisable() {
		if (solver != null) solver.cancel();
		solver = null;
		if (solving != null) tried.remove(solving);
		solving = null;
		scanner.clear();
		fresh.clear();
		level = null;
	}

	@Override
	public void onTick() {
		if (mc.level != level) {
			level = mc.level;
			scanner.clear();
		}
		// The nether and end have no structures it can use
		if (!overworld()) return;
		SeedStore.World here = here();
		if (here == null || here.seed == null) {
			Long known = store.known(hash());
			if (known != null) cracked(store.get(server(), place(mc.player.getX(), mc.player.getZ()), hash()), known, true, null);
		}
		scanner.tick(mc.options.getEffectiveRenderDistance(), 4, 20_000);
		for (Found found : fresh) add(found);
		fresh.clear();
		if (solver == null) solveNext();
	}

	private void add(Found found) {
		int x = (found.chunkX() << 4) + 8;
		int z = (found.chunkZ() << 4) + 8;
		SeedStore.World world = store.find(server(), place(x, z), hash());
		if (world != null && (world.seed != null || world.found.contains(found))) return;
		world = store.get(server(), place(x, z), hash());
		world.found.add(found);
		store.save();
		if (announce.get()) {
			ChatUtil.info("Seed Cracker: " + found.kind().label.toLowerCase(Locale.ROOT) + " at " + x + ", " + z
				+ " (" + world.found.size() + " of about " + USUALLY + (world.place.isEmpty() ? "" : " for " + world.place) + ")");
		}
	}

	private void solveNext() {
		SeedStore.World world = here();
		if (world == null || world.seed != null || tried.getOrDefault(world, 0) == world.found.size()) return;
		List<Found> found = List.copyOf(world.found);
		if (!SeedSolver.enough(found)) return;
		tried.put(world, found.size());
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

	private void finished(SeedSolver job, SeedStore.World world, SeedSolver.Result result, int count) {
		if (solver != job) return;
		solver = null;
		solving = null;
		if (result == null) return;
		switch (result.outcome()) {
			case SOLVED -> cracked(world, result.seed(), true, result.ignored());
			case LOWER_ONLY -> cracked(world, result.seed(), false, null);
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
			ChatUtil.chat("Seed Cracker left out a " + ignored.kind().label.toLowerCase(Locale.ROOT) + " at " + ((ignored.chunkX() << 4) + 8) + ", " + ((ignored.chunkZ() << 4) + 8) + " that didn't fit");
		}
		show(world.label(), world);
	}

	// ---------------------------------------------------------------- where we are

	private static boolean overworld() {
		return mc.level.dimension() != Level.NETHER && mc.level.dimension() != Level.END;
	}

	private static long hash() {
		return ((BiomeManagerAccessor) mc.level.getBiomeManager()).femboyware$getSeedHash();
	}

	private static String server() {
		return DonutStaff.onDonut() ? "DonutSMP" : WaypointManager.currentWorld();
	}

	private static String place(double x, double z) {
		if (!DonutStaff.onDonut()) return "";
		DonutGoliaths.Goliath goliath = DonutGoliaths.at(x, z);
		return goliath == null ? "outside the map" : goliath.label();
	}

	private SeedStore.World here() {
		return mc.player == null ? null : store.find(server(), place(mc.player.getX(), mc.player.getZ()), hash());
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
		SeedStore.World here = mc.level == null || !overworld() ? null : here();
		switch (action) {
			case "" -> {
				if (here != null && here.seed != null) show(here.label(), here);
				else if (here != null) ChatUtil.info("Not cracked yet: " + here.found.size() + " of about " + USUALLY + " structures for " + here.label());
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
