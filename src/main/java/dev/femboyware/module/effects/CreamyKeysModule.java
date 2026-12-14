package dev.femboyware.module.effects;

import dev.femboyware.module.Category;
import dev.femboyware.module.Module;
import dev.femboyware.setting.BoolSetting;
import dev.femboyware.setting.EnumSetting;
import dev.femboyware.setting.NumberSetting;
import dev.femboyware.util.Mc;
import java.nio.ShortBuffer;
import java.util.Random;
import org.lwjgl.glfw.GLFW;
import org.lwjgl.openal.AL10;
import org.lwjgl.openal.ALC10;
import org.lwjgl.system.MemoryUtil;

/**
 * Creamy Keys: every key you press sounds like a lubed mechanical keyboard. The sounds are made
 * here, not recorded: a soft rounded "thock" from the switch bottoming out, a little muffled
 * plastic, a deeper longer one for the space bar and Enter, and a lighter one as the key comes
 * back up. Played straight through the game's own audio, so it follows the master volume.
 */
public class CreamyKeysModule extends Module {
	public enum Profile { CREAMY, THOCKY, CLICKY }

	private static final int RATE = 44100;
	private static final int VARIANTS = 5;
	private static final int SOURCES = 12;

	private final EnumSetting<Profile> profile = add(new EnumSetting<>("Sound", "Creamy: soft and smooth. Thocky: deeper and heavier. Clicky: a crisp click on top", Profile.CREAMY));
	private final NumberSetting volume = add(new NumberSetting("Volume", "How loud the keys are", 0.6, 0.05, 2, 0.05));
	private final NumberSetting variation = add(new NumberSetting("Variation", "How much each press differs in pitch, so it doesn't sound like a loop", 0.06, 0, 0.2, 0.01));
	private final BoolSetting release = add(new BoolSetting("Key Up Sound", "A lighter sound as each key comes back up", true));
	private final BoolSetting repeats = add(new BoolSetting("Repeats", "Sound for held keys repeating (like holding Backspace)", false));
	private final BoolSetting onlyTyping = add(new BoolSetting("Only In Menus", "Only while a screen is open (chat, signs, menus), not for movement keys in game", false));

	private final Random random = new Random();
	/** [kind][variant] buffers for the current profile: 0 normal, 1 big key (space, enter), 2 key up. */
	private int[][] buffers;
	private int[] sources;
	private Profile builtFor;
	private long builtContext;
	private int next;

	public CreamyKeysModule() {
		super("Creamy Keys", "Your keyboard sounds like a creamy mechanical keyboard", Category.COSMETIC);
	}

	@Override
	protected void onDisable() {
		free();
	}

	/** Every key press, release and repeat, from the keyboard hook. */
	public void onKeyAction(int key, int action) {
		if (!isEnabled() || key == GLFW.GLFW_KEY_UNKNOWN) return;
		if (onlyTyping.get() && Mc.screen() == null) return;
		int kind;
		if (action == GLFW.GLFW_RELEASE) {
			if (!release.get()) return;
			kind = 2;
		} else if (action == GLFW.GLFW_PRESS) {
			kind = big(key) ? 1 : 0;
		} else {
			if (!repeats.get()) return;
			kind = 0;
		}
		try {
			play(kind);
		} catch (Throwable ignored) {
			// No sound device, or it's being swapped: just no click this time
		}
	}

	private static boolean big(int key) {
		return key == GLFW.GLFW_KEY_SPACE || key == GLFW.GLFW_KEY_ENTER || key == GLFW.GLFW_KEY_BACKSPACE
			|| key == GLFW.GLFW_KEY_LEFT_SHIFT || key == GLFW.GLFW_KEY_RIGHT_SHIFT;
	}

	private void play(int kind) {
		long context = ALC10.alcGetCurrentContext();
		if (context == 0) return;
		// The game rebuilds its audio when you change device or reload sounds: start over then
		if (buffers == null || builtFor != profile.get() || builtContext != context) build(context);
		if (sources == null) return;
		int source = sources[next++ % sources.length];
		int buffer = buffers[kind][random.nextInt(VARIANTS)];
		AL10.alSourceStop(source);
		AL10.alSourcei(source, AL10.AL_BUFFER, buffer);
		float spread = variation.getFloat();
		AL10.alSourcef(source, AL10.AL_PITCH, 1 + (random.nextFloat() * 2 - 1) * spread);
		AL10.alSourcef(source, AL10.AL_GAIN, volume.getFloat() * (kind == 2 ? 0.45f : 1f) * (0.9f + random.nextFloat() * 0.2f));
		AL10.alSourcePlay(source);
	}

	private void build(long context) {
		if (builtContext == context) free();
		buffers = null;
		sources = null;
		builtContext = context;
		builtFor = profile.get();
		int[][] made = new int[3][VARIANTS];
		for (int kind = 0; kind < 3; kind++) {
			for (int v = 0; v < VARIANTS; v++) {
				short[] pcm = synth(builtFor, kind, new Random(kind * 31L + v * 977L + builtFor.ordinal() * 7919L));
				int buffer = AL10.alGenBuffers();
				ShortBuffer data = MemoryUtil.memAllocShort(pcm.length);
				data.put(pcm).flip();
				AL10.alBufferData(buffer, AL10.AL_FORMAT_MONO16, data, RATE);
				MemoryUtil.memFree(data);
				made[kind][v] = buffer;
			}
		}
		int[] pool = new int[SOURCES];
		for (int i = 0; i < SOURCES; i++) {
			pool[i] = AL10.alGenSources();
			if (AL10.alGetError() != AL10.AL_NO_ERROR) return;
			// Not placed in the world: always right at your ears
			AL10.alSourcei(pool[i], AL10.AL_SOURCE_RELATIVE, AL10.AL_TRUE);
			AL10.alSource3f(pool[i], AL10.AL_POSITION, 0, 0, 0);
			AL10.alSourcef(pool[i], AL10.AL_ROLLOFF_FACTOR, 0);
		}
		buffers = made;
		sources = pool;
	}

	private void free() {
		try {
			if (ALC10.alcGetCurrentContext() != builtContext || builtContext == 0) return;
			if (sources != null) for (int s : sources) {
				AL10.alSourceStop(s);
				AL10.alDeleteSources(s);
			}
			if (buffers != null) for (int[] kind : buffers) for (int b : kind) AL10.alDeleteBuffers(b);
		} catch (Throwable ignored) {
		} finally {
			sources = null;
			buffers = null;
			builtContext = 0;
		}
	}

	/**
	 * One key sound. A switch bottoming out is a short low knock (a damped sine) with a puff of
	 * muffled noise on top; creamy keeps it soft and round, thocky deeper and heavier, clicky adds a
	 * sharp click before it. Big keys (space, enter) are lower and ring a bit longer with a little
	 * stabiliser rattle; a key coming up is higher, shorter and quieter.
	 */
	private static short[] synth(Profile profile, int kind, Random r) {
		float body = switch (profile) { case CREAMY -> 290; case THOCKY -> 185; case CLICKY -> 330; };
		float low = switch (profile) { case CREAMY -> 140; case THOCKY -> 95; case CLICKY -> 160; };
		float decay = switch (profile) { case CREAMY -> 0.011f; case THOCKY -> 0.017f; case CLICKY -> 0.009f; };
		float noiseAmount = switch (profile) { case CREAMY -> 0.35f; case THOCKY -> 0.25f; case CLICKY -> 0.3f; };
		// Muffled noise: lower cut-off is more "creamy"
		float smooth = switch (profile) { case CREAMY -> 0.12f; case THOCKY -> 0.08f; case CLICKY -> 0.3f; };
		float length = 0.075f;
		if (kind == 1) {
			body *= 0.72f;
			low *= 0.8f;
			decay *= 1.6f;
			length = 0.12f;
		} else if (kind == 2) {
			body *= 1.3f;
			low *= 1.2f;
			decay *= 0.6f;
			noiseAmount *= 0.7f;
			length = 0.045f;
		}
		body *= 0.94f + r.nextFloat() * 0.12f;
		int n = Math.round(RATE * length);
		float[] out = new float[n];
		float filtered = 0;
		float phaseShift = r.nextFloat() * 6.28f;
		for (int i = 0; i < n; i++) {
			float t = i / (float) RATE;
			float attack = Math.min(1, t / 0.0006f);
			float s = (float) Math.sin(6.2831853 * body * t + phaseShift) * (float) Math.exp(-t / decay);
			s += 0.65f * (float) Math.sin(6.2831853 * low * t) * (float) Math.exp(-t / (decay * 1.8f));
			filtered += smooth * ((r.nextFloat() * 2 - 1) - filtered);
			s += noiseAmount * filtered * (float) Math.exp(-t / 0.005f);
			if (profile == Profile.CLICKY && kind != 2) {
				// The click jacket: two very short bright ticks just before the bottom-out
				float tick = (r.nextFloat() * 2 - 1);
				s += 0.5f * tick * (float) Math.exp(-t / 0.0012f);
				if (t > 0.006f) s += 0.25f * tick * (float) Math.exp(-(t - 0.006f) / 0.0009f);
			}
			if (kind == 1 && t > 0.018f) {
				// Stabiliser rattle on big keys: a faint second knock
				float u = t - 0.018f;
				s += 0.25f * (float) Math.sin(6.2831853 * body * 1.4f * u) * (float) Math.exp(-u / 0.006f);
			}
			out[i] = s * attack;
		}
		float peak = 0.0001f;
		for (float v : out) peak = Math.max(peak, Math.abs(v));
		short[] pcm = new short[n];
		for (int i = 0; i < n; i++) {
			// Fade the last few milliseconds so it never ends on a click of its own
			float fade = Math.min(1, (n - 1 - i) / (RATE * 0.004f));
			pcm[i] = (short) Math.round(out[i] / peak * 0.8f * fade * 32767);
		}
		return pcm;
	}
}
