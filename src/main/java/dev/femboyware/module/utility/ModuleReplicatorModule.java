package dev.femboyware.module.utility;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import dev.femboyware.FemboyWare;
import dev.femboyware.event.PacketEvent;
import dev.femboyware.module.Category;
import dev.femboyware.module.Module;
import dev.femboyware.setting.BoolSetting;
import dev.femboyware.setting.ButtonSetting;
import dev.femboyware.setting.NumberSetting;
import dev.femboyware.setting.StringSetting;
import dev.femboyware.util.BlockUtil;
import dev.femboyware.util.ChatUtil;
import dev.femboyware.util.ReplicaReport;
import java.io.BufferedWriter;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedQueue;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.multiplayer.PlayerInfo;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientboundAddEntityPacket;
import net.minecraft.network.protocol.game.ClientboundAnimatePacket;
import net.minecraft.network.protocol.game.ClientboundBlockDestructionPacket;
import net.minecraft.network.protocol.game.ClientboundBlockUpdatePacket;
import net.minecraft.network.protocol.game.ClientboundDamageEventPacket;
import net.minecraft.network.protocol.game.ClientboundEntityEventPacket;
import net.minecraft.network.protocol.game.ClientboundEntityPositionSyncPacket;
import net.minecraft.network.protocol.game.ClientboundExplodePacket;
import net.minecraft.network.protocol.game.ClientboundHurtAnimationPacket;
import net.minecraft.network.protocol.game.ClientboundLevelEventPacket;
import net.minecraft.network.protocol.game.ClientboundMoveEntityPacket;
import net.minecraft.network.protocol.game.ClientboundPlayerChatPacket;
import net.minecraft.network.protocol.game.ClientboundRemoveEntitiesPacket;
import net.minecraft.network.protocol.game.ClientboundRemoveMobEffectPacket;
import net.minecraft.network.protocol.game.ClientboundRotateHeadPacket;
import net.minecraft.network.protocol.game.ClientboundSectionBlocksUpdatePacket;
import net.minecraft.network.protocol.game.ClientboundSetEntityDataPacket;
import net.minecraft.network.protocol.game.ClientboundSetEntityMotionPacket;
import net.minecraft.network.protocol.game.ClientboundSetEquipmentPacket;
import net.minecraft.network.protocol.game.ClientboundSetPassengersPacket;
import net.minecraft.network.protocol.game.ClientboundSoundEntityPacket;
import net.minecraft.network.protocol.game.ClientboundSoundPacket;
import net.minecraft.network.protocol.game.ClientboundTakeItemEntityPacket;
import net.minecraft.network.protocol.game.ClientboundTeleportEntityPacket;
import net.minecraft.network.protocol.game.ClientboundUpdateAttributesPacket;
import net.minecraft.network.protocol.game.ClientboundUpdateMobEffectPacket;
import net.minecraft.network.protocol.game.ServerboundInteractPacket;
import net.minecraft.network.protocol.game.ServerboundPlayerActionPacket;
import net.minecraft.network.protocol.game.ServerboundUseItemOnPacket;
import net.minecraft.network.protocol.game.ServerboundUseItemPacket;
import net.minecraft.network.protocol.game.VecDeltaCodec;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * Writes down everything the server tells us about somebody, to work out what their modules do and build them
 * here: every move to the exact block fraction, every look, swing, swap, hit, crack, crystal, sound and block
 * round them, each timed to a fraction of a millisecond as it came in. Turned off, it reads it all back and
 * writes what stands out next to it ({@link ReplicaReport}).
 *
 * <p>Their own packets only ever go to the server, so this is what it passes on: nothing they switch to and
 * back from within one server tick, looks only every other tick and in steps of 1.4 degrees.
 *
 * <p>A recording is a line of JSON for each thing, {@code t} being milliseconds since it started and {@code k}
 * what it is.
 */
public class ModuleReplicatorModule extends Module {
	public static final Path FOLDER = FabricLoader.getInstance().getGameDir().resolve("femboyware").resolve("replicator");

	private final StringSetting player = add(new StringSetting("Player", "Who to record. Empty for whoever you're looking at when you turn it on, or the nearest", ""));
	private final BoolSetting everyone = add(new BoolSetting("Everyone", "Record everybody in sight, each in a file of their own", false));
	private final NumberSetting nearby = add(new NumberSetting("Nearby", "How far from them blocks, crystals and sounds still count as theirs, in blocks", 8, 3, 32, 1));
	private final BoolSetting withMe = add(new BoolSetting("Log Me Too", "Also write where you are and what you do, to see what they react to", true));
	private final BoolSetting report = add(new BoolSetting("Report", "When it's turned off, work out their speeds, timings and combos and write them next to the recording", true));
	private final ButtonSetting open = add(new ButtonSetting("Open Folder", "Where the recordings and reports are", ModuleReplicatorModule::openFolder));

	/** A packet, and when it came in. */
	private record Arrival(Packet<?> packet, long at) {}

	/** Something that turned up near them: to say how long it lasted once it's gone. */
	private record Thing(String type, Vec3 pos, long at) {}

	/** Somebody being recorded. */
	private static final class Subject {
		final String name;
		final UUID uuid;
		final Path file;
		final BufferedWriter out;
		final VecDeltaCodec codec = new VecDeltaCodec();
		int id;
		/** Where they are for the server, as far as it's told us. */
		Vec3 pos;
		float yaw, pitch;
		String around = "", main = "", off = "";
		int ping = -1;
		long lines;

		Subject(Player player, Path file) throws IOException {
			name = player.getScoreboardName();
			uuid = player.getUUID();
			this.file = file;
			out = Files.newBufferedWriter(file);
			follow(player);
		}

		void follow(Player player) {
			id = player.getId();
			pos = player.getPositionCodec().getBase();
			codec.setBase(pos);
			yaw = player.getYRot();
			pitch = player.getXRot();
		}

		Vec3 eyes(Player player) {
			return pos.add(0, player == null ? 1.62 : player.getEyeHeight(), 0);
		}
	}

	private final ConcurrentLinkedQueue<Arrival> arrivals = new ConcurrentLinkedQueue<>();
	/** When a block's change came in, for when it's put in the world. */
	private final Map<BlockPos, Long> blockTimes = new ConcurrentHashMap<>();
	private final Map<Integer, Thing> things = new HashMap<>();
	private final List<Subject> subjects = new ArrayList<>();
	private volatile boolean recording;
	private long began;
	private boolean waiting;

	public ModuleReplicatorModule() {
		super("Module Replicator", "Records everything a player does, move by move and packet by packet, and works out what their modules are up to so you can copy them", Category.PLAYER);
	}

	@Override
	public boolean persistsEnabled() {
		return false;
	}

	@Override
	public String getInfo() {
		if (subjects.isEmpty()) return waiting ? "waiting" : null;
		long lines = 0;
		for (Subject subject : subjects) lines += subject.lines;
		return (subjects.size() == 1 ? subjects.get(0).name : subjects.size() + " players") + " " + lines;
	}

	@Override
	protected void onEnable() {
		arrivals.clear();
		blockTimes.clear();
		things.clear();
		subjects.clear();
		began = System.nanoTime();
		recording = true;
		waiting = true;
		if (nullCheck()) return;
		if (everyone.get()) ChatUtil.info("Recording everybody in sight. Turn Module Replicator off for the reports");
		else if (player.get().isBlank()) {
			Player picked = lookedAt();
			if (picked == null) {
				ChatUtil.info("Nobody in sight to record: it starts with the first one who is");
				return;
			}
			follow(picked);
		} else ChatUtil.info("Recording " + player.get().trim() + " whenever they're in sight");
	}

	@Override
	protected void onDisable() {
		recording = false;
		if (!nullCheck()) drain();
		List<Subject> done = new ArrayList<>(subjects);
		subjects.clear();
		arrivals.clear();
		for (Subject subject : done) finish(subject);
	}

	private void finish(Subject subject) {
		try {
			subject.out.close();
		} catch (IOException e) {
			FemboyWare.LOGGER.warn("Module Replicator couldn't finish {}", subject.file, e);
		}
		if (!report.get()) {
			ChatUtil.info("Recorded " + subject.name + ": " + subject.lines + " things, in " + subject.file.getFileName());
			return;
		}
		report(subject.file);
	}

	/** Reads a recording back and writes its report, off the game's thread: a long one takes a second. */
	private static void report(Path recording) {
		Thread thread = new Thread(() -> {
			try {
				ReplicaReport made = ReplicaReport.of(recording);
				Path file = recording.resolveSibling(recording.getFileName().toString().replace(".jsonl", "") + " report.txt");
				Files.writeString(file, made.text());
				mc.execute(() -> {
					ChatUtil.info("Report on " + made.name() + ": " + file.getFileName());
					for (String line : made.highlights()) ChatUtil.info("  " + line);
				});
			} catch (Exception e) {
				FemboyWare.LOGGER.warn("Module Replicator couldn't make a report of {}", recording, e);
				mc.execute(() -> ChatUtil.info("The recording is saved, but the report didn't work out: " + recording.getFileName()));
			}
		}, "femboyware-replicator");
		thread.setDaemon(true);
		thread.start();
	}

	/** {@code .replicate <name>}, {@code everyone}, {@code stop}, {@code report}, {@code folder}. */
	public void command(String[] args) {
		String what = args.length > 1 ? args[1] : "";
		switch (what.toLowerCase()) {
			case "" -> ChatUtil.info("Usage: .replicate <player>, everyone, stop, report or folder");
			case "stop", "off" -> {
				if (isEnabled()) setEnabled(false);
				else ChatUtil.info("Nobody's being recorded");
			}
			case "folder", "open" -> openFolder();
			case "report" -> {
				Path latest = latest();
				if (latest == null) ChatUtil.info("No recordings yet");
				else report(latest);
			}
			default -> {
				if (isEnabled()) setEnabled(false);
				boolean all = what.equalsIgnoreCase("everyone") || what.equalsIgnoreCase("all");
				everyone.set(all);
				if (!all) player.set(what);
				setEnabled(true);
			}
		}
	}

	private static Path latest() {
		try (var files = Files.list(FOLDER)) {
			return files.filter(file -> file.toString().endsWith(".jsonl")).max(java.util.Comparator.comparingLong(file -> file.toFile().lastModified())).orElse(null);
		} catch (IOException e) {
			return null;
		}
	}

	private static void openFolder() {
		try {
			Files.createDirectories(FOLDER);
			//? if >=26.3 {
			/*com.mojang.blaze3d.Blaze3D.openPath(FOLDER);
			*///?} else {
			net.minecraft.util.Util.getPlatform().openPath(FOLDER);
			//?}
		} catch (IOException e) {
			ChatUtil.info("Couldn't open " + FOLDER);
		}
	}

	// ---------------------------------------------------------------- who

	/** Whoever's nearest to the middle of the screen, or else just the nearest. */
	private static Player lookedAt() {
		Vec3 eyes = mc.player.getEyePosition(), look = mc.player.getViewVector(1);
		Player best = null;
		double least = Double.MAX_VALUE;
		for (Player other : mc.level.players()) {
			if (other == mc.player || other.isSpectator()) continue;
			Vec3 to = other.getBoundingBox().getCenter().subtract(eyes);
			double off = angle(look, to);
			double score = off < 12 ? off : 1000 + to.length();
			if (score >= least) continue;
			least = score;
			best = other;
		}
		return best;
	}

	private void follow(Player who) {
		waiting = false;
		try {
			Files.createDirectories(FOLDER);
			String stamp = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH-mm-ss"));
			Subject subject = new Subject(who, FOLDER.resolve(who.getScoreboardName().replaceAll("[^A-Za-z0-9_.-]", "_") + " " + stamp + ".jsonl"));
			subjects.add(subject);
			JsonObject start = new JsonObject();
			start.addProperty("name", subject.name);
			start.addProperty("version", net.minecraft.SharedConstants.getCurrentVersion().name());
			start.addProperty("server", mc.getCurrentServer() == null ? "singleplayer" : mc.getCurrentServer().ip);
			start.addProperty("date", stamp);
			start.addProperty("nearby", nearby.get());
			start.add("wearing", equipment(who));
			write(subject, System.nanoTime(), "start", start);
			ChatUtil.info("Recording " + subject.name + ". Turn Module Replicator off for the report");
		} catch (IOException e) {
			ChatUtil.info("Couldn't write a recording of " + who.getScoreboardName());
			FemboyWare.LOGGER.warn("Module Replicator couldn't start", e);
			if (!everyone.get()) setEnabled(false);
		}
	}

	private Subject subject(int id) {
		for (Subject subject : subjects) if (subject.id == id) return subject;
		return null;
	}

	// ---------------------------------------------------------------- as it comes in

	@Override
	public void onPacketReceive(PacketEvent event) {
		if (!recording) return;
		Packet<?> packet = event.getPacket();
		long at = System.nanoTime();
		if (packet instanceof ClientboundBlockUpdatePacket update) {
			blockTimes.put(update.getPos().immutable(), at);
			return;
		}
		if (packet instanceof ClientboundSectionBlocksUpdatePacket updates) {
			updates.runUpdates((pos, state) -> blockTimes.put(pos.immutable(), at));
			return;
		}
		if (packet instanceof ClientboundMoveEntityPacket || packet instanceof ClientboundRotateHeadPacket || packet instanceof ClientboundEntityPositionSyncPacket
			|| packet instanceof ClientboundTeleportEntityPacket || packet instanceof ClientboundSetEntityMotionPacket || packet instanceof ClientboundAnimatePacket
			|| packet instanceof ClientboundSetEntityDataPacket || packet instanceof ClientboundSetEquipmentPacket || packet instanceof ClientboundUpdateAttributesPacket
			|| packet instanceof ClientboundUpdateMobEffectPacket || packet instanceof ClientboundRemoveMobEffectPacket || packet instanceof ClientboundEntityEventPacket
			|| packet instanceof ClientboundDamageEventPacket || packet instanceof ClientboundHurtAnimationPacket || packet instanceof ClientboundTakeItemEntityPacket
			|| packet instanceof ClientboundBlockDestructionPacket || packet instanceof ClientboundRemoveEntitiesPacket || packet instanceof ClientboundSoundEntityPacket
			|| packet instanceof ClientboundSoundPacket || packet instanceof ClientboundLevelEventPacket || packet instanceof ClientboundExplodePacket
			|| packet instanceof ClientboundAddEntityPacket || packet instanceof ClientboundSetPassengersPacket || packet instanceof ClientboundPlayerChatPacket
			//? if >=26.3 {
			/*|| packet instanceof net.minecraft.network.protocol.game.ClientboundSwingAnimationPacket
			*///?}
		) arrivals.add(new Arrival(packet, at));
	}

	/** What you do, for what they do about it. */
	@Override
	public void onPacketSend(PacketEvent event) {
		if (!recording || !withMe.get() || !mc.isSameThread() || event.isCancelled()) return;
		Packet<?> packet = event.getPacket();
		JsonObject line = new JsonObject();
		if (packet instanceof ServerboundPlayerActionPacket action) {
			line.addProperty("do", action.getAction().name().toLowerCase());
			line.add("at", pos(action.getPos()));
		} else if (packet instanceof ServerboundUseItemOnPacket) line.addProperty("do", "click block");
		else if (packet instanceof ServerboundUseItemPacket) line.addProperty("do", "use");
		else if (packet instanceof ServerboundInteractPacket) line.addProperty("do", "interact");
		//? if >=26.1 {
		/*else if (packet instanceof net.minecraft.network.protocol.game.ServerboundAttackPacket) line.addProperty("do", "attack");
		*///?}
		else return;
		line.addProperty("item", id(mc.player.getMainHandItem()));
		long at = System.nanoTime();
		for (Subject subject : subjects) write(subject, at, "me", line.deepCopy());
	}

	@Override
	public void onTick() {
		if (everyone.get()) {
			for (Player other : mc.level.players()) {
				if (other != mc.player && !other.isSpectator() && subjects.stream().noneMatch(subject -> subject.uuid.equals(other.getUUID()))) follow(other);
			}
		} else if (subjects.isEmpty()) {
			String want = player.get().trim();
			Player found = null;
			if (want.isEmpty()) found = lookedAt();
			else for (Player other : mc.level.players()) if (other.getScoreboardName().equalsIgnoreCase(want)) found = other;
			if (found != null) follow(found);
		}
		drain();
		long now = System.nanoTime();
		blockTimes.values().removeIf(at -> now - at > 5_000_000_000L);
		things.values().removeIf(thing -> now - thing.at > 300_000_000_000L);
		for (Subject subject : subjects) snapshot(subject, now);
	}

	private void drain() {
		Arrival arrival;
		while ((arrival = arrivals.poll()) != null) {
			try {
				handle(arrival.packet, arrival.at);
			} catch (RuntimeException e) {
				FemboyWare.LOGGER.debug("Module Replicator skipped a {}", arrival.packet.type().id(), e);
			}
		}
	}

	private void handle(Packet<?> packet, long at) {
		if (packet instanceof ClientboundMoveEntityPacket move) {
			Entity entity = move.getEntity(mc.level);
			Subject who = entity == null ? null : subject(entity.getId());
			if (who == null) return;
			JsonObject line = new JsonObject();
			Vec3 before = who.pos;
			if (move.hasPosition()) {
				//? if >=26.3 {
				/*var path = move.getPositionDelta().decode(who.codec);
				who.pos = path.endPosition();
				if (path instanceof net.minecraft.world.entity.PositionPath.Stepped stepped) line.addProperty("steps", stepped.steps().toString());
				*///?} else {
				who.pos = who.codec.decode(move.getXa(), move.getYa(), move.getZa());
				//?}
				who.codec.setBase(who.pos);
				where(line, who.pos);
				line.addProperty("moved", round(who.pos.distanceTo(before), 4));
			}
			if (move.hasRotation()) look(line, who, move.getYRot(), move.getXRot());
			line.addProperty("ground", move.isOnGround());
			write(who, at, "move", line);
		} else if (packet instanceof ClientboundEntityPositionSyncPacket sync) {
			Subject who = subject(sync.id());
			if (who == null) return;
			//? if >=26.3 {
			/*jump(who, at, "sync", sync.position().endPosition(), sync.yRot(), sync.xRot(), sync.onGround());
			*///?} else {
			jump(who, at, "sync", sync.values().position(), sync.values().yRot(), sync.values().xRot(), sync.onGround());
			//?}
		} else if (packet instanceof ClientboundTeleportEntityPacket teleport) {
			Subject who = subject(teleport.id());
			if (who != null) jump(who, at, "teleport", teleport.change().position(), teleport.change().yRot(), teleport.change().xRot(), teleport.onGround());
		} else if (packet instanceof ClientboundRotateHeadPacket head) {
			Entity entity = head.getEntity(mc.level);
			Subject who = entity == null ? null : subject(entity.getId());
			if (who == null) return;
			JsonObject line = new JsonObject();
			line.addProperty("yaw", round(head.getYHeadRot(), 1));
			write(who, at, "head", line);
		} else if (packet instanceof ClientboundSetEntityMotionPacket motion) {
			//? if >=26.1 {
			/*Subject who = subject(motion.id());
			Vec3 push = motion.movement();
			*///?} else {
			Subject who = subject(motion.getId());
			Vec3 push = motion.getMovement();
			//?}
			if (who == null) return;
			JsonObject line = new JsonObject();
			where(line, push);
			write(who, at, "velocity", line);
		} else if (packet instanceof ClientboundAnimatePacket animate) {
			Subject who = subject(animate.getId());
			if (who == null) return;
			JsonObject line = new JsonObject();
			//? if >=26.3 {
			/*String what = switch (animate.getAction()) {
				case ClientboundAnimatePacket.CRITICAL_HIT -> "crit";
				case ClientboundAnimatePacket.MAGIC_CRITICAL_HIT -> "magic crit";
				default -> "wake";
			};
			*///?} else {
			String what = switch (animate.getAction()) {
				case ClientboundAnimatePacket.SWING_MAIN_HAND -> "main";
				case ClientboundAnimatePacket.SWING_OFF_HAND -> "off";
				case ClientboundAnimatePacket.CRITICAL_HIT -> "crit";
				case ClientboundAnimatePacket.MAGIC_CRITICAL_HIT -> "magic crit";
				default -> "wake";
			};
			//?}
			line.addProperty("what", what);
			write(who, at, what.equals("main") || what.equals("off") ? "swing" : "animation", line);
		//? if >=26.3 {
		/*} else if (packet instanceof net.minecraft.network.protocol.game.ClientboundSwingAnimationPacket swing) {
			Subject who = subject(swing.entityId());
			if (who == null) return;
			JsonObject line = new JsonObject();
			line.addProperty("what", swing.hand() == net.minecraft.world.InteractionHand.MAIN_HAND ? "main" : "off");
			write(who, at, "swing", line);
		*///?}
		} else if (packet instanceof ClientboundSetEntityDataPacket data) {
			Subject who = subject(data.id());
			if (who == null) return;
			JsonObject line = new JsonObject();
			data.packedItems().forEach(item -> line.addProperty(String.valueOf(item.id()), String.valueOf(item.value())));
			write(who, at, "data", line);
		} else if (packet instanceof ClientboundSetEquipmentPacket equipment) {
			Subject who = subject(equipment.getEntity());
			if (who == null) return;
			JsonObject line = new JsonObject();
			equipment.getSlots().forEach(slot -> {
				line.addProperty(slot.getFirst().getName(), describe(slot.getSecond()));
				// For a hit later in the same tick
				if (slot.getFirst() == net.minecraft.world.entity.EquipmentSlot.MAINHAND) who.main = id(slot.getSecond());
			});
			write(who, at, "equip", line);
		} else if (packet instanceof ClientboundUpdateAttributesPacket attributes) {
			Subject who = subject(attributes.getEntityId());
			if (who == null) return;
			JsonObject line = new JsonObject();
			attributes.getValues().forEach(value -> {
				StringBuilder text = new StringBuilder().append(value.base());
				value.modifiers().forEach(modifier -> text.append(" ").append(modifier.id().getPath()).append(modifier.amount() < 0 ? " " : " +").append(modifier.amount()));
				line.addProperty(name(value.attribute()), text.toString());
			});
			write(who, at, "attributes", line);
		} else if (packet instanceof ClientboundUpdateMobEffectPacket effect) {
			Subject who = subject(effect.getEntityId());
			if (who == null) return;
			JsonObject line = new JsonObject();
			line.addProperty("effect", name(effect.getEffect()));
			line.addProperty("level", effect.getEffectAmplifier() + 1);
			line.addProperty("ticks", effect.getEffectDurationTicks());
			write(who, at, "effect", line);
		} else if (packet instanceof ClientboundRemoveMobEffectPacket effect) {
			Subject who = subject(effect.entityId());
			if (who == null) return;
			JsonObject line = new JsonObject();
			line.addProperty("effect", name(effect.effect()));
			write(who, at, "effect over", line);
		} else if (packet instanceof ClientboundEntityEventPacket status) {
			Entity entity = status.getEntity(mc.level);
			Subject who = entity == null ? null : subject(entity.getId());
			if (who == null) return;
			JsonObject line = new JsonObject();
			line.addProperty("id", status.getEventId());
			switch (status.getEventId()) {
				case 35 -> line.addProperty("what", "totem popped");
				case 3 -> line.addProperty("what", "died");
				case 9 -> line.addProperty("what", "finished using");
				case 29 -> line.addProperty("what", "shield blocked");
				case 30 -> line.addProperty("what", "shield disabled");
				default -> {
				}
			}
			write(who, at, "status", line);
		} else if (packet instanceof ClientboundDamageEventPacket damage) damage(damage, at);
		else if (packet instanceof ClientboundHurtAnimationPacket hurt) {
			Subject who = subject(hurt.id());
			if (who == null) return;
			JsonObject line = new JsonObject();
			line.addProperty("from", round(hurt.yaw(), 1));
			write(who, at, "hurt tilt", line);
		} else if (packet instanceof ClientboundTakeItemEntityPacket take) {
			Subject who = subject(take.getPlayerId());
			if (who == null) return;
			JsonObject line = new JsonObject();
			line.addProperty("amount", take.getAmount());
			if (mc.level.getEntity(take.getItemId()) instanceof ItemEntity item) line.addProperty("item", id(item.getItem()));
			write(who, at, "pickup", line);
		} else if (packet instanceof ClientboundBlockDestructionPacket crack) {
			Subject who = subject(crack.getId());
			if (who == null) return;
			JsonObject line = new JsonObject();
			line.add("at", pos(crack.getPos()));
			line.addProperty("block", block(mc.level.getBlockState(crack.getPos())));
			line.addProperty("stage", crack.getProgress());
			line.addProperty("away", round(who.eyes(player(who)).distanceTo(Vec3.atCenterOf(crack.getPos())), 2));
			write(who, at, "crack", line);
		} else if (packet instanceof ClientboundSetPassengersPacket riders) {
			for (int rider : riders.getPassengers()) {
				Subject who = subject(rider);
				if (who == null) continue;
				JsonObject line = new JsonObject();
				Entity vehicle = mc.level.getEntity(riders.getVehicle());
				line.addProperty("on", vehicle == null ? "?" : type(vehicle.getType()));
				write(who, at, "ride", line);
			}
		} else if (packet instanceof ClientboundPlayerChatPacket chat) {
			for (Subject who : subjects) {
				if (!who.uuid.equals(chat.sender())) continue;
				JsonObject line = new JsonObject();
				line.addProperty("text", chat.body().content());
				write(who, at, "chat", line);
			}
		} else if (packet instanceof ClientboundSoundEntityPacket sound) {
			Subject who = subject(sound.getId());
			if (who == null) return;
			JsonObject line = new JsonObject();
			line.addProperty("sound", sound(sound.getSound()));
			line.addProperty("pitch", round(sound.getPitch(), 2));
			write(who, at, "sound", line);
		} else round(packet, at);
	}

	/** Things that have a place rather than somebody they're about: theirs if it's near enough to them. */
	private void round(Packet<?> packet, long at) {
		if (packet instanceof ClientboundAddEntityPacket add) {
			Vec3 where = new Vec3(add.getX(), add.getY(), add.getZ());
			if (add.getType() == EntityType.PLAYER) {
				for (Subject who : subjects) {
					if (!who.uuid.equals(add.getUUID())) continue;
					who.id = add.getId();
					who.pos = where;
					who.codec.setBase(where);
					JsonObject line = new JsonObject();
					where(line, where);
					write(who, at, "in sight", line);
				}
				return;
			}
			boolean kept = false;
			for (Subject who : subjects) {
				boolean theirs = add.getData() != 0 && add.getData() == who.id;
				if (!theirs && who.pos.distanceTo(where) > nearby.get()) continue;
				JsonObject line = new JsonObject();
				line.addProperty("type", type(add.getType()));
				line.addProperty("id", add.getId());
				where(line, where);
				if (add.getMovement().lengthSqr() > 0) line.addProperty("speed", round(add.getMovement().length(), 3));
				if (theirs) line.addProperty("theirs", true);
				near(line, who, where);
				write(who, at, "spawn", line);
				kept = true;
			}
			if (kept) things.put(add.getId(), new Thing(type(add.getType()), where, at));
		} else if (packet instanceof ClientboundRemoveEntitiesPacket remove) {
			//? if >=26.3 {
			/*var gone = remove.entityIds();
			*///?} else {
			var gone = remove.getEntityIds();
			//?}
			for (int id : gone) {
				Subject left = subject(id);
				if (left != null) {
					write(left, at, "out of sight", new JsonObject());
					left.id = -1;
				}
				Thing thing = things.remove(id);
				if (thing == null) continue;
				for (Subject who : subjects) {
					JsonObject line = new JsonObject();
					line.addProperty("type", thing.type);
					line.addProperty("id", id);
					line.addProperty("lasted", round((at - thing.at) / 1e6, 1));
					near(line, who, thing.pos);
					write(who, at, "gone", line);
				}
			}
		} else if (packet instanceof ClientboundSoundPacket sound) {
			Vec3 where = new Vec3(sound.getX(), sound.getY(), sound.getZ());
			for (Subject who : subjects) {
				if (who.pos.distanceTo(where) > nearby.get()) continue;
				JsonObject line = new JsonObject();
				line.addProperty("sound", sound(sound.getSound()));
				where(line, where);
				line.addProperty("pitch", round(sound.getPitch(), 2));
				near(line, who, where);
				write(who, at, "sound", line);
			}
		} else if (packet instanceof ClientboundLevelEventPacket level) {
			for (Subject who : subjects) {
				if (who.pos.distanceTo(Vec3.atCenterOf(level.getPos())) > nearby.get()) continue;
				JsonObject line = new JsonObject();
				line.addProperty("id", level.getType());
				line.addProperty("data", level.getData());
				line.add("at", pos(level.getPos()));
				write(who, at, "world event", line);
			}
		} else if (packet instanceof ClientboundExplodePacket explode) {
			for (Subject who : subjects) {
				if (who.pos.distanceTo(explode.center()) > nearby.get() + 4) continue;
				JsonObject line = new JsonObject();
				where(line, explode.center());
				near(line, who, explode.center());
				write(who, at, "explosion", line);
			}
		}
	}

	private void damage(ClientboundDamageEventPacket damage, long at) {
		Subject hurt = subject(damage.entityId()), by = subject(damage.sourceCauseId());
		Entity victim = mc.level.getEntity(damage.entityId()), cause = mc.level.getEntity(damage.sourceCauseId()), direct = mc.level.getEntity(damage.sourceDirectId());
		if (hurt != null) {
			JsonObject line = new JsonObject();
			line.addProperty("type", name(damage.sourceType()));
			if (cause != null) line.addProperty("by", cause.getScoreboardName());
			if (direct != null && direct != cause) line.addProperty("with", type(direct.getType()));
			write(hurt, at, "hurt", line);
		}
		if (by == null || victim == null) return;
		JsonObject line = new JsonObject();
		line.addProperty("who", victim instanceof Player ? victim.getScoreboardName() : type(victim.getType()));
		line.addProperty("type", name(damage.sourceType()));
		line.addProperty("with", by.main);
		Player hitter = player(by);
		Vec3 eyes = by.eyes(hitter);
		// Where the server has them, not where they've got to on the way there here
		AABB box = victim == mc.player ? victim.getBoundingBox() : victim.getBoundingBox().move(victim.getPositionCodec().getBase().subtract(victim.position()));
		line.addProperty("reach", round(eyes.distanceTo(BlockUtil.closestPoint(box, eyes)), 2));
		line.addProperty("off aim", round(angle(Vec3.directionFromRotation(by.pitch, by.yaw), box.getCenter().subtract(eyes)), 1));
		line.addProperty("through wall", !BlockUtil.canSee(eyes, box.getCenter()));
		write(by, at, "hit", line);
	}

	/** Blocks round them, with what was there before. */
	@Override
	public void onBlockChange(BlockPos at, BlockState previous, BlockState state) {
		if (!recording || subjects.isEmpty()) return;
		Vec3 middle = Vec3.atCenterOf(at);
		long time = blockTimes.getOrDefault(at, System.nanoTime());
		for (Subject who : subjects) {
			if (who.pos.distanceTo(middle) > nearby.get()) continue;
			JsonObject line = new JsonObject();
			line.add("at", pos(at));
			line.addProperty("was", block(previous));
			line.addProperty("now", block(state));
			line.addProperty("what", previous.canBeReplaced() && !state.canBeReplaced() ? "placed" : !previous.canBeReplaced() && state.canBeReplaced() ? "broken" : "changed");
			near(line, who, middle);
			write(who, time, "block", line);
		}
	}

	/** How everything about them stands at the start of a tick. */
	private void snapshot(Subject who, long at) {
		Player player = player(who);
		if (player == null) return;
		JsonObject line = new JsonObject();
		where(line, who.pos);
		line.addProperty("yaw", round(who.yaw, 1));
		line.addProperty("pitch", round(who.pitch, 1));
		line.addProperty("head", round(player.getYHeadRot(), 1));
		line.addProperty("pose", player.getPose().name().toLowerCase());
		if (player.onGround()) line.addProperty("ground", true);
		if (player.isShiftKeyDown()) line.addProperty("sneak", true);
		if (player.isSprinting()) line.addProperty("sprint", true);
		if (player.isFallFlying()) line.addProperty("gliding", true);
		if (player.isUsingItem()) {
			line.addProperty("using", id(player.getUseItem()));
			line.addProperty("using hand", player.getUsedItemHand().name().toLowerCase());
			line.addProperty("using for", player.getTicksUsingItem());
		}
		who.main = id(player.getMainHandItem());
		who.off = id(player.getOffhandItem());
		line.addProperty("main", who.main);
		line.addProperty("off", who.off);
		line.addProperty("health", round(player.getHealth(), 1));
		if (player.getAbsorptionAmount() > 0) line.addProperty("golden", round(player.getAbsorptionAmount(), 1));
		if (!inside(player, who.pos).isEmpty()) line.addProperty("inside", inside(player, who.pos));
		Player near = null;
		for (Player other : mc.level.players()) {
			if (other == player || other.isSpectator() || near != null && other.distanceToSqr(who.pos) >= near.distanceToSqr(who.pos)) continue;
			near = other;
		}
		if (near != null) {
			line.addProperty("nearest", near.getScoreboardName());
			line.addProperty("nearest away", round(near.position().distanceTo(who.pos), 2));
			line.addProperty("off aim", round(angle(Vec3.directionFromRotation(who.pitch, who.yaw), near.getBoundingBox().getCenter().subtract(who.eyes(player))), 1));
		}
		PlayerInfo info = mc.getConnection().getPlayerInfo(who.uuid);
		if (info != null && info.getLatency() != who.ping) {
			who.ping = info.getLatency();
			line.addProperty("ping", who.ping);
		}
		if (withMe.get()) {
			JsonArray me = new JsonArray();
			Vec3 mine = mc.player.position();
			for (double part : new double[] {mine.x, mine.y, mine.z}) me.add(round(part, 3));
			line.add("me", me);
		}
		write(who, at, "tick", line);

		String around = around(BlockPos.containing(who.pos.add(0, 0.2, 0)));
		if (around.equals(who.around)) return;
		who.around = around;
		JsonObject blocks = new JsonObject();
		blocks.addProperty("blocks", around);
		write(who, at, "around", blocks);
	}

	/** What their lower half is inside of: how somebody who's phased gives themselves away. */
	private static String inside(Player player, Vec3 pos) {
		AABB box = player.getBoundingBox().move(pos.subtract(player.position())).deflate(0.01);
		for (BlockPos at : BlockPos.betweenClosed(BlockPos.containing(box.minX, box.minY + 0.1, box.minZ), BlockPos.containing(box.maxX, box.minY + 0.5, box.maxZ))) {
			BlockState state = mc.level.getBlockState(at);
			if (state.isCollisionShapeFullBlock(mc.level, at)) return block(state);
		}
		return "";
	}

	/** The 3 by 3 round them from under their feet to over their head, a layer at a time, north to south. */
	private static String around(BlockPos feet) {
		StringBuilder text = new StringBuilder();
		for (int y = -1; y <= 2; y++) {
			if (y > -1) text.append('/');
			for (int z = -1; z <= 1; z++) {
				for (int x = -1; x <= 1; x++) {
					BlockState state = mc.level.getBlockState(feet.offset(x, y, z));
					text.append(state.isAir() ? '.' : state.is(Blocks.OBSIDIAN) ? 'O' : state.is(Blocks.CRYING_OBSIDIAN) ? 'C' : state.is(Blocks.BEDROCK) ? 'B' : state.is(Blocks.ENDER_CHEST) ? 'E'
						: state.is(Blocks.COBWEB) ? 'W' : state.is(Blocks.RESPAWN_ANCHOR) ? 'A' : !state.getFluidState().isEmpty() ? '~' : '#');
				}
			}
		}
		return text.toString();
	}

	// ---------------------------------------------------------------- writing

	private void write(Subject who, long at, String kind, JsonObject line) {
		JsonObject full = new JsonObject();
		full.addProperty("t", round((at - began) / 1e6, 2));
		full.addProperty("k", kind);
		line.entrySet().forEach(entry -> full.add(entry.getKey(), entry.getValue()));
		try {
			who.out.write(full.toString());
			who.out.write('\n');
			who.lines++;
			// A crash shouldn't cost more than the last few seconds
			if (who.lines % 200 == 0) who.out.flush();
		} catch (IOException e) {
			FemboyWare.LOGGER.warn("Module Replicator couldn't write to {}", who.file, e);
		}
	}

	private void jump(Subject who, long at, String kind, Vec3 to, float yaw, float pitch, boolean ground) {
		JsonObject line = new JsonObject();
		line.addProperty("moved", round(to.distanceTo(who.pos), 4));
		who.pos = to;
		who.codec.setBase(to);
		where(line, to);
		look(line, who, yaw, pitch);
		line.addProperty("ground", ground);
		write(who, at, kind, line);
	}

	private static void look(JsonObject line, Subject who, float yaw, float pitch) {
		line.addProperty("yaw", round(yaw, 1));
		line.addProperty("pitch", round(pitch, 1));
		line.addProperty("turned", round(Math.hypot(net.minecraft.util.Mth.wrapDegrees(yaw - who.yaw), pitch - who.pitch), 1));
		who.yaw = yaw;
		who.pitch = pitch;
	}

	/** How far off something is from them, how far from where they're looking, and whether anybody else is nearer to it. */
	private static void near(JsonObject line, Subject who, Vec3 where) {
		Player player = player(who);
		Vec3 eyes = who.eyes(player);
		double away = eyes.distanceTo(where);
		line.addProperty("away", round(away, 2));
		line.addProperty("off aim", round(angle(Vec3.directionFromRotation(who.pitch, who.yaw), where.subtract(eyes)), 1));
		for (Player other : mc.level.players()) {
			if (other == player || other.getEyePosition().distanceTo(where) >= away) continue;
			line.addProperty("nearer", other.getScoreboardName());
			return;
		}
	}

	private static Player player(Subject who) {
		return who.id != -1 && mc.level.getEntity(who.id) instanceof Player player ? player : null;
	}

	private static double angle(Vec3 look, Vec3 to) {
		double length = look.length() * to.length();
		return length < 1e-6 ? 0 : Math.toDegrees(Math.acos(Math.max(-1, Math.min(1, look.dot(to) / length))));
	}

	private static double round(double value, int places) {
		double scale = Math.pow(10, places);
		return Math.round(value * scale) / scale;
	}

	private static void where(JsonObject line, Vec3 pos) {
		line.addProperty("x", round(pos.x, 4));
		line.addProperty("y", round(pos.y, 4));
		line.addProperty("z", round(pos.z, 4));
	}

	private static JsonArray pos(BlockPos pos) {
		JsonArray array = new JsonArray();
		array.add(pos.getX());
		array.add(pos.getY());
		array.add(pos.getZ());
		return array;
	}

	private static String id(ItemStack stack) {
		return stack.isEmpty() ? "empty" : BuiltInRegistries.ITEM.getKey(stack.getItem()).getPath();
	}

	private static String describe(ItemStack stack) {
		if (stack.isEmpty()) return "empty";
		StringBuilder text = new StringBuilder(id(stack));
		if (stack.getCount() > 1) text.append(" x").append(stack.getCount());
		if (stack.isDamageableItem()) text.append(" ").append(100 * (stack.getMaxDamage() - stack.getDamageValue()) / stack.getMaxDamage()).append("%");
		stack.getEnchantments().entrySet().forEach(entry -> text.append(", ").append(name(entry.getKey())).append(" ").append(entry.getIntValue()));
		return text.toString();
	}

	private static JsonObject equipment(Player player) {
		JsonObject worn = new JsonObject();
		for (net.minecraft.world.entity.EquipmentSlot slot : net.minecraft.world.entity.EquipmentSlot.values()) {
			ItemStack stack = player.getItemBySlot(slot);
			if (!stack.isEmpty()) worn.addProperty(slot.getName(), describe(stack));
		}
		return worn;
	}

	private static String block(BlockState state) {
		return BuiltInRegistries.BLOCK.getKey(state.getBlock()).getPath();
	}

	private static String type(EntityType<?> type) {
		return BuiltInRegistries.ENTITY_TYPE.getKey(type).getPath();
	}

	private static String sound(Holder<SoundEvent> sound) {
		return sound.value().location().getPath();
	}

	private static String name(Holder<?> holder) {
		return holder.unwrapKey().map(key -> key.identifier().getPath()).orElse("?");
	}
}
