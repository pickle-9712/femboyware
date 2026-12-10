package dev.femboyware.module.donut;

import dev.femboyware.event.PacketEvent;
import dev.femboyware.module.Category;
import dev.femboyware.module.Module;
import dev.femboyware.setting.BoolSetting;
import dev.femboyware.setting.EnumSetting;
import dev.femboyware.setting.NumberSetting;
import dev.femboyware.setting.StringSetting;
import java.util.Locale;
import net.minecraft.network.protocol.game.ClientboundPlayerChatPacket;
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
	private final BoolSetting stopOnAccept = add(new BoolSetting("Stop On Accept", "Turn off when a server message contains the accept phrase", true));
	private final StringSetting acceptPhrase = add(new StringSetting("Accept Phrase", "Text that appears in the accept message (e.g. teleport)", "teleport"));

	private int ticks;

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
		mc.getConnection().sendCommand(command);
		ticks = (int) Math.max(20, interval.get() * 20);
	}

	@Override
	public void onPacketReceive(PacketEvent event) {
		String text;
		if (event.getPacket() instanceof ClientboundSystemChatPacket p && !p.overlay()) text = p.content().getString();
		else if (event.getPacket() instanceof ClientboundPlayerChatPacket p) text = p.body().content();
		else return;
		if (!stopOnAccept.get()) return;
		String phrase = acceptPhrase.get().trim();
		if (!phrase.isEmpty() && text.toLowerCase(Locale.ROOT).contains(phrase.toLowerCase(Locale.ROOT))) {
			mc.execute(() -> {
				if (isEnabled()) toggle();
			});
		}
	}
}
