package dev.femboyware.module.utility;

import dev.femboyware.event.Render3DEvent;
import dev.femboyware.module.Category;
import dev.femboyware.module.Module;
import dev.femboyware.setting.BoolSetting;
import dev.femboyware.setting.EnumSetting;
import dev.femboyware.setting.NumberSetting;
import dev.femboyware.util.BlockUtil;
import dev.femboyware.util.ChatUtil;
import dev.femboyware.util.InventoryUtil;
import dev.femboyware.util.Mc;
import dev.femboyware.util.MouseTurner;
import dev.femboyware.util.PlaceUtil;
import dev.femboyware.util.RenderUtil;
import dev.femboyware.util.Rotation;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Predicate;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

/**
 * Builds a flat picture of blocks in front of you, standing up as a wall or lying on the floor.
 * Subclasses hand over the picture as rows of pixels (row 0 at the top); this works out where each
 * one goes when the module turns on, places what's in reach, and turns off when it's all done.
 */
public abstract class BlueprintModule extends Module {
	public enum Orientation {
		/** Standing up in front of you, facing you. */
		WALL,
		/** Lying on the ground ahead, the top of the picture furthest away. */
		FLOOR
	}

	public enum Mode {
		/** You walk along it; it places whatever is in reach. */
		NORMAL,
		/** Flies you along the picture and places everything in reach with packets as you pass. */
		PACKET,
		/**
		 * Stays put and builds what's in reach like a fast hand: the camera flicks onto each block and
		 * it right-clicks once the crosshair is really on it. Flat builds jump first to see more.
		 */
		LEGIT
	}

	/** One pixel of the picture: which block it wants and the outline colour shown for it. */
	protected record Pixel(String name, Predicate<ItemStack> item, int color) {
	}

	private record Spot(BlockPos pos, Pixel pixel) {
	}

	protected EnumSetting<Mode> mode;
	protected BoolSetting autoFly;
	protected NumberSetting flySpeed;
	protected NumberSetting flyGap;
	protected NumberSetting aimSpeed;
	protected NumberSetting legitSize;
	protected BoolSetting legitJump;
	protected EnumSetting<Orientation> orientation;
	protected NumberSetting distance;
	protected NumberSetting lift;
	protected NumberSetting perTick;
	protected NumberSetting delay;
	protected BoolSetting rotate;
	protected BoolSetting airPlace;
	protected NumberSetting swapSlot;

	private final List<Spot> plan = new ArrayList<>();
	private final Set<String> missing = new LinkedHashSet<>();
	private final MouseTurner mouse = new MouseTurner();
	private int wait;
	private int idleTicks;
	private Direction facing = Direction.NORTH;
	/** Legit: the block the camera is turning onto and the face point it aims at. */
	private Spot aimSpot;
	private Vec3 aimPoint;
	private long lastFrame;
	private boolean jumped;
	/** Normal with Auto Fly: started flying because nothing was in reach, and keeps on until done. */
	private boolean flying;
	/** Packet: the block being flown to, how long it's hovered by it, and blocks skipped for now (until which tick). */
	private Spot flyTarget;
	private int hoverTicks;
	private int tick;
	private final java.util.Map<BlockPos, Integer> stuck = new java.util.HashMap<>();
	/** Set by {@link #buildAt}: build centred here instead of in front of you, facing this way. */
	private BlockPos anchor;
	private Direction anchorFacing;

	protected BlueprintModule(String name, String description) {
		super(name, description, Category.BUILD);
	}

	/**
	 * Adds the build settings; call at the end of the subclass constructor so they list after its own.
	 * {@code defaultLegitSize} 0 means Legit builds it full size.
	 */
	protected void addBuildSettings(Orientation defaultOrientation, int defaultLegitSize) {
		mode = add(new EnumSetting<>("Mode", "Normal: you walk along it. Packet: flies you past it, placing with packets. Legit: flicks the camera onto each block in reach and clicks, like a macro", Mode.NORMAL));
		autoFly = add(new BoolSetting("Auto Fly", "Once nothing's left in reach, fly to the missing blocks until it's finished", true)).visibleWhen(() -> mode.is(Mode.NORMAL));
		flySpeed = add(new NumberSetting("Fly Speed", "Blocks per tick to fly along the picture", 0.6, 0.1, 2, 0.05)).visibleWhen(() -> mode.is(Mode.PACKET) || mode.is(Mode.NORMAL) && autoFly.get());
		flyGap = add(new NumberSetting("Fly Gap", "How far from the picture you fly", 3, 1, 5, 0.5)).visibleWhen(() -> mode.is(Mode.PACKET) || mode.is(Mode.NORMAL) && autoFly.get());
		aimSpeed = add(new NumberSetting("Aim Speed", "How quickly the camera turns onto each block", 14, 2, 30, 0.5)).visibleWhen(() -> mode.is(Mode.LEGIT));
		legitSize = add(new NumberSetting("Legit Size", "Shrink the picture to at most this many blocks across or up, so it fits in reach (0 = full size)", defaultLegitSize, 0, 16, 1)).visibleWhen(() -> mode.is(Mode.LEGIT));
		legitJump = add(new BoolSetting("Legit Jump", "Flat builds: jump up first so more of it is in reach and in view", true)).visibleWhen(() -> mode.is(Mode.LEGIT));
		orientation = add(new EnumSetting<>("Orientation", "Stand it up as a wall facing you, or lay it flat on the ground ahead", defaultOrientation));
		distance = add(new NumberSetting("Distance", "Blocks in front of you it starts", 2, 0, 16, 1));
		lift = add(new NumberSetting("Lift", "Blocks above your feet the bottom of a wall starts", 0, 0, 32, 1)).visibleWhen(() -> orientation.is(Orientation.WALL));
		perTick = add(new NumberSetting("Per Tick", "Blocks placed each tick", 2, 1, 8, 1)).visibleWhen(() -> !mode.is(Mode.LEGIT));
		delay = add(new NumberSetting("Delay", "Ticks to wait between placing", 0, 0, 10, 1));
		rotate = add(new BoolSetting("Rotate", "Look at each block as you place it", true)).visibleWhen(() -> mode.is(Mode.NORMAL));
		airPlace = add(new BoolSetting("Air Place", "Place blocks with nothing next to them (bits of the picture that float)", true)).visibleWhen(() -> mode.is(Mode.NORMAL));
		swapSlot = add(new NumberSetting("Swap Slot", "Hotbar slot blocks from your inventory get moved into when they aren't on your hotbar", 9, 1, 9, 1)).visibleWhen(() -> !mode.is(Mode.LEGIT));
	}

	/**
	 * The picture, as rows of equal length with row 0 at the top; a null pixel is left empty.
	 * Return null (after saying why in chat) to stay off.
	 */
	protected abstract Pixel[][] picture();

	/**
	 * Builds the picture centred on {@code pos} (a wall stands on it facing {@code facing}'s
	 * opposite, a floor lies round it), e.g. where someone you killed died. Does nothing while it's
	 * still building the last one.
	 */
	public boolean buildAt(BlockPos pos, Direction facing) {
		if (isEnabled()) return false;
		anchor = pos;
		anchorFacing = facing;
		setEnabled(true);
		anchor = null;
		return true;
	}

	public EnumSetting<Mode> mode() {
		return mode;
	}

	public EnumSetting<Orientation> orientation() {
		return orientation;
	}

	@Override
	public String getInfo() {
		return Integer.toString(plan.size());
	}

	@Override
	protected void onEnable() {
		if (nullCheck()) {
			setEnabled(false);
			return;
		}
		plan.clear();
		missing.clear();
		wait = 0;
		idleTicks = 0;
		aimSpot = null;
		aimPoint = null;
		jumped = false;
		flying = false;
		flyTarget = null;
		hoverTicks = 0;
		stuck.clear();
		mouse.reset();
		Pixel[][] rows = picture();
		if (rows == null || rows.length == 0) {
			setEnabled(false);
			return;
		}
		if (mode.is(Mode.LEGIT) && legitSize.getInt() > 0) rows = shrink(rows, legitSize.getInt());
		int h = rows.length, w = rows[0].length;
		Direction f = anchor != null ? anchorFacing : mc.player.getDirection();
		facing = f;
		Direction right = f.getClockWise();
		BlockPos feet = mc.player.blockPosition();
		BlockPos origin = anchor == null
			? feet.relative(f, distance.getInt()).relative(right, -(w - 1) / 2)
			: orientation.is(Orientation.WALL)
				? anchor.relative(right, -(w - 1) / 2)
				: anchor.relative(right, -(w - 1) / 2).relative(f, -(h - 1) / 2);
		for (int row = 0; row < h; row++) {
			for (int col = 0; col < w; col++) {
				Pixel pixel = rows[row][col];
				if (pixel == null) continue;
				BlockPos pos = orientation.is(Orientation.WALL)
					? origin.relative(right, col).above(lift.getInt() + h - 1 - row)
					: origin.relative(right, col).relative(f, h - 1 - row);
				plan.add(new Spot(pos, pixel));
			}
		}
		if (mode.is(Mode.PACKET)) {
			// Flying: sweep each layer end to end, back and forth like a snake, so it never doubles back
			Comparator<Spot> layers = orientation.is(Orientation.WALL)
				? Comparator.comparingInt(spot -> spot.pos().getY())
				: Comparator.comparingInt(spot -> along(spot.pos(), f, feet));
			plan.sort(layers.thenComparingInt(spot -> {
				int layer = orientation.is(Orientation.WALL) ? spot.pos().getY() : along(spot.pos(), f, feet);
				int x = along(spot.pos(), right, feet);
				return Math.floorMod(layer, 2) == 0 ? x : -x;
			}));
		} else {
			// Walls bottom up so every block has something under it; floors nearest first. Same block
			// grouped together so blocks pulled in from the inventory aren't swapped back and forth
			Comparator<Spot> order = orientation.is(Orientation.WALL)
				? Comparator.comparingInt(spot -> spot.pos().getY())
				: Comparator.comparingDouble(spot -> spot.pos().distSqr(feet));
			plan.sort(order.thenComparing(spot -> spot.pixel().name()));
		}
		if (plan.isEmpty()) {
			ChatUtil.info(getName() + ": nothing to build");
			setEnabled(false);
		}
	}

	@Override
	protected void onDisable() {
		if ((mode.is(Mode.PACKET) || flying) && mc.player != null) mc.player.setDeltaMovement(0, 0, 0);
		flying = false;
		plan.clear();
		aimSpot = null;
	}

	/** How far {@code pos} is from {@code feet} towards {@code dir}. */
	private static int along(BlockPos pos, Direction dir, BlockPos feet) {
		return (pos.get(dir.getAxis()) - feet.get(dir.getAxis())) * dir.getAxisDirection().getStep();
	}

	private boolean have(Pixel pixel) {
		return InventoryUtil.findInventory(pixel.item()) >= 0 || pixel.item().test(mc.player.getOffhandItem());
	}

	/** Every n-th pixel, so the picture fits in {@code max} blocks each way (nearest pixel, no blending). */
	private static Pixel[][] shrink(Pixel[][] rows, int max) {
		int h = rows.length, w = rows[0].length;
		double step = Math.max(h, w) / (double) max;
		if (step <= 1) return rows;
		int nh = Math.max(1, (int) Math.round(h / step)), nw = Math.max(1, (int) Math.round(w / step));
		Pixel[][] out = new Pixel[nh][nw];
		for (int y = 0; y < nh; y++) {
			for (int x = 0; x < nw; x++) out[y][x] = rows[Math.min(h - 1, (int) ((y + 0.5) * step))][Math.min(w - 1, (int) ((x + 0.5) * step))];
		}
		return out;
	}

	@Override
	public void onTick() {
		plan.removeIf(spot -> !mc.level.getBlockState(spot.pos()).canBeReplaced());
		if (plan.isEmpty()) {
			ChatUtil.info(getName() + ": done");
			setEnabled(false);
			return;
		}
		if (mode.is(Mode.LEGIT)) {
			legitTick();
			return;
		}
		if (mode.is(Mode.PACKET) || flying) fly();
		if (wait > 0) {
			wait--;
			return;
		}

		boolean packet = mode.is(Mode.PACKET);
		int placed = 0;
		boolean anyPossible = false;
		Vec3 eyes = mc.player.getEyePosition();
		for (Spot spot : plan) {
			Pixel pixel = spot.pixel();
			boolean inHand = InventoryUtil.findHotbar(pixel.item()) >= 0 || pixel.item().test(mc.player.getOffhandItem());
			int stored = inHand ? -1 : InventoryUtil.findMain(pixel.item());
			if (!inHand && stored < 0) {
				if (missing.add(pixel.name())) ChatUtil.info(getName() + ": you have no " + pixel.name() + ", skipping those blocks");
				continue;
			}
			anyPossible = true;
			if (eyes.distanceToSqr(Vec3.atCenterOf(spot.pos())) > PlaceUtil.RANGE * PlaceUtil.RANGE) continue;
			if (!PlaceUtil.canPlace(spot.pos(), true)) continue;
			BlockHitResult hit = BlockUtil.getPlacement(spot.pos(), dev.femboyware.util.Grim.on());
			if (hit == null && (packet || airPlace.get())) hit = new BlockHitResult(Vec3.atCenterOf(spot.pos()), Direction.UP, spot.pos(), false);
			if (hit == null) continue;
			if (!inHand) {
				// Bring it onto the hotbar now and place it next tick, once the server has the swap
				if (mc.player.containerMenu != mc.player.inventoryMenu) continue;
				InventoryUtil.swapWithHotbar(stored, swapSlot.getInt() - 1);
				idleTicks = 0;
				return;
			}
			if (PlaceUtil.interact(hit, pixel.item(), InventoryUtil.SwitchMode.SILENT, !packet && rotate.get())) {
				idleTicks = 0;
				if (++placed >= perTick.getInt()) break;
			}
		}
		if (placed > 0) {
			wait = delay.getInt();
			return;
		}
		if (!anyPossible) {
			ChatUtil.info(getName() + ": out of blocks, " + plan.size() + " left to place");
			setEnabled(false);
			return;
		}
		// Nothing in reach: fly over to what's left, or say so once so it's clear you have to walk along it
		if (!packet && !flying && autoFly.get() && ++idleTicks >= 5) {
			flying = true;
			return;
		}
		if (!packet && !flying && ++idleTicks == 60) ChatUtil.info(getName() + ": " + plan.size() + " blocks left out of reach, walk closer");
	}

	// ---------------------------------------------------------------- packet

	/** Where to hover to place {@code spot}: beside a wall, or above a floor. */
	private Vec3 flyGoal(Spot spot) {
		Vec3 at = Vec3.atBottomCenterOf(spot.pos());
		return orientation.is(Orientation.WALL)
			? at.add(facing.getStepX() * -flyGap.get(), 0, facing.getStepZ() * -flyGap.get())
			: at.add(0, flyGap.get(), 0);
	}

	/**
	 * Flies to the nearest block that's still missing, so it sweeps along the picture and comes back
	 * for any gap it left. One that won't go in after hovering by it a second gets skipped for a few
	 * seconds and tried again later.
	 */
	private void fly() {
		tick++;
		stuck.values().removeIf(until -> until <= tick);
		Spot next = null;
		for (int pass = 0; pass < 2 && next == null; pass++) {
			double best = Double.MAX_VALUE;
			for (Spot spot : plan) {
				if (!have(spot.pixel()) || pass == 0 && stuck.containsKey(spot.pos())) continue;
				double d = mc.player.position().distanceToSqr(flyGoal(spot));
				if (d < best) {
					best = d;
					next = spot;
				}
			}
		}
		if (next == null) return;
		if (next != flyTarget) {
			flyTarget = next;
			hoverTicks = 0;
		}
		Vec3 goal = flyGoal(next);
		if (mc.player.position().distanceToSqr(goal) < 1.5 && ++hoverTicks > 20) {
			stuck.put(next.pos(), tick + 100);
			flyTarget = null;
		}
		Vec3 diff = goal.subtract(mc.player.position());
		double length = diff.length();
		Vec3 move = length < 0.05 ? Vec3.ZERO : diff.scale(Math.min(1, flySpeed.get() / length));
		mc.player.setDeltaMovement(move);
		mc.player.fallDistance = 0;
	}

	// ---------------------------------------------------------------- legit

	/** Picks the next block to aim at and clicks once the crosshair is really on a face that places it. */
	private void legitTick() {
		if (Mc.screen() != null) return;
		if (orientation.is(Orientation.FLOOR) && legitJump.get() && !jumped && mc.player.onGround()) {
			mc.player.jumpFromGround();
			jumped = true;
		}
		if (wait > 0) {
			wait--;
			return;
		}

		// Click if the crosshair is on the block we've been turning onto
		if (aimSpot != null && plan.contains(aimSpot) && mc.hitResult instanceof BlockHitResult hit && hit.getType() == HitResult.Type.BLOCK
			&& hit.getBlockPos().relative(hit.getDirection()).equals(aimSpot.pos()) && PlaceUtil.canPlace(aimSpot.pos(), true)) {
			int slot = InventoryUtil.findHotbar(aimSpot.pixel().item());
			boolean offhand = aimSpot.pixel().item().test(mc.player.getOffhandItem());
			if (slot >= 0 || offhand) {
				InteractionHand hand = offhand ? InteractionHand.OFF_HAND : InteractionHand.MAIN_HAND;
				if (!offhand && mc.player.getInventory().getSelectedSlot() != slot) {
					// A real switch, then the click next tick, as a hand would
					InventoryUtil.select(slot);
					return;
				}
				mc.gameMode.useItemOn(mc.player, hand, hit);
				mc.player.swing(hand);
				aimSpot = null;
				wait = Math.max(1, delay.getInt());
				return;
			}
		}

		// Choose the block in reach that's quickest to turn onto and has something to click against
		Vec3 eyes = mc.player.getEyePosition();
		double reach = Math.min(PlaceUtil.RANGE, mc.player.blockInteractionRange());
		Spot best = null;
		Vec3 bestPoint = null;
		double bestScore = Double.MAX_VALUE;
		boolean anyPossible = false;
		for (Spot spot : plan) {
			Pixel pixel = spot.pixel();
			if (InventoryUtil.findHotbar(pixel.item()) < 0 && !pixel.item().test(mc.player.getOffhandItem())) {
				if (missing.add(pixel.name())) ChatUtil.info(getName() + ": no " + pixel.name() + " on your hotbar, skipping those blocks");
				continue;
			}
			anyPossible = true;
			if (!PlaceUtil.canPlace(spot.pos(), true)) continue;
			BlockHitResult face = BlockUtil.getPlacement(spot.pos(), true);
			if (face == null || eyes.distanceTo(face.getLocation()) > reach) continue;
			// The turn it takes counts as much as the distance, so it sweeps along instead of jumping about
			Rotation to = Rotation.between(eyes, face.getLocation());
			double turn = Math.abs(Mth.wrapDegrees(to.yaw() - mc.player.getYRot())) + Math.abs(to.pitch() - mc.player.getXRot());
			double score = turn + eyes.distanceTo(face.getLocation()) * 4;
			if (score < bestScore) {
				bestScore = score;
				best = spot;
				bestPoint = face.getLocation();
			}
		}
		if (!anyPossible) {
			ChatUtil.info(getName() + ": out of blocks, " + plan.size() + " left to place");
			setEnabled(false);
			return;
		}
		if (best != aimSpot) mouse.reset();
		aimSpot = best;
		aimPoint = bestPoint;
		if (best != null) idleTicks = 0;
		else if (++idleTicks == 60) ChatUtil.info(getName() + ": " + plan.size() + " blocks left out of reach, walk closer");
	}

	/** Legit: turns the camera towards the block it's going for every frame, like a quick mouse flick. */
	@Override
	public void onFrame() {
		long now = System.nanoTime();
		float seconds = lastFrame == 0 ? 0 : Math.min(0.25f, (now - lastFrame) / 1e9f);
		lastFrame = now;
		if (!mode.is(Mode.LEGIT) || aimPoint == null || aimSpot == null || mc.player == null || Mc.screen() != null || seconds <= 0) return;
		float tickDelta = mc.getDeltaTracker().getGameTimeDeltaPartialTick(true);
		Rotation wanted = Rotation.between(mc.player.getEyePosition(tickDelta), aimPoint);
		float yawDelta = Mth.wrapDegrees(wanted.yaw() - mc.player.getYRot());
		float pitchDelta = wanted.pitch() - mc.player.getXRot();
		float follow = 1 - (float) Math.exp(-aimSpeed.get() * seconds);
		mouse.turn(yawDelta * follow, pitchDelta * follow);
	}

	@Override
	public void onRender3D(Render3DEvent event) {
		for (Spot spot : plan) {
			int rgb = spot.pixel().color() & 0xFFFFFF;
			RenderUtil.drawBox(event, new AABB(spot.pos()).deflate(0.05), 0x30000000 | rgb, 0xC8000000 | rgb, 1f, false);
		}
	}
}
