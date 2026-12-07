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
	/** {@code order}: where it comes in a build order you picked (-1: wherever it fits best). */
	protected record Pixel(String name, Predicate<ItemStack> item, int color, int order) {
		protected Pixel(String name, Predicate<ItemStack> item, int color) {
			this(name, item, color, -1);
		}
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
	/** Ticks left holding the jump key down for a macro jump. */
	private int jumpKey;
	/** Legit: ticks spent turning onto the same block without placing it. */
	private int aimTicks;
	/** Legit flat build: the middle it's laid round, jumps made for the block under you, and whether skipped blocks got their second go. */
	private Vec3 floorCentre = Vec3.ZERO;
	private int centreJumps;
	private boolean retried, placedSinceRetry;
	/** Legit flat build: the blocks in the order they go in (outer ring first, round in a circle), and ones given up on. */
	private final List<Spot> floorOrder = new ArrayList<>();
	/** Some blocks have an order you picked: build those first, in that order. */
	private boolean customOrder;
	private final Set<BlockPos> skipped = new java.util.HashSet<>();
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
		legitSize = add(new NumberSetting("Legit Size", "Shrink the picture to at most this many blocks across or up (0 = full size). Flat builds also shrink to fit your reach", defaultLegitSize, 0, 16, 1)).visibleWhen(() -> mode.is(Mode.LEGIT));
		legitJump = add(new BoolSetting("Legit Jump", "Flat builds: centred on you; jump at the end to put the block under you in", true)).visibleWhen(() -> mode.is(Mode.LEGIT));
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
		centreJumps = 0;
		retried = false;
		aimTicks = 0;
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
		boolean legitFloor = legitFloor();
		if (mode.is(Mode.LEGIT) && legitSize.getInt() > 0) rows = shrink(rows, legitSize.getInt());
		if (legitFloor && anchor == null) rows = fitReach(rows);
		int h = rows.length, w = rows[0].length;
		Direction f = anchor != null ? anchorFacing : mc.player.getDirection();
		facing = f;
		Direction right = f.getClockWise();
		BlockPos feet = mc.player.blockPosition();
		// A legit flat build lies centred on the block you're standing on
		BlockPos centre = anchor != null ? anchor : legitFloor ? feet : null;
		BlockPos origin = centre == null
			? feet.relative(f, distance.getInt()).relative(right, -(w - 1) / 2)
			: orientation.is(Orientation.WALL)
				? centre.relative(right, -(w - 1) / 2)
				: centre.relative(right, -(w - 1) / 2).relative(f, -(h - 1) / 2);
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
		customOrder = plan.stream().anyMatch(spot -> spot.pixel().order() >= 0);
		// Your order first (the sort keeps the rest where they were, after them)
		if (customOrder) plan.sort(Comparator.comparingInt(spot -> spot.pixel().order() < 0 ? Integer.MAX_VALUE : spot.pixel().order()));
		floorOrder.clear();
		skipped.clear();
		if (legitFloor) {
			floorCentre = Vec3.atBottomCenterOf(centre);
			if (customOrder) {
				for (Spot spot : plan) if (spot.pixel().order() >= 0) floorOrder.add(spot);
				floorOrder.addAll(ringOrder(plan.stream().filter(spot -> spot.pixel().order() < 0).toList(), floorCentre, mc.player.getYRot()));
			} else {
				floorOrder.addAll(ringOrder(plan, floorCentre, mc.player.getYRot()));
			}
		}
		if (plan.isEmpty()) {
			ChatUtil.info(getName() + ": nothing to build");
			setEnabled(false);
		}
	}

	/**
	 * Legit flat build order: the outer ring first and inwards, so a block already down never stands
	 * between your eyes and the ground the next one goes on; each ring taken round in a circle,
	 * starting where you're looking and carrying on from where the last ring ended, so the camera
	 * sweeps round in one smooth spiral. The block you stand on comes last.
	 */
	private static List<Spot> ringOrder(List<Spot> spots, Vec3 centre, float startYaw) {
		java.util.TreeMap<Integer, List<Spot>> rings = new java.util.TreeMap<>(Comparator.reverseOrder());
		for (Spot spot : spots) {
			double dx = spot.pos().getX() + 0.5 - centre.x, dz = spot.pos().getZ() + 0.5 - centre.z;
			rings.computeIfAbsent((int) Math.round(Math.sqrt(dx * dx + dz * dz)), k -> new ArrayList<>()).add(spot);
		}
		List<Spot> out = new ArrayList<>();
		float from = startYaw;
		for (List<Spot> ring : rings.values()) {
			float start = from;
			ring.sort(Comparator.comparingDouble(spot -> {
				double turn = Mth.wrapDegrees(yawTo(centre, spot.pos()) - start);
				return turn < 0 ? turn + 360 : turn;
			}));
			out.addAll(ring);
			from = yawTo(centre, ring.get(ring.size() - 1).pos());
		}
		return out;
	}

	/** The yaw that looks from {@code centre} towards the middle of {@code pos}. */
	private static float yawTo(Vec3 centre, BlockPos pos) {
		double dx = pos.getX() + 0.5 - centre.x, dz = pos.getZ() + 0.5 - centre.z;
		return (float) Math.toDegrees(Math.atan2(-dx, dz));
	}

	@Override
	protected void onDisable() {
		if (jumpKey > 0) mc.options.keyJump.setDown(false);
		jumpKey = 0;
		if ((mode.is(Mode.PACKET) || flying) && mc.player != null) mc.player.setDeltaMovement(0, 0, 0);
		flying = false;
		plan.clear();
		aimSpot = null;
	}

	private boolean legitFloor() {
		return mode.is(Mode.LEGIT) && orientation.is(Orientation.FLOOR);
	}

	/** Reach for legit building: the game's own block reach, capped by PlaceUtil's. */
	private double legitReach() {
		return Math.min(PlaceUtil.RANGE, mc.player.blockInteractionRange());
	}

	/**
	 * Legit flat build: shrinks the picture until every block in it is within reach of you standing
	 * in the middle (outer blocks go down before you leave the ground, so that's the reach that counts).
	 */
	private Pixel[][] fitReach(Pixel[][] full) {
		double reach = legitReach(), eye = mc.player.getEyeHeight();
		double radius = Math.sqrt(Math.max(0, reach * reach - eye * eye)) - 0.3;
		Pixel[][] rows = full;
		int size = Math.max(full.length, full[0].length);
		while (size > 1 && farthest(rows) > radius) rows = shrink(full, --size);
		if (rows != full) ChatUtil.info(getName() + ": shrunk to " + rows[0].length + "x" + rows.length + " so it's all in reach");
		return rows;
	}

	/** Furthest filled pixel from the middle, in blocks, as the picture is laid out round you. */
	private static double farthest(Pixel[][] rows) {
		int h = rows.length, w = rows[0].length;
		double best = 0;
		for (int r = 0; r < h; r++) {
			for (int c = 0; c < w; c++) {
				if (rows[r][c] == null) continue;
				int dx = c - (w - 1) / 2, dz = (h - 1 - r) - (h - 1) / 2;
				best = Math.max(best, Math.sqrt(dx * dx + dz * dz));
			}
		}
		return best;
	}

	/** Whether the line from your eyes to {@code face} really reaches that face, with nothing in the way. */
	private boolean visible(Vec3 eyes, BlockHitResult face) {
		Direction d = face.getDirection();
		Vec3 into = face.getLocation().subtract(d.getStepX() * 0.05, d.getStepY() * 0.05, d.getStepZ() * 0.05);
		BlockHitResult ray = mc.level.clip(new net.minecraft.world.level.ClipContext(eyes, into,
			net.minecraft.world.level.ClipContext.Block.OUTLINE, net.minecraft.world.level.ClipContext.Fluid.NONE, mc.player));
		return ray.getType() == HitResult.Type.BLOCK && ray.getBlockPos().equals(face.getBlockPos()) && ray.getDirection() == face.getDirection();
	}

	/**
	 * The face to click to put a block in {@code pos} that you can actually see from here and reach,
	 * nearest first. Not just the nearest face: standing on a block you just put down, the side of it
	 * the next one goes against is hidden under your feet, while the ground under that one isn't.
	 */
	private BlockHitResult seenFace(BlockPos pos, double reach) {
		Vec3 eyes = mc.player.getEyePosition();
		BlockHitResult best = null;
		double bestDistance = reach;
		for (Direction direction : Direction.values()) {
			BlockPos neighbour = pos.relative(direction);
			if (mc.level.getBlockState(neighbour).canBeReplaced()) continue;
			Direction side = direction.getOpposite();
			BlockHitResult face = new BlockHitResult(Vec3.atCenterOf(pos).add(direction.getStepX() * 0.5, direction.getStepY() * 0.5, direction.getStepZ() * 0.5), side, neighbour, false);
			double distance = eyes.distanceTo(face.getLocation());
			if (distance <= bestDistance && visible(eyes, face)) {
				bestDistance = distance;
				best = face;
			}
		}
		return best;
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
		if (jumpKey > 0 && --jumpKey == 0) mc.options.keyJump.setDown(false);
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
		// Standing in a block that's still to go in: jump so it can
		if (!packet && !flying && jumpIfInTheWay()) return;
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
				// In your order, the next one along; otherwise the nearest
				double d = customOrder ? 0 : mc.player.position().distanceToSqr(flyGoal(spot));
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
		if (orientation.is(Orientation.FLOOR)) {
			legitFloorTick();
			return;
		}
		tick++;
		stuck.values().removeIf(until -> until <= tick);
		if (wait > 0) {
			wait--;
			return;
		}
		// Turned onto the same block for longer than the aim needs and still couldn't click it: leave it a while
		if (aimSpot != null && ++aimTicks > 10 + (int) (60 / aimSpeed.get())) {
			stuck.put(aimSpot.pos(), tick + 40);
			aimSpot = null;
			aimPoint = null;
			aimTicks = 0;
			mouse.reset();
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
				aimTicks = 0;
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
			if (stuck.containsKey(spot.pos()) || !PlaceUtil.canPlace(spot.pos(), true)) continue;
			// Only blocks with a face you can actually see: anything in the way would catch the crosshair
			BlockHitResult face = seenFace(spot.pos(), reach);
			if (face == null) continue;
			// The turn it takes counts as much as the distance, so it sweeps along instead of jumping about
			Rotation to = Rotation.between(eyes, face.getLocation());
			double turn = Math.abs(Mth.wrapDegrees(to.yaw() - mc.player.getYRot())) + Math.abs(to.pitch() - mc.player.getXRot());
			double score = turn + eyes.distanceTo(face.getLocation()) * 4;
			// Your order wins: the earliest one that can go in now, then the rest by turn
			if (customOrder) score += spot.pixel().order() < 0 ? 1_000_000 : spot.pixel().order() * 1000.0;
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
		if (best != aimSpot) {
			mouse.reset();
			aimTicks = 0;
		}
		aimSpot = best;
		aimPoint = bestPoint;
		if (best != null || jumpIfInTheWay()) {
			idleTicks = 0;
		} else if (++idleTicks >= 60) {
			// Nothing left it can reach and see a face to click on from here: stop instead of waiting forever
			ChatUtil.info(getName() + ": " + plan.size() + " blocks can't be placed from here (out of reach, or nothing you can see to click them on). Move and turn it on again, or use Floor");
			setEnabled(false);
		}
	}

	/**
	 * Legit flat build, centred on you, made to pass placement checks like Grim's (DonutSMP): the
	 * camera really turns, in mouse steps every frame, round the rings in order, and it only clicks
	 * when the crosshair, from your real look this tick, is on the face that puts the block in, so
	 * the server sees exactly the look the click came from. One block a tick at most, like a hand.
	 * The block you're standing on goes last: it looks down, jumps, and clicks once your feet clear
	 * it. A block it can't get to is skipped (and tried once more at the end) instead of aimed at forever.
	 */
	private void legitFloorTick() {
		if (wait > 0) {
			wait--;
			return;
		}
		double reach = legitReach();

		// The next block round the circle that's still to go in
		Spot target = null;
		boolean anyPossible = false;
		for (Spot spot : floorOrder) {
			if (!plan.contains(spot) || skipped.contains(spot.pos())) continue;
			Pixel pixel = spot.pixel();
			if (InventoryUtil.findHotbar(pixel.item()) < 0 && !pixel.item().test(mc.player.getOffhandItem())) {
				if (missing.add(pixel.name())) ChatUtil.info(getName() + ": no " + pixel.name() + " on your hotbar, skipping those blocks");
				continue;
			}
			anyPossible = true;
			target = spot;
			break;
		}
		if (target == null) {
			if (!skipped.isEmpty() && (!retried || placedSinceRetry)) {
				// Another go at the ones it skipped: blocks placed since may give them something to
				// click on. Keeps going round as long as each go gets at least one more in
				skipped.clear();
				retried = true;
				placedSinceRetry = false;
				return;
			}
			if (!plan.isEmpty()) {
				ChatUtil.info(getName() + ": " + (anyPossible || !skipped.isEmpty()
					? plan.size() + " blocks couldn't be placed from here (out of reach, or nothing you could see to click them on)"
					: "out of blocks, " + plan.size() + " left to place"));
			}
			setEnabled(false);
			return;
		}
		if (target != aimSpot) {
			mouse.reset();
			aimTicks = 0;
			centreJumps = 0;
		}
		aimSpot = target;

		BlockHitResult face = seenFace(target.pos(), reach);
		if (face == null) face = BlockUtil.getPlacement(target.pos(), true);
		if (face == null) {
			skip(target);
			return;
		}
		aimPoint = face.getLocation();
		boolean underMe = blockedByMe(target.pos());
		if (underMe) {
			// You're standing in it: jump now, the camera keeps turning onto it in the air, and the
			// click comes once your feet are clear
			if (mc.player.onGround()) {
				if (!legitJump.get() || centreJumps >= 5) {
					skip(target);
				} else {
					macroJump();
					centreJumps++;
				}
				return;
			}
			if (!PlaceUtil.canPlace(target.pos(), true)) return;
		} else {
			Vec3 eyes = mc.player.getEyePosition();
			if (eyes.distanceTo(face.getLocation()) > reach || !visible(eyes, face)) {
				skip(target);
				return;
			}
		}

		// Click if the crosshair, worked out from where you're really looking, is on a face that
		// places the target (or another block in the same ring or further out, which is just as safe)
		if (mc.player.pick(reach, 1f, false) instanceof BlockHitResult hit && hit.getType() == HitResult.Type.BLOCK) {
			BlockPos into = hit.getBlockPos().relative(hit.getDirection());
			Spot clicked = target.pos().equals(into) ? target : null;
			if (clicked == null && !customOrder) {
				int ring = ring(target.pos());
				for (Spot spot : floorOrder) {
					if (spot.pos().equals(into) && plan.contains(spot) && !skipped.contains(into) && ring(into) >= ring) clicked = spot;
				}
			}
			if (clicked != null && PlaceUtil.canPlace(into, true)) {
				int slot = InventoryUtil.findHotbar(clicked.pixel().item());
				boolean offhand = clicked.pixel().item().test(mc.player.getOffhandItem());
				if (slot >= 0 || offhand) {
					if (!offhand && mc.player.getInventory().getSelectedSlot() != slot) {
						// A real switch, then the click next tick, as a hand would
						InventoryUtil.select(slot);
						return;
					}
					InteractionHand hand = offhand ? InteractionHand.OFF_HAND : InteractionHand.MAIN_HAND;
					mc.gameMode.useItemOn(mc.player, hand, hit);
					mc.player.swing(hand);
					aimTicks = 0;
					placedSinceRetry = true;
					wait = delay.getInt();
					return;
				}
			}
		}
		// Turning onto it for longer than the aim ever needs: leave it for now
		if (!underMe && ++aimTicks > 20 + (int) (80 / aimSpeed.get())) skip(target);
	}

	/** Whether {@code pos} still needs a block and the only thing in the way is you standing in it. */
	private boolean blockedByMe(BlockPos pos) {
		return mc.level.getBlockState(pos).canBeReplaced() && mc.player.getBoundingBox().intersects(new AABB(pos));
	}

	/** Jumps like you pressed space: holds the real jump key for two ticks, so it's an ordinary jump. */
	private void macroJump() {
		mc.options.keyJump.setDown(true);
		jumpKey = 2;
	}

	/** Jumps if you're on the ground and standing in a block that's still to be placed. */
	private boolean jumpIfInTheWay() {
		if (!mc.player.onGround()) return false;
		for (Spot spot : plan) {
			if (blockedByMe(spot.pos())) {
				macroJump();
				return true;
			}
		}
		return false;
	}

	private void skip(Spot spot) {
		skipped.add(spot.pos());
		aimSpot = null;
		aimPoint = null;
		aimTicks = 0;
		mouse.reset();
	}

	/** Which ring round the middle {@code pos} is in, outermost highest. */
	private int ring(BlockPos pos) {
		double dx = pos.getX() + 0.5 - floorCentre.x, dz = pos.getZ() + 0.5 - floorCentre.z;
		return (int) Math.round(Math.sqrt(dx * dx + dz * dz));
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
