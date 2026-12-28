package dev.femboyware.module.donut;

import com.mojang.brigadier.tree.CommandNode;
import com.mojang.brigadier.tree.LiteralCommandNode;
import dev.femboyware.FemboyWare;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Deque;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.AbstractClientPlayer;

/**
 * Asks the server who's on the goliath you're standing on, by tab-completing names. A command made
 * for the whole network offers everyone online; one only that server knows about offers just the
 * people on it. This finds one of each by comparing their answers, then uses them. It only ever
 * asks for completions, the same as typing without pressing enter: no command is run.
 */
final class ShardProbe {
	private static final Minecraft mc = Minecraft.getInstance();
	/** At least this many names can't be one goliath. The server cuts lists off at 1000. */
	private static final int NETWORK = 200;
	private static final int SAMPLES = 8, MOST_COMMANDS = 90;
	private static final long GAP = 350, WAIT = 3000;
	private static final List<String> NETWORK_FIRST = List.of("tpahere", "tpa", "msg", "pay", "tell", "w", "stats", "friend");
	/** Likely ones first: a plugin that doesn't say what to offer gets the names on its own server. */
	private static final List<String> LOCAL_FIRST = List.of("msg", "tell", "w", "whisper", "m", "r", "stats", "ping", "ignore", "block", "duel", "trade", "report", "bounty", "team", "friend",
		"bal", "balance", "pay", "tpa", "help", "ah", "order", "orders", "settings", "shop", "sell", "home", "rules", "playtime", "seen", "list");

	private record Ask(String command, String partial, Consumer<List<String>> then) {
	}

	private final Deque<Ask> line = new ArrayDeque<>();
	private Ask current;
	private int key;
	private long askedAt, nextAt;

	/** Offers everyone online, and one that offers only who's here. Null until found. */
	private String network, local;
	private List<String> samples = List.of();
	private boolean looked;
	private final Map<String, String> verdicts = new LinkedHashMap<>();

	boolean ready() {
		return looked;
	}

	String local() {
		return local;
	}

	String network() {
		return network;
	}

	Map<String, String> verdicts() {
		return verdicts;
	}

	boolean busy() {
		return current != null || !line.isEmpty();
	}

	void stop() {
		line.clear();
		current = null;
		CompletionChannel.INSTANCE.clear(this);
	}

	/** Works out which commands to use. Takes up to a minute, once each time you join. */
	void learn() {
		stop();
		network = local = null;
		looked = false;
		verdicts.clear();
		samples = List.of();
		findNetwork(new ArrayDeque<>(NETWORK_FIRST));
	}

	private void findNetwork(Deque<String> left) {
		String command = left.poll();
		if (command == null) {
			// With nothing to compare to, a friends list could pass for a goliath
			looked = true;
			FemboyWare.LOGGER.info("Player Finder: no command offers everyone online");
			return;
		}
		ask(command, "a", names -> {
			if (names == null || names.size() < NETWORK) {
				findNetwork(left);
				return;
			}
			network = command;
			verdicts.put(command, "everyone");
			Set<String> near = near();
			List<String> far = new ArrayList<>();
			for (String name : names) if (!near.contains(CompletionChannel.core(name))) far.add(CompletionChannel.core(name));
			Collections.shuffle(far);
			samples = List.copyOf(far.subList(0, Math.min(SAMPLES, far.size())));
			findLocal(candidates());
		});
	}

	private void findLocal(Deque<String> left) {
		String command = left.poll();
		if (command == null) {
			looked = true;
			FemboyWare.LOGGER.info("Player Finder: network command {}, goliath command {}, answers {}", network, local, verdicts);
			return;
		}
		ask(command, "", all -> {
			if (all != null && !all.isEmpty()) {
				if (judge(command, all)) confirm(command, all.size(), left);
				else findLocal(left);
				return;
			}
			// Some offer nothing until you've typed a letter
			ask(command, self().substring(0, 1), some -> {
				if (some == null || some.isEmpty()) verdicts.put(command, some == null ? "no answer" : "nothing");
				else if (judge(command, some)) {
					confirm(command, some.size(), left);
					return;
				}
				findLocal(left);
			});
		});
	}

	/** Asks for three people who are most likely somewhere else: a short list can be everyone whose name starts with a rare letter. */
	private void confirm(String command, int size, Deque<String> left) {
		int[] state = {0, 0};
		List<String> three = samples.subList(0, Math.min(3, samples.size()));
		for (String name : three) {
			askFor(command, name, names -> {
				state[0]++;
				if (names == null || names.stream().anyMatch(one -> CompletionChannel.core(one).equals(name))) state[1]++;
				if (state[0] < three.size()) return;
				if (state[1] > 1) {
					verdicts.put(command, "everyone");
					findLocal(left);
					return;
				}
				verdicts.put(command, "this goliath (" + size + ")");
				local = command;
				findLocal(new ArrayDeque<>());
			});
		}
	}

	/** Whether {@code names} could be who's on this goliath: you or someone you can see is in it, but not people from all over. */
	private boolean judge(String command, List<String> names) {
		Set<String> offered = new HashSet<>();
		for (String name : names) offered.add(CompletionChannel.core(name));
		if (offered.size() >= NETWORK) {
			verdicts.put(command, "everyone");
			return false;
		}
		int elsewhere = 0;
		for (String name : samples) if (offered.contains(name)) elsewhere++;
		if (elsewhere > 1) {
			verdicts.put(command, "everyone");
			return false;
		}
		Set<String> here = near();
		boolean knows = here.stream().anyMatch(offered::contains);
		// Only ever offering your own name says nothing about anyone else
		offered.remove(self());
		if (!knows || offered.isEmpty()) {
			verdicts.put(command, "not players");
			return false;
		}
		return true;
	}

	/** Every command that takes something after its name, likeliest first. */
	private Deque<String> candidates() {
		List<String> found = new ArrayList<>();
		var connection = mc.getConnection();
		if (connection != null) {
			for (CommandNode<?> node : connection.getCommands().getRoot().getChildren()) {
				if (node instanceof LiteralCommandNode<?> && !node.getChildren().isEmpty()) found.add(node.getName());
			}
		}
		List<String> sorted = new ArrayList<>();
		for (String name : LOCAL_FIRST) if (found.contains(name)) sorted.add(name);
		for (String name : found) if (!sorted.contains(name)) sorted.add(name);
		sorted.remove(network);
		return new ArrayDeque<>(sorted.subList(0, Math.min(MOST_COMMANDS, sorted.size())));
	}

	private static String self() {
		return mc.player.getGameProfile().name().toLowerCase(Locale.ROOT);
	}

	/** You and everyone you can see: they're certainly on this goliath. */
	private static Set<String> near() {
		Set<String> names = new HashSet<>();
		names.add(self());
		for (AbstractClientPlayer player : mc.level.players()) if (player.getId() >= 0) names.add(CompletionChannel.core(player.getGameProfile().name()));
		return names;
	}

	/**
	 * Asks {@code command} about one player. Without the last letter: a server never offers what's
	 * already typed in full, so asking for the whole name would look like they aren't there.
	 */
	void askFor(String command, String name, Consumer<List<String>> then) {
		ask(command, name.substring(0, name.length() - 1), then);
	}

	/** Tab-completes {@code command} for {@code partial}; {@code then} gets the names, or null when the server doesn't answer. */
	void ask(String command, String partial, Consumer<List<String>> then) {
		line.add(new Ask(command, partial, then));
	}

	void tick() {
		long now = System.currentTimeMillis();
		if (current != null) {
			List<String> names = CompletionChannel.INSTANCE.poll(key);
			if (names == null && now - askedAt < WAIT) return;
			CompletionChannel.INSTANCE.forget(key);
			Ask done = current;
			current = null;
			nextAt = now + GAP;
			// Selectors like @a, amounts and options aren't players
			done.then.accept(names == null ? null : names.stream().filter(name -> name.matches("\\.?\\w{2,16}")).toList());
			return;
		}
		if (line.isEmpty() || now < nextAt) return;
		current = line.poll();
		askedAt = now;
		key = CompletionChannel.INSTANCE.fire(this, current.command + " " + current.partial, CompletionChannel.Form.SLASH);
	}
}
