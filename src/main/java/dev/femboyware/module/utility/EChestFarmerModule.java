package dev.femboyware.module.utility;

import dev.femboyware.FemboyWare;
import dev.femboyware.event.PacketEvent;
import dev.femboyware.event.Render3DEvent;
import dev.femboyware.mixin.InputAccessor;
import dev.femboyware.module.Category;
import dev.femboyware.module.Module;
import dev.femboyware.module.combat.AutoMineModule;
import dev.femboyware.module.combat.SelfTrapModule;
import dev.femboyware.module.combat.SurroundModule;
import dev.femboyware.module.combat.TrapModule;
import dev.femboyware.setting.BoolSetting;
import dev.femboyware.setting.ColorSetting;
import dev.femboyware.setting.NumberSetting;
import dev.femboyware.util.BlockUtil;
import dev.femboyware.util.ChatUtil;
import dev.femboyware.util.FastBreak;
import dev.femboyware.util.HotbarRefill;
import dev.femboyware.util.InventoryUtil;
import dev.femboyware.util.InventoryUtil.SwitchMode;
import dev.femboyware.util.MineSpeed;
import dev.femboyware.util.RenderUtil;
import dev.femboyware.util.Rotation;
import dev.femboyware.util.TickRate;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.protocol.game.ServerboundMovePlayerPacket;
import net.minecraft.network.protocol.game.ServerboundPlayerActionPacket;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Input;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.level.block.BaseEntityBlock;
import net.minecraft.world.level.block.BedBlock;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec2;
import net.minecraft.world.phys.Vec3;

/**
 * Turns ender chests into obsidian: puts one down next to you, breaks it for 8 obsidian, and again.
 *
 * <p>Only the first takes any digging. The server times a dig from when it was started and doesn't look at
 * what's been in the spot since, so once one's gone every chest put there after it can be broken the moment
 * it lands: the place and the break go out together. Where the server won't have that (see {@link FastBreak}),
 * each one is dug in full.
 */
public class EChestFarmerModule extends Module {
	private static final float STOP_AT = 0.7f;
	private static final long SECOND = 1_000_000_000L;
	private static final int PER_CHEST = 8;
	/** How far you can click a block by hand. */
	private static final double REACH = 4.5;

	private final BoolSetting instant = add(new BoolSetting("Instant Rebreak", "Break every chest after the first the moment it's put down. Off digs each one", true));
	private final NumberSetting speed = add(new NumberSetting("Speed", "Chests a second at most, with Instant Rebreak. 20 is one every server tick", 20, 1, 20, 1)).visibleWhen(instant::get);
	private final NumberSetting stopAt = add(new NumberSetting("Stop At", "Stop once you have this much obsidian. 0 goes on until you're out of chests or room", 0, 0, 2304, 64));
	private final NumberSetting keep = add(new NumberSetting("Keep Chests", "Ender chests to leave you with", 1, 0, 64, 1));
	private final BoolSetting refill = add(new BoolSetting("Refill Hotbar", "Top up the chests in your hotbar from your inventory", true));
	private final BoolSetting rotate = add(new BoolSetting("Rotate", "Look at the spot before each place", true));
	private final BoolSetting lean = add(new BoolSetting("Lean In", "Shuffle up to the edge of your block next to the chest, so all the obsidian is in reach. Never off your block, and only while you aren't walking", true));
	private final BoolSetting collect = add(new BoolSetting("Collect", "Once it's done, walk round and pick up the obsidian that landed out of reach. Only over solid ground, and walking yourself stops it", true));
	private final BoolSetting turnOff = add(new BoolSetting("Turn Off When Done", "Otherwise it waits, and goes on when there's something to do again", true));
	private final BoolSetting render = add(new BoolSetting("Render", "Show where it's farming", true));
	private final ColorSetting color = add(new ColorSetting("Color", "Colour of the spot", 0x60FF77C8)).visibleWhen(render::get);

	private BlockPos spot;
	private Direction face = Direction.UP;
	/** When the dig was started, by the clock; 0 with none. */
	private long digStart;
	/** A chest has broken here since, so the next ones go at once. */
	private boolean open;
	private long lastPlace, lastStop, readySince, due;
	private int unanswered;
	/** Times a chest that wouldn't break was started on again. */
	private int stuck;
	/** Share of a chest dug a tick, worked out while there's one to look at. */
	private float perTick;
	/** The last time obsidian turned up, and the instant goes since. */
	private volatile long lastDrop;
	private int goes;
	/** Spots that didn't work, until when to leave them be. */
	private final Map<BlockPos, Long> bad = new HashMap<>();
	private int returnSlot = -1, heldSlot = -1;
	private long heldSince;
	private String state = "";
	/** Obsidian being walked to, and since when that's been going on. */
	private ItemEntity lying;
	private long collectSince;
	private int had;

	public EChestFarmerModule() {
		super("EChest Farmer", "Ender chest farmer: places your ender chests and breaks them at once, 8 obsidian each", Category.AUTO);
	}

	@Override
	public boolean persistsEnabled() {
		return false;
	}

	@Override
	public String getInfo() {
		if (nullCheck()) return null;
		return state.isEmpty() ? String.valueOf(obsidian()) : state;
	}

	@Override
	protected void onEnable() {
		forget();
		spot = null;
		bad.clear();
		state = "";
		lying = null;
		collectSince = 0;
		returnSlot = heldSlot = -1;
		if (!nullCheck()) had = obsidian();
	}

	@Override
	protected void onDisable() {
		if (nullCheck()) return;
		putAway();
		int made = obsidian() - had;
		if (made > 0) ChatUtil.info("EChest Farmer: " + made + " obsidian");
	}

	private void forget() {
		digStart = readySince = 0;
		open = false;
		unanswered = goes = 0;
	}

	@Override
	public void onPacketReceive(PacketEvent event) {
		if (!(event.getPacket() instanceof net.minecraft.network.protocol.game.ClientboundAddEntityPacket add) || add.getType() != EntityType.ITEM) return;
		BlockPos at = spot;
		if (at != null && new Vec3(add.getX(), add.getY(), add.getZ()).distanceToSqr(Vec3.atCenterOf(at)) < 2) lastDrop = System.nanoTime();
	}

	/** Anybody else starting a dig takes the server off this one. */
	@Override
	public void onPacketSend(PacketEvent event) {
		if (starting || digStart == 0 || !mc.isSameThread()) return;
		if (event.getPacket() instanceof ServerboundPlayerActionPacket dig && dig.getAction() == ServerboundPlayerActionPacket.Action.START_DESTROY_BLOCK) forget();
	}

	private boolean starting;

	// ---------------------------------------------------------------- the loop

	@Override
	public void onTick() {
		if (mc.player.isCreative() || mc.player.isSpectator()) return;
		if (refill.get()) HotbarRefill.tick(Items.ENDER_CHEST);
		String why = finished();
		if (why != null) {
			state = why;
			// Whatever's still on its way to you
			boolean settled = System.nanoTime() - Math.max(lastPlace, lastDrop) > SECOND;
			if (settled && collectSince == 0) collectSince = System.nanoTime();
			lying = settled && collect.get() && room() > 0 && System.nanoTime() - collectSince < 10 * SECOND ? nextLying() : null;
			if (turnOff.get() && settled && lying == null) {
				ChatUtil.info("EChest Farmer stopped: " + why);
				setEnabled(false);
			} else putAway();
			// A last chest left standing still gets broken
			if (spot == null || !isChest(spot)) return;
		}
		if (why == null) {
			lying = null;
			collectSince = 0;
		}
		if (busy()) {
			putAway();
			return;
		}
		int pick = pickaxe();
		if (pick < 0) {
			state = "no pickaxe";
			if (turnOff.get()) {
				ChatUtil.info("EChest Farmer needs a pickaxe without Silk Touch in your hotbar");
				setEnabled(false);
			}
			return;
		}
		hold(pick);
		long now = System.nanoTime();
		bad.values().removeIf(until -> now > until);
		if (spot == null || !usable(spot)) {
			spot = findSpot();
			forget();
			if (spot == null) {
				state = "no room";
				return;
			}
		}
		if (why == null) state = "";
		face = nearestFace(spot);
		// Obsidian from it is proof enough, however soon: a 26.3 server finishes a dig that's stopped at once
		if (!open && digStart != 0 && !isChest(spot) && lastDrop > digStart) opened();
		if (open && fast() && why == null) instantly(now);
		else if (isChest(spot)) dig(now, pick);
		else if (why == null) placeNext(now);
	}

	/** The first chest, or every one when they're dug in full. */
	private void placeNext(long now) {
		if (open) {
			// That one's done
			forget();
		}
		if (digStart != 0 && now - lastPlace > SECOND / 2 + 2 * ping()) {
			// It never showed up, so there was nothing to dig
			giveUp(now);
			return;
		}
		if (now - lastPlace < SECOND / 10 + ping() || !FastBreak.canStart()) return;
		if (!place()) {
			giveUp(now);
			return;
		}
		lastPlace = now;
		if (isChest(spot)) perTick = MineSpeed.perTick(spot, mc.player.getMainHandItem(), true);
		start(now);
	}

	private void start(long now) {
		starting = true;
		try {
			FastBreak.start(spot, face, fast());
		} finally {
			starting = false;
		}
		digStart = lastStop = now;
		readySince = 0;
		unanswered = 0;
	}

	/** There's a chest in the spot: dig it, or break it if it's far enough along. */
	private void dig(long now, int pick) {
		perTick = MineSpeed.perTick(spot, mc.player.getInventory().getItem(pick), true);
		if (digStart == 0) {
			if (FastBreak.canStart()) start(now);
			return;
		}
		boolean settled = heldSlot == pick && ticks(heldSince) >= 2;
		if (!settled) return;
		if (fast()) {
			if (perTick * (Math.max(ticks(digStart), (now - digStart) * 20.0 / SECOND) + 2) < STOP_AT || now - lastStop < SECOND / 22) return;
			if (perTick * ticks(digStart) >= STOP_AT && readySince == 0) readySince = now;
			if (readySince != 0 && ++unanswered > 12 && now - readySince > SECOND * 6 / 10 + 2 * ping()) {
				FemboyWare.LOGGER.info("EChest Farmer: a chest at {} didn't break after {} STOPs, {} ms", spot.toShortString(), unanswered, (now - digStart) / 1_000_000);
				FastBreak.refused();
				forget();
				return;
			}
			lastStop = now;
			FastBreak.stop(spot, face, true);
			return;
		}
		if (now - Math.max(digStart, lastStop) < FastBreak.fullTime(perTick) || perTick * ticks(digStart) < STOP_AT) return;
		if (++unanswered > 4) {
			giveUp(now);
			return;
		}
		lastStop = now;
		FastBreak.stop(spot, face, false);
	}

	/** A chest down and broken in one go. */
	private void instantly(long now) {
		// Kept to time over several ticks, as those don't come exactly 50 ms apart
		long gap = (long) (SECOND / speed.get());
		if (now < due - SECOND / 100) return;
		due = Math.max(due + gap, now - gap / 2);
		// Seen standing, it's one the server has told us about since breaking it. If it did stay up, the break below gets it
		if (isChest(spot)) mc.level.setBlock(spot, Blocks.AIR.defaultBlockState(), 2 | 16);
		// Nothing's come of the last few: it only looks like they're going
		if (goes >= 8 && now - lastDrop > SECOND + 2 * ping()) {
			FemboyWare.LOGGER.info("EChest Farmer: {} instant breaks at {} with nothing to show for it", goes, spot.toShortString());
			FastBreak.refused();
			forget();
			return;
		}
		if (!place()) {
			giveUp(now);
			return;
		}
		lastPlace = lastStop = now;
		readySince = 0;
		unanswered = 0;
		goes++;
		FastBreak.stop(spot, face, true);
		// It's gone again by the time the server says anything: the next one can go down now
		if (isChest(spot)) mc.level.setBlock(spot, Blocks.AIR.defaultBlockState(), 2 | 16);
	}

	@Override
	public void onBlockUpdate(BlockPos pos, BlockState block) {
		if (spot == null || !pos.equals(spot) || !block.isAir() || digStart == 0 || open) return;
		// Only if it had time to be dug: a place the server refused goes back to air as well
		if (perTick > 0 && perTick * (ticks(digStart) + 3) >= STOP_AT && lastDropSince(digStart)) opened();
	}

	private boolean lastDropSince(long time) {
		return lastDrop > time || unanswered > 0;
	}

	private void opened() {
		stuck = 0;
		open = true;
		goes = 0;
		unanswered = 0;
		readySince = 0;
		if (fast() && (System.nanoTime() - digStart) * 20.0 / SECOND * perTick < 0.95) FastBreak.worked();
	}

	private void giveUp(long now) {
		if (isChest(spot) && ++stuck < 4) {
			forget();
			return;
		}
		stuck = 0;
		bad.put(spot, now + 5 * SECOND);
		spot = null;
		forget();
	}

	private boolean fast() {
		return instant.get() && !FastBreak.careful();
	}

	/** Sneaks up to the spot's side of the block you're on: obsidian's picked up from a block off, and it spreads. */
	@Override
	public void onInput() {
		if (nullCheck() || !mc.player.onGround()) return;
		Input keys = mc.player.input.keyPresses;
		if (keys.forward() || keys.backward() || keys.left() || keys.right() || keys.jump()) {
			// You're off somewhere: it can stay lying there
			if (lying != null) collectSince = 1;
			return;
		}
		if (lying != null) {
			walk(lying.getX() - mc.player.getX(), lying.getZ() - mc.player.getZ(), false);
			return;
		}
		if (!lean.get() || spot == null) return;
		BlockPos on = mc.player.blockPosition();
		double dx = edge(spot.getX() - on.getX(), mc.player.getX() - on.getX()), dz = edge(spot.getZ() - on.getZ(), mc.player.getZ() - on.getZ());
		if (Math.hypot(dx, dz) >= 0.05) walk(dx, dz, true);
	}

	/** Presses whichever of WASD go that way from how you're facing. */
	private static void walk(double dx, double dz, boolean sneak) {
		double far = Math.max(0.01, Math.hypot(dx, dz));
		double yaw = Math.toRadians(mc.player.getYRot());
		double ahead = (-Math.sin(yaw) * dx + Math.cos(yaw) * dz) / far, left = (Math.cos(yaw) * dx + Math.sin(yaw) * dz) / far;
		boolean w = ahead > 0.38, s = ahead < -0.38, a = left > 0.38, d = left < -0.38;
		mc.player.input.keyPresses = new Input(w, s, a, d, false, sneak, false);
		((InputAccessor) mc.player.input).femboyware$setMovementVector(new Vec2(a ? 1 : d ? -1 : 0, w ? 1 : s ? -1 : 0).normalized());
	}

	/** The nearest obsidian out of reach there's a level way to over solid ground, or null. */
	private static ItemEntity nextLying() {
		ItemEntity best = null;
		double least = 5;
		for (ItemEntity item : mc.level.getEntitiesOfClass(ItemEntity.class, mc.player.getBoundingBox().inflate(4.5, 1, 4.5))) {
			double far = Math.hypot(item.getX() - mc.player.getX(), item.getZ() - mc.player.getZ());
			if (!item.getItem().is(Items.OBSIDIAN) || !item.isAlive() || far >= least || !level(item, far)) continue;
			least = far;
			best = item;
		}
		return best;
	}

	private static boolean level(ItemEntity item, double far) {
		for (double t = 0; t <= 1; t += 0.2 / Math.max(0.2, far)) {
			BlockPos at = BlockPos.containing(Mth.lerp(t, mc.player.getX(), item.getX()), mc.player.getY() + 0.1, Mth.lerp(t, mc.player.getZ(), item.getZ()));
			BlockPos under = at.below();
			if (!mc.level.getBlockState(under).isFaceSturdy(mc.level, under, Direction.UP)) return false;
			for (BlockPos body : new BlockPos[] {at, at.above()}) {
				BlockState state = mc.level.getBlockState(body);
				if (!state.getCollisionShape(mc.level, body).isEmpty() || !state.getFluidState().isEmpty()) return false;
			}
		}
		return true;
	}

	/** How far to go on one axis, from where you are on your block (0 to 1), to be up against the side the spot's on. */
	private static double edge(int side, double at) {
		return side == 0 ? 0 : (side > 0 ? 0.7 : 0.3) - at;
	}

	// ---------------------------------------------------------------- when

	/** Why there's nothing to do, or null. */
	private String finished() {
		if (InventoryUtil.count(stack -> stack.is(Items.ENDER_CHEST)) <= keep.getInt()) return "out of ender chests";
		int coming = coming();
		if (stopAt.getInt() > 0 && obsidian() + coming >= stopAt.getInt()) return obsidian() + coming + " obsidian";
		if (room() - coming < PER_CHEST) return "inventory full";
		return null;
	}

	private static int obsidian() {
		return InventoryUtil.count(stack -> stack.is(Items.OBSIDIAN));
	}

	/** Obsidian broken but not picked up yet. */
	private int coming() {
		int coming = 0;
		for (ItemEntity item : mc.level.getEntitiesOfClass(ItemEntity.class, mc.player.getBoundingBox().inflate(3))) if (item.getItem().is(Items.OBSIDIAN)) coming += item.getItem().getCount();
		return coming + (open ? (int) Math.ceil(ping() * speed.get() / SECOND) * PER_CHEST : 0);
	}

	private static int room() {
		int room = 0;
		for (int slot = 0; slot < 36; slot++) {
			ItemStack stack = mc.player.getInventory().getItem(slot);
			if (stack.isEmpty()) room += 64;
			else if (stack.is(Items.OBSIDIAN)) room += 64 - stack.getCount();
		}
		return room;
	}

	/** Your hands are needed for something else. */
	private boolean busy() {
		if (mc.player.isUsingItem() && mc.player.getUsedItemHand() == InteractionHand.MAIN_HAND) state = "eating";
		else if (FemboyWare.getModules().get(AutoMineModule.class).isDigging()) state = "Auto Mine's digging";
		else if (mc.gameMode.isDestroying()) state = "you're mining";
		else return false;
		forget();
		return true;
	}

	private static double ticks(long since) {
		return since == 0 ? 0 : (System.nanoTime() - since) * 20.0 / SECOND * TickRate.getTps() / 20;
	}

	private static long ping() {
		var info = mc.getConnection().getPlayerInfo(mc.player.getUUID());
		return (info == null ? 0 : Mth.clamp(info.getLatency(), 0, 1000)) * 1_000_000L;
	}

	// ---------------------------------------------------------------- hands

	/** The fastest pickaxe that gives obsidian: with Silk Touch you'd only get the chest back. */
	private static int pickaxe() {
		int best = -1;
		float fastest = 0;
		for (int slot = 0; slot < 9; slot++) {
			ItemStack stack = mc.player.getInventory().getItem(slot);
			if (!stack.is(net.minecraft.tags.ItemTags.PICKAXES) || InventoryUtil.getEnchantmentLevel(stack, Enchantments.SILK_TOUCH) > 0) continue;
			if (stack.getMaxDamage() - stack.getDamageValue() <= 10) continue;
			float speed = stack.getDestroySpeed(Blocks.ENDER_CHEST.defaultBlockState()) + (float) Math.pow(InventoryUtil.getEnchantmentLevel(stack, Enchantments.EFFICIENCY), 2);
			if (speed <= fastest) continue;
			fastest = speed;
			best = slot;
		}
		return best;
	}

	private void hold(int slot) {
		int selected = mc.player.getInventory().getSelectedSlot();
		if (heldSlot == slot && selected == slot) return;
		if (returnSlot == -1 && selected != slot) returnSlot = selected;
		heldSlot = slot;
		heldSince = System.nanoTime();
		if (selected != slot) InventoryUtil.select(slot);
	}

	private void putAway() {
		if (returnSlot != -1 && mc.player.getInventory().getSelectedSlot() == heldSlot) InventoryUtil.select(returnSlot);
		returnSlot = heldSlot = -1;
	}

	private boolean place() {
		BlockHitResult click = click(spot);
		if (click == null) return false;
		boolean off = mc.player.getOffhandItem().is(Items.ENDER_CHEST);
		int slot = off ? -1 : InventoryUtil.findHotbar(stack -> stack.is(Items.ENDER_CHEST));
		if (!off && slot < 0) {
			state = "no chests in your hotbar";
			return true;
		}
		InteractionHand hand = off ? InteractionHand.OFF_HAND : InteractionHand.MAIN_HAND;
		if (rotate.get()) {
			Rotation look = Rotation.between(mc.player.getEyePosition(), click.getLocation());
			if (!FemboyWare.getRotations().isFacing(look, 2)) {
				mc.getConnection().send(new ServerboundMovePlayerPacket.Rot(look.yaw(), look.pitch(), mc.player.onGround(), mc.player.horizontalCollision));
				FemboyWare.getRotations().notePacketRotation(look);
			}
		}
		Runnable use = () -> {
			mc.gameMode.useItemOn(mc.player, hand, click);
			mc.player.swing(hand);
		};
		if (off) use.run();
		else InventoryUtil.withSlot(slot, SwitchMode.SILENT, use);
		return true;
	}

	// ---------------------------------------------------------------- where

	private static boolean isChest(BlockPos pos) {
		return mc.level.getBlockState(pos).is(Blocks.ENDER_CHEST);
	}

	private boolean usable(BlockPos pos) {
		if (bad.containsKey(pos) || mc.player.getBoundingBox().intersects(new AABB(pos).deflate(0.07))) return false;
		// Obsidian's picked up from about a block off
		if (Math.abs(pos.getX() + 0.5 - mc.player.getX()) > 1.6 || Math.abs(pos.getZ() + 0.5 - mc.player.getZ()) > 1.6) return false;
		if (pos.getY() < Mth.floor(mc.player.getY()) - 1 || pos.getY() > mc.player.getY() + 2.5) return false;
		if (isChest(pos)) return pos.equals(spot);
		BlockState there = mc.level.getBlockState(pos);
		return there.canBeReplaced() && there.getFluidState().isEmpty() && !blocked(pos) && click(pos) != null;
	}

	/** Somebody or something a chest can't go down on. Leaning against where it goes isn't: a chest is a little narrower than a block. */
	private static boolean blocked(BlockPos pos) {
		for (net.minecraft.world.entity.Entity entity : mc.level.getEntities(null, new AABB(pos).deflate(0.07))) {
			if (entity.isAlive() && !(entity instanceof ItemEntity) && !(entity instanceof net.minecraft.world.entity.ExperienceOrb)) return true;
		}
		return false;
	}

	/** The spot next to you the obsidian's easiest to pick up from. */
	private BlockPos findSpot() {
		BlockPos feet = BlockPos.containing(mc.player.getX(), mc.player.getY() + 0.2, mc.player.getZ());
		// Not where your own walls go
		Set<BlockPos> walls = FemboyWare.isEnabled(SelfTrapModule.class) || FemboyWare.isEnabled(SurroundModule.class) ? TrapModule.trapPositions(mc.player, true, true) : Set.of();
		BlockPos best = null;
		double least = Double.MAX_VALUE;
		for (BlockPos at : BlockPos.betweenClosed(feet.offset(-2, 0, -2), feet.offset(2, 2, 2))) {
			if (walls.contains(at) || !usable(at)) continue;
			double far = Math.hypot(at.getX() + 0.5 - mc.player.getX(), at.getZ() + 0.5 - mc.player.getZ());
			double cost = far + (at.getY() - feet.getY()) * 0.7 + (mc.level.getBlockState(at.below()).canBeReplaced() ? 2 : 0);
			if (cost >= least) continue;
			least = cost;
			best = at.immutable();
		}
		return best;
	}

	/** Where to click for a chest to go there: a side facing you, in reach, of something that doesn't open when clicked. */
	private static BlockHitResult click(BlockPos pos) {
		Vec3 eyes = mc.player.getEyePosition();
		BlockHitResult best = null;
		double least = Double.MAX_VALUE;
		for (Direction side : Direction.values()) {
			BlockPos against = pos.relative(side);
			BlockState state = mc.level.getBlockState(against);
			if (state.canBeReplaced() || state.getShape(mc.level, against).isEmpty() || state.getBlock() instanceof BaseEntityBlock || state.getBlock() instanceof BedBlock
				|| state.is(Blocks.RESPAWN_ANCHOR) || state.getMenuProvider(mc.level, against) != null) continue;
			Direction clicked = side.getOpposite();
			Vec3 middle = BlockUtil.faceCenter(against, clicked);
			Vec3 to = eyes.subtract(middle);
			if (to.x * clicked.getStepX() + to.y * clicked.getStepY() + to.z * clicked.getStepZ() <= 0.05) continue;
			if (eyes.distanceTo(BlockUtil.closestPoint(new AABB(against), eyes)) > REACH || to.lengthSqr() >= least) continue;
			least = to.lengthSqr();
			best = new BlockHitResult(middle, clicked, against, false);
		}
		return best;
	}

	private static Direction nearestFace(BlockPos pos) {
		Vec3 eyes = mc.player.getEyePosition();
		Direction best = Direction.UP;
		double least = Double.MAX_VALUE;
		for (Direction side : Direction.values()) {
			double far = eyes.distanceToSqr(BlockUtil.faceCenter(pos, side));
			if (far >= least) continue;
			least = far;
			best = side;
		}
		return best;
	}

	@Override
	public void onRender3D(Render3DEvent event) {
		if (!render.get() || spot == null) return;
		float done = open ? 1 : Mth.clamp((float) (perTick * ticks(digStart)) / (fast() ? STOP_AT : 1), 0, 1);
		RenderUtil.drawBox(event, new AABB(spot), 0, color.withAlpha(255), 2, true);
		RenderUtil.drawBox(event, new AABB(spot).deflate(0.5 * (1 - done)), color.get(), 0, 1.5f, true);
		RenderUtil.drawText(event, state.isEmpty() ? obsidian() + " obsidian" : state, Vec3.atCenterOf(spot).add(0, 0.8, 0), 0xFFFFFFFF, 0.3f);
	}
}
