package dev.femboyware.module.hud;

import dev.femboyware.gui.HudKit;
import dev.femboyware.gui.StarDraw;
import dev.femboyware.setting.KeySetting;
import java.util.Locale;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.RenderPipelines;

/**
 * What's playing on your PC (Spotify, a browser, anything Windows shows in its media controls):
 * album art, title, artist and a live progress bar, with keys to play, pause and skip.
 *
 * <p>The song comes from {@link MediaSource}. It only works on Windows; elsewhere it just shows nothing.
 */
public class MediaPlayerModule extends HudElement {
	private static final int WIDTH = 150;
	private static final int HEIGHT = 62;

	private final KeySetting playPause = add(new KeySetting("Play Pause Key", "Press to play or pause", -1));
	private final KeySetting next = add(new KeySetting("Next Key", "Press to skip to the next track", -1));
	private final KeySetting previous = add(new KeySetting("Previous Key", "Press to go back a track", -1));

	public MediaPlayerModule() {
		super("Media Player", "Shows what's playing on your PC, with play and skip keys", 50, 4);
	}

	@Override
	protected void onEnable() {
		MediaSource.acquire(this);
	}

	@Override
	protected void onDisable() {
		MediaSource.release(this);
	}

	@Override
	public void onKey(int key) {
		if (playPause.is(key)) MediaSource.control(WindowsMedia.TOGGLE_PLAY_PAUSE);
		else if (next.is(key)) MediaSource.control(WindowsMedia.SKIP_NEXT);
		else if (previous.is(key)) MediaSource.control(WindowsMedia.SKIP_PREVIOUS);
	}

	private boolean active() {
		return MediaSource.track() != null;
	}

	@Override
	public int width(boolean editing) {
		return editing || active() ? WIDTH : 0;
	}

	@Override
	public int height(boolean editing) {
		return HEIGHT;
	}

	@Override
	protected void draw(GuiGraphics context, int left, int top, boolean editing) {
		WindowsMedia.Track current = MediaSource.track();
		boolean active = current != null;
		if (!active && !editing) return;
		HudKit.card(context, left, top, left + WIDTH, top + HEIGHT, 8);

		String title = active ? current.title() : "Nothing playing";
		String artist = active ? current.artist() : "Play something on your PC";
		boolean playing = active && current.playing();

		// Album art, or a soft placeholder note
		int art = 26, ax = left + 6, ay = top + 6;
		if (active && MediaSource.prepareArt()) {
			context.blit(RenderPipelines.GUI_TEXTURED, MediaSource.ART, ax, ay, 0, 0, art, art, art, art);
		} else {
			StarDraw.rect(context, ax, ay, ax + art, ay + art, 5, 0x22FFFFFF);
			HudKit.textCenter(context, "♪", ax + art / 2f, ay + art / 2f - 4, 0.9f, HudKit.MUTED, true);
		}
		float tx = left + 38;
		HudKit.text(context, HudKit.fit(title, WIDTH - 54, 0.78f, true), tx, top + 9, 0.78f, HudKit.TEXT, true);
		HudKit.text(context, HudKit.fit(artist, WIDTH - 48, 0.62f, false), tx, top + 19.5f, 0.62f, HudKit.MUTED, false);
		HudKit.icon(context, "dots", left + WIDTH - 10, top + 11, 7, HudKit.FAINT);

		// Progress: time gone, the bar, the length
		double length = active ? current.length() : 0;
		double position = active ? MediaSource.position(current) : 0;
		float by = top + 39;
		String gone = clock(position), total = clock(length);
		HudKit.text(context, gone, left + 7, by - 2.3f, 0.5f, HudKit.MUTED, true);
		float bx1 = left + 9 + HudKit.width(gone, 0.5f, true) + 3, bx2 = left + WIDTH - 9 - HudKit.width(total, 0.5f, true) - 3;
		HudKit.text(context, total, bx2 + 3, by - 2.3f, 0.5f, HudKit.MUTED, true);
		StarDraw.rect(context, bx1, by - 1, bx2, by + 1, 1, 0x26FFFFFF);
		if (length > 0) {
			float filled = bx1 + (float) ((bx2 - bx1) * Math.min(1, position / length));
			if (filled > bx1 + 1) StarDraw.rect(context, bx1, by - 1, filled, by + 1, 1, 0xFFFFFFFF);
			StarDraw.circle(context, filled, by, 2.2f, 0xFFFFFFFF);
		}

		// Controls (the keys in its settings work them)
		float cy = top + 52, cx = left + WIDTH / 2f;
		HudKit.icon(context, "shuffle", cx - 46, cy, 7, HudKit.FAINT);
		HudKit.icon(context, "previous", cx - 23, cy, 7, HudKit.MUTED);
		StarDraw.circle(context, cx, cy, 6.5f, 0x26FFFFFF);
		HudKit.icon(context, playing ? "pause" : "play", cx + (playing ? 0 : 0.6f), cy, 6, HudKit.TEXT);
		HudKit.icon(context, "next", cx + 23, cy, 7, HudKit.MUTED);
		HudKit.icon(context, "repeat", cx + 46, cy, 7, HudKit.FAINT);
		HudKit.icon(context, "volume", left + WIDTH - 12, cy, 6.5f, HudKit.FAINT);
	}

	private static String clock(double seconds) {
		int total = (int) seconds;
		return String.format(Locale.ROOT, "%d:%02d", total / 60, total % 60);
	}
}
