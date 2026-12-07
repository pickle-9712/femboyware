package dev.femboyware.gui;

import dev.femboyware.module.utility.BlueprintModule;
import dev.femboyware.module.utility.DrawingModule;
import dev.femboyware.util.ColorUtil;
import org.lwjgl.glfw.GLFW;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Locale;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.CharacterEvent;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;

/**
 * Drawing's editor, a smaller Formation Maker: designs to pick on the left, the canvas in the
 * middle, tools on the right. Layout is rebuilt every frame, and clicks test against the last frame's.
 */
public class DrawingScreen extends Screen {
	private static final int GRID = DrawingModule.SIZE;
	private static final int MIN_CELL = 3, MAX_CELL = 7;
	private static final int LIST_WIDTH = 80, TOOLS_WIDTH = 88, GAP = 6, PADDING = 6;
	private static final int ROW_HEIGHT = 12, BUTTON_HEIGHT = 13, MAX_NAME = 20, MAX_UNDO = 50;

	private record Button(int x, int y, int width, int height, Runnable action) {
		boolean contains(double mouseX, double mouseY) {
			return mouseX >= x && mouseX < x + width && mouseY >= y && mouseY < y + height;
		}
	}

	private record Row(String name, boolean preset) {
	}

	private final DrawingModule module;
	private boolean[][] grid;
	private final Deque<boolean[][]> undo = new ArrayDeque<>();
	private final List<Button> buttons = new ArrayList<>();
	private boolean fill;
	/** Order tool: clicking or dragging over blocks puts them next in the build order. */
	private boolean ordering;
	private List<Integer> order;
	private String name = "";
	private String selected;
	private String status = "";
	private int listScroll;
	private int listX, listY, listHeight;
	private int gridX, gridY, cell;
	/** Which mouse button is drawing (or -1), and the last cell it went over. */
	private int painting = -1;
	private int lastX = -1, lastY = -1;

	public DrawingScreen(DrawingModule module) {
		super(Component.literal("Drawing"));
		this.module = module;
		this.grid = module.canvas();
		this.order = new ArrayList<>(module.order());
	}

	@Override
	public boolean isPauseScreen() {
		return false;
	}

	@Override
	public void removed() {
		module.setCanvas(grid);
		module.setOrder(order);
		super.removed();
	}

	@Override
	public void renderBackground(GuiGraphics context, int mouseX, int mouseY, float deltaTicks) {
		if (Theme.blur()) renderBlurredBackground(context);
		context.fill(0, 0, width, height, Theme.dim());
	}

	@Override
	public void render(GuiGraphics context, int mouseX, int mouseY, float deltaTicks) {
		float scale = UiScale.scale();
		context.pose().pushMatrix();
		context.pose().scale(scale, scale);
		UiScale.begin();
		renderScaled(context, (int) (width / scale), (int) (height / scale), (int) (mouseX / scale), (int) (mouseY / scale));
		UiScale.end();
		context.pose().popMatrix();
	}

	private void renderScaled(GuiGraphics context, int canvasWidth, int canvasHeight, int mouseX, int mouseY) {
		buttons.clear();
		cell = Math.clamp(Math.min((canvasHeight - 60) / GRID, (canvasWidth - LIST_WIDTH - TOOLS_WIDTH - GAP * 2 - PADDING * 2 - 16) / GRID), MIN_CELL, MAX_CELL);
		int gridSize = cell * GRID + 1;
		int total = LIST_WIDTH + TOOLS_WIDTH + GAP * 2 + PADDING * 2 + gridSize;
		int left = (canvasWidth - total) / 2;
		int panelHeight = Math.max(gridSize + PADDING * 2 + 24, 232);
		int top = (canvasHeight - panelHeight) / 2;
		gridX = left + LIST_WIDTH + GAP + PADDING;
		gridY = top + PADDING + 11;

		renderList(context, left, top, panelHeight, mouseX, mouseY);
		renderGrid(context, gridX - PADDING, top, gridSize, panelHeight, mouseX, mouseY);
		renderTools(context, gridX + gridSize + PADDING + GAP, top, panelHeight, mouseX, mouseY);
	}

	private void renderList(GuiGraphics context, int x, int y, int height, int mouseX, int mouseY) {
		Font font = this.font;
		Glass.draw(context, x, y, x + LIST_WIDTH, y + height, Theme.roundness(), Theme.panel(), true);
		context.drawString(font, "Designs", x + 6, y + 5, Theme.text());
		listX = x;
		listY = y + 16;
		listHeight = height - 20;

		List<Row> rows = new ArrayList<>();
		for (String preset : DrawingModule.PRESETS.keySet()) rows.add(new Row(preset, true));
		for (String saved : module.savedDrawings().keySet()) rows.add(new Row(saved, false));
		int visible = listHeight / ROW_HEIGHT;
		listScroll = Math.clamp(listScroll, 0, Math.max(0, rows.size() - visible));
		for (int i = listScroll; i < rows.size() && i < listScroll + visible; i++) {
			Row row = rows.get(i);
			int rowY = listY + (i - listScroll) * ROW_HEIGHT;
			boolean hot = mouseX >= x && mouseX < x + LIST_WIDTH && mouseY >= rowY && mouseY < rowY + ROW_HEIGHT;
			boolean picked = row.name().equals(selected);
			if (picked || hot) Glass.draw(context, x + 3, rowY, x + LIST_WIDTH - 3, rowY + ROW_HEIGHT - 1, 4, ColorUtil.withAlpha(Theme.accent(), picked ? 0x80 : 0x38), false);
			context.drawString(font, font.plainSubstrByWidth(row.name(), LIST_WIDTH - 12), x + 6, rowY + 2, row.preset() ? Theme.muted() : Theme.text());
			buttons.add(new Button(x, rowY, LIST_WIDTH, ROW_HEIGHT, () -> load(row)));
		}
	}

	private void renderGrid(GuiGraphics context, int x, int y, int gridSize, int height, int mouseX, int mouseY) {
		Font font = this.font;
		Glass.draw(context, x, y, x + gridSize + PADDING * 2, y + height, Theme.roundness(), Theme.panel(), true);
		boolean wall = module.orientation().is(BlueprintModule.Orientation.WALL);
		String head = wall ? "^ Up (wall)" : "^ Ahead (flat)";
		context.drawString(font, head, gridX + (gridSize - font.width(head)) / 2, y + 5, Theme.muted());

		for (int line = 0; line <= GRID; line++) {
			// The middle lines stand out, and so does every fourth one, to count by
			int color = (line - GRID / 2) % 4 == 0 ? Theme.divider() : Theme.surface();
			context.fill(gridX + line * cell, gridY, gridX + line * cell + 1, gridY + gridSize, color);
			context.fill(gridX, gridY + line * cell, gridX + gridSize, gridY + line * cell + 1, color);
		}
		int count = 0;
		List<Integer> live = liveOrder();
		for (int row = 0; row < GRID; row++) {
			for (int col = 0; col < GRID; col++) {
				if (!grid[row][col]) continue;
				count++;
				int at = live.indexOf(row * GRID + col);
				// In order: green for the first ones, shading to red for the last; the rest go after
				int color = at < 0 ? ColorUtil.withAlpha(Theme.accent(), ordering && !live.isEmpty() ? 0x60 : 0xFF) : orderColor(at, live.size());
				Glass.rounded(context, gridX + col * cell + 1, gridY + row * cell + 1, gridX + (col + 1) * cell, gridY + (row + 1) * cell, cell / 2, color);
			}
		}
		// The numbers, small, once the cells are big enough to hold them
		if (ordering && cell >= 6) {
			float small = 0.5f;
			for (int i = 0; i < live.size(); i++) {
				int at = live.get(i), col = at % GRID, row = at / GRID;
				String number = Integer.toString(i + 1);
				context.pose().pushMatrix();
				context.pose().translate(gridX + col * cell + 1 + (cell - font.width(number) * small) / 2f, gridY + row * cell + 1 + (cell - 8 * small) / 2f);
				context.pose().scale(small, small);
				context.drawString(font, number, 0, 0, 0xFF000000, false);
				context.pose().popMatrix();
			}
		}
		int[] hovered = cellAt(mouseX, mouseY);
		if (hovered != null) context.fill(gridX + hovered[0] * cell + 1, gridY + hovered[1] * cell + 1, gridX + (hovered[0] + 1) * cell, gridY + (hovered[1] + 1) * cell, Theme.surfaceHover());

		String help;
		if (ordering) {
			int at = hovered == null ? -1 : live.indexOf(hovered[1] * GRID + hovered[0]);
			help = at >= 0 ? "#" + (at + 1) + " of " + live.size() + " in order"
				: "Left: next in order  Right: take out   " + live.size() + "/" + count;
		} else {
			help = "Left: add  Right: erase   " + count + " blocks" + (live.isEmpty() ? "" : ", " + live.size() + " in order");
		}
		context.drawString(font, font.plainSubstrByWidth(help, gridSize), gridX, gridY + gridSize + 4, Theme.muted());
	}

	private void renderTools(GuiGraphics context, int x, int y, int height, int mouseX, int mouseY) {
		Font font = this.font;
		Glass.draw(context, x, y, x + TOOLS_WIDTH, y + height, Theme.roundness(), Theme.panel(), true);
		int left = x + 6, wide = TOOLS_WIDTH - 12, half = (wide - 3) / 2, row = y + 5;

		context.drawString(font, "Name", left + 1, row, Theme.text());
		row += 10;
		Glass.rounded(context, left, row, left + wide, row + BUTTON_HEIGHT, 4, Theme.content());
		String shown = name.isEmpty() ? "Type a name..." : font.plainSubstrByWidth(name + (System.currentTimeMillis() / 500 % 2 == 0 ? "_" : ""), wide - 8);
		context.drawString(font, shown, left + 4, row + 3, name.isEmpty() ? Theme.muted() : Theme.text());
		row += BUTTON_HEIGHT + 3;
		boolean custom = selected != null && module.savedDrawings().containsKey(selected);
		button(context, left, row, half, "Save", name.isEmpty() ? null : this::save, mouseX, mouseY);
		row = button(context, left + half + 3, row, half, "Delete", custom ? this::deleteSelected : null, mouseX, mouseY) + 4;

		button(context, left, row, half, fill ? "> Fill" : "Fill", () -> {
			fill = !fill;
			ordering = false;
		}, mouseX, mouseY);
		row = button(context, left + half + 3, row, half, "Undo", undo.isEmpty() ? null : this::undo, mouseX, mouseY);
		button(context, left, row, half, "Mirror", () -> {
			transform((c, r) -> grid[r][GRID - 1 - c]);
			order.replaceAll(at -> at / GRID * GRID + GRID - 1 - at % GRID);
		}, mouseX, mouseY);
		row = button(context, left + half + 3, row, half, "Clear", () -> {
			remember();
			grid = new boolean[GRID][GRID];
			order.clear();
		}, mouseX, mouseY) + 4;
		button(context, left, row, half, ordering ? "> Order" : "Order", () -> {
			ordering = !ordering;
			fill = false;
		}, mouseX, mouseY);
		row = button(context, left + half + 3, row, half, "Clear Order", order.isEmpty() ? null : order::clear, mouseX, mouseY) + 4;

		boolean wall = module.orientation().is(BlueprintModule.Orientation.WALL);
		row = button(context, left, row, wide, wall ? "Side: Wall" : "Side: Flat", () -> module.orientation().set(wall ? BlueprintModule.Orientation.FLOOR : BlueprintModule.Orientation.WALL), mouseX, mouseY);
		BlueprintModule.Mode now = module.mode().get();
		String modeName = now.name().charAt(0) + now.name().substring(1).toLowerCase(Locale.ROOT);
		row = button(context, left, row, wide, "Mode: " + modeName, () -> {
			BlueprintModule.Mode[] all = BlueprintModule.Mode.values();
			module.mode().set(all[(now.ordinal() + 1) % all.length]);
		}, mouseX, mouseY) + 4;

		if (!status.isEmpty()) {
			for (var line : font.split(Component.literal(status), wide)) {
				context.drawString(font, line, left + 1, row, Theme.accent() | 0xFF000000);
				row += 9;
			}
		}
		int bottom = y + height - BUTTON_HEIGHT - 5;
		button(context, left, bottom - BUTTON_HEIGHT - 3, wide, module.isEnabled() ? "Stop Building" : "Build It", this::build, mouseX, mouseY);
		button(context, left, bottom, wide, "Close", this::onClose, mouseX, mouseY);
	}

	/** A button, greyed out when {@code action} is null. Returns the y for the next one below it. */
	private int button(GuiGraphics context, int x, int y, int width, String label, Runnable action, int mouseX, int mouseY) {
		boolean hot = action != null && mouseX >= x && mouseX < x + width && mouseY >= y && mouseY < y + BUTTON_HEIGHT;
		Glass.draw(context, x, y, x + width, y + BUTTON_HEIGHT, 5, hot ? ColorUtil.withAlpha(Theme.accent(), 0x80) : Theme.list(), false);
		context.drawString(font, font.plainSubstrByWidth(label, width - 4), x + (width - Math.min(width - 4, font.width(label))) / 2, y + 3, action == null ? Theme.muted() : Theme.text());
		if (action != null) buttons.add(new Button(x, y, width, BUTTON_HEIGHT, action));
		return y + BUTTON_HEIGHT + 3;
	}

	// ---------------------------------------------------------------- the build order

	/** The order without cells that have since been erased. */
	private List<Integer> liveOrder() {
		List<Integer> live = new ArrayList<>();
		for (int at : order) if (grid[at / GRID][at % GRID]) live.add(at);
		return live;
	}

	private static int orderColor(int index, int size) {
		float t = size <= 1 ? 0 : index / (float) (size - 1);
		int red = (int) (0x40 + 0xBF * t), green = (int) (0xFF - 0xBF * t);
		return 0xFF000000 | red << 16 | green << 8 | 0x50;
	}

	/** Order tool: left puts every block it passes over next in line, right takes them out. */
	private void orderAt(int col, int row) {
		int at = row * GRID + col;
		if (painting == GLFW.GLFW_MOUSE_BUTTON_RIGHT) {
			order.remove((Integer) at);
		} else if (grid[row][col] && !liveOrder().contains(at)) {
			order.remove((Integer) at);
			order.add(at);
		}
	}

	// ---------------------------------------------------------------- the canvas

	private int[] cellAt(double mouseX, double mouseY) {
		if (cell <= 0 || mouseX < gridX || mouseY < gridY) return null;
		int col = (int) ((mouseX - gridX) / cell), row = (int) ((mouseY - gridY) / cell);
		return col < GRID && row < GRID ? new int[] {col, row} : null;
	}

	/** Paints every cell from the last one to this one, so a fast drag doesn't leave gaps. */
	private void paintTo(int col, int row) {
		int fromX = lastX >= 0 ? lastX : col, fromY = lastY >= 0 ? lastY : row;
		int steps = Math.max(Math.abs(col - fromX), Math.abs(row - fromY));
		for (int i = 0; i <= steps; i++) {
			double t = steps == 0 ? 0 : i / (double) steps;
			int y = (int) Math.round(fromY + (row - fromY) * t), x = (int) Math.round(fromX + (col - fromX) * t);
			if (ordering) orderAt(x, y);
			else grid[y][x] = painting == GLFW.GLFW_MOUSE_BUTTON_LEFT;
		}
		lastX = col;
		lastY = row;
	}

	/** Bucket fill: every cell joined to this one that's the same (filled or empty) flips. */
	private void floodFill(int col, int row, boolean with) {
		boolean from = grid[row][col];
		if (from == with) return;
		Deque<int[]> todo = new ArrayDeque<>();
		todo.push(new int[] {col, row});
		while (!todo.isEmpty()) {
			int[] at = todo.pop();
			int c = at[0], r = at[1];
			if (c < 0 || r < 0 || c >= GRID || r >= GRID || grid[r][c] != from) continue;
			grid[r][c] = with;
			todo.push(new int[] {c + 1, r});
			todo.push(new int[] {c - 1, r});
			todo.push(new int[] {c, r + 1});
			todo.push(new int[] {c, r - 1});
		}
	}

	private interface Source {
		boolean at(int col, int row);
	}

	private void transform(Source source) {
		remember();
		boolean[][] changed = new boolean[GRID][GRID];
		for (int r = 0; r < GRID; r++) for (int c = 0; c < GRID; c++) changed[r][c] = source.at(c, r);
		grid = changed;
	}

	private void remember() {
		boolean[][] copy = new boolean[GRID][];
		for (int r = 0; r < GRID; r++) copy[r] = grid[r].clone();
		undo.push(copy);
		while (undo.size() > MAX_UNDO) undo.removeLast();
	}

	private void undo() {
		if (!undo.isEmpty()) grid = undo.pop();
	}

	// ---------------------------------------------------------------- actions

	private void load(Row row) {
		remember();
		order.clear();
		selected = row.name();
		if (row.preset()) {
			grid = DrawingModule.centred(DrawingModule.PRESETS.get(row.name()));
			name = "";
			status = "Loaded " + row.name() + ". Name it to save your own version.";
		} else {
			grid = DrawingModule.centred(module.savedDrawings().get(row.name()).split("/"));
			name = row.name();
			status = "";
		}
	}

	private void save() {
		if (DrawingModule.PRESETS.keySet().stream().anyMatch(preset -> preset.equalsIgnoreCase(name))) {
			status = "\"" + name + "\" is a preset. Pick another name.";
			return;
		}
		module.saveDrawing(name, grid);
		selected = name;
		status = "Saved " + name;
	}

	private void deleteSelected() {
		module.deleteDrawing(selected);
		status = "Deleted " + selected;
		selected = null;
	}

	private void build() {
		module.setCanvas(grid);
		module.setOrder(order);
		if (module.isEnabled()) {
			module.setEnabled(false);
			return;
		}
		onClose();
		module.setEnabled(true);
	}

	// ---------------------------------------------------------------- input

	@Override
	public boolean mouseClicked(MouseButtonEvent click, boolean doubled) {
		double mouseX = click.x() / UiScale.scale(), mouseY = click.y() / UiScale.scale();
		int button = click.button();
		if (button == GLFW.GLFW_MOUSE_BUTTON_LEFT) {
			for (Button candidate : List.copyOf(buttons)) {
				if (candidate.contains(mouseX, mouseY)) {
					candidate.action().run();
					return true;
				}
			}
		}
		int[] spot = cellAt(mouseX, mouseY);
		if (spot == null) return super.mouseClicked(click, doubled);
		if (button == GLFW.GLFW_MOUSE_BUTTON_LEFT || button == GLFW.GLFW_MOUSE_BUTTON_RIGHT) {
			if (!ordering) remember();
			if (fill && !ordering) {
				floodFill(spot[0], spot[1], button == GLFW.GLFW_MOUSE_BUTTON_LEFT);
				return true;
			}
			painting = button;
			lastX = lastY = -1;
			paintTo(spot[0], spot[1]);
			return true;
		}
		return super.mouseClicked(click, doubled);
	}

	@Override
	public boolean mouseDragged(MouseButtonEvent click, double offsetX, double offsetY) {
		if (painting < 0) return super.mouseDragged(click, offsetX, offsetY);
		int[] spot = cellAt(click.x() / UiScale.scale(), click.y() / UiScale.scale());
		if (spot != null) paintTo(spot[0], spot[1]);
		return true;
	}

	@Override
	public boolean mouseReleased(MouseButtonEvent click) {
		painting = -1;
		lastX = lastY = -1;
		return super.mouseReleased(click);
	}

	@Override
	public boolean mouseScrolled(double rawX, double rawY, double horizontalAmount, double verticalAmount) {
		double mouseX = rawX / UiScale.scale(), mouseY = rawY / UiScale.scale();
		if (mouseX >= listX && mouseX < listX + LIST_WIDTH && mouseY >= listY && mouseY < listY + listHeight) {
			listScroll -= (int) Math.signum(verticalAmount);
			return true;
		}
		return super.mouseScrolled(rawX, rawY, horizontalAmount, verticalAmount);
	}

	@Override
	public boolean keyPressed(KeyEvent input) {
		int key = input.key();
		if (key == GLFW.GLFW_KEY_BACKSPACE) {
			if (!name.isEmpty()) name = name.substring(0, name.length() - 1);
			return true;
		}
		if (key == GLFW.GLFW_KEY_Z && input.hasControlDown()) {
			undo();
			return true;
		}
		if ((key == GLFW.GLFW_KEY_ENTER || key == GLFW.GLFW_KEY_KP_ENTER) && !name.isEmpty()) {
			save();
			return true;
		}
		return super.keyPressed(input);
	}

	@Override
	public boolean charTyped(CharacterEvent input) {
		// Names are stored as name=design;name=design, so keep them plain
		if (input.isAllowedChatCharacter() && input.codepointAsString().matches("[A-Za-z0-9 _-]") && name.length() < MAX_NAME) {
			name += input.codepointAsString();
			return true;
		}
		return super.charTyped(input);
	}
}
