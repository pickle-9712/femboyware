package dev.femboyware.module.utility;

import dev.femboyware.FemboyWare;
import dev.femboyware.event.PacketEvent;
import dev.femboyware.module.Category;
import dev.femboyware.module.Module;
import dev.femboyware.module.donut.StringListSetting;
import dev.femboyware.setting.BoolSetting;
import dev.femboyware.setting.EnumSetting;
import dev.femboyware.util.ChatUtil;
import dev.femboyware.util.DonutGoliaths;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Queue;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;
import java.util.concurrent.ConcurrentLinkedQueue;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.client.multiplayer.PlayerInfo;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ClientboundLoginPacket;
import net.minecraft.network.protocol.game.ClientboundPlayerInfoRemovePacket;
import net.minecraft.network.protocol.game.ClientboundPlayerInfoUpdatePacket;
import net.minecraft.network.protocol.game.ClientboundRespawnPacket;
import net.minecraft.network.protocol.game.ClientboundSetPlayerTeamPacket;
import net.minecraft.network.protocol.game.ServerboundChatCommandPacket;
import net.minecraft.network.protocol.game.ServerboundChatCommandSignedPacket;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.level.Level;
import net.minecraft.world.scores.PlayerTeam;

/**
 * DonutSMP: after you land on a goliath (with /rtp), says which media (YouTubers and streamers,
 * the 📹 rank) live on it, which is where their base most likely is. Ported from the Anubis
 * client's Media Base Finder (GPL-3.0, by 4ldenz, https://github.com/4ldenz/Anubis-client).
 * Source can also go off your own list of names instead of (or as well as) the media rank.
 */
public class MediaBaseFinderModule extends Module {
	private static final String MEDIA_PREFIX = "📹", MEDIA_TEAM = "09-";
	private static final int SETTLE_TICKS = 60, SCAN_TICKS = 10;
	private static final long RTP_WINDOW_MS = 60_000;

	public enum Source {
		/** Players with the media (📹) rank. */
		MEDIA,
		/** Only the names in your list. */
		LIST,
		/** Media and the names in your list. */
		BOTH
	}

	private final EnumSetting<Source> source = add(new EnumSetting<>("Source", "Who to look for: media rank, your own list of names, or both", Source.MEDIA));
	private final StringListSetting players = add(new StringListSetting("Players", "Names to look for")).visibleWhen(() -> !source.is(Source.MEDIA));
	private final BoolSetting reportEmpty = add(new BoolSetting("Report Empty", "Also say when a goliath has no media", true));
	private final BoolSetting title = add(new BoolSetting("Title", "A big title on screen after an /rtp lands you near media", true));

	private final Queue<UUID> modeUpdates = new ConcurrentLinkedQueue<>();
	private final Set<String> proven = new TreeSet<>(String.CASE_INSENSITIVE_ORDER);
	private Set<String> here = new TreeSet<>(String.CASE_INSENSITIVE_ORDER);
	private String goliath = "-";
	private int settle, ticks, lastGoliath = Integer.MIN_VALUE;
	private boolean reported, afterRtp;
	private volatile long rtpAt;
	private ClientLevel lastLevel;

	/** For {@code .media debug}: how often the server sent each thing about each player since we got here. Guarded by itself. */
	private static final Map<UUID, Map<String, Integer>> sent = new HashMap<>();
	/** The same for scoreboard teams, by player name. Guarded by {@link #sent}. */
	private static final Map<String, Map<String, Integer>> teamSent = new HashMap<>();
	private static volatile String sentSince = "starting the game";
	private static volatile long sentSinceAt = System.currentTimeMillis();

	public MediaBaseFinderModule() {
		super("Media Base Finder", "Says which DonutSMP media (or players on your list) live on the goliath you land on", Category.MISC);
	}

	@Override
	protected void onEnable() {
		arrive();
	}

	@Override
	protected void onDisable() {
		modeUpdates.clear();
		proven.clear();
		here = new TreeSet<>(String.CASE_INSENSITIVE_ORDER);
		lastLevel = null;
	}

	private void arrive() {
		proven.clear();
		here = new TreeSet<>(String.CASE_INSENSITIVE_ORDER);
		settle = SETTLE_TICKS;
		reported = false;
		goliath = label();
		afterRtp = rtpAt != 0 && System.currentTimeMillis() - rtpAt < RTP_WINDOW_MS;
	}

	private int goliathId() {
		if (mc.level == null || mc.player == null || mc.level.dimension() != Level.OVERWORLD) return Integer.MIN_VALUE;
		DonutGoliaths.Goliath g = DonutGoliaths.at(mc.player.getX(), mc.player.getZ());
		return g == null ? -1 : g.region() * 1000 + g.index();
	}

	private String label() {
		if (mc.level == null || mc.player == null || mc.level.dimension() != Level.OVERWORLD) return "this world";
		DonutGoliaths.Goliath g = DonutGoliaths.at(mc.player.getX(), mc.player.getZ());
		return g == null ? "this goliath" : g.label();
	}

	@Override
	public void onPacketSend(PacketEvent event) {
		String command = event.getPacket() instanceof ServerboundChatCommandPacket plain ? plain.command()
			: event.getPacket() instanceof ServerboundChatCommandSignedPacket signed ? signed.command() : null;
		if (command == null) return;
		String text = command.trim().toLowerCase(Locale.ROOT);
		if (text.equals("rtp") || text.startsWith("rtp ")) rtpAt = System.currentTimeMillis();
	}

	@Override
	public void onPacketReceive(PacketEvent event) {
		// A game mode update for someone (without them joining) means they're on your shard
		if (!(event.getPacket() instanceof ClientboundPlayerInfoUpdatePacket info)) return;
		if (!info.actions().contains(ClientboundPlayerInfoUpdatePacket.Action.UPDATE_GAME_MODE) || info.actions().contains(ClientboundPlayerInfoUpdatePacket.Action.ADD_PLAYER)) return;
		for (ClientboundPlayerInfoUpdatePacket.Entry entry : info.entries()) if (entry != null && entry.profileId() != null) modeUpdates.offer(entry.profileId());
	}

	@Override
	public void onTick() {
		ClientPacketListener connection = mc.getConnection();
		if (connection == null || mc.player == null || mc.level == null) {
			// Only as we leave: joining, updates can come before there's a world
			if (lastLevel != null) modeUpdates.clear();
			lastLevel = null;
			return;
		}
		int now = goliathId();
		if (mc.level != lastLevel || now != lastGoliath) {
			boolean first = lastLevel == null;
			lastLevel = mc.level;
			lastGoliath = now;
			// On a join, keep the updates that came with it
			if (!first) modeUpdates.clear();
			arrive();
		}
		UUID id;
		while ((id = modeUpdates.poll()) != null) {
			PlayerInfo info = connection.getPlayerInfo(id);
			if (info != null && info.getTeam() != null && wanted(info.getProfile().name(), info.getTeam())) proven.add(info.getProfile().name());
		}
		if (settle > 0) {
			settle--;
			return;
		}
		if (reported && ++ticks % SCAN_TICKS != 0) return;
		Set<String> found = scan(connection);
		goliath = label();
		if (!reported) {
			reported = true;
			here = found;
			rtpAt = 0;
			if (found.isEmpty()) {
				if (reportEmpty.get()) ChatUtil.info("No " + (source.is(Source.MEDIA) ? "media" : source.is(Source.LIST) ? "listed players" : "media or listed players") + " on " + goliath);
			} else announce(new ArrayList<>(found), found.size(), true);
			return;
		}
		List<String> arrived = new ArrayList<>();
		for (String name : found) if (!here.contains(name)) arrived.add(name);
		here = found;
		if (!arrived.isEmpty()) announce(arrived, found.size(), false);
	}

	private Set<String> scan(ClientPacketListener connection) {
		Set<String> found = new TreeSet<>(String.CASE_INSENSITIVE_ORDER);
		String self = mc.player.getGameProfile().name();
		Set<String> listed = listed();
		for (PlayerTeam team : mc.level.getScoreboard().getPlayerTeams()) {
			boolean media = !source.is(Source.LIST) && isMedia(team);
			if (!media && listed.isEmpty()) continue;
			for (String member : team.getPlayers()) {
				if (!media && !listed.contains(member)) continue;
				if (!member.equalsIgnoreCase(self) && (connection.getPlayerInfo(member) == null || proven.contains(member))) found.add(member);
			}
		}
		return found;
	}

	/** The names from your list, when Source uses it (any case). */
	private Set<String> listed() {
		Set<String> out = new TreeSet<>(String.CASE_INSENSITIVE_ORDER);
		if (!source.is(Source.MEDIA)) out.addAll(players.items());
		return out;
	}

	/** Whether {@code name} on {@code team} is someone Source is looking for. */
	private boolean wanted(String name, PlayerTeam team) {
		return !source.is(Source.LIST) && isMedia(team) || listed().contains(name);
	}

	private static boolean isMedia(PlayerTeam team) {
		return team.getName().startsWith(MEDIA_TEAM) || team.getPlayerPrefix().getString().contains(MEDIA_PREFIX);
	}

	private void announce(List<String> names, int total, boolean summary) {
		String list = names.size() > 8 ? String.join(", ", names.subList(0, 8)) + " +" + (names.size() - 8) : String.join(", ", names);
		String area = area();
		String noun = source.is(Source.MEDIA) ? "media base" : source.is(Source.LIST) ? "listed base" : "base";
		String bases = total + " " + noun + (total == 1 ? "" : "s") + (area == null ? "" : " within " + area + " blocks");
		ChatUtil.info(summary ? bases + " on " + goliath + ": " + list : list + " joined " + goliath + ", now " + bases);
		if (summary && afterRtp && title.get()) {
			//? if >=26.1 {
			/*var titles = mc.gui.hud;
			*///?} else {
			var titles = mc.gui;
			//?}
			titles.setTimes(5, 60, 15);
			titles.setSubtitle(Component.literal(area == null ? "on this goliath" : "within " + area + " blocks"));
			String heading = source.is(Source.MEDIA) ? "Media Base" : source.is(Source.LIST) ? "Listed Base" : "Base";
			titles.setTitle(Component.literal("§d" + total + " " + heading + (total == 1 ? "" : "s")));
			mc.getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.NOTE_BLOCK_PLING, 1.4f));
		}
	}

	// ---------------------------------------------------------------- .media debug

	private static void forgetSent(String since) {
		synchronized (sent) {
			sent.clear();
			teamSent.clear();
		}
		sentSince = since;
		sentSinceAt = System.currentTimeMillis();
	}

	/** Counts what the server says about players, whether or not the module is on. Runs on the netty thread. */
	public static void ingest(net.minecraft.network.protocol.Packet<?> packet) {
		switch (packet) {
			case ClientboundLoginPacket login -> forgetSent("joining a server");
			case ClientboundRespawnPacket respawn -> {
				// Some proxies send one right after joining: keep what came with the join
				if (System.currentTimeMillis() - sentSinceAt > 2000) forgetSent("changing world");
			}
			case ClientboundPlayerInfoUpdatePacket info -> {
				boolean joins = info.actions().contains(ClientboundPlayerInfoUpdatePacket.Action.ADD_PLAYER);
				synchronized (sent) {
					for (ClientboundPlayerInfoUpdatePacket.Entry entry : info.entries()) {
						if (entry == null || entry.profileId() == null) continue;
						Map<String, Integer> counts = sent.computeIfAbsent(entry.profileId(), id -> new java.util.TreeMap<>());
						// What comes with a join says less than the same thing sent on its own
						if (joins) counts.merge("add", 1, Integer::sum);
						else for (var action : info.actions()) counts.merge(action.name().toLowerCase(Locale.ROOT), 1, Integer::sum);
					}
				}
			}
			case ClientboundPlayerInfoRemovePacket removed -> {
				synchronized (sent) {
					for (UUID id : removed.profileIds()) sent.computeIfAbsent(id, key -> new java.util.TreeMap<>()).merge("remove", 1, Integer::sum);
				}
			}
			case ClientboundSetPlayerTeamPacket team -> {
				if (team.getPlayerAction() == null) return;
				String what = team.getPlayerAction().name().toLowerCase(Locale.ROOT) + (team.getTeamAction() == null ? "" : " with new team");
				synchronized (sent) {
					for (String name : team.getPlayers()) teamSent.computeIfAbsent(name, key -> new java.util.TreeMap<>()).merge(what, 1, Integer::sum);
				}
			}
			default -> {
			}
		}
	}

	public void command(String[] args) {
		if (args.length < 2 || !args[1].equalsIgnoreCase("debug")) {
			ChatUtil.info("Usage: " + dev.femboyware.manager.CommandManager.PREFIX + "media debug");
			return;
		}
		if (mc.player == null || mc.level == null || mc.getConnection() == null) return;
		String where = label();
		Path file = FabricLoader.getInstance().getGameDir().resolve("femboyware").resolve("media-debug")
			.resolve(LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH-mm-ss")) + " " + where + ".txt");
		try {
			Files.createDirectories(file.getParent());
			Files.writeString(file, report(mc.getConnection(), where));
			ChatUtil.info("Saved to " + file.toAbsolutePath().normalize());
		} catch (IOException e) {
			FemboyWare.LOGGER.error("Couldn't save the media debug file", e);
			ChatUtil.info("Couldn't save the file: " + e.getMessage());
		}
	}

	/** Everything that might tell who's on this goliath. Names and ranks only: no coordinates. */
	private String report(ClientPacketListener connection, String where) {
		Map<UUID, Map<String, Integer>> players = new HashMap<>();
		Map<String, Map<String, Integer>> teams = new HashMap<>();
		synchronized (sent) {
			sent.forEach((id, counts) -> players.put(id, new java.util.TreeMap<>(counts)));
			teamSent.forEach((name, counts) -> teams.put(name, new java.util.TreeMap<>(counts)));
		}
		StringBuilder out = new StringBuilder("Media Base Finder debug\n");
		out.append("goliath: ").append(where).append(", dimension: ").append(mc.level.dimension().identifier()).append('\n');
		out.append("counting since ").append(sentSince).append(", ").append((System.currentTimeMillis() - sentSinceAt) / 1000).append(" s ago\n");
		out.append("source: ").append(source.get()).append(", reported now: ").append(scan(connection)).append('\n');
		out.append("tab list: ").append(connection.getOnlinePlayers().size()).append(" known, ").append(connection.getListedOnlinePlayers().size()).append(" shown\n");
		List<String> near = new ArrayList<>();
		for (var player : mc.level.players()) if (player != mc.player) near.add(player.getGameProfile().name());
		out.append("players in view: ").append(near).append("\n\n== teams: name | prefix | members | in tab | not in tab\n");
		List<PlayerTeam> sorted = new ArrayList<>(mc.level.getScoreboard().getPlayerTeams());
		sorted.sort(java.util.Comparator.comparing(PlayerTeam::getName));
		for (PlayerTeam team : sorted) {
			List<String> away = new ArrayList<>();
			for (String member : team.getPlayers()) if (connection.getPlayerInfo(member) == null) away.add(member);
			out.append(team.getName()).append(" | ").append(escaped(team.getPlayerPrefix().getString())).append(" | ").append(team.getPlayers().size())
				.append(" | ").append(team.getPlayers().size() - away.size()).append(" | ").append(away.size()).append(isMedia(team) ? " | MEDIA" : "").append('\n');
			if (!away.isEmpty()) out.append("    not in tab: ").append(String.join(", ", away.subList(0, Math.min(200, away.size())))).append('\n');
		}
		out.append("\n== tab list: name | team | game mode | ping | order | shown | tab name | sent about them | sent about their team\n");
		List<PlayerInfo> online = new ArrayList<>(connection.getOnlinePlayers());
		online.sort(java.util.Comparator.comparing(info -> info.getProfile().name(), String.CASE_INSENSITIVE_ORDER));
		for (PlayerInfo info : online) {
			String name = info.getProfile().name();
			out.append(name).append(" | ").append(info.getTeam() == null ? "-" : info.getTeam().getName()).append(" | ").append(info.getGameMode()).append(" | ").append(info.getLatency())
				.append(" | ").append(info.getTabListOrder()).append(" | ").append(connection.getListedOnlinePlayers().contains(info))
				.append(" | ").append(info.getTabListDisplayName() == null ? "-" : escaped(info.getTabListDisplayName().getString()))
				.append(" | ").append(players.getOrDefault(info.getProfile().id(), Map.of())).append(" | ").append(teams.getOrDefault(name, Map.of())).append('\n');
		}
		return out.toString();
	}

	/** Symbols as their codes, so a changed rank icon shows up. */
	private static String escaped(String text) {
		StringBuilder out = new StringBuilder();
		text.codePoints().forEach(c -> {
			if (c >= 32 && c < 127) out.appendCodePoint(c);
			else out.append(String.format("<%X>", c));
		});
		return out.toString();
	}

	private String area() {
		if (mc.player == null || mc.level == null || mc.level.dimension() != Level.OVERWORLD) return null;
		DonutGoliaths.Goliath at = DonutGoliaths.at(mc.player.getX(), mc.player.getZ());
		if (at == null) return null;
		int[] c = DonutGoliaths.CELLS[at.region()][at.index()];
		String w = blocks(c[2] - c[0]), l = blocks(c[3] - c[1]);
		return w.equals(l) ? w : w + " x " + l;
	}

	private static String blocks(int squares) {
		return String.format(Locale.ROOT, "%,d", squares * DonutGoliaths.SQUARE);
	}
}
