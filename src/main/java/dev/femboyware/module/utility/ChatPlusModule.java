package dev.femboyware.module.utility;

import dev.femboyware.mixin.ChatHudAccessor;
import dev.femboyware.module.Category;
import dev.femboyware.module.Module;
import dev.femboyware.setting.BoolSetting;
import dev.femboyware.setting.ColorSetting;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Locale;
import net.minecraft.ChatFormatting;
import net.minecraft.client.GuiMessage;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.Style;
import net.minecraft.network.chat.TextColor;
import net.minecraft.sounds.SoundEvents;

/**
 * Nicer chat: a timestamp on every line, repeated messages folded into one with a count, a
 * highlight and a soft ding when someone says your name, and a much longer history.
 */
public class ChatPlusModule extends Module {
	private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("HH:mm");

	private final BoolSetting timestamps = add(new BoolSetting("Timestamps", "Show the time each message arrived", true));
	private final BoolSetting antiSpam = add(new BoolSetting("Anti Spam", "Fold repeated messages into one line with a count", true));
	private final BoolSetting highlight = add(new BoolSetting("Highlight Name", "Mark messages that mention you", true));
	private final ColorSetting highlightColor = add(new ColorSetting("Highlight Color", "Colour of the mention marker", 0xFFFF77C8)).visibleWhen(highlight::get);
	private final BoolSetting ding = add(new BoolSetting("Ding", "Play a soft sound when you're mentioned", true)).visibleWhen(highlight::get);
	private final BoolSetting longHistory = add(new BoolSetting("Long History", "Keep 1000 lines instead of 100", true));
	private final BoolSetting keepChat = add(new BoolSetting("Keep Chat", "Keep your chat (and what you sent, for the up arrow) when you disconnect or change servers, instead of it being wiped", true));

	/** The last message as it arrived, without our additions, and how many times in a row it came. */
	private String lastRaw = "";
	private int repeats = 1;

	public ChatPlusModule() {
		super("Chat Plus", "Timestamps, anti spam, mentions and longer chat history", Category.MISC);
		setEnabled(true);
	}

	/** Whether leaving a server keeps chat; read by ChatHudMixin (F3+D still clears it). */
	public boolean keepsChat() {
		return isEnabled() && keepChat.get();
	}

	/** How many lines chat keeps; read by ChatHudMixin. */
	public int historyLimit() {
		return isEnabled() && longHistory.get() ? 1000 : 100;
	}

	/** Called by ChatHudMixin with each message as it's added; returns the message to show. */
	public Component process(Component message, ChatHudAccessor chat) {
		if (!isEnabled()) return message;
		String raw = message.getString();

		if (antiSpam.get() && raw.equals(lastRaw) && !raw.isBlank()) {
			// Take the previous copy off and show this one with the count instead
			List<GuiMessage> lines = chat.femboyware$getMessages();
			if (!lines.isEmpty()) {
				lines.removeFirst();
				chat.femboyware$refresh();
			}
			repeats++;
		} else {
			repeats = 1;
		}
		lastRaw = raw;

		MutableComponent shown = Component.empty();
		if (timestamps.get()) shown.append(Component.literal("[" + LocalTime.now().format(TIME) + "] ").withStyle(ChatFormatting.GRAY));
		if (highlight.get() && mentionsMe(raw)) {
			shown.append(Component.literal("» ").setStyle(Style.EMPTY.withColor(TextColor.fromRgb(highlightColor.get() & 0xFFFFFF)).withBold(true)));
			if (ding.get() && repeats == 1) mc.getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.NOTE_BLOCK_PLING.value(), 1.6f, 0.5f));
		}
		shown.append(message);
		if (repeats > 1) shown.append(Component.literal(" (x" + repeats + ")").withStyle(ChatFormatting.GRAY));
		return shown;
	}

	/** Whether someone else's message has our name in it; our own chat lines don't count. */
	private boolean mentionsMe(String raw) {
		if (mc.player == null) return false;
		String name = mc.player.getGameProfile().name().toLowerCase(Locale.ROOT);
		String text = raw.toLowerCase(Locale.ROOT);
		if (text.startsWith("<" + name + ">") || text.startsWith("[femboyware]")) return false;
		return text.contains(name);
	}
}
