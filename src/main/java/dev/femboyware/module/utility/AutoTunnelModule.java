package dev.femboyware.module.utility;

import dev.femboyware.event.Render3DEvent;
import dev.femboyware.module.Category;
import dev.femboyware.module.Module;
import dev.femboyware.setting.BoolSetting;
import dev.femboyware.setting.ColorSetting;
import dev.femboyware.setting.EnumSetting;
import dev.femboyware.setting.NumberSetting;
import dev.femboyware.setting.StringSetting;
import dev.femboyware.util.ChatUtil;
import dev.femboyware.util.Mc;
import dev.femboyware.util.NaturalStructures;
import dev.femboyware.util.Webhook;
import java.util.HashSet;
import java.util.Set;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.EnderChestBlockEntity;
import net.minecraft.world.level.block.entity.RandomizableContainerBlockEntity;
import net.minecraft.world.level.block.entity.SpawnerBlockEntity;
import net.minecraft.world.level.chunk.LevelChunk;
import dev.femboyware.util.InventoryUtil;
import dev.femboyware.util.PlaceUtil;
import dev.femboyware.util.RenderUtil;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * Digs a straight tunnel the way you were facing when you turned it on and walks down it. It stops
 * before breaking into lava or water, and before a drop it can't see the bottom of. With Base Alert
 * it also stops when a stash (lots of storage in one chunk) or a spawner loads in, says where, can
 * post it to a Discord webhook and leave the server, and it can leave if your totem pops. Macro
 * mode plays it like a player instead: smooth aim, mining only what the crosshair is on, going round
 * lava, water and holes, and eating when hungry.
 */
public class AutoTunnelModule extends Module {
	public enum Size {
		ONE_BY_TWO(1, 2), TWO_BY_TWO(2, 2), THREE_BY_THREE(3, 3), FIVE_BY_FIVE(5, 5);

		final int width, height;

		Size(int width, int height) {
			this.width = width;
			this.height = height;
		}
	}

	public enum Mode {
		INSTANT, MACRO
	}

	private final EnumSetting<Mode> mode = add(new EnumSetting<>("Mode", "Instant: digs straight at the blocks and snaps your view. Macro: plays like you, mining what your crosshair is on with smooth mouse turns, going round lava, water and holes, eating when hungry", Mode.INSTANT));
	private final NumberSetting turnSpeed = add(new NumberSetting("Turn Speed", "Most degrees your view turns per tick", 12, 2, 45, 1)).visibleWhen(() -> mode.get() == Mode.MACRO);
	private final BoolSetting humanize = add(new BoolSetting("Humanize", "Small shakes in your aim and a short stop now and then, like a real player", true)).visibleWhen(() -> mode.get() == Mode.MACRO);
	private final BoolSetting goAround = add(new BoolSetting("Go Around", "Step round lava, water and holes, then carry on the way you started, instead of stopping", true)).visibleWhen(() -> mode.get() == Mode.MACRO);
	private final BoolSetting autoEat = add(new BoolSetting("Auto Eat", "Eat food from your hotbar when you get hungry", true)).visibleWhen(() -> mode.get() == Mode.MACRO);
	private final BoolSetting saveTools = add(new BoolSetting("Save Tools", "Never dig with a tool that's about to break: switch to another, or stop", true));
	private final EnumSetting<Size> size = add(new EnumSetting<>("Size", "Width and height of the tunnel", Size.ONE_BY_TWO));
	private final BoolSetting walk = add(new BoolSetting("Walk", "Walk down the tunnel as it's dug", true));
	private final BoolSetting avoidFluids = add(new BoolSetting("Avoid Fluids", "Stop before digging into lava or water", true));
	private final BoolSetting avoidDrops = add(new BoolSetting("Avoid Drops", "Stop at a hole in the floor", true));
	private final BoolSetting fillFloor = add(new BoolSetting("Fill Floor", "Place blocks over holes in the floor instead of stopping", false));
	private final BoolSetting bestTool = add(new BoolSetting("Best Tool", "Hold the fastest tool for each block", true));
	private final BoolSetting baseAlert = add(new BoolSetting("Base Alert", "Stop when a stash or a spawner loads in while it digs, and tell you where", true));
	private final NumberSetting minStorage = add(new NumberSetting("Min Storage", "Chests, barrels, shulkers and other storage in one chunk to call it a stash", 30, 5, 500, 1)).visibleWhen(baseAlert::get);
	private final BoolSetting spawners = add(new BoolSetting("Spawners", "Stop for spawners too (not the cave spider ones in mineshafts)", true)).visibleWhen(baseAlert::get);
	private final BoolSetting leaveOnFind = add(new BoolSetting("Leave On Find", "Leave the server when it finds one, so nobody catches you sitting there", false)).visibleWhen(baseAlert::get);
	private final BoolSetting leaveOnPop = add(new BoolSetting("Leave On Totem Pop", "Leave the server if your offhand totem pops while it digs", false));
	private final StringSetting webhookUrl = add(new StringSetting("Webhook URL", "Your Discord webhook link: finds and leaving get posted there (blank for none)", ""));
	private final ColorSetting color = add(new ColorSetting("Color", "Highlight of what it's digging", 0x40FFAA33));

	private Direction facing;
	private BlockPos start;
	private BlockPos current;
	/** Chunks already reported this run. */
	private final Set<Long> reported = new HashSet<>();
	private int scanTicks;
	private boolean hadTotem;
	/** Macro: the way you were facing when you started, which it comes back to after going round something. */
	private Direction heading;
	private final java.util.Random random = new java.util.Random();
	private int pauseTicks, nextPause, eatTicks;
	private boolean eating;

	public AutoTunnelModule() {
		super("Auto Tunnel", "Digs and walks a straight tunnel", Category.WORLD);
	}

	@Override
	protected void onEnable() {
		if (nullCheck()) {
			setEnabled(false);
			return;
		}
		facing = mc.player.getDirection();
		start = mc.player.blockPosition();
		heading = facing;
		pauseTicks = 0;
		nextPause = 200 + random.nextInt(200);
		eating = false;
		reported.clear();
		scanTicks = 0;
		hadTotem = mc.player.getOffhandItem().is(Items.TOTEM_OF_UNDYING);
		// What's loaded already isn't a find: you can see it
		if (baseAlert.get()) for (Find find : finds()) reported.add(find.chunk());
	}

	@Override
	protected void onDisable() {
		if (mc.options != null) {
			mc.options.keyUp.setDown(false);
			if (eating) mc.options.keyUse.setDown(false);
		}
		eating = false;
		if (current != null && mc.gameMode != null) mc.gameMode.stopDestroyBlock();
		current = null;
	}

	@Override
	public String getInfo() {
		return facing == null ? null : facing.getName();
	}

	/** The cross-section of the tunnel {@code ahead} blocks in front of you. */
	private List<BlockPos> slice(int ahead) {
		List<BlockPos> blocks = new ArrayList<>();
		Size s = size.get();
		BlockPos feet = mc.player.blockPosition();
		// Keep to the line it started on so it doesn't drift sideways
		BlockPos base = facing.getAxis() == Direction.Axis.X ? new BlockPos(feet.getX(), feet.getY(), start.getZ()) : new BlockPos(start.getX(), feet.getY(), feet.getZ());
		base = base.relative(facing, ahead);
		Direction side = facing.getClockWise();
		int left = -(s.width - 1) / 2;
		for (int w = left; w < left + s.width; w++) {
			for (int h = 0; h < s.height; h++) blocks.add(base.relative(side, w).above(h - (s.height > 2 ? (s.height - 2) / 2 : 0)));
		}
		return blocks;
	}

	@Override
	public void onTick() {
		var p = mc.player;
		boolean totem = p.getOffhandItem().is(Items.TOTEM_OF_UNDYING);
		if (leaveOnPop.get() && hadTotem && !totem && p.hurtTime > 0) {
			hadTotem = false;
			post("Totem popped", "Your offhand totem popped while Auto Tunnel was digging at " + Webhook.coords(p.blockPosition()) + ". Left the server.", 0xED4245);
			leave("[Auto Tunnel] Your totem popped at " + ChatUtil.coords(p.blockPosition()));
			return;
		}
		hadTotem = totem;
		if (baseAlert.get() && ++scanTicks >= 20) {
			scanTicks = 0;
			for (Find find : finds()) {
				if (!reported.add(find.chunk())) continue;
				found(find);
				return;
			}
		}
		if (mode.get() == Mode.MACRO) {
			macroTick();
			return;
		}
		// Keep facing straight down the tunnel
		p.setYRot(facing.toYRot());
		List<BlockPos> next = new ArrayList<>(slice(0));
		next.addAll(slice(1));

		if (avoidFluids.get()) {
			for (BlockPos pos : next) {
				for (Direction d : Direction.values()) {
					var fluid = mc.level.getFluidState(pos.relative(d));
					if (!fluid.isEmpty()) {
						stop((fluid.is(net.minecraft.tags.FluidTags.LAVA) ? "lava" : "water") + " ahead at " + ChatUtil.coords(pos.relative(d)));
						return;
					}
				}
			}
		}

		// Dig the nearest block left in the way
		BlockPos target = null;
		double nearest = Double.MAX_VALUE;
		for (BlockPos pos : next) {
			BlockState state = mc.level.getBlockState(pos);
			if (state.isAir() || !state.getFluidState().isEmpty() || state.getDestroySpeed(mc.level, pos) < 0) continue;
			double d = p.getEyePosition().distanceToSqr(Vec3.atCenterOf(pos));
			if (d < nearest) {
				nearest = d;
				target = pos;
			}
		}
		if (target != null) {
			mc.options.keyUp.setDown(false);
			if ((bestTool.get() || saveTools.get()) && !holdBest(mc.level.getBlockState(target))) return;
			PlaceUtil.lookAt(Vec3.atCenterOf(target));
			if (!target.equals(current)) {
				mc.gameMode.startDestroyBlock(target, Direction.UP);
				current = target;
			} else mc.gameMode.continueDestroyBlock(target, Direction.UP);
			p.swing(InteractionHand.MAIN_HAND);
			return;
		}
		current = null;
		p.setXRot(10);

		// The floor of the next slice
		for (BlockPos pos : slice(1)) {
			BlockPos floor = pos.below();
			if (pos.getY() != p.blockPosition().getY() || !mc.level.getBlockState(floor).getCollisionShape(mc.level, floor).isEmpty()) continue;
			if (fillFloor.get() && PlaceUtil.place(floor, stack -> stack.getItem() instanceof net.minecraft.world.item.BlockItem, InventoryUtil.SwitchMode.SILENT, true, false)) return;
			if (avoidDrops.get()) {
				stop("hole in the floor at " + ChatUtil.coords(floor));
				return;
			}
		}
		mc.options.keyUp.setDown(walk.get());
	}

	// ---------------------------------------------------------------- macro

	/**
	 * Macro mode: everything a player would do. It turns your view a little each tick, mines only the
	 * block your crosshair is on, walks with the forward key, goes round hazards and eats.
	 */
	private void macroTick() {
		var p = mc.player;
		if (eating || (autoEat.get() && p.getFoodData().getFoodLevel() <= 14)) {
			if (eat()) return;
		}
		if (humanize.get()) {
			if (pauseTicks > 0) {
				pauseTicks--;
				mc.options.keyUp.setDown(false);
				return;
			}
			if (--nextPause <= 0) {
				nextPause = 160 + random.nextInt(260);
				pauseTicks = 5 + random.nextInt(20);
			}
		}

		// Went round something: head back the way you started once that's clear
		if (facing != heading && p.blockPosition().distManhattan(start) >= 3 && !hazard(heading)) turn(heading);
		if (hazard(facing)) {
			if (!goAround.get()) {
				stop("lava, water or a hole ahead at " + ChatUtil.coords(p.blockPosition().relative(facing)));
				return;
			}
			Direction way = null;
			for (Direction d : new Direction[]{facing.getClockWise(), facing.getCounterClockWise()}) {
				if (d == heading.getOpposite() || hazard(d)) continue;
				way = d;
				break;
			}
			if (way == null) {
				stop("blocked by lava, water or holes on every side at " + ChatUtil.coords(p.blockPosition()));
				return;
			}
			turn(way);
			return;
		}

		List<BlockPos> next = new ArrayList<>(slice(0));
		next.addAll(slice(1));
		BlockPos target = null;
		double nearest = Double.MAX_VALUE;
		for (BlockPos pos : next) {
			BlockState state = mc.level.getBlockState(pos);
			if (state.isAir() || !state.getFluidState().isEmpty() || state.getDestroySpeed(mc.level, pos) < 0) continue;
			double d = p.getEyePosition().distanceToSqr(Vec3.atCenterOf(pos));
			if (d < nearest) {
				nearest = d;
				target = pos;
			}
		}
		if (target != null) {
			mc.options.keyUp.setDown(false);
			if (bestTool.get() || saveTools.get()) {
				if (!holdBest(mc.level.getBlockState(target))) return;
			}
			aimAt(Vec3.atCenterOf(target));
			current = target;
			// Mine what the crosshair is actually on, if it's part of the tunnel
			if (mc.hitResult instanceof net.minecraft.world.phys.BlockHitResult hit && hit.getType() == net.minecraft.world.phys.HitResult.Type.BLOCK && next.contains(hit.getBlockPos())) {
				mc.gameMode.continueDestroyBlock(hit.getBlockPos(), hit.getDirection());
				p.swing(InteractionHand.MAIN_HAND);
			}
			return;
		}
		current = null;

		// Nothing to dig: walk on, steering for the middle of the tunnel a few blocks ahead
		Vec3 line = facing.getAxis() == Direction.Axis.X
			? new Vec3(p.getX() + facing.getStepX() * 4, p.getEyeY(), start.getZ() + 0.5)
			: new Vec3(start.getX() + 0.5, p.getEyeY(), p.getZ() + facing.getStepZ() * 4);
		float wantPitch = 8 + (humanize.get() ? random.nextFloat() * 4 : 0);
		float yawLeft = aim(yawTo(line), wantPitch);
		for (BlockPos pos : slice(1)) {
			BlockPos floor = pos.below();
			if (pos.getY() != p.blockPosition().getY() || !mc.level.getBlockState(floor).getCollisionShape(mc.level, floor).isEmpty()) continue;
			if (fillFloor.get() && PlaceUtil.place(floor, stack -> stack.getItem() instanceof net.minecraft.world.item.BlockItem, InventoryUtil.SwitchMode.SILENT, true, false)) return;
		}
		mc.options.keyUp.setDown(walk.get() && Math.abs(yawLeft) < 25);
	}

	/** Whether going {@code dir} from here runs into lava or water, or (unless Fill Floor) a hole. */
	private boolean hazard(Direction dir) {
		BlockPos feet = mc.player.blockPosition();
		Size s = size.get();
		Direction side = dir.getClockWise();
		int left = -(s.width - 1) / 2;
		for (int ahead = 1; ahead <= 2; ahead++) {
			for (int w = left; w < left + s.width; w++) {
				BlockPos base = feet.relative(dir, ahead).relative(side, w);
				for (int h = 0; h < s.height; h++) {
					BlockPos pos = base.above(h - (s.height > 2 ? (s.height - 2) / 2 : 0));
					if (avoidFluids.get()) {
						for (Direction d : Direction.values()) if (!mc.level.getFluidState(pos.relative(d)).isEmpty()) return true;
					}
				}
				if (ahead == 1 && avoidDrops.get() && !fillFloor.get()) {
					BlockPos floor = base.below();
					if (mc.level.getBlockState(floor).getCollisionShape(mc.level, floor).isEmpty()
						&& mc.level.getBlockState(floor.below()).getCollisionShape(mc.level, floor.below()).isEmpty()) return true;
				}
			}
		}
		return false;
	}

	private void turn(Direction dir) {
		facing = dir;
		start = mc.player.blockPosition();
		current = null;
		mc.options.keyUp.setDown(false);
	}

	/** Eats food from the hotbar like a player holding right click; true while it's busy eating. */
	private boolean eat() {
		var p = mc.player;
		if (!eating) {
			int slot = InventoryUtil.findHotbar(stack -> stack.has(net.minecraft.core.component.DataComponents.FOOD));
			if (slot < 0) return false;
			InventoryUtil.select(slot);
			eating = true;
			eatTicks = 0;
		}
		mc.options.keyUp.setDown(false);
		eatTicks++;
		boolean food = p.getMainHandItem().has(net.minecraft.core.component.DataComponents.FOOD);
		if (!food || p.getFoodData().getFoodLevel() >= 20 || eatTicks > 100 || (eatTicks > 8 && !p.isUsingItem() && p.getFoodData().getFoodLevel() > 14)) {
			mc.options.keyUse.setDown(false);
			eating = false;
			return false;
		}
		mc.options.keyUse.setDown(true);
		if (!p.isUsingItem()) mc.gameMode.useItem(p, InteractionHand.MAIN_HAND);
		return true;
	}

	private float yawTo(Vec3 point) {
		Vec3 eye = mc.player.getEyePosition();
		return (float) Math.toDegrees(Math.atan2(point.z - eye.z, point.x - eye.x)) - 90;
	}

	private void aimAt(Vec3 point) {
		Vec3 eye = mc.player.getEyePosition();
		double flat = Math.hypot(point.x - eye.x, point.z - eye.z);
		aim(yawTo(point), (float) -Math.toDegrees(Math.atan2(point.y - eye.y, flat)));
	}

	/** Turns your view toward {@code yaw, pitch} by at most Turn Speed; returns how far the yaw still has to go. */
	private float aim(float yaw, float pitch) {
		var p = mc.player;
		float step = turnSpeed.getFloat();
		// Ease in, not a fixed speed, so it slows as it gets there
		float dy = net.minecraft.util.Mth.wrapDegrees(yaw - p.getYRot());
		float dp = pitch - p.getXRot();
		float turnY = net.minecraft.util.Mth.clamp(dy * 0.55f, -step, step);
		float turnP = net.minecraft.util.Mth.clamp(dp * 0.5f, -step, step);
		if (humanize.get()) {
			turnY += (random.nextFloat() - 0.5f) * 0.7f;
			turnP += (random.nextFloat() - 0.5f) * 0.5f;
		}
		p.setYRot(p.getYRot() + turnY);
		p.setXRot(net.minecraft.util.Mth.clamp(p.getXRot() + turnP, -90, 90));
		return dy - turnY;
	}

	private record Find(long chunk, BlockPos pos, String what) {}

	/** Stashes and spawners in the loaded chunks, nearest first. */
	private List<Find> finds() {
		List<Find> finds = new ArrayList<>();
		int radius = mc.options.renderDistance().get();
		NaturalStructures.ready(radius);
		ChunkPos center = mc.player.chunkPosition();
		int cx = Mc.chunkX(center), cz = Mc.chunkZ(center);
		for (int dx = -radius; dx <= radius; dx++) {
			for (int dz = -radius; dz <= radius; dz++) {
				if (!mc.level.getChunkSource().hasChunk(cx + dx, cz + dz)) continue;
				LevelChunk chunk = mc.level.getChunk(cx + dx, cz + dz);
				long key = Mc.chunkKey(cx + dx, cz + dz);
				int storage = 0;
				BlockPos first = null;
				for (BlockEntity be : chunk.getBlockEntities().values()) {
					if (NaturalStructures.natural(be.getBlockPos(), be.getBlockState().getBlock())) continue;
					if (be instanceof SpawnerBlockEntity spawner && spawners.get()) {
						var mob = spawner.getSpawner().getOrCreateDisplayEntity(mc.level, spawner.getBlockPos());
						if (mob == null || mob.getType() == EntityType.CAVE_SPIDER) continue;
						finds.add(new Find(key, spawner.getBlockPos(), mob.getType().getDescription().getString() + " spawner"));
					} else if (be instanceof RandomizableContainerBlockEntity || be instanceof EnderChestBlockEntity) {
						storage++;
						if (first == null) first = be.getBlockPos();
					}
				}
				if (storage >= minStorage.getInt()) finds.add(new Find(key, first, "stash of " + storage + " storage blocks"));
			}
		}
		BlockPos me = mc.player.blockPosition();
		finds.sort(java.util.Comparator.comparingDouble(f -> f.pos().distSqr(me)));
		return finds;
	}

	private void found(Find find) {
		BlockPos me = mc.player.blockPosition();
		int distance = (int) Math.sqrt(find.pos().distSqr(me));
		String where = ChatUtil.coords(find.pos()) + ", " + distance + "m " + ChatUtil.compass(find.pos().getX() - me.getX(), find.pos().getZ() - me.getZ());
		mc.player.playSound(SoundEvents.PLAYER_LEVELUP, 1, 1);
		post("Found a " + find.what(), "Auto Tunnel found a " + find.what() + " at " + Webhook.coords(find.pos()) + " (dug from " + Webhook.coords(me) + ")", 0x57F287);
		stop("found a " + find.what() + " at " + where);
		if (leaveOnFind.get()) leave("[Auto Tunnel] Found a " + find.what() + " at " + ChatUtil.coords(find.pos()));
	}

	private void post(String title, String text, int color) {
		if (!webhookUrl.get().isBlank()) Webhook.send(webhookUrl.get(), new Webhook.Embed(title, text, color), null);
	}

	private void leave(String why) {
		setEnabled(false);
		if (mc.getConnection() != null) mc.getConnection().getConnection().disconnect(Component.literal(why));
	}

	private void stop(String why) {
		ChatUtil.info("Auto Tunnel: stopped, " + why);
		setEnabled(false);
	}

	/** A tool with this little durability left is "about to break". */
	private static final int WORN = 12;

	private static boolean worn(ItemStack stack) {
		return stack.isDamageableItem() && stack.getMaxDamage() - stack.getDamageValue() <= WORN;
	}

	/** Holds the fastest tool for {@code state} (skipping worn ones with Save Tools); false if it stopped because every tool is worn. */
	private boolean holdBest(BlockState state) {
		int best = -1;
		float fastest = 1;
		boolean skipped = false;
		for (int slot = 0; slot < 9; slot++) {
			ItemStack stack = mc.player.getInventory().getItem(slot);
			float speed = stack.getDestroySpeed(state);
			if (saveTools.get() && worn(stack)) {
				if (speed > 1) skipped = true;
				continue;
			}
			if (speed > fastest) {
				fastest = speed;
				best = slot;
			}
		}
		if (!bestTool.get() && !worn(mc.player.getMainHandItem())) return true;
		if (best < 0 && saveTools.get()) {
			if (skipped || worn(mc.player.getMainHandItem())) {
				stop("your tools are about to break");
				return false;
			}
			return true;
		}
		if (best >= 0 && best != mc.player.getInventory().getSelectedSlot()) InventoryUtil.select(best);
		return true;
	}

	@Override
	public void onRender3D(Render3DEvent event) {
		if (current != null) RenderUtil.drawBox(event, new AABB(current), color.get(), color.withAlpha(255), 1.5f);
	}
}
