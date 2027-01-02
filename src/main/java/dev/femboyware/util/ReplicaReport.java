package dev.femboyware.util;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.BufferedReader;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * Reads a Module Replicator recording back and says what stands out: how fast, how far, how quickly after
 * what, and in which order, each with how sure the numbers make it. Needs nothing but the file.
 */
public final class ReplicaReport {
	/** Two things this close came out of the same server tick. */
	private static final double SAME_TICK = 12;
	private static final double COMBO_GAP = 300;

	private final String name;
	private final StringBuilder text = new StringBuilder();
	private final List<String> highlights = new ArrayList<>();

	private ReplicaReport(String name) {
		this.name = name;
	}

	public String name() {
		return name;
	}

	public String text() {
		return text.toString();
	}

	/** The few lines worth putting in chat. */
	public List<String> highlights() {
		return highlights.isEmpty() ? List.of("Nothing much to go on: record them for longer, while they fight") : highlights;
	}

	/** A pile of numbers of the same kind. */
	private static final class Numbers {
		private final List<Double> all = new ArrayList<>();
		private boolean sorted = true;

		void add(double value) {
			all.add(value);
			sorted = false;
		}

		int size() {
			return all.size();
		}

		/** The value {@code percent} of them are at or under. */
		double at(double percent) {
			if (all.isEmpty()) return 0;
			if (!sorted) Collections.sort(all);
			sorted = true;
			return all.get((int) Math.round(percent / 100 * (all.size() - 1)));
		}

		double middle() {
			return at(50);
		}

		double most() {
			return at(100);
		}
	}

	private record Act(double t, String what) {}

	private record Place(double t, String block, double away, double off) {}

	public static ReplicaReport of(Path recording) throws IOException {
		List<JsonObject> lines = new ArrayList<>();
		try (BufferedReader in = Files.newBufferedReader(recording)) {
			String line;
			while ((line = in.readLine()) != null) {
				try {
					lines.add(JsonParser.parseString(line).getAsJsonObject());
				} catch (RuntimeException e) {
					// The last line of one cut short
				}
			}
		}
		lines.sort(java.util.Comparator.comparingDouble(line -> line.get("t").getAsDouble()));
		String name = recording.getFileName().toString();
		for (JsonObject line : lines) if (kind(line).equals("start")) name = string(line, "name");
		ReplicaReport report = new ReplicaReport(name);
		report.work(lines, recording);
		return report;
	}

	private void work(List<JsonObject> lines, Path recording) {
		double end = 0;
		Map<String, Integer> kinds = new TreeMap<>();
		// Moving
		Numbers groundSpeed = new Numbers(), airSpeed = new Numbers(), glideSpeed = new Numbers(), turns = new Numbers(), jumps = new Numbers();
		int snaps = 0, silent = 0, ticks = 0, glideTicks = 0, insideTicks = 0, teleports = 0;
		List<double[]> looks = new ArrayList<>(), path = new ArrayList<>();
		Map<String, Integer> insideOf = new HashMap<>(), heldTicks = new HashMap<>(), offTicks = new HashMap<>();
		// Fighting
		Map<String, Numbers> hitGaps = new LinkedHashMap<>();
		Map<String, Integer> hits = new LinkedHashMap<>();
		Numbers reach = new Numbers(), hitAim = new Numbers();
		int throughWall = 0, allHits = 0, swings = 0, crits = 0;
		double lastHit = -1e9;
		// Crystals
		Numbers crystalLife = new Numbers(), crystalAway = new Numbers(), crystalAim = new Numbers();
		List<Double> crystalTimes = new ArrayList<>();
		// Blocks
		List<Place> places = new ArrayList<>();
		Map<String, Integer> placed = new LinkedHashMap<>(), broke = new LinkedHashMap<>();
		Map<String, Double> gone = new HashMap<>(), cracked = new HashMap<>(), dugOnce = new HashMap<>(), replacedAt = new HashMap<>();
		Numbers putBack = new Numbers(), digTime = new Numbers(), rebreak = new Numbers();
		int digsAtOnce = 0;
		// Items
		List<String[]> held = new ArrayList<>();
		List<Double> heldAt = new ArrayList<>();
		Map<String, Integer> flicks = new LinkedHashMap<>();
		Numbers flickTime = new Numbers(), totemBack = new Numbers(), eatHealth = new Numbers(), eatTime = new Numbers();
		double popped = -1, eating = -1;
		int pops = 0, pearls = 0;
		String offhand = "", using = "";
		double health = 20;
		List<Act> acts = new ArrayList<>();
		JsonObject start = null;

		for (JsonObject line : lines) {
			double t = line.get("t").getAsDouble();
			end = Math.max(end, t);
			String kind = kind(line);
			kinds.merge(kind, 1, Integer::sum);
			boolean theirs = !line.has("nearer");
			switch (kind) {
				case "start" -> start = line;
				case "move", "sync", "teleport" -> {
					if (line.has("x")) {
						double[] to = {t, number(line, "x"), number(line, "y"), number(line, "z"), flag(line, "ground") ? 1 : 0};
						if (number(line, "moved") > 8) teleports++;
						path.add(to);
					}
					if (line.has("yaw")) {
						double turned = number(line, "turned");
						if (turned > 0.5) turns.add(turned);
						if (turned > 60) snaps++;
						looks.add(new double[] {t, number(line, "yaw"), number(line, "pitch"), turned});
					}
				}
				case "tick" -> {
					ticks++;
					if (flag(line, "gliding")) glideTicks++;
					if (line.has("inside")) {
						insideTicks++;
						insideOf.merge(string(line, "inside"), 1, Integer::sum);
					}
					health = number(line, "health") + number(line, "golden");
					heldTicks.merge(string(line, "main"), 1, Integer::sum);
					offTicks.merge(string(line, "off"), 1, Integer::sum);
					String now = string(line, "using");
					if (!now.equals(using)) {
						if (using.contains("apple") && eating >= 0) eatTime.add(t - eating);
						if (!now.isEmpty()) acts.add(new Act(t, "use " + now));
						if (now.contains("apple")) {
							eating = t;
							eatHealth.add(health);
						}
						using = now;
					}
				}
				case "swing" -> {
					swings++;
					acts.add(new Act(t, "swing"));
				}
				case "animation" -> {
					if (string(line, "what").contains("crit")) crits++;
				}
				case "hit" -> {
					allHits++;
					String with = string(line, "with");
					hits.merge(with, 1, Integer::sum);
					if (t - lastHit < 3000 && t - lastHit > 1) hitGaps.computeIfAbsent(with, k -> new Numbers()).add(t - lastHit);
					lastHit = t;
					// A crystal's damage is theirs too, but there's no reach to it
					if (!string(line, "type").contains("explosion")) {
						reach.add(number(line, "reach"));
						hitAim.add(number(line, "off aim"));
						if (flag(line, "through wall")) throughWall++;
					}
					acts.add(new Act(t, "hit with " + with));
				}
				case "equip" -> {
					if (line.has("mainhand")) {
						String item = item(string(line, "mainhand"));
						held.add(new String[] {item});
						heldAt.add(t);
						int n = held.size();
						if (n >= 3 && held.get(n - 3)[0].equals(item) && !held.get(n - 2)[0].equals(item) && t - heldAt.get(n - 2) < 260) {
							flicks.merge(held.get(n - 2)[0], 1, Integer::sum);
							flickTime.add(t - heldAt.get(n - 2));
						}
						acts.add(new Act(t, "hold " + item));
					}
					if (line.has("offhand")) {
						String item = item(string(line, "offhand"));
						if (item.equals("totem_of_undying") && popped >= 0) {
							if (t - popped < 5000) totemBack.add(t - popped);
							popped = -1;
						}
						if (!item.equals(offhand)) acts.add(new Act(t, "offhand " + item));
						offhand = item;
					}
				}
				case "status" -> {
					if (string(line, "what").equals("totem popped")) {
						pops++;
						popped = t;
						acts.add(new Act(t, "pop"));
					}
				}
				case "spawn" -> {
					String type = string(line, "type");
					if (type.equals("end_crystal") && theirs) {
						crystalTimes.add(t);
						crystalAway.add(number(line, "away"));
						crystalAim.add(number(line, "off aim"));
						acts.add(new Act(t, "crystal"));
					} else if (flag(line, "theirs")) {
						if (type.equals("ender_pearl")) pearls++;
						acts.add(new Act(t, "throw " + type));
					}
				}
				case "gone" -> {
					if (string(line, "type").equals("end_crystal") && theirs) {
						crystalLife.add(number(line, "lasted"));
						acts.add(new Act(t, "crystal goes off"));
					}
				}
				case "crack" -> {
					String at = line.get("at").toString();
					if (number(line, "stage") < 0 || number(line, "stage") > 9) break;
					if (!cracked.containsKey(at)) {
						if (cracked.values().stream().anyMatch(other -> t - other < 400)) digsAtOnce++;
						cracked.put(at, t);
					}
				}
				case "block" -> {
					String at = line.get("at").toString(), what = string(line, "what");
					if (what.equals("placed")) {
						if (gone.containsKey(at) && number(line, "away") < 3.2) putBack.add(t - gone.get(at));
						replacedAt.put(at, t);
						if (!theirs || number(line, "away") > 6.5) break;
						placed.merge(string(line, "now"), 1, Integer::sum);
						places.add(new Place(t, string(line, "now"), number(line, "away"), number(line, "off aim")));
						acts.add(new Act(t, "place " + string(line, "now")));
					} else if (what.equals("broken")) {
						gone.put(at, t);
						Double began = cracked.remove(at);
						if (began != null) {
							digTime.add(t - began);
							broke.merge(string(line, "was"), 1, Integer::sum);
							acts.add(new Act(t, "mine " + string(line, "was")));
							dugOnce.put(at, t);
						} else if (dugOnce.containsKey(at) && replacedAt.containsKey(at) && t - replacedAt.get(at) < 400) {
							rebreak.add(t - replacedAt.get(at));
							acts.add(new Act(t, "mine again"));
						}
					}
				}
				default -> {
				}
			}
		}

		// Speeds over half a second: the server passes moves on in uneven lumps
		for (int i = 0, j = 0; i < path.size(); i++) {
			while (path.get(i)[0] - path.get(j)[0] > 550) j++;
			double took = (path.get(i)[0] - path.get(j)[0]) / 1000;
			if (took < 0.4) continue;
			double far = 0, ground = 0;
			boolean jumped = false;
			for (int k = j + 1; k <= i; k++) {
				double step = Math.hypot(path.get(k)[1] - path.get(k - 1)[1], path.get(k)[3] - path.get(k - 1)[3]);
				if (step > 8) jumped = true;
				far += step;
				ground += path.get(k)[4];
			}
			if (jumped || far < 0.3) continue;
			(glideTicks > ticks / 2 ? glideSpeed : ground / (i - j) > 0.8 ? groundSpeed : airSpeed).add(far / took);
		}
		double floor = Double.NaN, top = Double.NaN;
		for (double[] at : path) {
			if (at[4] == 1) {
				if (!Double.isNaN(floor) && !Double.isNaN(top) && top - floor > 0.3 && top - floor < 12) jumps.add(top - floor);
				floor = at[2];
				top = at[2];
			} else if (!Double.isNaN(top)) top = Math.max(top, at[2]);
		}
		// Away and straight back: a look for the server only, that their own camera never made
		for (int i = 1; i < looks.size(); i++) {
			if (looks.get(i)[3] < 35) continue;
			double[] before = looks.get(i - 1);
			for (int k = i + 1; k < Math.min(looks.size(), i + 5) && looks.get(k)[0] - looks.get(i)[0] < 260; k++) {
				if (Math.abs(wrap(looks.get(k)[1] - before[1])) > 12 || Math.abs(looks.get(k)[2] - before[2]) > 12) continue;
				silent++;
				i = k;
				break;
			}
		}

		double seconds = Math.max(1, end / 1000), minutes = seconds / 60;
		line("MODULE REPLICATOR: " + name);
		line("Recording: " + recording.getFileName() + ", " + length(seconds) + ", " + lines.size() + " things written down");
		if (start != null) line("Server " + string(start, "server") + ", your game " + string(start, "version"));
		line("Times are when it reached you. The server works in 50 ms ticks, so anything under about 60 ms is as good as at once.");
		line("It only passes looks on every other tick, and nothing switched to and back from within one: what's missing here may still have happened.");
		if (start != null && start.has("wearing")) start.getAsJsonObject("wearing").entrySet().forEach(worn -> line("  " + worn.getKey() + ": " + worn.getValue().getAsString()));

		List<String> guesses = new ArrayList<>();

		head("MOVING");
		if (groundSpeed.size() > 5) line("On the ground: usually " + one(groundSpeed.middle()) + " blocks a second, at most " + one(groundSpeed.at(98)) + "  (walking is 4.3, sprinting 5.6)");
		if (airSpeed.size() > 5) line("In the air: usually " + one(airSpeed.middle()) + ", at most " + one(airSpeed.at(98)) + "  (sprint jumping is about 7.1)");
		if (glideSpeed.size() > 5) line("Gliding: usually " + one(glideSpeed.middle()) + ", at most " + one(glideSpeed.at(98)) + "  (a rocket is about 33)");
		if (jumps.size() > 2) line("Jumps: " + jumps.size() + ", usually " + two(jumps.middle()) + " high, at most " + two(jumps.at(98)) + "  (a normal one is 1.25)");
		line("Teleports or pearls of over 8 blocks: " + teleports + ", pearls seen thrown: " + pearls);
		if (insideTicks > 0) line("Lower half inside a block " + percent(insideTicks, ticks) + " of the time: " + top(insideOf, 3));
		double fast = Math.max(groundSpeed.size() > 20 ? groundSpeed.at(90) / 5.8 : 0, airSpeed.size() > 20 ? airSpeed.at(90) / 7.6 : 0);
		if (fast > 1.15) guess(guesses, "Speed or Timer: about " + one(fast) + " times as fast as you can go by hand", "Ours: Speed, or Timer at " + one(fast));
		if (insideTicks > ticks * 0.05 && insideTicks > 40) guess(guesses, "Phase: inside blocks " + percent(insideTicks, ticks) + " of the time" + (pearls > 0 ? ", with " + pearls + " pearls" : ""), "Ours: Phase, Mode Pearl");

		head("LOOKING");
		if (turns.size() > 0) line("Turns: usually " + one(turns.middle()) + " degrees at a time, 95% under " + one(turns.at(95)) + ", at most " + one(turns.most()));
		line("Snaps of over 60 degrees at once: " + snaps + " (" + one(snaps / minutes) + " a minute)");
		line("Away and straight back within a quarter second: " + silent + " (" + one(silent / minutes) + " a minute)");
		if (silent >= 5) guess(guesses, "Silent rotations: " + silent + " looks their own camera wouldn't make", "Ours: Rotate on, with Client Look off");

		head("FIGHTING");
		line("Swings: " + swings + ", hits that did something: " + allHits + ", crits: " + crits);
		hits.forEach((with, count) -> line("  with " + with + ": " + count + (hitGaps.containsKey(with) && hitGaps.get(with).size() > 1 ? ", usually " + whole(hitGaps.get(with).middle()) + " ms apart, at best " + whole(hitGaps.get(with).at(5)) : "")));
		if (reach.size() > 0) line("Reach: usually " + two(reach.middle()) + " blocks, 95% under " + two(reach.at(95)) + ", at most " + two(reach.most()) + "  (by hand it's 3)");
		if (hitAim.size() > 0) line("Looking this far off the middle of who they hit: usually " + one(hitAim.middle()) + " degrees, 95% under " + one(hitAim.at(95)));
		if (throughWall > 0) line("Hits with a block in between: " + throughWall);
		if (hitAim.size() >= 5 && hitAim.middle() > 40) guess(guesses, "Silent aim: usually looking " + whole(hitAim.middle()) + " degrees away from who they hit", "Ours: Aura with Client Look off");
		if (reach.size() >= 8 && reach.at(80) > 3.25) guess(guesses, "Reach: a fifth of their hits are from over " + two(reach.at(80)) + " blocks", "Ours: Reach, Entity Reach " + one(reach.at(95)));
		if (reach.size() >= 12 && hitAim.middle() < 8 && (snaps > 10 || silent > 10)) guess(guesses, "Kill aura: " + reach.size() + " hits, always aimed, with snaps in between", "Ours: Aura, range " + one(reach.at(95)));

		head("CRYSTALS");
		int best = most(crystalTimes, 950);
		Numbers crystalGaps = new Numbers();
		for (int i = 1; i < crystalTimes.size(); i++) if (crystalTimes.get(i) - crystalTimes.get(i - 1) < 2000) crystalGaps.add(crystalTimes.get(i) - crystalTimes.get(i - 1));
		line("Put down by them, as far as it looks: " + crystalTimes.size() + ", at most " + best + " in a second");
		if (crystalGaps.size() > 0) line("One after another: usually " + whole(crystalGaps.middle()) + " ms apart, at best " + whole(crystalGaps.at(5)));
		if (crystalLife.size() > 0) line("Stood for: usually " + whole(crystalLife.middle()) + " ms, at best " + whole(crystalLife.at(5)));
		if (crystalAway.size() > 0) line("From their eyes: usually " + two(crystalAway.middle()) + " blocks, at most " + two(crystalAway.at(98)) + "; looking " + whole(crystalAim.middle()) + " degrees off it");
		if (crystalTimes.size() >= 12 && best >= 4) guess(guesses, "Auto crystal: up to " + best + " a second, standing " + whole(crystalLife.middle()) + " ms, from up to " + one(crystalAway.at(95)) + " blocks",
			"Ours: Auto Crystal, Place Range " + one(Math.min(6, crystalAway.at(95))) + ", Place Delay " + whole(Math.max(0, crystalGaps.middle() - 25)) + ", Break Delay " + whole(Math.max(0, crystalLife.at(10) - 60)) + " less their ping");

		head("BLOCKS");
		placed.forEach((block, count) -> line("  placed " + block + ": " + count));
		Numbers away = new Numbers(), off = new Numbers();
		int together = 0, mostTogether = places.isEmpty() ? 0 : 1, run = 1;
		for (int i = 0; i < places.size(); i++) {
			away.add(places.get(i).away);
			off.add(places.get(i).off);
			run = i > 0 && places.get(i).t - places.get(i - 1).t < SAME_TICK ? run + 1 : 1;
			if (run == 2) together++;
			mostTogether = Math.max(mostTogether, run);
		}
		if (!places.isEmpty()) {
			line("From their eyes: usually " + two(away.middle()) + " blocks, at most " + two(away.at(98)) + "; looking " + whole(off.middle()) + " degrees off it");
			line("At most " + mostTogether + " in one server tick, more than one at once " + together + " times");
		}
		if (putBack.size() > 0) line("Blocks by them put back after being broken: " + putBack.size() + ", usually " + whole(putBack.middle()) + " ms later, at best " + whole(putBack.at(5)));
		if (putBack.size() >= 4 && putBack.middle() < 400) guess(guesses, "Surround or self trap that fixes itself: back in " + whole(putBack.middle()) + " ms, at best " + whole(putBack.at(5)), "Ours: Surround or Self Trap with Instant Replace" + (putBack.at(20) < 60 ? " and Guard Dug Blocks" : "") + ", Blocks Per Tick " + Math.max(1, mostTogether));
		if (mostTogether >= 3 && together >= 3) guess(guesses, "Places " + mostTogether + " blocks at once, so by packets", "Ours: Trap in Packet mode, Blocks Per Tick " + mostTogether);

		head("MINING");
		broke.forEach((block, count) -> line("  mined " + block + ": " + count));
		if (digTime.size() > 0) line("From the first crack to broken: usually " + whole(digTime.middle()) + " ms, at best " + whole(digTime.at(5)));
		line("Two blocks dug at the same time: " + digsAtOnce + " times");
		if (rebreak.size() > 0) line("Broken again after being put back, with no new dig: " + rebreak.size() + ", usually " + whole(rebreak.middle()) + " ms after");
		if (rebreak.size() >= 2) guess(guesses, "Instant rebreak: gone again " + whole(rebreak.middle()) + " ms after it's put back", "Ours: Auto Mine or Packet Mine with Instant Rebreak");
		if (digsAtOnce >= 2) guess(guesses, "Double mining: two blocks dug at once, " + digsAtOnce + " times", "Ours: Auto Mine with Double Mine");

		head("ITEMS");
		line("In hand: " + share(heldTicks, ticks) + "; offhand: " + share(offTicks, ticks));
		line("Switches: " + held.size() + " (" + one(held.size() / minutes) + " a minute)");
		if (!flicks.isEmpty()) line("Switched to and straight back from, in " + whole(flickTime.middle()) + " ms: " + top(flicks, 6));
		if (!flicks.isEmpty() && flickTime.size() >= 5) guess(guesses, "Quick switches to " + top(flicks, 3) + ", back in " + whole(flickTime.middle()) + " ms", "Ours: Switch on Silent in whichever module uses that");
		if (pops > 0) line("Totems popped: " + pops + (totemBack.size() > 0 ? ", a new one in hand usually " + whole(totemBack.middle()) + " ms later, at best " + whole(totemBack.at(5)) : ""));
		if (totemBack.size() >= 2 && totemBack.middle() < 250) guess(guesses, "Auto totem: a new one " + whole(totemBack.middle()) + " ms after a pop", "Ours: Auto Totem, Instant Refill, Delay " + whole(Math.max(0, totemBack.middle() - 60)));
		if (eatHealth.size() > 0) line("Golden apples started: " + eatHealth.size() + ", usually with " + one(eatHealth.middle()) + " health" + (eatTime.size() > 0 ? ", taking " + whole(eatTime.middle()) + " ms" : ""));
		if (eatHealth.size() >= 3) guess(guesses, "Eats golden apples at around " + one(eatHealth.middle()) + " health", "Ours: Auto Gapple, Health " + whole(Math.min(36, eatHealth.at(80))));

		head("WHAT THEY DO IN A ROW, most often first");
		List<String> combos = combos(acts);
		if (combos.isEmpty()) line("Nothing often enough to call a pattern");
		combos.forEach(this::line);

		StringBuilder rest = new StringBuilder();
		kinds.forEach((kind, count) -> rest.append(rest.isEmpty() ? "" : ", ").append(kind).append(" ").append(count));
		head("WHAT'S IN THE RECORDING");
		line(rest.toString());

		StringBuilder first = new StringBuilder("\n== WHAT IT LOOKS LIKE THEY'RE RUNNING ==\n");
		if (guesses.isEmpty()) first.append("Nothing that stands out from playing by hand, in this recording\n");
		guesses.forEach(guess -> first.append(guess).append("\n"));
		int after = text.indexOf("\n== MOVING");
		text.insert(Math.max(0, after), first);
	}

	private void guess(List<String> guesses, String what, String ours) {
		guesses.add("- " + what + "\n    " + ours);
		if (highlights.size() < 8) highlights.add(what);
	}

	/** Runs of 3 to 5 things close after each other that keep coming back. */
	private static List<String> combos(List<Act> acts) {
		// The same thing over and over is one thing
		List<Act> short_ = new ArrayList<>();
		for (Act act : acts) if (short_.isEmpty() || !short_.get(short_.size() - 1).what.equals(act.what) || act.t - short_.get(short_.size() - 1).t > COMBO_GAP) short_.add(act);
		Map<String, Numbers> found = new HashMap<>();
		for (int i = 0; i < short_.size(); i++) {
			StringBuilder run = new StringBuilder(short_.get(i).what);
			for (int n = 1; n < 5 && i + n < short_.size(); n++) {
				if (short_.get(i + n).t - short_.get(i + n - 1).t > COMBO_GAP) break;
				run.append("  >  ").append(short_.get(i + n).what);
				if (n >= 2) found.computeIfAbsent(run.toString(), k -> new Numbers()).add(short_.get(i + n).t - short_.get(i).t);
			}
		}
		List<Map.Entry<String, Numbers>> sorted = new ArrayList<>(found.entrySet());
		sorted.removeIf(entry -> entry.getValue().size() < 3);
		sorted.sort((a, b) -> Integer.compare(b.getValue().size() * b.getKey().split("  >  ").length, a.getValue().size() * a.getKey().split("  >  ").length));
		List<String> lines = new ArrayList<>(), kept = new ArrayList<>();
		for (Map.Entry<String, Numbers> entry : sorted) {
			if (kept.stream().anyMatch(other -> other.contains(entry.getKey()) || entry.getKey().contains(other))) continue;
			kept.add(entry.getKey());
			lines.add("  " + entry.getValue().size() + "x  " + entry.getKey() + "   (" + whole(entry.getValue().middle()) + " ms)");
			if (lines.size() >= 12) break;
		}
		return lines;
	}

	private static int most(List<Double> times, double within) {
		int most = 0;
		for (int i = 0, j = 0; i < times.size(); i++) {
			while (times.get(i) - times.get(j) >= within) j++;
			most = Math.max(most, i - j + 1);
		}
		return most;
	}

	private static String top(Map<String, Integer> counts, int many) {
		StringBuilder text = new StringBuilder();
		counts.entrySet().stream().sorted((a, b) -> b.getValue() - a.getValue()).limit(many).forEach(entry -> text.append(text.isEmpty() ? "" : ", ").append(entry.getKey()).append(" (").append(entry.getValue()).append(")"));
		return text.toString();
	}

	private static String share(Map<String, Integer> counts, int all) {
		StringBuilder text = new StringBuilder();
		counts.entrySet().stream().sorted((a, b) -> b.getValue() - a.getValue()).limit(5).forEach(entry -> text.append(text.isEmpty() ? "" : ", ").append(entry.getKey()).append(" ").append(percent(entry.getValue(), all)));
		return text.toString();
	}

	private void head(String title) {
		text.append("\n== ").append(title).append(" ==\n");
	}

	private void line(String line) {
		text.append(line).append("\n");
	}

	private static String length(double seconds) {
		return seconds < 90 ? Math.round(seconds) + " seconds" : one(seconds / 60) + " minutes";
	}

	private static double wrap(double degrees) {
		double turned = degrees % 360;
		return turned > 180 ? turned - 360 : turned < -180 ? turned + 360 : turned;
	}

	/** Just the item out of "netherite_sword 93%, sharpness 5". */
	private static String item(String described) {
		int end = described.indexOf(' ');
		String item = end < 0 ? described : described.substring(0, end);
		return item.endsWith(",") ? item.substring(0, item.length() - 1) : item;
	}

	private static String percent(int part, int all) {
		return Math.round(100.0 * part / Math.max(1, all)) + "%";
	}

	private static String one(double value) {
		return String.format(java.util.Locale.ROOT, "%.1f", value);
	}

	private static String two(double value) {
		return String.format(java.util.Locale.ROOT, "%.2f", value);
	}

	private static String whole(double value) {
		return String.valueOf(Math.round(value));
	}

	private static String kind(JsonObject line) {
		return string(line, "k");
	}

	private static String string(JsonObject line, String key) {
		JsonElement value = line.get(key);
		return value == null || value.isJsonNull() ? "" : value.getAsString();
	}

	private static double number(JsonObject line, String key) {
		JsonElement value = line.get(key);
		return value == null || value.isJsonNull() ? 0 : value.getAsDouble();
	}

	private static boolean flag(JsonObject line, String key) {
		JsonElement value = line.get(key);
		return value != null && !value.isJsonNull() && value.getAsBoolean();
	}
}
