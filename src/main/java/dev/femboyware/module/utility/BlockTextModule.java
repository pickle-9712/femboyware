package dev.femboyware.module.utility;

import dev.femboyware.setting.ButtonSetting;
import dev.femboyware.setting.ColorSetting;
import dev.femboyware.setting.NumberSetting;
import dev.femboyware.setting.StringSetting;
import dev.femboyware.util.ChatUtil;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Predicate;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;

/** Writes text out of blocks in a 5x7 pixel font, with any block you pick. */
public class BlockTextModule extends BlueprintModule {
	private static final int GLYPH_HEIGHT = 7;
	private static final int MAX_BLOCKS = 6000;
	private static final Map<Character, String[]> FONT = new HashMap<>();

	private final StringSetting text = add(new StringSetting("Text", "What to write; | starts a new line", "femboyware"));
	private final StringSetting block = add(new StringSetting("Block", "Item id to build with (blank: any block in your hotbar)", ""));
	private final ButtonSetting held = add(new ButtonSetting("Use Held Block", "Sets Block to the block in your hand", this::useHeld));
	private final NumberSetting scale = add(new NumberSetting("Scale", "Blocks per font pixel", 1, 1, 4, 1));
	private final NumberSetting spacing = add(new NumberSetting("Spacing", "Empty columns between letters", 1, 0, 4, 1));
	private final ColorSetting color = add(new ColorSetting("Color", "Outline of what's left to place", 0x50FF77C8));

	public BlockTextModule() {
		super("Block Text", "Writes text out of any block");
		addBuildSettings(Orientation.WALL, 0);
	}

	private void useHeld() {
		if (nullCheck()) return;
		ItemStack stack = mc.player.getMainHandItem();
		if (!(stack.getItem() instanceof BlockItem)) {
			ChatUtil.info("Block Text: hold a block first");
			return;
		}
		block.set(BuiltInRegistries.ITEM.getKey(stack.getItem()).getPath());
		ChatUtil.info("Block Text: building with " + block.get());
	}

	@Override
	protected Pixel[][] picture() {
		String id = block.get().trim().toLowerCase(Locale.ROOT).replaceFirst("^minecraft:", "");
		Predicate<ItemStack> item = id.isEmpty()
			? stack -> stack.getItem() instanceof BlockItem
			: stack -> stack.getItem() instanceof BlockItem && BuiltInRegistries.ITEM.getKey(stack.getItem()).getPath().equals(id);
		Pixel pixel = new Pixel(id.isEmpty() ? "blocks" : id, item, color.get());

		boolean[][] bits = render(text.get(), spacing.getInt());
		if (bits == null) {
			ChatUtil.info("Block Text: type some text first");
			return null;
		}
		int s = scale.getInt();
		int h = bits.length * s, w = bits[0].length * s;
		int count = 0;
		Pixel[][] rows = new Pixel[h][w];
		for (int y = 0; y < h; y++) {
			for (int x = 0; x < w; x++) {
				if (bits[y / s][x / s]) {
					rows[y][x] = pixel;
					count++;
				}
			}
		}
		if (count > MAX_BLOCKS) {
			ChatUtil.info("Block Text: that's " + count + " blocks, keep it under " + MAX_BLOCKS + " (shorter text or a smaller Scale)");
			return null;
		}
		return rows;
	}

	/** The text as a grid of font pixels (row 0 at the top), or null if there's nothing to write. */
	static boolean[][] render(String text, int spacing) {
		String[] lines = text.toUpperCase(Locale.ROOT).split("\\|", -1);
		List<List<boolean[]>> lineColumns = new ArrayList<>();
		int width = 0;
		for (String line : lines) {
			List<boolean[]> columns = new ArrayList<>();
			for (int i = 0; i < line.length(); i++) {
				char c = line.charAt(i);
				if (!columns.isEmpty()) for (int g = 0; g < spacing; g++) columns.add(new boolean[GLYPH_HEIGHT]);
				if (c == ' ') {
					for (int g = 0; g < 3; g++) columns.add(new boolean[GLYPH_HEIGHT]);
					continue;
				}
				String[] glyph = FONT.getOrDefault(c, FONT.get('?'));
				// Proportional: drop the glyph's empty side columns so I and ! aren't five wide
				int first = 5, last = -1;
				for (int x = 0; x < 5; x++) {
					for (String row : glyph) {
						if (row.charAt(x) == '#') {
							first = Math.min(first, x);
							last = Math.max(last, x);
						}
					}
				}
				for (int x = first; x <= last; x++) {
					boolean[] column = new boolean[GLYPH_HEIGHT];
					for (int y = 0; y < GLYPH_HEIGHT; y++) column[y] = glyph[y].charAt(x) == '#';
					columns.add(column);
				}
			}
			// Trailing spaces don't make the line wider
			while (!columns.isEmpty() && isEmpty(columns.get(columns.size() - 1))) columns.remove(columns.size() - 1);
			lineColumns.add(columns);
			width = Math.max(width, columns.size());
		}
		if (width == 0) return null;
		int lineGap = 2;
		int height = lines.length * GLYPH_HEIGHT + (lines.length - 1) * lineGap;
		boolean[][] bits = new boolean[height][width];
		for (int l = 0; l < lineColumns.size(); l++) {
			List<boolean[]> columns = lineColumns.get(l);
			// Each line centred on the widest
			int offset = (width - columns.size()) / 2;
			int top = l * (GLYPH_HEIGHT + lineGap);
			for (int x = 0; x < columns.size(); x++) {
				for (int y = 0; y < GLYPH_HEIGHT; y++) bits[top + y][offset + x] = columns.get(x)[y];
			}
		}
		return bits;
	}

	private static boolean isEmpty(boolean[] column) {
		for (boolean bit : column) if (bit) return false;
		return true;
	}

	private static void glyph(char c, String... rows) {
		FONT.put(c, rows);
	}

	static {
		glyph('A', ".###.", "#...#", "#...#", "#####", "#...#", "#...#", "#...#");
		glyph('B', "####.", "#...#", "#...#", "####.", "#...#", "#...#", "####.");
		glyph('C', ".###.", "#...#", "#....", "#....", "#....", "#...#", ".###.");
		glyph('D', "####.", "#...#", "#...#", "#...#", "#...#", "#...#", "####.");
		glyph('E', "#####", "#....", "#....", "####.", "#....", "#....", "#####");
		glyph('F', "#####", "#....", "#....", "####.", "#....", "#....", "#....");
		glyph('G', ".###.", "#...#", "#....", "#.###", "#...#", "#...#", ".####");
		glyph('H', "#...#", "#...#", "#...#", "#####", "#...#", "#...#", "#...#");
		glyph('I', ".###.", "..#..", "..#..", "..#..", "..#..", "..#..", ".###.");
		glyph('J', "..###", "...#.", "...#.", "...#.", "#..#.", "#..#.", ".##..");
		glyph('K', "#...#", "#..#.", "#.#..", "##...", "#.#..", "#..#.", "#...#");
		glyph('L', "#....", "#....", "#....", "#....", "#....", "#....", "#####");
		glyph('M', "#...#", "##.##", "#.#.#", "#.#.#", "#...#", "#...#", "#...#");
		glyph('N', "#...#", "#...#", "##..#", "#.#.#", "#..##", "#...#", "#...#");
		glyph('O', ".###.", "#...#", "#...#", "#...#", "#...#", "#...#", ".###.");
		glyph('P', "####.", "#...#", "#...#", "####.", "#....", "#....", "#....");
		glyph('Q', ".###.", "#...#", "#...#", "#...#", "#.#.#", "#..#.", ".##.#");
		glyph('R', "####.", "#...#", "#...#", "####.", "#.#..", "#..#.", "#...#");
		glyph('S', ".####", "#....", "#....", ".###.", "....#", "....#", "####.");
		glyph('T', "#####", "..#..", "..#..", "..#..", "..#..", "..#..", "..#..");
		glyph('U', "#...#", "#...#", "#...#", "#...#", "#...#", "#...#", ".###.");
		glyph('V', "#...#", "#...#", "#...#", "#...#", "#...#", ".#.#.", "..#..");
		glyph('W', "#...#", "#...#", "#...#", "#.#.#", "#.#.#", "#.#.#", ".#.#.");
		glyph('X', "#...#", "#...#", ".#.#.", "..#..", ".#.#.", "#...#", "#...#");
		glyph('Y', "#...#", "#...#", ".#.#.", "..#..", "..#..", "..#..", "..#..");
		glyph('Z', "#####", "....#", "...#.", "..#..", ".#...", "#....", "#####");
		glyph('0', ".###.", "#...#", "#..##", "#.#.#", "##..#", "#...#", ".###.");
		glyph('1', "..#..", ".##..", "..#..", "..#..", "..#..", "..#..", ".###.");
		glyph('2', ".###.", "#...#", "....#", "...#.", "..#..", ".#...", "#####");
		glyph('3', "####.", "....#", "....#", ".###.", "....#", "....#", "####.");
		glyph('4', "...#.", "..##.", ".#.#.", "#..#.", "#####", "...#.", "...#.");
		glyph('5', "#####", "#....", "####.", "....#", "....#", "#...#", ".###.");
		glyph('6', ".###.", "#....", "#....", "####.", "#...#", "#...#", ".###.");
		glyph('7', "#####", "....#", "...#.", "..#..", ".#...", ".#...", ".#...");
		glyph('8', ".###.", "#...#", "#...#", ".###.", "#...#", "#...#", ".###.");
		glyph('9', ".###.", "#...#", "#...#", ".####", "....#", "....#", ".###.");
		glyph('!', "..#..", "..#..", "..#..", "..#..", "..#..", ".....", "..#..");
		glyph('?', ".###.", "#...#", "....#", "...#.", "..#..", ".....", "..#..");
		glyph('.', ".....", ".....", ".....", ".....", ".....", ".....", "..#..");
		glyph(',', ".....", ".....", ".....", ".....", ".....", "..#..", ".#...");
		glyph('-', ".....", ".....", ".....", ".###.", ".....", ".....", ".....");
		glyph('_', ".....", ".....", ".....", ".....", ".....", ".....", "#####");
		glyph(':', ".....", "..#..", ".....", ".....", ".....", "..#..", ".....");
		glyph(';', ".....", "..#..", ".....", ".....", ".....", "..#..", ".#...");
		glyph('\'', "..#..", "..#..", ".....", ".....", ".....", ".....", ".....");
		glyph('"', ".#.#.", ".#.#.", ".....", ".....", ".....", ".....", ".....");
		glyph('+', ".....", "..#..", "..#..", "#####", "..#..", "..#..", ".....");
		glyph('=', ".....", ".....", "#####", ".....", "#####", ".....", ".....");
		glyph('/', "....#", "....#", "...#.", "..#..", ".#...", "#....", "#....");
		glyph('\\', "#....", "#....", ".#...", "..#..", "...#.", "....#", "....#");
		glyph('(', "...#.", "..#..", ".#...", ".#...", ".#...", "..#..", "...#.");
		glyph(')', ".#...", "..#..", "...#.", "...#.", "...#.", "..#..", ".#...");
		glyph('[', ".###.", ".#...", ".#...", ".#...", ".#...", ".#...", ".###.");
		glyph(']', ".###.", "...#.", "...#.", "...#.", "...#.", "...#.", ".###.");
		glyph('<', "...#.", "..#..", ".#...", "#....", ".#...", "..#..", "...#.");
		glyph('>', ".#...", "..#..", "...#.", "....#", "...#.", "..#..", ".#...");
		glyph('#', ".#.#.", ".#.#.", "#####", ".#.#.", "#####", ".#.#.", ".#.#.");
		glyph('&', ".##..", "#..#.", "#.#..", ".#...", "#.#.#", "#..#.", ".##.#");
		glyph('*', ".....", "#.#.#", ".###.", "#####", ".###.", "#.#.#", ".....");
		glyph('$', "..#..", ".####", "#.#..", ".###.", "..#.#", "####.", "..#..");
		glyph('%', "##...", "##..#", "...#.", "..#..", ".#...", "#..##", "...##");
		glyph('@', ".###.", "#...#", "#.###", "#.#.#", "#.###", "#....", ".###.");
		glyph('^', "..#..", ".#.#.", "#...#", ".....", ".....", ".....", ".....");
		glyph('~', ".....", ".....", ".#...", "#.#.#", "...#.", ".....", ".....");
		glyph('♥', ".....", ".#.#.", "#####", "#####", ".###.", "..#..", ".....");
	}
}
