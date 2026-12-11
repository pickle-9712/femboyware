package dev.femboyware.module.donut;

import dev.femboyware.event.PacketEvent;
import dev.femboyware.module.Category;
import dev.femboyware.module.Module;
import dev.femboyware.setting.BoolSetting;
import dev.femboyware.setting.EnumSetting;
import dev.femboyware.setting.NumberSetting;
import dev.femboyware.setting.StringSetting;
import java.util.Locale;
import net.minecraft.network.protocol.game.ClientboundSystemChatPacket;

/**
 * Repeatedly sends /tpa or /tpahere to a target until you stop it (or it's accepted).
 * Ported as close to 1:1 as possible from a friend's Meteor addon, with their permission.
 */
public class AutoTpaModule extends Module {
	public enum Mode { TPA, TPAHere }

	private final StringSetting target = add(new StringSetting("Target", "Player name to request", ""));
	private final EnumSetting<Mode> mode = add(new EnumSetting<>("Mode", "TPA goes to them; TPAHere brings them to you", Mode.TPA));
	private final NumberSetting interval = add(new NumberSetting("Interval", "Seconds between requests (min 1)", 5, 1, 60, 1));
	private final BoolSetting stopOnAccept = add(new BoolSetting("Stop On Accept", "Turn off when a server message contains the accept phrase (not the one saying your request was sent, nor players' chat)", true));
	private final BoolSetting muteSounds = add(new BoolSetting("Mute Sounds", "Mute the sound the server plays back each time it sends (the ding right after a request or message)", true));
	private final StringSetting acceptPhrase = add(new StringSetting("Accept Phrase", "Text that appears in the accept message (e.g. teleport)", "teleport"));

	private int ticks;
	/** When the last request went out, for Mute Sounds. */
	private volatile long sentAt;

	public AutoTpaModule() {
		super("Auto Tpa", "Repeatedly sends /tpa or /tpahere to a target until you stop it (or it's accepted)", Category.AUTO);
	}

	@Override
	protected void onEnable() {
		ticks = 0;
	}

	@Override
	public void onTick() {
		if (mc.player == null || mc.getConnection() == null) return;
		String name = target.get().trim();
		if (name.isEmpty()) return;
		if (ticks > 0) {
			ticks--;
			return;
		}
		String command = (mode.get() == Mode.TPAHere ? "tpahere " : "tpa ") + name;
		sentAt = System.currentTimeMillis();
		mc.getConnection().sendCommand(command);
		ticks = (int) Math.max(20, interval.get() * 20);
	}

	@Override
	public void onPacketReceive(PacketEvent event) {
		if (muteSounds.get() && dev.femboyware.util.CommandSounds.isReply(event.getPacket(), sentAt)) {
			event.cancel();
			return;
		}
		// Server messages only: another player typing the phrase in chat isn't an accept
		if (!(event.getPacket() instanceof ClientboundSystemChatPacket p) || p.overlay() || !stopOnAccept.get()) return;
		String text = p.content().getString().toLowerCase(Locale.ROOT);
		String phrase = acceptPhrase.get().trim().toLowerCase(Locale.ROOT);
		if (phrase.isEmpty() || !text.contains(phrase) || notAnAccept(text)) return;
		mc.execute(() -> {
			if (isEnabled()) toggle();
		});
	}

	/**
	 * The server's other lines about a request that also mention teleporting: the one confirming
	 * yours went out ("you sent a teleport request"), and ones saying it's still waiting, timed out
	 * or was turned down. None of them mean it was accepted.
	 */
	private static boolean notAnAccept(String text) {
		return text.contains("sent") || text.contains("pending") || text.contains("already") || text.contains("expired")
			|| text.contains("denied") || text.contains("declined") || text.contains("cancel") || text.contains("cooldown");
	}
}
