package dev.femboyware.module.effects;

import dev.femboyware.module.Category;
import dev.femboyware.module.Module;
import dev.femboyware.setting.BoolSetting;
import dev.femboyware.setting.EnumSetting;
import dev.femboyware.setting.NumberSetting;
import dev.femboyware.util.Mc;
import java.util.Random;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.resources.Identifier;
import net.minecraft.sounds.SoundEvent;
import org.lwjgl.glfw.GLFW;

/**
 * Creamy Keys: every key you press plays a recorded mechanical keyboard. Each sound pack has many
 * takes of a key, and one is picked at random each press (with a touch of pitch change), so it
 * never sounds like a loop; the big keys (space, enter, backspace, shift) sound a bit deeper.
 * Recordings from the CreamyKeys mod.
 */
public class CreamyKeysModule extends Module {
	public enum Pack {
		CREAMY("creamy"),
		RED("cherrymx_red_abs"),
		BROWN("cherrymx_brown_abs"),
		BROWN_PBT("cherrymx_brown_pbt"),
		BLUE("cherrymx_blue_abs"),
		BLUE_2("cherrymx_blue_abs_2"),
		BLACK("cherrymx_black_abs"),
		BLACK_PBT("cherrymx_black_pbt");

		final String folder;

		Pack(String folder) {
			this.folder = folder;
		}
	}

	private final EnumSetting<Pack> pack = add(new EnumSetting<>("Sound", "Creamy: soft and smooth. The rest are Cherry MX switches (Red, Brown, Blue, Black) on ABS or PBT keycaps", Pack.CREAMY));
	private final NumberSetting volume = add(new NumberSetting("Volume", "How loud the keys are", 0.6, 0.05, 1, 0.05));
	private final NumberSetting variation = add(new NumberSetting("Variation", "How much each press differs in pitch, so it doesn't sound like a loop", 0.05, 0, 0.2, 0.01));
	private final BoolSetting release = add(new BoolSetting("Key Up Sound", "A lighter sound as each key comes back up", false));
	private final BoolSetting repeats = add(new BoolSetting("Repeats", "Sound for held keys repeating (like holding Backspace)", false));
	private final BoolSetting onlyTyping = add(new BoolSetting("Only In Menus", "Only while a screen is open (chat, signs, menus), not for movement keys in game", false));

	private final Random random = new Random();

	public CreamyKeysModule() {
		super("Creamy Keys", "Your keyboard sounds like a creamy mechanical keyboard", Category.COSMETIC);
	}

	/** Every key press, release and repeat, from the keyboard hook. */
	public void onKeyAction(int key, int action) {
		if (!isEnabled() || key == GLFW.GLFW_KEY_UNKNOWN) return;
		if (onlyTyping.get() && Mc.screen() == null) return;
		float pitch = 1, gain = 1;
		if (action == GLFW.GLFW_RELEASE) {
			if (!release.get()) return;
			pitch = 1.2f;
			gain = 0.4f;
		} else if (action == GLFW.GLFW_PRESS) {
			if (big(key)) pitch = 0.85f;
		} else if (!repeats.get()) return;
		float spread = variation.getFloat();
		pitch *= 1 + (random.nextFloat() * 2 - 1) * spread;
		gain *= volume.getFloat() * (0.9f + random.nextFloat() * 0.1f);
		SoundEvent sound = SoundEvent.createVariableRangeEvent(Identifier.fromNamespaceAndPath("femboyware", "keys." + pack.get().folder));
		mc.getSoundManager().play(SimpleSoundInstance.forUI(sound, pitch, gain));
	}

	private static boolean big(int key) {
		return key == GLFW.GLFW_KEY_SPACE || key == GLFW.GLFW_KEY_ENTER || key == GLFW.GLFW_KEY_BACKSPACE
			|| key == GLFW.GLFW_KEY_LEFT_SHIFT || key == GLFW.GLFW_KEY_RIGHT_SHIFT;
	}
}
