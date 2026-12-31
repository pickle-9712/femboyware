package dev.femboyware.module.render;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.femboyware.manager.CommandManager;
import dev.femboyware.module.Category;
import dev.femboyware.module.Module;
import dev.femboyware.setting.StringSetting;
import dev.femboyware.util.ChatUtil;
import dev.femboyware.util.LegacyText;
import dev.femboyware.util.Mc;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.Style;
import net.minecraft.world.scores.DisplaySlot;
import net.minecraft.world.scores.Objective;
import net.minecraft.world.scores.PlayerScoreEntry;
import net.minecraft.world.scores.PlayerTeam;
import net.minecraft.world.scores.Scoreboard;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Optional;

/**
 * Rewrites the scoreboard sidebar on your screen only: values after a label (your balance, kills and
 * so on), any text (like your name), whole lines or the title. Rules match text, not line numbers, so
 * they keep working as the server updates the board.
 */
public class ScoreboardEditModule extends Module {
	private enum Kind { VALUE, REPLACE, LINE, TITLE }

	private record Rule(Kind kind, String match, String text) {
	}

	/** Edits made with the command. */
	private final StringSetting rulesSetting = add(new StringSetting("Rules", "", "[]")).visibleWhen(() -> false);
	private List<Rule> rules = new ArrayList<>();
	private String parsedFrom;

	/** The same edits, typed straight into the settings: each value box changes what shows after that label. Empty leaves it alone. */
	private final StringSetting title = add(new StringSetting("Title", "The scoreboard's title, & colour codes work (like &d&lDonutSMP). Empty leaves it", ""));
	private final StringSetting fakeBal = add(new StringSetting("Fake Balance", "Your fake balance: /bal says it and Money shows it (set with /fakebal; empty is off)", ""));
	private final StringSetting money = add(new StringSetting("Money", "What shows after Money, like $50M. Empty leaves it", ""));
	private final StringSetting shards = add(new StringSetting("Shards", "What shows after Shards. Empty leaves it", ""));
	private final StringSetting kills = add(new StringSetting("Kills", "What shows after Kills. Empty leaves it", ""));
	private final StringSetting deaths = add(new StringSetting("Deaths", "What shows after Deaths. Empty leaves it", ""));
	private final StringSetting playtime = add(new StringSetting("Playtime", "What shows after Playtime. Empty leaves it", ""));
	private final StringSetting name = add(new StringSetting("Name", "Shows this instead of your name wherever it's on the scoreboard. Empty leaves it", ""));
	private final StringSetting customLabel = add(new StringSetting("Custom Label", "Any other line's label, like Team or Keyall", ""));
	private final StringSetting customValue = add(new StringSetting("Custom Value", "What shows after the custom label", ""));
	private final StringSetting customLabel2 = add(new StringSetting("Custom Label 2", "Another line's label", ""));
	private final StringSetting customValue2 = add(new StringSetting("Custom Value 2", "What shows after the second custom label", ""));
	private List<Rule> settingRules = new ArrayList<>();
	private String settingsFrom;

	/** The rules from the settings boxes, worked out again only when one of them changes. */
	private List<Rule> settingRules() {
		String self = mc.player == null ? "" : mc.player.getGameProfile().name();
		String key = String.join("\u0000", fakeBal.get(), title.get(), money.get(), shards.get(), kills.get(), deaths.get(), playtime.get(), name.get(),
			customLabel.get(), customValue.get(), customLabel2.get(), customValue2.get(), self, String.valueOf(moneyScores().isEmpty()));
		if (key.equals(settingsFrom)) return settingRules;
		settingsFrom = key;
		List<Rule> list = new ArrayList<>();
		if (!title.get().isBlank()) list.add(new Rule(Kind.TITLE, "", title.get()));
		double fake = fakeBalance();
		// With the number in the score column, the fake balance goes there (see fakeMoney), not after the label
		String moneyShown = fake >= 0 ? (moneyScores().isEmpty() ? dev.femboyware.module.utility.FakeEconomy.money(fake) : "") : money.get();
		String[][] values = {{"Money", moneyShown}, {"Shards", shards.get()}, {"Kills", kills.get()}, {"Deaths", deaths.get()}, {"Playtime", playtime.get()},
			{customLabel.get(), customValue.get()}, {customLabel2.get(), customValue2.get()}};
		for (String[] v : values) if (!v[0].isBlank() && !v[1].isBlank()) list.add(new Rule(Kind.VALUE, v[0].trim(), v[1].trim()));
		if (!name.get().isBlank() && !self.isEmpty()) list.add(new Rule(Kind.REPLACE, self, name.get().trim()));
		settingRules = list;
		return list;
	}

	/** The fake balance (see FakeEconomy), or -1 when it's off. */
	public double fakeBalance() {
		String text = fakeBal.get().trim();
		if (text.isEmpty()) return -1;
		try {
			return Double.parseDouble(text);
		} catch (NumberFormatException e) {
			return -1;
		}
	}

	public void setFakeBalance(double amount) {
		fakeBal.set(amount < 0 ? "" : String.valueOf(amount));
	}

	public ScoreboardEditModule() {
		super("Scoreboard Edit", "Change your balance, stats and name on the scoreboard, on your screen only: fill in its settings, or use " + CommandManager.PREFIX + "sb", Category.LARP);
	}

	@Override
	public String getInfo() {
		int count = rules().size() + settingRules().size();
		return count == 0 ? null : String.valueOf(count);
	}

	/** Everything to apply: the settings boxes first, then command edits on top. */
	private List<Rule> allRules() {
		List<Rule> fromSettings = settingRules(), fromCommands = rules();
		if (fromSettings.isEmpty()) return fromCommands;
		if (fromCommands.isEmpty()) return fromSettings;
		List<Rule> all = new ArrayList<>(fromSettings);
		all.addAll(fromCommands);
		return all;
	}

	private List<Rule> rules() {
		if (!rulesSetting.get().equals(parsedFrom)) {
			parsedFrom = rulesSetting.get();
			List<Rule> loaded = new ArrayList<>();
			try {
				for (JsonElement element : JsonParser.parseString(parsedFrom).getAsJsonArray()) {
					JsonObject rule = element.getAsJsonObject();
					loaded.add(new Rule(Kind.valueOf(rule.get("kind").getAsString()), rule.get("match").getAsString(), rule.get("text").getAsString()));
				}
			} catch (RuntimeException ignored) {
			}
			rules = loaded;
		}
		return rules;
	}

	private void save(List<Rule> list) {
		JsonArray array = new JsonArray();
		for (Rule rule : list) {
			JsonObject object = new JsonObject();
			object.addProperty("kind", rule.kind().name());
			object.addProperty("match", rule.match());
			object.addProperty("text", rule.text());
			array.add(object);
		}
		rulesSetting.set(array.toString());
	}

	/** Called from InGameHudMixin for the sidebar title. */
	public Component title(Component title) {
		if (!isEnabled()) return title;
		Rule last = null;
		for (Rule rule : allRules()) if (rule.kind() == Kind.TITLE) last = rule;
		if (last != null) return LegacyText.parse(last.text());
		return line(title);
	}

	/** Called from InGameHudMixin for each sidebar line and score. */
	public Component line(Component line) {
		if (!isEnabled() || line == null) return line;
		// The fake balance is live: the money line always shows it, whatever other edits say
		Component fake = fakeMoney(line);
		if (fake != null) return fake;
		List<Rule> list = allRules();
		if (list.isEmpty()) return line;
		Component out = line;
		for (Rule rule : list) {
			String plain = out.getString();
			switch (rule.kind()) {
				case LINE -> {
					if (contains(plain, rule.match())) return keepIcon(out, LegacyText.parse(rule.text()));
				}
				case VALUE -> {
					int at = indexOf(plain, rule.match());
					if (at >= 0) out = setValue(out, at + rule.match().length(), rule.text());
				}
				case REPLACE -> {
					if (contains(plain, rule.match())) out = replaceAll(out, rule.match(), rule.text());
				}
				default -> {
				}
			}
		}
		return out;
	}

	/** The money number: an optional $, digits, and a k/m/b/t after them. */
	private static final java.util.regex.Pattern NUMBER = java.util.regex.Pattern.compile("(\\$\\s*)?(\\d[\\d,]*(?:\\.\\d+)?)\\s*([kKmMbBtT])?");

	/**
	 * The money line with the fake balance in place of its number, keeping its icon, colours and
	 * everything else; null if the fake balance is off or this isn't the money line (one with
	 * "money" in it, or a number with a $ on it).
	 */
	private Component fakeMoney(Component line) {
		double fake = fakeBalance();
		if (fake < 0) return null;
		String plain = line.getString();
		// The money row, or its number in the sidebar's right-hand score column
		boolean moneyLine = plain.toLowerCase(Locale.ROOT).contains("money") || moneyScores().contains(plain);
		java.util.regex.Matcher m = NUMBER.matcher(plain);
		int from = -1, to = -1;
		String suffix = null;
		int searchFrom = Math.max(0, plain.toLowerCase(Locale.ROOT).indexOf("money"));
		while (m.find(searchFrom)) {
			if (m.group(1) != null || moneyLine) {
				from = m.start(2);
				to = m.end(3) >= 0 ? m.end(3) : m.end(2);
				suffix = m.group(3);
				break;
			}
			searchFrom = m.end();
			if (searchFrom >= plain.length()) break;
		}
		if (from < 0) return null;
		return swapNumber(line, from, to, suffix, dev.femboyware.module.utility.FakeEconomy.money(fake));
	}

	/** {@code line} with {@code value} in place of its first number with a $ on it, everything else as it was; null if it has none. */
	public static Component swapDollars(Component line, String value) {
		java.util.regex.Matcher m = NUMBER.matcher(line.getString());
		while (m.find()) {
			if (m.group(1) != null) return swapNumber(line, m.start(2), m.end(3) >= 0 ? m.end(3) : m.end(2), m.group(3), value);
		}
		return null;
	}

	private static Component swapNumber(Component line, int from, int to, String suffix, String value) {
		// In the line's own style: no $ (it keeps its own), and k/m/b in the case it uses
		value = value.replace("$", "");
		if (suffix != null && Character.isLowerCase(suffix.charAt(0))) value = value.toLowerCase(Locale.ROOT);
		List<Piece> pieces = pieces(line);
		MutableComponent out = slice(pieces, 0, from);
		out.append(Component.literal(value).setStyle(styleAt(pieces, from)));
		out.append(slice(pieces, to, line.getString().length()));
		return out;
	}

	private final java.util.Set<String> moneyScores = new java.util.HashSet<>();
	private long moneyScoresAt = Long.MIN_VALUE;

	/**
	 * The right-hand scores of the sidebar rows labelled Money: many servers put the number there,
	 * apart from the label, so it can't be told from the number alone. Worked out once a tick.
	 */
	private java.util.Set<String> moneyScores() {
		if (mc.level == null) return moneyScores;
		long now = mc.level.getGameTime();
		if (now == moneyScoresAt) return moneyScores;
		moneyScoresAt = now;
		moneyScores.clear();
		Scoreboard board = mc.level.getScoreboard();
		Objective objective = board.getDisplayObjective(DisplaySlot.SIDEBAR);
		if (objective == null) return moneyScores;
		var format = objective.numberFormatOrDefault(net.minecraft.network.chat.numbers.StyledFormat.SIDEBAR_DEFAULT);
		for (PlayerScoreEntry entry : board.listPlayerScores(objective)) {
			if (entry.isHidden()) continue;
			String name = PlayerTeam.formatNameForTeam(board.getPlayersTeam(entry.owner()), entry.ownerName()).getString();
			if (!name.toLowerCase(Locale.ROOT).contains("money")) continue;
			String score = entry.formatValue(format).getString();
			if (NUMBER.matcher(score).find()) moneyScores.add(score);
		}
		return moneyScores;
	}

	/** A whole-line edit keeps the line's icon: whatever comes before its first letter or number. */
	private static Component keepIcon(Component original, Component replacement) {
		String plain = original.getString();
		int end = 0;
		while (end < plain.length() && !Character.isLetterOrDigit(plain.charAt(end))) end++;
		if (end == 0 || end >= plain.length()) return replacement;
		MutableComponent out = slice(pieces(original), 0, end);
		out.append(replacement);
		return out;
	}

	private static boolean contains(String text, String find) {
		return indexOf(text, find) >= 0;
	}

	private static int indexOf(String text, String find) {
		return find.isEmpty() ? -1 : text.toLowerCase(Locale.ROOT).indexOf(find.toLowerCase(Locale.ROOT));
	}

	/** The text as pieces, each with its own style, so edits can keep the colours. */
	private record Piece(String text, Style style) {
	}

	private static List<Piece> pieces(Component text) {
		List<Piece> list = new ArrayList<>();
		text.visit((style, piece) -> {
			if (!piece.isEmpty()) list.add(new Piece(piece, style));
			return Optional.empty();
		}, Style.EMPTY);
		return list;
	}

	private static Style styleAt(List<Piece> pieces, int index) {
		int seen = 0;
		for (Piece piece : pieces) {
			if (index < seen + piece.text().length()) return piece.style();
			seen += piece.text().length();
		}
		return pieces.isEmpty() ? Style.EMPTY : pieces.getLast().style();
	}

	/** Keeps everything up to {@code from} (and the gap after a label), then the new value in the colours the old one had. */
	private static Component setValue(Component line, int from, String value) {
		List<Piece> pieces = pieces(line);
		String plain = line.getString();
		int start = from;
		while (start < plain.length() && (plain.charAt(start) == ' ' || plain.charAt(start) == ':')) start++;
		Style valueStyle = styleAt(pieces, Math.min(start, Math.max(0, plain.length() - 1)));
		MutableComponent out = slice(pieces, 0, start);
		out.append(value.contains("&") ? LegacyText.parse(value) : Component.literal(value).setStyle(valueStyle));
		return out;
	}

	/** Every match swapped, each in the colours where it began. */
	/** Replaces {@code find} (any case) even when its letters are split over differently coloured pieces, keeping the first letter's style. */
	public static Component replaceAll(Component line, String find, String with) {
		List<Piece> pieces = pieces(line);
		String plain = line.getString();
		// Small caps (ꜱᴍᴀʟʟ) count as the plain letters, and the replacement is written the same way
		String lower = SmallCaps.fold(plain).toLowerCase(Locale.ROOT), findLower = find.toLowerCase(Locale.ROOT);
		if (lower.indexOf(findLower) >= 0 && !plain.toLowerCase(Locale.ROOT).contains(findLower)) with = SmallCaps.to(with);
		MutableComponent out = Component.empty();
		int cursor = 0;
		for (int at = lower.indexOf(findLower); at >= 0; at = lower.indexOf(findLower, at + find.length())) {
			out.append(slice(pieces, cursor, at));
			out.append(with.contains("&") ? LegacyText.parse(with) : Component.literal(with).setStyle(styleAt(pieces, at)));
			cursor = at + find.length();
		}
		out.append(slice(pieces, cursor, plain.length()));
		return out;
	}

	private static MutableComponent slice(List<Piece> pieces, int from, int to) {
		MutableComponent out = Component.empty();
		int seen = 0;
		for (Piece piece : pieces) {
			int start = Math.max(from, seen), end = Math.min(to, seen + piece.text().length());
			if (start < end) out.append(Component.literal(piece.text().substring(start - seen, end - seen)).setStyle(piece.style()));
			seen += piece.text().length();
		}
		return out;
	}

	public void command(String[] args) {
		String usage = "Usage: " + CommandManager.PREFIX + "sb <lines|value <label> <value>|replace <find> <with>|line <label> <text>|title <text>|list|remove <number>|clear>";
		String action = args.length > 1 ? args[1].toLowerCase(Locale.ROOT) : "";
		List<Rule> list = new ArrayList<>(rules());
		switch (action) {
			case "lines" -> showLines();
			case "value", "replace", "line" -> {
				if (args.length < 4) {
					ChatUtil.info(switch (action) {
						case "value" -> "Usage: " + CommandManager.PREFIX + "sb value <label> <new value>, like " + CommandManager.PREFIX + "sb value Money $50M";
						case "replace" -> "Usage: " + CommandManager.PREFIX + "sb replace <find> <with>, like " + CommandManager.PREFIX + "sb replace YourName NewName";
						default -> "Usage: " + CommandManager.PREFIX + "sb line <label> <&-coded text>";
					});
					return;
				}
				String match = args[2].replace('_', ' ');
				String text = String.join(" ", List.of(args).subList(3, args.length));
				Kind kind = Kind.valueOf(action.toUpperCase(Locale.ROOT));
				list.removeIf(rule -> rule.kind() == kind && rule.match().equalsIgnoreCase(match));
				list.add(new Rule(kind, match, text));
				save(list);
				if (!isEnabled()) setEnabled(true);
				ChatUtil.info(switch (kind) {
					case VALUE -> "\"" + match + "\" now shows " + text;
					case REPLACE -> "\"" + match + "\" now reads " + text;
					default -> "The line with \"" + match + "\" is replaced";
				} + (match.contains(" ") ? "" : " (use _ for spaces in the label)"));
			}
			case "title" -> {
				if (args.length < 3) {
					ChatUtil.info("Usage: " + CommandManager.PREFIX + "sb title <&-coded text>");
					return;
				}
				list.removeIf(rule -> rule.kind() == Kind.TITLE);
				list.add(new Rule(Kind.TITLE, "", String.join(" ", List.of(args).subList(2, args.length))));
				save(list);
				if (!isEnabled()) setEnabled(true);
				ChatUtil.info("Title replaced");
			}
			case "list" -> {
				if (list.isEmpty()) {
					ChatUtil.info("No scoreboard edits yet");
					return;
				}
				for (int i = 0; i < list.size(); i++) {
					Rule rule = list.get(i);
					ChatUtil.info((i + 1) + ". " + rule.kind().name().toLowerCase(Locale.ROOT) + (rule.match().isEmpty() ? "" : " \"" + rule.match() + "\"") + " -> " + rule.text());
				}
			}
			case "remove", "del" -> {
				try {
					list.remove(Integer.parseInt(args[2]) - 1);
					save(list);
					ChatUtil.info("Removed; " + list.size() + " left");
				} catch (RuntimeException e) {
					ChatUtil.info("Usage: " + CommandManager.PREFIX + "sb remove <number from " + CommandManager.PREFIX + "sb list>");
				}
			}
			case "clear" -> {
				save(List.of());
				ChatUtil.info("Scoreboard back to normal");
			}
			default -> ChatUtil.info(usage);
		}
	}

	/** Prints the sidebar as the server sends it, with & codes, so you can see what to match and copy its colours. */
	private void showLines() {
		if (mc.level == null) {
			ChatUtil.info("Join a server first");
			return;
		}
		Scoreboard scoreboard = mc.level.getScoreboard();
		Objective objective = scoreboard.getDisplayObjective(DisplaySlot.SIDEBAR);
		if (objective == null) {
			ChatUtil.info("No scoreboard showing");
			return;
		}
		ChatUtil.info("Title: " + LegacyText.write(objective.getDisplayName()));
		List<PlayerScoreEntry> entries = new ArrayList<>(scoreboard.listPlayerScores(objective));
		entries.removeIf(PlayerScoreEntry::isHidden);
		entries.sort(Comparator.comparing(PlayerScoreEntry::value).reversed().thenComparing(PlayerScoreEntry::owner, String.CASE_INSENSITIVE_ORDER));
		int number = 1;
		for (PlayerScoreEntry entry : entries.subList(0, Math.min(15, entries.size()))) {
			Component name = PlayerTeam.formatNameForTeam(scoreboard.getPlayersTeam(entry.owner()), entry.ownerName());
			Mc.addChat(Component.literal("[femboyware] " + number++ + ": ").append(name).append(Component.literal("  " + LegacyText.write(name).replace("&r", ""))));
		}
	}
}
