package dev.femboyware.module.effects;

import com.mojang.authlib.GameProfile;
import dev.femboyware.FemboyWare;
import dev.femboyware.event.PacketEvent;
import dev.femboyware.mixin.WalkAnimationStateAccessor;
import dev.femboyware.module.Category;
import dev.femboyware.module.Module;
import dev.femboyware.module.larp.CinematicCameraModule;
import dev.femboyware.setting.BoolSetting;
import dev.femboyware.setting.EnumSetting;
import dev.femboyware.setting.NumberSetting;
import dev.femboyware.util.Rotation;
import dev.femboyware.util.TargetUtil;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.multiplayer.PlayerInfo;
import net.minecraft.client.player.RemotePlayer;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientboundBundlePacket;
import net.minecraft.network.protocol.game.ClientboundEntityEventPacket;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityEvent;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

/**
 * Replays your kills. It keeps the last few seconds of everyone round you (where they stood, which
 * way they looked, their swings, hits and gear) and when someone you hit dies, plays it back from a
 * film camera circling the fight, slowing right down for the killing blow, then their name. The
 * replay is drawn with stand-ins of everyone (the real players are hidden while it plays), so it
 * shows exactly what happened. Attack, use or sneak skips it.
 */
public class KillCamModule extends Module {
	public enum Shot { ORBIT, BEHIND_YOU, CLOSE_UP }

	private static final EquipmentSlot[] GEAR = {EquipmentSlot.MAINHAND, EquipmentSlot.OFFHAND, EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET};
	private static final double RECORD_RANGE = 48;
	private static final int MAX_GHOSTS = 12;
	/** Ticks of the death kept after the kill, so they're seen going down. */
	private static final int AFTER = 16;

	private final NumberSetting length = add(new NumberSetting("Length", "Seconds before the kill it replays", 5, 2, 10, 0.5));
	private final NumberSetting speed = add(new NumberSetting("Speed", "Replay speed (1: as it happened)", 1, 0.25, 2, 0.05));
	private final BoolSetting slowKill = add(new BoolSetting("Slow Kill", "Slow right down for the killing blow", true));
	private final EnumSetting<Shot> shot = add(new EnumSetting<>("Shot", "Orbit: circles the fight. Behind You: over your shoulder. Close Up: right on them", Shot.ORBIT));
	private final BoolSetting onlyWhenSafe = add(new BoolSetting("Only When Safe", "Skip the replay if anyone else you'd fight is close, so you're never blind in a fight", true));
	private final NumberSetting safeRange = add(new NumberSetting("Safe Range", "How close counts", 16, 4, 64, 1)).visibleWhen(onlyWhenSafe::get);
	private final BoolSetting banner = add(new BoolSetting("Banner", "Their name in big letters at the end", true));
	private final BoolSetting bars = add(new BoolSetting("Letterbox", "Black film bars top and bottom", true));

	/** One player at one tick. */
	private record Pose1(double x, double y, double z, float yaw, float pitch, float head, float body, float swing,
		int hurt, int death, float walkPos, float walkSpeed, boolean crouch, Gear gear) {}

	/** What they wore and held; a new one only when it changes. */
	private record Gear(ItemStack[] items) {}

	private final ArrayDeque<Map<UUID, Pose1>> frames = new ArrayDeque<>();
	private final Map<UUID, GameProfile> profiles = new HashMap<>();
	private final Map<UUID, Gear> lastGear = new HashMap<>();
	/** Players you've hit and when, to know a death was your kill. */
	private final Map<UUID, Long> hits = new HashMap<>();
	private ClientLevel recordedIn;

	/** A kill waiting for the end of their death to be recorded. */
	private UUID pending;
	private int pendingTicks;

	/** The replay: its frames, the stand-ins, whose kill it is and where in it we are. */
	private List<Map<UUID, Pose1>> film;
	private final Map<UUID, Ghost> ghosts = new HashMap<>();
	private UUID victim, me;
	private String victimName;
	private int killFrame;
	private double at;
	private long lastNanos, startNanos, endNanos;
	private float orbitFrom;
	private int lastSwingFrame;
	private static boolean playing;
	private static int nextId = -3_000_000;

	public KillCamModule() {
		super("Kill Cam", "Replays your kills from a film camera, slowing down for the killing blow", Category.EFFECTS);
	}

	/** A stand-in for a recorded player: their skin, no pushing, can't be hit or targeted. */
	public static final class Ghost extends RemotePlayer {
		private final UUID real;

		Ghost(ClientLevel level, GameProfile profile, UUID real) {
			super(level, profile);
			this.real = real;
		}

		@Override
		protected PlayerInfo getPlayerInfo() {
			var connection = net.minecraft.client.Minecraft.getInstance().getConnection();
			return connection == null ? null : connection.getPlayerInfo(real);
		}

		@Override
		public boolean isPushable() {
			return false;
		}

		@Override
		public boolean isPickable() {
			return false;
		}

		/** No name tag over them in the film: the renderer leaves it off anything with a rider. */
		@Override
		public boolean isVehicle() {
			return true;
		}
	}

	/** Whether a replay is on screen. */
	public static boolean playing() {
		return playing;
	}

	/** While it plays, the real players are hidden and only the stand-ins are drawn. */
	public static boolean hides(Entity entity) {
		return playing && entity instanceof Player && !(entity instanceof Ghost);
	}

	public static boolean isGhost(Entity entity) {
		return entity instanceof Ghost;
	}

	@Override
	protected void onDisable() {
		stop();
		frames.clear();
		hits.clear();
		pending = null;
	}

	// ---------------------------------------------------------------- recording

	@Override
	public void onPostAttack(Entity target) {
		if (target instanceof Player player && !(target instanceof Ghost)) hits.put(player.getUUID(), System.currentTimeMillis());
	}

	@Override
	public void onPacketReceive(PacketEvent event) {
		Packet<?> packet = event.getPacket();
		if (packet instanceof ClientboundBundlePacket bundle) {
			for (Packet<?> inner : bundle.subPackets()) died(inner);
		} else died(packet);
	}

	private void died(Packet<?> packet) {
		if (!(packet instanceof ClientboundEntityEventPacket event) || event.getEventId() != EntityEvent.DEATH) return;
		mc.execute(() -> {
			if (mc.level != null && event.getEntity(mc.level) instanceof Player player) killed(player);
		});
	}

	/** Someone died: a replay if it was someone you hit in the last few seconds. */
	private void killed(Player player) {
		if (player == mc.player || player instanceof Ghost || pending != null || playing) return;
		Long hit = hits.get(player.getUUID());
		if (hit == null || System.currentTimeMillis() - hit > 5000) return;
		hits.remove(player.getUUID());
		pending = player.getUUID();
		pendingTicks = 0;
		victimName = player.getName().getString();
	}

	@Override
	public void onTick() {
		if (mc.player == null || mc.level == null) return;
		if (recordedIn != mc.level) {
			stop();
			frames.clear();
			profiles.clear();
			lastGear.clear();
			hits.clear();
			pending = null;
			recordedIn = mc.level;
		}
		if (playing) {
			// Attack, use or sneak skips it; so does being hurt
			if (mc.options.keyAttack.isDown() || mc.options.keyUse.isDown() || mc.options.keyShift.isDown() || mc.player.hurtTime > 0 || !mc.player.isAlive()) stop();
			return;
		}
		record();
		// Health shows dead before the death event on some servers, and the event never comes on others
		for (Player player : mc.level.players()) {
			if (player.isDeadOrDying() && hits.containsKey(player.getUUID())) killed(player);
		}
		hits.values().removeIf(time -> System.currentTimeMillis() - time > 8000);
		if (pending != null && ++pendingTicks >= AFTER) {
			UUID who = pending;
			pending = null;
			play(who);
		}
	}

	private void record() {
		Map<UUID, Pose1> frame = new HashMap<>();
		for (Player player : mc.level.players()) {
			if (player instanceof Ghost || player.isSpectator() || player != mc.player && mc.player.distanceTo(player) > RECORD_RANGE) continue;
			UUID id = player.getUUID();
			profiles.putIfAbsent(id, player.getGameProfile());
			frame.put(id, new Pose1(player.getX(), player.getY(), player.getZ(), player.getYRot(), player.getXRot(), player.getYHeadRot(), player.yBodyRot,
				swingOf(player), player.hurtTime, player.deathTime, player.walkAnimation.position(), player.walkAnimation.speed(),
				player.isCrouching(), gear(id, player)));
		}
		frames.addLast(frame);
		int keep = (int) (length.get() * 20) + AFTER + 4;
		while (frames.size() > keep) frames.removeFirst();
	}

	private Gear gear(UUID id, Player player) {
		Gear old = lastGear.get(id);
		boolean same = old != null;
		for (int i = 0; same && i < GEAR.length; i++) same = ItemStack.matches(old.items[i], player.getItemBySlot(GEAR[i]));
		if (same) return old;
		ItemStack[] items = new ItemStack[GEAR.length];
		for (int i = 0; i < GEAR.length; i++) items[i] = player.getItemBySlot(GEAR[i]).copy();
		Gear gear = new Gear(items);
		lastGear.put(id, gear);
		return gear;
	}

	private static float swingOf(Player player) {
		//? if >=26.3 {
		/*return player.isSwinging() ? player.getSwingAnimation(1f) : 0;
		*///?} else {
		return player.getAttackAnim(1f);
		//?}
	}

	private static void swing(Player player) {
		//? if >=26.3 {
		/*player.swing(InteractionHand.MAIN_HAND, player.getMainHandItem().getAttackAnimation(), false);
		*///?} else {
		player.swing(InteractionHand.MAIN_HAND);
		//?}
	}

	// ---------------------------------------------------------------- playing

	/** Plays the last few seconds as the kill of {@code who}; public so it can be tried out. */
	public void play(UUID who) {
		if (mc.player == null || mc.level == null || frames.isEmpty() || playing) return;
		if (onlyWhenSafe.get()) {
			for (Player player : mc.level.players()) {
				if (player.getUUID().equals(who) || player instanceof Ghost || !TargetUtil.isValid(player)) continue;
				if (mc.player.distanceTo(player) <= safeRange.get()) return;
			}
		}
		film = new ArrayList<>(frames);
		victim = who;
		me = mc.player.getUUID();
		if (victimName == null) {
			GameProfile profile = profiles.get(who);
			victimName = profile == null ? "them" : profile.name();
		}
		// The kill: the first frame they're dying in
		killFrame = film.size() - 1;
		for (int i = 0; i < film.size(); i++) {
			Pose1 pose = film.get(i).get(who);
			if (pose != null && pose.death > 0) {
				killFrame = i;
				break;
			}
		}
		Pose1 mine = film.get(killFrame).get(me), theirs = last(who, killFrame);
		if (mine == null || theirs == null) {
			film = null;
			return;
		}
		// Stand-ins for the nearest few of everyone recorded
		Vec3 centre = new Vec3(theirs.x, theirs.y, theirs.z);
		List<UUID> people = new ArrayList<>();
		for (Map<UUID, Pose1> frame : film) for (UUID id : frame.keySet()) if (!people.contains(id)) people.add(id);
		people.sort((a, b) -> Double.compare(distance(a, centre), distance(b, centre)));
		for (int i = 0; i < people.size() && ghosts.size() < MAX_GHOSTS; i++) {
			UUID id = people.get(i);
			if (!id.equals(who) && !id.equals(me) && distance(id, centre) > 32) continue;
			GameProfile real = profiles.get(id);
			if (real == null) continue;
			Ghost ghost = new Ghost(mc.level, new GameProfile(UUID.randomUUID(), real.name()), id);
			ghost.setId(nextId--);
			ghost.snapTo(centre.x, centre.y, centre.z, 0, 0);
			ghost.setInvisible(true);
			mc.level.addEntity(ghost);
			ghosts.put(id, ghost);
		}
		// Side on to the fight to start with
		orbitFrom = (float) Math.toDegrees(Math.atan2(theirs.z - mine.z, theirs.x - mine.x));
		at = Math.max(0, killFrame - length.get() * 20);
		lastSwingFrame = (int) at;
		startNanos = lastNanos = System.nanoTime();
		endNanos = 0;
		playing = true;
	}

	private double distance(UUID id, Vec3 to) {
		Pose1 pose = last(id, killFrame);
		return pose == null ? Double.MAX_VALUE : to.distanceTo(new Vec3(pose.x, pose.y, pose.z));
	}

	/** Their pose at {@code frame}, or the last one before it. */
	private Pose1 last(UUID id, int frame) {
		for (int i = Math.min(frame, film.size() - 1); i >= 0; i--) {
			Pose1 pose = film.get(i).get(id);
			if (pose != null) return pose;
		}
		return null;
	}

	private void stop() {
		if (!ghosts.isEmpty() && mc.level != null) {
			for (Ghost ghost : ghosts.values()) mc.level.removeEntity(ghost.getId(), Entity.RemovalReason.DISCARDED);
		}
		ghosts.clear();
		film = null;
		playing = false;
		victimName = null;
	}

	/** How fast the replay runs at frame {@code f}: Speed, slowing right down round the kill. */
	private double rate(double f) {
		double rate = speed.get();
		if (!slowKill.get()) return rate;
		double near = Math.abs(f - (killFrame - 2));
		double w = Mth.clamp(1 - (near - 5) / 8, 0, 1);
		return rate * Mth.lerp(w, 1, 0.25);
	}

	/** From Camera: moves the replay on, puts every stand-in where it was, and says where the camera goes. Null when not playing. */
	public CinematicCameraModule.View view(float tickProgress) {
		if (!playing || film == null || mc.level == null) return null;
		long now = System.nanoTime();
		double seconds = (now - lastNanos) / 1e9;
		lastNanos = now;
		int lastFrame = film.size() - 1;
		if (at < lastFrame) at = Math.min(lastFrame, at + seconds * 20 * rate(at));
		else if (endNanos == 0) endNanos = now;
		// Their name stays up a moment at the end, then it's back to the game
		if (endNanos != 0 && (now - endNanos) / 1e9 > (banner.get() ? 1.6 : 0.4)) {
			stop();
			return null;
		}
		place();
		return camera((now - startNanos) / 1e9);
	}

	private void place() {
		int a = (int) Math.floor(at), b = Math.min(film.size() - 1, a + 1);
		float f = (float) (at - a);
		boolean swingTick = a != lastSwingFrame;
		for (Map.Entry<UUID, Ghost> entry : ghosts.entrySet()) {
			UUID id = entry.getKey();
			Ghost ghost = entry.getValue();
			Pose1 p = film.get(a).get(id), q = film.get(b).get(id);
			if (p == null) {
				ghost.setInvisible(true);
				continue;
			}
			if (q == null) q = p;
			ghost.setInvisible(false);
			double x = Mth.lerp(f, p.x, q.x), y = Mth.lerp(f, p.y, q.y), z = Mth.lerp(f, p.z, q.z);
			ghost.setPos(x, y, z);
			ghost.xo = ghost.xOld = x;
			ghost.yo = ghost.yOld = y;
			ghost.zo = ghost.zOld = z;
			float yaw = Mth.rotLerp(f, p.yaw, q.yaw), head = Mth.rotLerp(f, p.head, q.head), body = Mth.rotLerp(f, p.body, q.body);
			float pitch = Mth.lerp(f, p.pitch, q.pitch);
			ghost.setYRot(yaw);
			ghost.yRotO = yaw;
			ghost.setXRot(pitch);
			ghost.xRotO = pitch;
			ghost.setYHeadRot(head);
			ghost.yHeadRotO = head;
			ghost.yBodyRot = body;
			ghost.yBodyRotO = body;
			ghost.hurtTime = p.hurt;
			ghost.hurtDuration = 10;
			ghost.deathTime = p.death;
			ghost.setPose(p.crouch ? Pose.CROUCHING : Pose.STANDING);
			ghost.setShiftKeyDown(p.crouch);
			WalkAnimationStateAccessor walk = (WalkAnimationStateAccessor) ghost.walkAnimation;
			float speed = Mth.lerp(f, p.walkSpeed, q.walkSpeed);
			walk.femboyware$setSpeedOld(speed);
			walk.femboyware$setSpeed(speed);
			walk.femboyware$setPosition(Mth.lerp(f, p.walkPos, q.walkPos));
			for (int i = 0; i < GEAR.length; i++) {
				if (!ItemStack.matches(ghost.getItemBySlot(GEAR[i]), p.gear.items[i])) ghost.setItemSlot(GEAR[i], p.gear.items[i].copy());
			}
			// A swing starting in a frame just passed
			if (swingTick) {
				for (int i = lastSwingFrame + 1; i <= a; i++) {
					Pose1 now = film.get(i).get(id), before = i > 0 ? film.get(i - 1).get(id) : null;
					if (now != null && now.swing > 0 && (before == null || before.swing == 0 || now.swing < before.swing)) {
						swing(ghost);
						break;
					}
				}
			}
		}
		lastSwingFrame = a;
	}

	private Vec3 posOf(UUID id) {
		int a = (int) Math.floor(at);
		Pose1 p = last(id, a);
		if (p == null) return null;
		Pose1 q = film.get(Math.min(film.size() - 1, a + 1)).get(id);
		if (q == null) q = p;
		float f = (float) (at - a);
		return new Vec3(Mth.lerp(f, p.x, q.x), Mth.lerp(f, p.y, q.y), Mth.lerp(f, p.z, q.z));
	}

	private CinematicCameraModule.View camera(double seconds) {
		Vec3 mine = posOf(me), theirs = posOf(victim);
		if (mine == null) mine = theirs;
		if (theirs == null) theirs = mine;
		Vec3 focus = mine.add(theirs).scale(0.5).add(0, 1.1, 0);
		double apart = mine.distanceTo(theirs);
		Vec3 cam;
		switch (shot.get()) {
			case BEHIND_YOU -> {
				Vec3 flat = new Vec3(mine.x - theirs.x, 0, mine.z - theirs.z);
				flat = flat.lengthSqr() < 1e-4 ? new Vec3(1, 0, 0) : flat.normalize();
				Vec3 side = new Vec3(-flat.z, 0, flat.x);
				cam = mine.add(flat.scale(3.2)).add(side.scale(1.1)).add(0, 2.1, 0);
				focus = theirs.add(0, 1.2, 0);
			}
			case CLOSE_UP -> {
				double angle = Math.toRadians(orbitFrom + 90 + seconds * 12);
				cam = theirs.add(Math.cos(angle) * 2.6, 1.5, Math.sin(angle) * 2.6);
				focus = theirs.add(0, 0.9, 0);
			}
			default -> {
				double radius = Mth.clamp(apart / 2 + 3.5, 4, 10);
				// Slowly round, and closing in towards the end
				double done = Mth.clamp(at / Math.max(1, film.size() - 1), 0, 1);
				radius *= 1 - 0.25 * done;
				double angle = Math.toRadians(orbitFrom + 90 + seconds * 22);
				cam = focus.add(Math.cos(angle) * radius, 1.4, Math.sin(angle) * radius);
			}
		}
		// Not through walls
		HitResult hit = mc.level.clip(new ClipContext(focus, cam, ClipContext.Block.VISUAL, ClipContext.Fluid.NONE, mc.player));
		if (hit.getType() != HitResult.Type.MISS) cam = hit.getLocation().add(focus.subtract(cam).normalize().scale(0.3));
		Rotation look = Rotation.between(cam, focus);
		return new CinematicCameraModule.View(cam, look.yaw(), look.pitch());
	}

	// ---------------------------------------------------------------- overlay

	@Override
	public void onRender2D(GuiGraphics context, float tickDelta) {
		if (!playing || film == null) return;
		int w = context.guiWidth(), h = context.guiHeight();
		double seconds = (System.nanoTime() - startNanos) / 1e9;
		float in = (float) Mth.clamp(seconds / 0.4, 0, 1);
		var font = mc.font;
		if (bars.get()) {
			int bar = (int) (h * 0.11f * in);
			context.fill(0, 0, w, bar, 0xFF000000);
			context.fill(0, h - bar, w, h, 0xFF000000);
		}
		int top = (int) (h * 0.11f * in) - 14;
		// A blinking red dot and the label, like a camera recording
		if ((System.nanoTime() / 500_000_000L) % 2 == 0) context.fill(10, top + 2, 16, top + 8, 0xFFFF3344);
		context.drawString(font, "KILL CAM", 20, top + 1, 0xFFFFFFFF);
		double rate = rate(at);
		String speedText = rate < 0.99 ? String.format(java.util.Locale.ROOT, "x%.2f", rate) : "";
		if (!speedText.isEmpty()) context.drawString(font, speedText, w - 10 - font.width(speedText), top + 1, 0xFFFFD24A);
		String skip = "attack or sneak to skip";
		context.drawString(font, skip, w - 10 - font.width(skip), h - (int) (h * 0.11f * in) + 4, 0xFF9A93A8);
		if (banner.get() && at >= killFrame + 0.5) {
			float t = (float) Mth.clamp((at - killFrame) / 6.0, 0.1, 1);
			int alpha = (int) (255 * t) << 24;
			context.pose().pushMatrix();
			context.pose().translate(w / 2f, h * 0.42f);
			context.pose().scale(1.4f, 1.4f);
			String small = "ELIMINATED";
			context.drawString(font, small, -font.width(small) / 2, -12, alpha | 0xFF5566);
			context.pose().scale(2f, 2f);
			context.drawString(font, victimName, -font.width(victimName) / 2, 0, alpha | 0xFFFFFF);
			context.pose().popMatrix();
		}
	}
}
