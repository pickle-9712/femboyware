package dev.femboyware.module.themes;

import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.sounds.AbstractTickableSoundInstance;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.player.Player;

import java.util.HashMap;
import java.util.Map;

/**
 * A theme's sound: background loops that fade in and out (wind, a hum), sounds now and then round
 * you (chimes, rustling, crickets), and your footsteps. Only you hear them. Made from Minecraft's
 * own sounds, under the Ambient/Environment volume slider.
 */
public final class ThemeSounds {
	private final Minecraft mc = Minecraft.getInstance();
	private final RandomSource random = RandomSource.create();
	private final Map<SoundEvent, Loop> loops = new HashMap<>();
	private final java.util.Set<SoundEvent> asked = new java.util.HashSet<>();
	/** The volume setting, applied to everything. */
	private float master = 1;
	private double walked;
	private double lastX = Double.NaN, lastZ;

	public void master(float volume) {
		master = volume;
	}

	public RandomSource random() {
		return random;
	}

	/** Start of a tick's sounds: loops not asked for again before {@link #endTick} fade out. */
	public void beginTick() {
		asked.clear();
	}

	public void endTick() {
		for (Map.Entry<SoundEvent, Loop> entry : loops.entrySet()) {
			if (!asked.contains(entry.getKey())) entry.getValue().want(0, entry.getValue().getPitch());
		}
	}

	/** Keeps a loop playing at about this volume and pitch; it glides there. Call every tick while it should play. */
	public void loop(SoundEvent sound, float volume, float pitch) {
		asked.add(sound);
		Loop loop = loops.get(sound);
		if (loop == null || loop.isStopped()) {
			loop = new Loop(sound);
			loops.put(sound, loop);
			mc.getSoundManager().play(loop);
		}
		loop.want(volume * master, pitch);
	}

	/** Fades a loop out. */
	public void silence(SoundEvent sound) {
		Loop loop = loops.get(sound);
		if (loop != null) loop.want(0, loop.getPitch());
	}

	/** Fades every loop out, for when the theme goes off. */
	public void stop() {
		for (Loop loop : loops.values()) loop.end();
		loops.clear();
		lastX = Double.NaN;
	}

	/** A sound somewhere round you, {@code spread} blocks off at most and a little above. */
	public void around(SoundEvent sound, float volume, float pitch, double spread) {
		if (mc.player == null) return;
		double angle = random.nextDouble() * Math.PI * 2, distance = spread * (0.4 + random.nextDouble() * 0.6);
		at(sound, mc.player.getX() + Math.cos(angle) * distance, mc.player.getY() + 1 + random.nextDouble() * 3, mc.player.getZ() + Math.sin(angle) * distance, volume, pitch);
	}

	public void at(SoundEvent sound, double x, double y, double z, float volume, float pitch) {
		if (volume * master <= 0.001f) return;
		mc.getSoundManager().play(new SimpleSoundInstance(sound, SoundSource.AMBIENT, volume * master, pitch, random, x, y, z));
	}

	/** On average once every {@code seconds}, ticked 20 times a second. */
	public boolean every(double seconds) {
		return random.nextDouble() < 1 / (seconds * 20);
	}

	/**
	 * Whether you just took a step: once every so far you walk on the ground (not while flying,
	 * swimming or sneaking still).
	 */
	public boolean stepped() {
		Player player = mc.player;
		if (player == null) return false;
		double x = player.getX(), z = player.getZ();
		if (Double.isNaN(lastX)) {
			lastX = x;
			lastZ = z;
		}
		double moved = Math.hypot(x - lastX, z - lastZ);
		lastX = x;
		lastZ = z;
		if (!player.onGround() || player.isInWater() || moved > 2) return false;
		walked += moved;
		if (walked < 1.7) return false;
		walked = 0;
		return true;
	}

	/** Pitch for a note-block note, 0 to 24 (F# to F#). */
	public static float note(int note) {
		return (float) Math.pow(2, (note - 12) / 12.0);
	}

	/** A seamless background loop whose volume and pitch glide to where they're asked to be. */
	private static final class Loop extends AbstractTickableSoundInstance {
		private float wantVolume, wantPitch = 1;
		private boolean ending;

		Loop(SoundEvent sound) {
			super(sound, SoundSource.AMBIENT, RandomSource.create());
			looping = true;
			delay = 0;
			relative = true;
			attenuation = SoundInstance.Attenuation.NONE;
			volume = 0.001f;
		}

		void want(float volume, float pitch) {
			wantVolume = volume;
			wantPitch = pitch;
		}

		void end() {
			ending = true;
		}

		@Override
		public boolean canStartSilent() {
			return true;
		}

		@Override
		public void tick() {
			float target = ending ? 0 : wantVolume;
			volume += (target - volume) * 0.05f;
			pitch += (wantPitch - pitch) * 0.05f;
			if (ending && volume < 0.005f) stop();
		}
	}
}
