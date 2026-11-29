package dev.femboyware.module.render;

import dev.femboyware.event.PacketEvent;
import dev.femboyware.event.Render3DEvent;
import dev.femboyware.module.Category;
import dev.femboyware.module.Module;
import dev.femboyware.setting.BoolSetting;
import dev.femboyware.setting.NumberSetting;
import dev.femboyware.util.RenderUtil;
import dev.femboyware.util.Toasts;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.protocol.game.ClientboundBlockDestructionPacket;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * Shows the blocks other players are mining and how far along they are, from the block break
 * packets the server already sends everyone within 32 blocks. A box grows and goes from green to
 * red as the break progresses, labelled with who's mining it. Self Alert flags anyone mining the
 * blocks around you (your surround, self trap roof or the floor) and warns you once per break.
 */
public class BreakIndicatorsModule extends Module {
	private final BoolSetting names = add(new BoolSetting("Names", "Label each block with who's mining it and the progress", true));
	private final BoolSetting throughWalls = add(new BoolSetting("Through Walls", "Show breaks behind other blocks", true));
	private final BoolSetting selfAlert = add(new BoolSetting("Self Alert", "Flag breaks on the blocks around you and pop a warning", true));
	private final NumberSetting timeout = add(new NumberSetting("Timeout", "Seconds without an update before a break is dropped", 10, 1, 60, 1));

	/** Breaker entity id to their break. Written from the network thread, read while rendering. */
	private final Map<Integer, Break> breaks = new ConcurrentHashMap<>();
	private final Set<Integer> warned = new HashSet<>();

	private record Break(BlockPos pos, int stage, long time) {}

	public BreakIndicatorsModule() {
		super("Break Indicators", "Shows what other players are mining and how far along", Category.ESP);
	}

	@Override
	public String getInfo() {
		return breaks.isEmpty() ? null : String.valueOf(breaks.size());
	}

	@Override
	protected void onDisable() {
		breaks.clear();
		warned.clear();
	}

	@Override
	public void onPacketReceive(PacketEvent event) {
		if (!(event.getPacket() instanceof ClientboundBlockDestructionPacket packet)) return;
		int stage = packet.getProgress();
		// 0-9 is a stage; anything else means they stopped or finished
		if (stage < 0 || stage > 9) {
			breaks.remove(packet.getId());
		} else {
			breaks.put(packet.getId(), new Break(packet.getPos().immutable(), stage, System.currentTimeMillis()));
		}
	}

	@Override
	public void onBlockUpdate(BlockPos pos, BlockState state) {
		if (state.isAir()) breaks.values().removeIf(b -> b.pos().equals(pos));
	}

	@Override
	public void onTick() {
		if (nullCheck()) return;
		long cutoff = System.currentTimeMillis() - (long) (timeout.get() * 1000);
		breaks.values().removeIf(b -> b.time() < cutoff);
		warned.retainAll(breaks.keySet());

		if (!selfAlert.get()) return;
		Set<BlockPos> around = aroundMe();
		for (Map.Entry<Integer, Break> entry : breaks.entrySet()) {
			if (!around.contains(entry.getValue().pos()) || !warned.add(entry.getKey())) continue;
			Toasts.show("Break Indicators", breakerName(entry.getKey()) + " is mining your surround");
		}
	}

	@Override
	public void onRender3D(Render3DEvent event) {
		if (nullCheck() || breaks.isEmpty()) return;
		Set<BlockPos> around = selfAlert.get() ? aroundMe() : Set.of();
		for (Map.Entry<Integer, Break> entry : breaks.entrySet()) {
			Break b = entry.getValue();
			float progress = (b.stage() + 1) / 10f;
			boolean danger = around.contains(b.pos());
			int rgb = danger ? 0xFF2050 : lerpColor(0x55FF55, 0xFF5555, progress);

			// Grows from the middle of the block as the break gets closer to done
			double inset = 0.5 * (1 - progress);
			AABB box = new AABB(b.pos()).deflate(inset);
			RenderUtil.drawBox(event, box, (danger ? 0x70 : 0x45) << 24 | rgb, 0xFF << 24 | rgb, danger ? 2.5f : 1.5f, throughWalls.get());

			if (names.get()) {
				String label = breakerName(entry.getKey()) + " " + Math.round(progress * 100) + "%";
				RenderUtil.drawText(event, label, Vec3.atCenterOf(b.pos()).add(0, 0.8, 0), 0xFF << 24 | rgb, 0.4f);
			}
		}
	}

	/** Blocks whose loss opens you up: the feet and head rings, the floor and the roof. */
	private Set<BlockPos> aroundMe() {
		BlockPos feet = mc.player.blockPosition();
		Set<BlockPos> set = new HashSet<>();
		for (Direction direction : Direction.Plane.HORIZONTAL) {
			set.add(feet.relative(direction));
			set.add(feet.above().relative(direction));
		}
		set.add(feet.below());
		set.add(feet.above(2));
		return set;
	}

	private String breakerName(int id) {
		Entity entity = mc.level.getEntity(id);
		return entity != null ? entity.getName().getString() : "Someone";
	}

	private static int lerpColor(int from, int to, float t) {
		int r = (int) (((from >> 16) & 0xFF) + (((to >> 16) & 0xFF) - ((from >> 16) & 0xFF)) * t);
		int g = (int) (((from >> 8) & 0xFF) + (((to >> 8) & 0xFF) - ((from >> 8) & 0xFF)) * t);
		int b = (int) ((from & 0xFF) + ((to & 0xFF) - (from & 0xFF)) * t);
		return r << 16 | g << 8 | b;
	}
}
