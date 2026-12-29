package dev.femboyware.module.render;

import dev.femboyware.FemboyWare;
import dev.femboyware.event.PacketEvent;
import dev.femboyware.event.Render3DEvent;
import dev.femboyware.module.Category;
import dev.femboyware.module.Module;
import dev.femboyware.setting.BoolSetting;
import dev.femboyware.setting.NumberSetting;
import dev.femboyware.util.ChatUtil;
import dev.femboyware.util.MaceDamage;
import dev.femboyware.util.RenderUtil;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientboundBundlePacket;
import net.minecraft.network.protocol.game.ClientboundEntityEventPacket;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityEvent;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;

/**
 * Counts every player's totem pops this fight, shows whether they're holding a totem right now, and
 * guesses how many they've got left from the totems a kit on your server comes with. Shown over their
 * head, on Nametags and on the Target HUD; Pop Snipe and the rest can ask it too.
 */
public class TotemTrackerModule extends Module {
	private final BoolSetting overhead = add(new BoolSetting("Overhead", "Pops and totem over their head", true));
	private final BoolSetting onNametags = add(new BoolSetting("On Nametags", "Add the pops to Nametags' line", true));
	private final BoolSetting announce = add(new BoolSetting("Announce", "Say in chat (only you see it) when someone pops, and when they die after popping", true));
	private final NumberSetting kitTotems = add(new NumberSetting("Kit Totems", "Totems a full kit has on your server, to guess how many they've got left (0: don't guess)", 0, 0, 64, 1));
	private final NumberSetting resetAfter = add(new NumberSetting("Reset After", "Seconds with no pop before their count starts again (0: only when they die or leave)", 120, 0, 600, 10));
	private final BoolSetting yours = add(new BoolSetting("Yours", "Count your own pops too", false));

	private record Track(String name, int pops, long last) {}

	private static final Map<UUID, Track> TRACKS = new ConcurrentHashMap<>();

	public TotemTrackerModule() {
		super("Totem Tracker", "Counts each player's totem pops and guesses how many they've got left", Category.ESP);
	}

	@Override
	protected void onDisable() {
		TRACKS.clear();
	}

	/** Their pops this fight, 0 if none (or the tracker's off). */
	public static int pops(Player player) {
		Track track = track(player);
		return track == null ? 0 : track.pops;
	}

	/** Totems they should have left by Kit Totems, or -1 if it isn't set. */
	public static int left(Player player) {
		TotemTrackerModule self = self();
		if (self == null || self.kitTotems.getInt() <= 0) return -1;
		return Math.max(0, self.kitTotems.getInt() - pops(player));
	}

	/** Short text for the Target HUD, like "3 pops · ~5 left" or "no totem", or null when there's nothing to say. */
	public static String text(Player player) {
		return text(player, true);
	}

	/**
	 * Like {@link #text(Player)}; without {@code always}, nothing for players who haven't popped, so
	 * not everyone in sight gets a "no totem" over their head.
	 */
	public static String text(Player player, boolean always) {
		TotemTrackerModule self = self();
		if (self == null) return null;
		int popped = pops(player);
		boolean holds = MaceDamage.totem(player);
		if (popped == 0 && (holds || !always)) return null;
		StringBuilder text = new StringBuilder();
		if (popped > 0) text.append(popped).append(popped == 1 ? " pop" : " pops");
		int left = left(player);
		if (left >= 0 && popped > 0) text.append(" · ~").append(left).append(" left");
		if (!holds) text.append(text.isEmpty() ? "" : " · ").append("no totem");
		return text.toString();
	}

	/** The colour for {@link #text}: red with no totem in hand, orange when nearly out, gold otherwise. */
	public static int color(Player player) {
		if (!MaceDamage.totem(player)) return 0xFFFF5566;
		int left = left(player);
		return left >= 0 && left <= 2 ? 0xFFFF9944 : 0xFFFFD24A;
	}

	/** For Nametags: the text when On Nametags is on. */
	public static String nametag(Player player) {
		TotemTrackerModule self = self();
		return self == null || !self.onNametags.get() ? null : text(player, false);
	}

	private static TotemTrackerModule self() {
		if (FemboyWare.getModules() == null) return null;
		TotemTrackerModule self = FemboyWare.getModules().get(TotemTrackerModule.class);
		return self.isEnabled() ? self : null;
	}

	private static Track track(Player player) {
		TotemTrackerModule self = self();
		if (self == null || player == null) return null;
		Track track = TRACKS.get(player.getUUID());
		if (track == null) return null;
		if (self.resetAfter.getInt() > 0 && System.currentTimeMillis() - track.last > self.resetAfter.getInt() * 1000L) {
			TRACKS.remove(player.getUUID());
			return null;
		}
		return track;
	}

	@Override
	public void onPacketReceive(PacketEvent event) {
		Packet<?> packet = event.getPacket();
		if (packet instanceof ClientboundBundlePacket bundle) {
			for (Packet<?> inner : bundle.subPackets()) ingest(inner);
		} else ingest(packet);
	}

	private void ingest(Packet<?> packet) {
		if (!(packet instanceof ClientboundEntityEventPacket event)) return;
		byte id = event.getEventId();
		if (id != EntityEvent.PROTECTED_FROM_DEATH && id != EntityEvent.DEATH) return;
		// World state is only safe on the main thread
		mc.execute(() -> {
			if (mc.level == null) return;
			Entity entity = event.getEntity(mc.level);
			if (!(entity instanceof Player player) || player == mc.player && !yours.get()) return;
			if (id == EntityEvent.DEATH) {
				Track track = TRACKS.remove(player.getUUID());
				if (announce.get() && track != null && track.pops > 0) {
					ChatUtil.chat(player.getName().getString() + " died after popping " + track.pops + (track.pops == 1 ? " totem" : " totems"));
				}
				return;
			}
			Track old = track(player);
			int popped = (old == null ? 0 : old.pops) + 1;
			TRACKS.put(player.getUUID(), new Track(player.getName().getString(), popped, System.currentTimeMillis()));
			if (announce.get()) {
				int left = left(player);
				ChatUtil.chat(player.getName().getString() + " popped " + popped + (popped == 1 ? " totem" : " totems") + (left >= 0 ? ", ~" + left + " left" : ""));
			}
		});
	}

	@Override
	public void onTick() {
		if (mc.level == null) {
			TRACKS.clear();
			return;
		}
		// Gone from the server: their count goes with them
		if (mc.getConnection() != null) TRACKS.keySet().removeIf(uuid -> mc.getConnection().getPlayerInfo(uuid) == null);
	}

	@Override
	public void onRender3D(Render3DEvent event) {
		if (!overhead.get() || mc.level == null || dev.femboyware.module.effects.KillCamModule.playing()) return;
		float tickDelta = dev.femboyware.module.effects.FxModule.tickDelta();
		for (Player player : mc.level.players()) {
			if (player == mc.player && !yours.get()) continue;
			if (!player.isAlive() || mc.player.distanceTo(player) > 64) continue;
			String text = text(player, false);
			if (text == null) continue;
			Vec3 pos = player.getPosition(tickDelta).add(0, player.getBbHeight() + 0.85 + EmotesModule.tagLift(player, tickDelta), 0);
			// Small up close, still readable further off
			float scale = (float) Math.max(0.35, Math.min(1.2, mc.player.distanceTo(player) / 20));
			RenderUtil.drawText(event, text, pos, color(player), scale);
		}
	}
}
