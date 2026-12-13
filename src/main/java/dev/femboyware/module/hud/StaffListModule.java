package dev.femboyware.module.hud;

import dev.femboyware.gui.HudKit;
import dev.femboyware.gui.StarDraw;
import dev.femboyware.setting.BoolSetting;
import dev.femboyware.setting.StringSetting;
import dev.femboyware.util.ChatUtil;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.multiplayer.PlayerInfo;
import net.minecraft.network.chat.Component;
import net.minecraft.world.level.GameType;
import net.minecraft.world.scores.PlayerTeam;

/**
 * Who on the server is staff: anyone in the tab list whose rank (team prefix or tab name) reads
 * like Owner, Admin, Mod, Helper and so on, plus any names you add. Shows their rank, and whether
 * they're in spectator (often how staff watch), and can tell you when one joins or leaves.
 */
public class StaffListModule extends HudElement {
	/** Rank words that mean staff, as whole words. */
	private static final Pattern RANKS = Pattern.compile("\\b(owner|co-?owner|founder|admin(istrator)?|sr\\.? ?admin|manager|head|mod(erator)?|sr\\.? ?mod|jr\\.? ?mod|trial ?mod|t-?mod|helper|staff|support|dev(eloper)?|builder|janitor|guard)\\b");

	private final StringSetting extra = add(new StringSetting("Extra Names", "More staff names, comma separated", ""));
	private final StringSetting extraRanks = add(new StringSetting("Extra Ranks", "More rank words that mean staff, comma separated", ""));
	private final BoolSetting notify = add(new BoolSetting("Notify", "Say in chat when staff join or leave", true));

	private record Staff(String name, String rank, boolean spectating, PlayerInfo info) {
	}

	private List<Staff> staff = new ArrayList<>();
	private final Map<String, String> seen = new LinkedHashMap<>();
	private boolean first = true;

	public StaffListModule() {
		super("Staff List", "Staff online on the server", 1, 30);
	}

	@Override
	protected void onEnable() {
		seen.clear();
		first = true;
	}

	@Override
	public void onTick() {
		if (mc.getConnection() == null || mc.player == null) {
			staff = new ArrayList<>();
			seen.clear();
			first = true;
			return;
		}
		if (mc.player.tickCount % 10 != 0) return;
		List<String> names = new ArrayList<>(), ranks = new ArrayList<>();
		for (String n : extra.get().split(",")) if (!n.isBlank()) names.add(n.trim().toLowerCase(Locale.ROOT));
		for (String r : extraRanks.get().split(",")) if (!r.isBlank()) ranks.add(r.trim().toLowerCase(Locale.ROOT));
		List<Staff> found = new ArrayList<>();
		for (PlayerInfo info : mc.getConnection().getOnlinePlayers()) {
			String name = info.getProfile().name();
			String rank = rank(info, ranks);
			if (rank == null && names.contains(name.toLowerCase(Locale.ROOT))) rank = "Staff";
			if (rank == null) continue;
			found.add(new Staff(name, rank, info.getGameMode() == GameType.SPECTATOR, info));
		}
		found.sort((a, b) -> a.name.compareToIgnoreCase(b.name));
		staff = found;
		Map<String, String> now = new LinkedHashMap<>();
		for (Staff s : found) now.put(s.name, s.rank);
		if (notify.get() && !first) {
			for (var e : now.entrySet()) if (!seen.containsKey(e.getKey())) ChatUtil.info("Staff joined: " + e.getValue() + " " + e.getKey());
			for (var e : seen.entrySet()) if (!now.containsKey(e.getKey())) ChatUtil.info("Staff left: " + e.getValue() + " " + e.getKey());
		}
		first = false;
		seen.clear();
		seen.putAll(now);
	}

	/** Whether someone in the tab list is staff by their rank (for Anti Vanish). */
	public static boolean staffRank(PlayerInfo info) {
		return info != null && rank(info, List.of()) != null;
	}

	/** Their staff rank as written, or null if they're not staff. */
	private static String rank(PlayerInfo info, List<String> extraRanks) {
		// DonutSMP: the purple (staff) or green (dev) star in the tab list
		String star = dev.femboyware.util.DonutStaff.starRank(info);
		if (star != null) return star;
		StringBuilder text = new StringBuilder();
		PlayerTeam team = info.getTeam();
		if (team != null) text.append(team.getPlayerPrefix().getString()).append(' ').append(team.getPlayerSuffix().getString()).append(' ');
		Component display = info.getTabListDisplayName();
		if (display != null) text.append(display.getString());
		String all = text.toString().replaceAll("[\\[\\]()<>|:»«•✦★]", " ").trim();
		String lower = all.toLowerCase(Locale.ROOT);
		var m = RANKS.matcher(lower);
		if (m.find()) return capitalise(all.substring(m.start(), m.end()));
		for (String r : extraRanks) if (lower.contains(r)) return capitalise(r);
		return null;
	}

	private static String capitalise(String s) {
		return s.isEmpty() ? s : s.substring(0, 1).toUpperCase(Locale.ROOT) + s.substring(1);
	}

	private static final int W = 112, ROW = 13, HEAD = 18;

	private List<Staff> shown(boolean editing) {
		List<Staff> list = staff;
		if (list.isEmpty() && editing) list = List.of(new Staff("Notch", "Owner", false, null), new Staff("jeb_", "Sr. Mod", true, null));
		return list;
	}

	@Override
	public int width(boolean editing) {
		return W;
	}

	@Override
	public int height(boolean editing) {
		return HEAD + shown(editing).size() * ROW + 4;
	}

	/** A colour for each kind of rank: owners blue, admins red, mods green, helpers gold, the rest violet. */
	private static int rankColor(String rank) {
		String r = rank.toLowerCase(Locale.ROOT);
		if (r.contains("owner") || r.contains("founder") || r.contains("manager")) return 0xFF7EA6FF;
		if (r.contains("admin")) return 0xFFFF7A7A;
		if (r.contains("mod")) return 0xFF63D98F;
		if (r.contains("helper") || r.contains("support")) return 0xFFFFC857;
		if (r.contains("dev")) return 0xFF5EE0E0;
		return 0xFFB18CFF;
	}

	@Override
	protected void draw(GuiGraphics context, int left, int top, boolean editing) {
		List<Staff> list = shown(editing);
		int h = height(editing);
		HudKit.card(context, left, top, left + W, top + h, 6);
		// Header: an icon, the title and how many are on
		StarDraw.rect(context, left + 4, top + 4, left + 14, top + 14, 3, 0x22FFFFFF);
		HudKit.icon(context, "shield", left + 9, top + 9, 6.5f, HudKit.TEXT);
		HudKit.text(context, "Staff", left + 18, top + 6.2f, 0.72f, HudKit.TEXT, true);
		String online = list.size() + " online";
		float ow = HudKit.width(online, 0.5f, true) + 13;
		int pillColor = list.isEmpty() ? 0xFF8E8A99 : 0xFFFF6FAE;
		StarDraw.rect(context, left + W - 4 - ow, top + 5, left + W - 4, top + 13, 4, (0x30 << 24) | (pillColor & 0xFFFFFF));
		StarDraw.circle(context, left + W - ow + 0.5f, top + 9, 1.6f, pillColor);
		HudKit.text(context, online, left + W - ow + 4, top + 6.6f, 0.5f, pillColor, true);
		float y = top + HEAD;
		for (Staff st : list) {
			if (st.info() != null) HudKit.face(context, st.info(), left + 5, y + 2, 9);
			else HudKit.icon(context, "person", left + 9.5f, y + 6.5f, 8, HudKit.MUTED);
			float tagW = HudKit.width(st.rank().toUpperCase(Locale.ROOT), 0.5f, true) + 7;
			String name = HudKit.fit(st.name(), W - 26 - tagW, 0.66f, true);
			HudKit.text(context, name, left + 18, y + 4, 0.66f, st.spectating() ? HudKit.MUTED : HudKit.TEXT, true);
			HudKit.tag(context, st.rank().toUpperCase(Locale.ROOT), left + W - 5, y + 6.5f, rankColor(st.rank()));
			y += ROW;
		}
	}
}
