package dev.femboyware.module.utility;

import dev.femboyware.gui.DrawingScreen;
import dev.femboyware.setting.ButtonSetting;
import dev.femboyware.setting.ColorSetting;
import dev.femboyware.setting.StringSetting;
import dev.femboyware.util.ChatUtil;
import dev.femboyware.util.Mc;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Predicate;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;

/**
 * Builds a design you draw on a grid (or pick from the list) out of whatever blocks you have.
 * Draw it in the editor, then turn the module on and it builds it in front of you.
 */
public class DrawingModule extends BlueprintModule {
	public static final int SIZE = 32;

	/** Built-in designs, picked from the editor's list; '#' is a block. */
	public static final Map<String, String[]> PRESETS = new LinkedHashMap<>();

	static {
		PRESETS.put("Heart", new String[] {
			".##...##.",
			"####.####",
			"#########",
			"#########",
			".#######.",
			"..#####..",
			"...###...",
			"....#...."});
		PRESETS.put("Smiley", new String[] {
			"..#####..",
			".#.....#.",
			"#..#.#..#",
			"#.......#",
			"#.#...#.#",
			"#..###..#",
			".#.....#.",
			"..#####.."});
		PRESETS.put("Star", new String[] {
			"....#....",
			"....#....",
			"...###...",
			"#########",
			".#######.",
			"..#####..",
			"..##.##..",
			".##...##.",
			".#.....#."});
		PRESETS.put("Creeper", new String[] {
			"##..##",
			"##..##",
			"..##..",
			".####.",
			".####.",
			".#..#."});
		PRESETS.put("Sword", new String[] {
			"......##",
			".....###",
			"....###.",
			".#.###..",
			"..###...",
			"..##....",
			".#..#...",
			"#......."});
		PRESETS.put("Cat", new String[] {
			"#.....#.",
			"##...##.",
			"#######.",
			"#.###.#.",
			"#######.",
			".#####..",
			"..######",
			"..####.#"});
		PRESETS.put("Arrow", new String[] {
			"...#...",
			"..###..",
			".#####.",
			"#######",
			"..###..",
			"..###..",
			"..###.."});
		PRESETS.put("Crown", new String[] {
			"#..#..#",
			"#.###.#",
			"#######",
			"#######",
			"#######"});
	}

	private final ButtonSetting open = add(new ButtonSetting("Open Editor", "Draw a design, or pick a preset or a saved one", () -> mc.schedule(() -> Mc.setScreen(new DrawingScreen(this)))));
	private final StringSetting block = add(new StringSetting("Block", "Item id to build with (blank: any block you have)", ""));
	private final ButtonSetting held = add(new ButtonSetting("Use Held Block", "Sets Block to the block in your hand", this::useHeld));
	private final ColorSetting color = add(new ColorSetting("Color", "Outline of what's left to place", 0x50FF77C8));
	/** The canvas: SIZE rows of '#' and '.', joined by '/'. */
	private final StringSetting drawing = add(new StringSetting("Drawing", "The canvas", "")).visibleWhen(() -> false);
	/** Saved designs: name=canvas pairs joined by ';'. */
	private final StringSetting saved = add(new StringSetting("Saved", "Saved designs", "")).visibleWhen(() -> false);

	/** Build order you picked: canvas cells (row * SIZE + col), first to last, joined by ','. */
	private final StringSetting order = add(new StringSetting("Order", "Build order", "")).visibleWhen(() -> false);

	public DrawingModule() {
		super("Drawing", "Builds a design you draw out of whatever blocks you have");
		addBuildSettings(Orientation.WALL, 9);
	}

	private void useHeld() {
		if (nullCheck()) return;
		ItemStack stack = mc.player.getMainHandItem();
		if (!(stack.getItem() instanceof BlockItem)) {
			ChatUtil.info("Drawing: hold a block first");
			return;
		}
		block.set(BuiltInRegistries.ITEM.getKey(stack.getItem()).getPath());
		ChatUtil.info("Drawing: building with " + block.get());
	}

	// ---------------------------------------------------------------- the canvas

	/** The canvas as [row][col], true where a block goes. */
	public boolean[][] canvas() {
		return decode(drawing.get());
	}

	public void setCanvas(boolean[][] grid) {
		drawing.set(encode(grid));
	}

	static String encode(boolean[][] grid) {
		StringBuilder out = new StringBuilder();
		for (int y = 0; y < SIZE; y++) {
			if (y > 0) out.append('/');
			for (int x = 0; x < SIZE; x++) out.append(grid[y][x] ? '#' : '.');
		}
		return out.toString();
	}

	static boolean[][] decode(String text) {
		boolean[][] grid = new boolean[SIZE][SIZE];
		String[] rows = text.split("/");
		for (int y = 0; y < SIZE && y < rows.length; y++) {
			for (int x = 0; x < SIZE && x < rows[y].length(); x++) grid[y][x] = rows[y].charAt(x) == '#';
		}
		return grid;
	}

	/** A preset or other small design, centred on a blank canvas. */
	public static boolean[][] centred(String[] rows) {
		boolean[][] grid = new boolean[SIZE][SIZE];
		int h = Math.min(SIZE, rows.length), w = 0;
		for (String row : rows) w = Math.max(w, Math.min(SIZE, row.length()));
		int top = (SIZE - h) / 2, left = (SIZE - w) / 2;
		for (int y = 0; y < h; y++) {
			for (int x = 0; x < rows[y].length() && x < SIZE; x++) grid[top + y][left + x] = rows[y].charAt(x) == '#';
		}
		return grid;
	}

	/** The build order: canvas cells as row * SIZE + col, first to last. */
	public List<Integer> order() {
		List<Integer> out = new ArrayList<>();
		for (String part : order.get().split(",")) {
			try {
				int cell = Integer.parseInt(part.trim());
				if (cell >= 0 && cell < SIZE * SIZE && !out.contains(cell)) out.add(cell);
			} catch (NumberFormatException ignored) {
			}
		}
		return out;
	}

	public void setOrder(List<Integer> cells) {
		StringBuilder out = new StringBuilder();
		for (int cell : cells) {
			if (!out.isEmpty()) out.append(',');
			out.append(cell);
		}
		order.set(out.toString());
	}

	// ---------------------------------------------------------------- saved designs

	public Map<String, String> savedDrawings() {
		Map<String, String> out = new LinkedHashMap<>();
		for (String entry : saved.get().split(";")) {
			int eq = entry.indexOf('=');
			if (eq > 0) out.put(entry.substring(0, eq), entry.substring(eq + 1));
		}
		return out;
	}

	public void saveDrawing(String name, boolean[][] grid) {
		Map<String, String> all = savedDrawings();
		all.put(name, encode(grid));
		writeSaved(all);
	}

	public void deleteDrawing(String name) {
		Map<String, String> all = savedDrawings();
		all.remove(name);
		writeSaved(all);
	}

	private void writeSaved(Map<String, String> all) {
		StringBuilder out = new StringBuilder();
		all.forEach((name, grid) -> {
			if (!out.isEmpty()) out.append(';');
			out.append(name).append('=').append(grid);
		});
		saved.set(out.toString());
	}

	// ---------------------------------------------------------------- building

	@Override
	protected Pixel[][] picture() {
		boolean[][] grid = canvas();
		int minX = SIZE, maxX = -1, minY = SIZE, maxY = -1;
		for (int y = 0; y < SIZE; y++) {
			for (int x = 0; x < SIZE; x++) {
				if (!grid[y][x]) continue;
				minX = Math.min(minX, x);
				maxX = Math.max(maxX, x);
				minY = Math.min(minY, y);
				maxY = Math.max(maxY, y);
			}
		}
		if (maxX < 0) {
			ChatUtil.info("Drawing: the canvas is empty, draw something in Open Editor first");
			return null;
		}
		String id = block.get().trim().toLowerCase(Locale.ROOT).replaceFirst("^minecraft:", "");
		Predicate<ItemStack> item = id.isEmpty()
			? stack -> stack.getItem() instanceof BlockItem
			: stack -> stack.getItem() instanceof BlockItem && BuiltInRegistries.ITEM.getKey(stack.getItem()).getPath().equals(id);
		String name = id.isEmpty() ? "blocks" : id;
		Pixel pixel = new Pixel(name, item, color.get());
		// The cells you put in order, numbered by where they come (only ones still drawn on)
		Map<Integer, Integer> rank = new java.util.HashMap<>();
		for (int cell : order()) if (grid[cell / SIZE][cell % SIZE]) rank.put(cell, rank.size());
		// Only the part with something drawn on it gets built
		Pixel[][] rows = new Pixel[maxY - minY + 1][maxX - minX + 1];
		for (int y = minY; y <= maxY; y++) {
			for (int x = minX; x <= maxX; x++) {
				if (!grid[y][x]) continue;
				Integer at = rank.get(y * SIZE + x);
				rows[y - minY][x - minX] = at == null ? pixel : new Pixel(name, item, color.get(), at);
			}
		}
		return rows;
	}
}
