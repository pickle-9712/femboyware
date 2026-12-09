package dev.femboyware.module.themes;

import net.minecraft.client.Minecraft;

import java.util.ArrayList;
import java.util.List;

/**
 * Looks over the columns of blocks round you a slice at a time, a full sweep about once a second,
 * for themes that put things in the world (icicles, lanterns, pumpkins, Christmas tree lights).
 * Spreading it out keeps it from stalling a frame. What the last full sweep found stays in use
 * until the next one finishes.
 */
public final class ColumnScan<T> {
	/** Looks at one column and adds what it finds there. */
	public interface Visitor<T> {
		void visit(int x, int z, List<T> found);
	}

	private final int[] offsets;
	private final int perTick;
	private int index, cx, cz;
	private List<T> done = List.of();
	private List<T> next = new ArrayList<>();

	public ColumnScan(int radius, int ticksPerSweep) {
		List<int[]> list = new ArrayList<>();
		for (int dx = -radius; dx <= radius; dx++) {
			for (int dz = -radius; dz <= radius; dz++) if (dx * dx + dz * dz <= radius * radius) list.add(new int[] {dx, dz});
		}
		offsets = new int[list.size() * 2];
		for (int i = 0; i < list.size(); i++) {
			offsets[i * 2] = list.get(i)[0];
			offsets[i * 2 + 1] = list.get(i)[1];
		}
		perTick = Math.max(1, list.size() / ticksPerSweep + 1);
	}

	/** Looks at the next slice; returns what the last full sweep found. */
	public List<T> tick(Visitor<T> visitor) {
		Minecraft mc = Minecraft.getInstance();
		if (mc.player == null || mc.level == null) return done;
		if (index == 0) {
			cx = mc.player.getBlockX();
			cz = mc.player.getBlockZ();
		}
		int columns = offsets.length / 2;
		for (int k = 0; k < perTick && index < columns; k++, index++) visitor.visit(cx + offsets[index * 2], cz + offsets[index * 2 + 1], next);
		if (index >= columns) {
			done = next;
			next = new ArrayList<>();
			index = 0;
		}
		return done;
	}

	public List<T> found() {
		return done;
	}

	public void clear() {
		done = List.of();
		next = new ArrayList<>();
		index = 0;
	}
}
