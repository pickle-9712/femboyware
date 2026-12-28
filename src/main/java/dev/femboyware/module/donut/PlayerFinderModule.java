package dev.femboyware.module.donut;

import dev.femboyware.manager.CommandManager;
import dev.femboyware.manager.PlayerSightings;
import dev.femboyware.module.Category;
import dev.femboyware.module.Module;
import dev.femboyware.setting.BoolSetting;
import dev.femboyware.setting.NumberSetting;
import dev.femboyware.setting.StringSetting;
import dev.femboyware.util.ChatUtil;
import dev.femboyware.util.DonutGoliaths;
import dev.femboyware.util.DonutStaff;
import dev.femboyware.util.Toasts;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.level.Level;

/**
 * DonutSMP: finds which goliath a player is on. {@link ShardProbe} tells whether they're on the one
 * you're on; to look at the others you have to be there, so this /rtps round the regions you pick
 * until it lands on theirs.
 */
public class PlayerFinderModule extends Module {
	private static final int SETTLE_TICKS = 40, RESEND_TICKS = 200, MOST_RESENDS = 6;
	private static final double LANDED_SQ = 10_000;

	private final StringSetting player = add(new StringSetting("Player", "Who to look for", ""));
	private final BoolSetting[] regions = new BoolSetting[DonutGoliaths.REGIONS.length];
	private final NumberSetting delay = add(new NumberSetting("Hop Delay (s)", "Wait between one /rtp and the next", 6, 2, 60, 1));
	private final NumberSetting hops = add(new NumberSetting("Max Hops", "Give up after this many /rtp", 150, 5, 1000, 5));

	private enum Step { LEARN, ONLINE, SETTLE, CHECK, WAIT, TRAVEL }

	private final ShardProbe probe = new ShardProbe();
	private Object probedConnection;
	private final Set<DonutGoliaths.Goliath> checked = new HashSet<>();
	private Step step;
	private String target = "";
	private boolean hopping, asked;
	/** Set by the command: just this goliath. */
	private boolean onlyHere;
	private int wait, sent, resends;
	private String pending;
	private ClientLevel level;
	private double lastX, lastZ;

	public PlayerFinderModule() {
		super("Player Finder", "Finds which DonutSMP goliath a player is on: checks the one you're on, then /rtps round the others. " + CommandManager.PREFIX + "find <name> only checks where you are", Category.MISC);
		for (int i = 0; i < regions.length; i++) regions[i] = add(new BoolSetting(DonutGoliaths.REGIONS[i], "Look on " + DonutGoliaths.REGIONS[i] + " goliaths", true));
	}

	@Override
	protected void onEnable() {
		target = player.get().trim();
		hopping = !onlyHere;
		onlyHere = false;
		// Never on its own when the game starts with this left on
		if (mc.player == null || mc.level == null || mc.getConnection() == null) {
			setEnabled(false);
			return;
		}
		if (!target.matches("\\.?\\w{2,16}")) {
			finish("type who to look for in Player, or use " + CommandManager.PREFIX + "find <name>");
			return;
		}
		if (!DonutStaff.onDonut()) {
			finish("this only works on DonutSMP");
			return;
		}
		checked.clear();
		sent = resends = 0;
		pending = null;
		asked = false;
		remember();
		PlayerSightings.Sighting last = PlayerSightings.last(target);
		if (last != null) ChatUtil.info("Player Finder: you last came across " + last.name() + " on " + last.place() + ", " + ago(last.at()));
		if (visible()) {
			found();
			return;
		}
		if (probedConnection != mc.getConnection() || !probe.ready()) {
			probedConnection = mc.getConnection();
			probe.learn();
			ChatUtil.info("Player Finder: working out how to ask who's here, this can take a minute");
		}
		step = Step.LEARN;
	}

	@Override
	protected void onDisable() {
		probe.stop();
		step = null;
		pending = null;
	}

	@Override
	public String getInfo() {
		return step == null ? null : hopping && sent > 0 ? target + " " + checked.size() : target;
	}

	private void remember() {
		level = mc.level;
		lastX = mc.player.getX();
		lastZ = mc.player.getZ();
	}

	@Override
	public void onTick() {
		if (step == null) return;
		if (mc.player == null || mc.level == null || mc.getConnection() == null) {
			// Changing goliath can leave you between worlds for a moment
			if (mc.getConnection() == null) setEnabled(false);
			return;
		}
		boolean moved = mc.level != level || square(mc.player.getX() - lastX) + square(mc.player.getZ() - lastZ) > LANDED_SQ;
		remember();
		probe.tick();
		// An answer can end the search
		if (step == null) return;
		if (visible()) {
			found();
			return;
		}
		if (moved && step != Step.LEARN) {
			// Answers on their way were about the goliath you've left
			if (step != Step.ONLINE) probe.stop();
			pending = null;
			resends = 0;
			if (step != Step.ONLINE) {
				step = Step.SETTLE;
				wait = SETTLE_TICKS;
			}
			return;
		}
		switch (step) {
			case LEARN -> {
				if (!probe.ready()) {
					if (!probe.busy()) probe.learn();
					return;
				}
				if (probe.local() == null) {
					finish("none of DonutSMP's commands give away who's on this goliath, so it can only spot " + target + " in view. The details are in the game's log");
					return;
				}
				step = Step.ONLINE;
				asked = false;
			}
			case ONLINE -> {
				if (probe.network() == null) {
					step = Step.CHECK;
					asked = false;
				} else if (!asked) {
					asked = true;
					probe.askFor(probe.network(), target, names -> {
						asked = false;
						if (names != null && !has(names)) finish(target + " isn't online, or is hidden");
						else step = Step.CHECK;
					});
				}
			}
			case SETTLE -> {
				if (--wait <= 0) step = Step.CHECK;
			}
			case CHECK -> check();
			case WAIT -> {
				if (--wait <= 0) hop();
			}
			case TRAVEL -> {
				if (++wait < RESEND_TICKS) return;
				if (++resends > MOST_RESENDS) finish("/rtp isn't taking you anywhere, so it stopped after " + checked.size() + " goliaths");
				else rtp(pending);
			}
		}
	}

	private void check() {
		DonutGoliaths.Goliath here = here();
		if (here != null && checked.contains(here)) {
			next();
			return;
		}
		if (asked) return;
		asked = true;
		probe.askFor(probe.local(), target, names -> {
			asked = false;
			if (names == null) {
				// No answer isn't a no: look here again another time
				if (hopping) next();
				else finish("the server didn't answer, try again");
				return;
			}
			if (has(names)) {
				found();
				return;
			}
			if (here != null) checked.add(here);
			if (hopping) next();
			else finish(target + " is online, but not on " + where() + ". " + CommandManager.PREFIX + "find " + target + " hop looks on the others, by using /rtp");
		});
	}

	private void next() {
		if (sent >= hops.getInt()) {
			finish(target + " wasn't on any of the " + checked.size() + " goliaths it landed on");
			return;
		}
		step = Step.WAIT;
		wait = delay.getInt() * 20;
	}

	/** To the region with the most left to check. /rtp doesn't take you to the region you're already in. */
	private void hop() {
		DonutGoliaths.Goliath here = here();
		int current = here == null ? -1 : here.region(), best = -1, other = -1;
		double most = 0;
		boolean anyLeft = false;
		for (int region = 0; region < regions.length; region++) {
			if (region != current && other < 0) other = region;
			if (!regions[region].get()) continue;
			int total = 0, left = 0;
			for (int index = 0; index < DonutGoliaths.CELLS[region].length; index++) {
				DonutGoliaths.Goliath one = new DonutGoliaths.Goliath(region, index);
				if (one.rtp() == null) continue;
				total++;
				if (!checked.contains(one)) left++;
			}
			anyLeft |= left > 0;
			if (region != current && total > 0 && (double) left / total > most) {
				most = (double) left / total;
				best = region;
			}
		}
		if (!anyLeft) {
			finish(target + " wasn't on any goliath in the regions you picked. They may be at spawn, AFK, or have moved");
			return;
		}
		rtp(DonutGoliaths.RTP[best >= 0 ? best : other]);
	}

	private void rtp(String region) {
		pending = region;
		mc.getConnection().sendCommand("rtp " + region);
		if (resends == 0) sent++;
		step = Step.TRAVEL;
		wait = 0;
		asked = false;
	}

	private boolean has(List<String> names) {
		String wanted = CompletionChannel.core(target);
		return names.stream().anyMatch(name -> CompletionChannel.core(name).equals(wanted));
	}

	private boolean visible() {
		for (var other : mc.level.players()) if (other.getId() >= 0 && other != mc.player && other.getGameProfile().name().equalsIgnoreCase(target)) return true;
		return false;
	}

	private void found() {
		String where = where();
		PlayerSightings.put(target, where);
		Toasts.show("Player Finder", target + " is on " + where);
		mc.getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.NOTE_BLOCK_PLING, 1.4f));
		finish(target + " is on " + where + " with you right now" + (sent > 0 ? ", found after " + sent + " /rtp" : ""));
	}

	private void finish(String message) {
		ChatUtil.chat("Player Finder: " + message);
		setEnabled(false);
	}

	private DonutGoliaths.Goliath here() {
		if (mc.level.dimension() == Level.END) return null;
		double scale = mc.level.dimension() == Level.NETHER ? 8 : 1;
		return DonutGoliaths.at(mc.player.getX() * scale, mc.player.getZ() * scale);
	}

	private String where() {
		String place = PlayerSightings.place();
		return place == null ? "this server" : place;
	}

	private static double square(double value) {
		return value * value;
	}

	private static String ago(long at) {
		long minutes = Math.max(0, System.currentTimeMillis() - at) / 60_000;
		if (minutes < 1) return "just now";
		if (minutes < 60) return minutes + " min ago";
		return minutes < 48 * 60 ? minutes / 60 + " h ago" : minutes / (24 * 60) + " days ago";
	}

	/** {@code .find <name> [hop]} and {@code .find stop}. */
	public void command(String[] args) {
		if (args.length < 2) {
			ChatUtil.info("Usage: " + CommandManager.PREFIX + "find <name>  (is on this goliath?), " + CommandManager.PREFIX + "find <name> hop  (looks everywhere with /rtp), " + CommandManager.PREFIX + "find stop");
			return;
		}
		boolean running = isEnabled();
		if (running) setEnabled(false);
		if (args[1].toLowerCase(Locale.ROOT).equals("stop") && args.length == 2) {
			ChatUtil.info(running ? "Player Finder: stopped" : "Player Finder isn't looking for anyone");
			return;
		}
		player.set(args[1]);
		onlyHere = args.length < 3 || !args[2].equalsIgnoreCase("hop");
		setEnabled(true);
	}
}
