package dev.femboyware.module.donut;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.reflect.TypeToken;
import dev.femboyware.FemboyWare;
import dev.femboyware.event.Render3DEvent;
import dev.femboyware.manager.WaypointManager;
import dev.femboyware.module.Category;
import dev.femboyware.module.Module;
import dev.femboyware.module.utility.AutoToolModule;
import dev.femboyware.setting.BoolSetting;
import dev.femboyware.setting.ColorSetting;
import dev.femboyware.setting.NumberSetting;
import dev.femboyware.util.ChatUtil;
import dev.femboyware.util.InventoryUtil;
import dev.femboyware.util.KeyUtil;
import dev.femboyware.util.Mc;
import dev.femboyware.util.RenderUtil;
import dev.femboyware.util.Rotation;
import java.io.IOException;
import java.lang.reflect.Type;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.protocol.game.ServerboundPlayerActionPacket;
import net.minecraft.tags.FluidTags;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.SpawnerBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

/**
 * A beacon beam on every mob spawner, coloured by its mob and labelled with its type. Spawners it
 * has seen are saved per server and dimension, so their beams stay up after their chunks unload
 * (from a friend's Meteor addon, with their permission). Spawner Mine breaks spawners in reach with
 * your silk touch pickaxe while crouching (DonutSMP then takes the whole stack), looking at each
 * one and digging out the blocks in front of it first. It only mines while there's nothing better
 * to grab: it waits while Armor Stand Grab, Loot Drop or Barrel Grab has elytras, dragon heads,
 * netherite or a container in front of it.
 */
public class SpawnerBeamModule extends Module {
	private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
	private static final Type FILE_TYPE = new TypeToken<Map<String, Map<String, String>>>() {}.getType();
	private static final String UNKNOWN = "Unknown";
	/** Rotation priority: the same as Loot Drop's, above idle look modules, below combat. */
	private static final int ROTATION_PRIORITY = 80;
	/** Ticks between one block breaking and the next starting, as the game waits. */
	private static final int BREAK_COOLDOWN_TICKS = 6;
	/** Longest it waits on other modules in a row before mining anyway (a stand that never gives). */
	private static final long MAX_WAIT_MILLIS = 10_000;

	private final BoolSetting showLabel = add(new BoolSetting("Show Spawner Type", "Show the spawner type above each spawner", true));
	private final NumberSetting labelScale = add(new NumberSetting("Text Size", "Size of the text", 1.2, 0.5, 4.0, 0.1)).visibleWhen(showLabel::get);
	private final ColorSetting labelColor = add(new ColorSetting("Text Color", "Color of the text", 0xFFFFFFFF)).visibleWhen(showLabel::get);
	private final BoolSetting mine = add(new BoolSetting("Spawner Mine", "Mine spawners in reach with your silk touch pickaxe, once there's nothing better to grab (only while there's room for them)", true));
	private final BoolSetting crouchMine = add(new BoolSetting("Crouch Mine", "Crouch while mining a spawner: on DonutSMP that breaks the whole stack at once", true)).visibleWhen(mine::get);
	private final BoolSetting digThrough = add(new BoolSetting("Dig Through", "Mine the blocks in front of a spawner first, with your best tool", true)).visibleWhen(mine::get);
	private final NumberSetting mineRange = add(new NumberSetting("Mine Range", "How far to mine from (vanilla reach is 4.5)", 4.5, 1, 4.5, 0.1)).visibleWhen(mine::get);
	private final NumberSetting turnSpeed = add(new NumberSetting("Turn Speed", "Most degrees to turn each tick when looking at a spawner or block", 30, 10, 90, 1)).visibleWhen(mine::get);

	/** What to mine and where to look: the spawner itself, or a block in front of it. */
	private record Plan(BlockPos spawner, Vec3 aim, BlockPos blocker) {}

	/** A block being mined: a spawner, or a block in front of one. */
	private static final class Break {
		final BlockPos pos;
		final Direction side;
		final Vec3 aim;
		final boolean spawner;
		final int tool;
		final int start;
		int heldSince;
		int offTarget;
		int finishedAt = -1;

		Break(BlockPos pos, Direction side, Vec3 aim, boolean spawner, int tool, int start) {
			this.pos = pos;
			this.side = side;
			this.aim = aim;
			this.spawner = spawner;
			this.tool = tool;
			this.start = start;
		}
	}

	private Map<String, Map<String, String>> saved = new HashMap<>();
	private final Map<BlockPos, String> known = new LinkedHashMap<>();
	/** Mob ids of the spawners seen this session, for their beam colour. */
	private final Map<BlockPos, String> mobIds = new HashMap<>();
	private String currentKey;
	private boolean dirty;
	private int saveTimer;

	private final Random random = new Random();
	/** Blocks the server wouldn't let us break (claims, protection): left alone. */
	private final Set<BlockPos> unbreakable = new HashSet<>();
	private final Map<BlockPos, Integer> breakFails = new HashMap<>();
	private Break breaking;
	private BlockPos current;
	private long nextActionAt;
	private long waitingSince = -1;
	private boolean crouching;
	private int crouchSince;
	/** The slot you held before the module first changed it, put back once it's idle. */
	private int originalSlot = -1;
	private int idleTicks;

	public SpawnerBeamModule() {
		super("Spawner Beam", "Beacon beams on spawners coloured by their mob, and mines them with silk touch once there's nothing better to grab", Category.ESP);
	}

	@Override
	protected void onEnable() {
		loadFile();
		currentKey = null;
		known.clear();
		mobIds.clear();
		idleTicks = 0;
		waitingSince = -1;
	}

	@Override
	protected void onDisable() {
		saveFile();
		known.clear();
		mobIds.clear();
		currentKey = null;
		if (breaking != null && breaking.finishedAt < 0 && mc.getConnection() != null) sendAction(breaking, ServerboundPlayerActionPacket.Action.ABORT_DESTROY_BLOCK);
		breaking = null;
		if (mc.player != null) {
			releaseCrouch();
			restoreSlot();
		}
		crouching = false;
		current = null;
		unbreakable.clear();
		breakFails.clear();
	}

	@Override
	public void onTick() {
		if (mc.level == null || mc.player == null) return;
		String key = worldKey();
		if (key == null) return;
		if (!key.equals(currentKey)) {
			saveFile();
			currentKey = key;
			known.clear();
			mobIds.clear();
			Map<String, String> map = saved.get(key);
			if (map != null) {
				for (Map.Entry<String, String> e : map.entrySet()) {
					BlockPos pos = parsePos(e.getKey());
					if (pos != null) known.put(pos, e.getValue());
				}
			}
		}

		int chunks = mc.options.renderDistance().get() + 1;
		int cx = Mc.chunkX(mc.player.chunkPosition()), cz = Mc.chunkZ(mc.player.chunkPosition());
		for (int dx = -chunks; dx <= chunks; dx++) {
			for (int dz = -chunks; dz <= chunks; dz++) {
				if (!mc.level.getChunkSource().hasChunk(cx + dx, cz + dz)) continue;
				LevelChunk chunk = mc.level.getChunk(cx + dx, cz + dz);
				for (BlockEntity blockEntity : chunk.getBlockEntities().values()) {
					if (!(blockEntity instanceof SpawnerBlockEntity spawner)) continue;
					BlockPos pos = blockEntity.getBlockPos().immutable();
					Entity mob = spawner.getSpawner().getOrCreateDisplayEntity(mc.level, pos);
					String type = mob == null ? UNKNOWN : mob.getType().getDescription().getString();
					if (mob != null) mobIds.put(pos, BuiltInRegistries.ENTITY_TYPE.getKey(mob.getType()).getPath());
					String old = known.get(pos);
					if (old == null || !type.equals(UNKNOWN) && !type.equals(old)) {
						known.put(pos, type);
						dirty = true;
					}
				}
			}
		}

		Iterator<BlockPos> it = known.keySet().iterator();
		while (it.hasNext()) {
			BlockPos pos = it.next();
			if (mc.level.getChunkSource().hasChunk(pos.getX() >> 4, pos.getZ() >> 4) && !mc.level.getBlockState(pos).is(Blocks.SPAWNER)) {
				it.remove();
				mobIds.remove(pos);
				dirty = true;
			}
		}

		if (dirty && ++saveTimer >= 100) saveFile();

		tickMining();
	}

	// ---------------------------------------------------------------- mining

	private void tickMining() {
		LootDropModule lootDrop = FemboyWare.getModules().get(LootDropModule.class);
		boolean stop = !mine.get() || Mc.screen() != null || mc.player.containerMenu != mc.player.inventoryMenu
			|| lootDrop != null && lootDrop.minesSpawners();
		if (stop) {
			// Loot Drop's own Spawner Mine has spawners, and nothing gets mined behind a menu
			if (breaking != null && breaking.finishedAt < 0) abortBreak();
			return;
		}
		long now = System.currentTimeMillis();
		if (betterToGrab()) {
			if (waitingSince < 0) waitingSince = now;
			if (now - waitingSince < MAX_WAIT_MILLIS) {
				// A break that's landing is let finish; one still going is let go of for the loot
				if (breaking != null && breaking.finishedAt < 0) abortBreak();
				else if (breaking != null) continueBreak();
				return;
			}
		} else {
			waitingSince = -1;
		}

		if (breaking != null) {
			idleTicks = 0;
			continueBreak();
			return;
		}
		if (now < nextActionAt) return;
		Plan plan = choose();
		if (plan == null) {
			current = null;
			if (++idleTicks == 40) restoreSlot();
			return;
		}
		idleTicks = 0;
		current = plan.spawner;
		lookAt(plan.aim);
		act(plan);
	}

	/**
	 * Whether there's something better than a spawner to get first: a stand Armor Stand Grab is
	 * taking from, loot Loot Drop is on, or a container Barrel Grab is opening or emptying.
	 */
	private boolean betterToGrab() {
		var modules = FemboyWare.getModules();
		ArmorStandGrabModule standGrab = modules.get(ArmorStandGrabModule.class);
		LootDropModule lootDrop = modules.get(LootDropModule.class);
		BarrelGrabModule barrelGrab = modules.get(BarrelGrabModule.class);
		return standGrab != null && standGrab.busy() || lootDrop != null && lootDrop.busy() || barrelGrab != null && barrelGrab.busy();
	}

	/** The nearest spawner that can be mined from here, and how; null if none can. */
	private Plan choose() {
		if (silkPickaxe() < 0 || !roomForSpawner()) return null;
		Vec3 eyes = mc.player.getEyePosition();
		List<BlockPos> candidates = new ArrayList<>();
		for (BlockPos pos : known.keySet()) {
			if (unbreakable.contains(pos) || !mc.level.getBlockState(pos).is(Blocks.SPAWNER)) continue;
			if (distanceTo(new AABB(pos), eyes) > mineReach()) continue;
			candidates.add(pos);
		}
		// The one being worked on stays first, so the look doesn't flick between two
		candidates.sort(Comparator.<BlockPos>comparingInt(pos -> pos.equals(current) ? 0 : 1)
			.thenComparingDouble(pos -> Vec3.atCenterOf(pos).distanceToSqr(eyes)));
		for (BlockPos pos : candidates) {
			Plan plan = plan(pos);
			if (plan != null) return plan;
		}
		return null;
	}

	/** Where to look to mine {@code spawner}, and what to dig first; null if it can't be got at from here. */
	private Plan plan(BlockPos spawner) {
		Vec3 eyes = mc.player.getEyePosition();
		Vec3 aim = nearestPoint(new AABB(spawner).deflate(0.1), eyes);
		BlockHitResult hit = mc.level.clip(new ClipContext(eyes, aim, ClipContext.Block.OUTLINE, ClipContext.Fluid.NONE, mc.player));
		if (hit.getType() != HitResult.Type.BLOCK || hit.getBlockPos().equals(spawner)) return new Plan(spawner, aim, null);
		return blockerPlan(spawner, hit.getBlockPos(), hit.getLocation());
	}

	/**
	 * A plan to mine {@code blocker} on the way to {@code spawner}, if it may be mined. It's looked at
	 * where the line of sight meets it, nudged in; if another block is in front of that, that one goes first.
	 */
	private Plan blockerPlan(BlockPos spawner, BlockPos blocker, Vec3 at) {
		Vec3 eyes = mc.player.getEyePosition();
		for (int i = 0; i < 4; i++) {
			if (!digThrough.get() || !mineable(blocker)) return null;
			Vec3 point = at != null ? at : nearestPoint(new AABB(blocker).deflate(0.1), eyes);
			Vec3 aim = point.add(point.subtract(eyes).normalize().scale(0.05));
			BlockHitResult hit = mc.level.clip(new ClipContext(eyes, aim, ClipContext.Block.OUTLINE, ClipContext.Fluid.NONE, mc.player));
			if (hit.getType() != HitResult.Type.BLOCK || hit.getBlockPos().equals(blocker)) return new Plan(spawner, aim, blocker);
			blocker = hit.getBlockPos();
			at = hit.getLocation();
		}
		return null;
	}

	/** Whether a block in the way may be mined: breakable, in vanilla reach, not loot, and not letting lava in. */
	private boolean mineable(BlockPos pos) {
		BlockState state = mc.level.getBlockState(pos);
		if (state.isAir() || unbreakable.contains(pos) || state.getDestroySpeed(mc.level, pos) < 0) return false;
		if (state.is(Blocks.SPAWNER) || mc.level.getBlockEntity(pos) != null && LootDropModule.isLootContainer(mc.level.getBlockEntity(pos))) return false;
		if (pos.equals(mc.player.blockPosition().below())) return false;
		if (distanceTo(new AABB(pos), mc.player.getEyePosition()) > mineReach()) return false;
		for (Direction direction : Direction.values()) {
			if (mc.level.getFluidState(pos.relative(direction)).is(FluidTags.LAVA)) return false;
		}
		return true;
	}

	/** Starts mining once the server has our look on the block; otherwise the turn carries on next tick. */
	private void act(Plan plan) {
		if (plan.blocker != null) {
			BlockHitResult hit = lookBlock(mineReach());
			if (hit.getType() == HitResult.Type.BLOCK && hit.getBlockPos().equals(plan.blocker)) startBreak(plan.blocker, hit, false);
			return;
		}
		int pick = silkPickaxe();
		if (pick >= Inventory.SELECTION_SIZE) {
			// In the inventory: bring it down to the hotbar first, while you stand still
			int hotbar = worstHotbar();
			if (hotbar >= 0 && canClickInventory()) {
				InventoryUtil.swapWithHotbar(pick, hotbar);
				delay(180);
			}
			return;
		}
		BlockHitResult hit = lookBlock(mineReach());
		if (hit.getType() == HitResult.Type.BLOCK && hit.getBlockPos().equals(plan.spawner)) startBreak(plan.spawner, hit, true);
	}

	private void lookAt(Vec3 point) {
		float speed = (float) (turnSpeed.get() * (0.85 + random.nextDouble() * 0.3));
		FemboyWare.getRotations().request(Rotation.between(mc.player.getEyePosition(), point), ROTATION_PRIORITY, speed, false);
	}

	/** The block the server's look lands on within {@code reach}. */
	private BlockHitResult lookBlock(double reach) {
		Vec3 eyes = mc.player.getEyePosition();
		Vec3 look = FemboyWare.getRotations().getServerRotation().toVector();
		return mc.level.clip(new ClipContext(eyes, eyes.add(look.scale(reach)), ClipContext.Block.OUTLINE, ClipContext.Fluid.NONE, mc.player));
	}

	/** Waits roughly {@code millis}, give or take a fifth, before the next action. */
	private void delay(double millis) {
		nextActionAt = System.currentTimeMillis() + (long) (millis * (0.8 + random.nextDouble() * 0.4));
	}

	/** Starts mining {@code pos} from the face the look lands on, holding the right tool. */
	private void startBreak(BlockPos pos, BlockHitResult hit, boolean spawner) {
		BlockState state = mc.level.getBlockState(pos);
		int tool = spawner ? silkPickaxe() : FemboyWare.getModules().get(AutoToolModule.class).bestSlot(state);
		if (tool < 0 || tool >= Inventory.SELECTION_SIZE) tool = mc.player.getInventory().getSelectedSlot();
		boolean switched = mc.player.getInventory().getSelectedSlot() != tool;
		if (switched) selectSlot(tool);
		breaking = new Break(pos, hit.getDirection(), hit.getLocation(), spawner, tool, mc.player.tickCount);
		breaking.heldSince = switched ? mc.player.tickCount : mc.player.tickCount - 2;
		if (spawner && crouchMine.get()) holdCrouch();
		sendAction(breaking, ServerboundPlayerActionPacket.Action.START_DESTROY_BLOCK);
		mc.player.swing(InteractionHand.MAIN_HAND);
	}

	/**
	 * Carries on mining: looking at the block, swinging every tick, the tool in hand. The finish
	 * goes only once the break is surely done (with room to spare for a spawner): a finish that
	 * comes too early makes the server finish the break itself later, with whatever is in hand by
	 * then, and a spawner broken without silk touch is lost.
	 */
	private void continueBreak() {
		Break b = breaking;
		lookAt(b.aim);
		boolean there = b.spawner ? mc.level.getBlockState(b.pos).is(Blocks.SPAWNER) : !mc.level.getBlockState(b.pos).isAir();
		if (b.finishedAt >= 0) {
			if (crouching) mc.options.keyShift.setDown(true);
			if (there && mc.player.tickCount - b.finishedAt < 40) return;
			if (there && breakFails.merge(b.pos, 1, Integer::sum) >= 2) unbreakable.add(b.pos);
			endBreak(BREAK_COOLDOWN_TICKS);
			return;
		}
		if (!there) {
			// Gone already: broken at the first hit, or by someone else
			endBreak(BREAK_COOLDOWN_TICKS);
			return;
		}
		if (distanceTo(new AABB(b.pos), mc.player.getEyePosition()) > mineReach() || mc.player.getInventory().getSelectedSlot() != b.tool && !restoreTool(b)) {
			abortBreak();
			return;
		}
		// Looking away for long breaks the dig, as letting go of the mouse would
		BlockHitResult hit = lookBlock(mineReach());
		if (hit.getType() != HitResult.Type.BLOCK || !hit.getBlockPos().equals(b.pos)) {
			if (++b.offTarget > 5) {
				abortBreak();
				return;
			}
		} else {
			b.offTarget = 0;
		}
		mc.player.swing(InteractionHand.MAIN_HAND);
		if (mc.player.tickCount - b.heldSince < 2) return;
		if (b.spawner && crouchMine.get() && !holdCrouch()) return;
		float perTick = mc.level.getBlockState(b.pos).getDestroyProgress(mc.player, mc.level, b.pos);
		if (perTick * (mc.player.tickCount - b.start + 1) < (b.spawner ? 1.25f : 1.0f)) return;
		sendAction(b, ServerboundPlayerActionPacket.Action.STOP_DESTROY_BLOCK);
		b.finishedAt = mc.player.tickCount;
	}

	/** Puts the tool back in hand if something else took the slot; false if it can't. */
	private boolean restoreTool(Break b) {
		ItemStack stack = mc.player.getInventory().getItem(b.tool);
		if (b.spawner && (!stack.is(ItemTags.PICKAXES) || InventoryUtil.getEnchantmentLevel(stack, Enchantments.SILK_TOUCH) == 0)) return false;
		selectSlot(b.tool);
		b.heldSince = mc.player.tickCount;
		return true;
	}

	private void abortBreak() {
		sendAction(breaking, ServerboundPlayerActionPacket.Action.ABORT_DESTROY_BLOCK);
		endBreak(2);
	}

	private void endBreak(int cooldownTicks) {
		releaseCrouch();
		breaking = null;
		nextActionAt = System.currentTimeMillis() + cooldownTicks * 50L + random.nextInt(80);
	}

	private void sendAction(Break b, ServerboundPlayerActionPacket.Action action) {
		mc.getConnection().send(new ServerboundPlayerActionPacket(action, b.pos, b.side));
	}

	/** Keeps crouch held for a spawner; true once the server has surely had it for a tick or two. */
	private boolean holdCrouch() {
		if (!crouching) {
			crouching = true;
			crouchSince = mc.player.tickCount;
		}
		mc.options.keyShift.setDown(true);
		if (!mc.player.isShiftKeyDown()) crouchSince = mc.player.tickCount;
		return mc.player.tickCount - crouchSince >= 2;
	}

	/** Lets go of crouch, unless you're holding it yourself. */
	private void releaseCrouch() {
		if (!crouching) return;
		crouching = false;
		KeyUtil.sync(mc.options.keyShift);
	}

	/** DonutSMP puts a mined spawner straight into your inventory: only mine with somewhere for it to go. */
	private boolean roomForSpawner() {
		Inventory inventory = mc.player.getInventory();
		for (int slot = 0; slot < Inventory.INVENTORY_SIZE; slot++) {
			ItemStack stack = inventory.getItem(slot);
			if (stack.isEmpty() || stack.is(Items.SPAWNER) && stack.getCount() < stack.getMaxStackSize()) return true;
		}
		return false;
	}

	/** The fastest silk touch pickaxe in the inventory (hotbar first), or -1. */
	private int silkPickaxe() {
		Inventory inventory = mc.player.getInventory();
		BlockState spawner = Blocks.SPAWNER.defaultBlockState();
		int best = -1;
		float bestSpeed = 0;
		for (int slot = 0; slot < Inventory.INVENTORY_SIZE; slot++) {
			ItemStack stack = inventory.getItem(slot);
			if (!stack.is(ItemTags.PICKAXES) || InventoryUtil.getEnchantmentLevel(stack, Enchantments.SILK_TOUCH) == 0) continue;
			float speed = stack.getDestroySpeed(spawner) + InventoryUtil.getEnchantmentLevel(stack, Enchantments.EFFICIENCY) + (slot < Inventory.SELECTION_SIZE ? 0.5f : 0);
			if (speed > bestSpeed) {
				best = slot;
				bestSpeed = speed;
			}
		}
		return best;
	}

	private double mineReach() {
		return Math.min(mineRange.get(), mc.player.blockInteractionRange());
	}

	/** Changes the held slot, remembering the one you had so it can be put back. */
	private void selectSlot(int slot) {
		if (originalSlot < 0) originalSlot = mc.player.getInventory().getSelectedSlot();
		InventoryUtil.select(slot);
	}

	private void restoreSlot() {
		if (originalSlot >= 0 && originalSlot != mc.player.getInventory().getSelectedSlot()) InventoryUtil.select(originalSlot);
		originalSlot = -1;
	}

	/**
	 * Whether inventory clicks look like a player's: a vanilla client can't click its inventory
	 * while walking (opening it lets go of the keys), so only when standing still.
	 */
	private boolean canClickInventory() {
		if (mc.player.containerMenu != mc.player.inventoryMenu || mc.player.isSprinting() || mc.player.isUsingItem()) return false;
		if (mc.options.keyUp.isDown() || mc.options.keyDown.isDown() || mc.options.keyLeft.isDown() || mc.options.keyRight.isDown() || mc.options.keyJump.isDown()) return false;
		return mc.player.getDeltaMovement().horizontalDistanceSqr() < 0.0025;
	}

	/** The hotbar slot holding the least valuable item (an empty one first), never a silk pickaxe. */
	private int worstHotbar() {
		Inventory inventory = mc.player.getInventory();
		int worst = -1, worstValue = Integer.MAX_VALUE;
		for (int slot = 0; slot < Inventory.SELECTION_SIZE; slot++) {
			ItemStack stack = inventory.getItem(slot);
			if (stack.is(ItemTags.PICKAXES) && InventoryUtil.getEnchantmentLevel(stack, Enchantments.SILK_TOUCH) > 0) continue;
			int value = LootDropModule.value(stack);
			if (value < worstValue) {
				worst = slot;
				worstValue = value;
			}
		}
		return worst;
	}

	private static double distanceTo(AABB box, Vec3 point) {
		return point.distanceTo(nearestPoint(box, point));
	}

	/** The point of {@code box} closest to {@code point}. */
	private static Vec3 nearestPoint(AABB box, Vec3 point) {
		return new Vec3(Math.clamp(point.x, box.minX, box.maxX), Math.clamp(point.y, box.minY, box.maxY), Math.clamp(point.z, box.minZ, box.maxZ));
	}

	// ---------------------------------------------------------------- drawing

	@Override
	public void onRender3D(Render3DEvent event) {
		if (mc.level == null || mc.player == null) return;
		if (breaking != null) {
			RenderUtil.drawBox(event, new AABB(breaking.pos), 0x30FF3030, 0xFFFF3030, 1.5f, true);
		}
		if (known.isEmpty()) return;
		double top = mc.level.getMinY() + mc.level.getHeight();
		Vec3 cam = event.camera().pos;
		for (Map.Entry<BlockPos, String> entry : known.entrySet()) {
			BlockPos pos = entry.getKey();
			if (!inRange(pos)) continue;
			int color = color(pos, entry.getValue());
			RenderUtil.drawBeaconBeam(event, Vec3.atBottomCenterOf(pos.above()), color, (float) Math.max(1, top - pos.getY() - 1));
			if (showLabel.get()) {
				Vec3 labelPos = new Vec3(pos.getX() + 0.5, pos.getY() + 1.6, pos.getZ() + 0.5);
				// Kept the same size on screen at any distance, like a nametag
				float scale = (float) (labelScale.get() * 0.4 * Math.max(1.0, cam.distanceTo(labelPos) / 6.0));
				RenderUtil.drawText(event, entry.getValue() + " Spawner", labelPos, labelColor.get(), scale);
			}
		}
	}

	/** The spawner's mob colour: from its id when it's been seen, else from its saved name. */
	private int color(BlockPos pos, String type) {
		String id = mobIds.get(pos);
		if (id == null) {
			if (type.equals(UNKNOWN)) return 0xFFAAAAAA;
			id = type.toLowerCase(Locale.ROOT).replace(' ', '_');
		}
		return LootDropModule.mobColor(id);
	}

	private boolean inRange(BlockPos pos) {
		double dx = pos.getX() + 0.5 - mc.player.getX();
		double dz = pos.getZ() + 0.5 - mc.player.getZ();
		double max = mc.options.renderDistance().get() * 16.0;
		return dx * dx + dz * dz <= max * max;
	}

	private String worldKey() {
		String name = WaypointManager.currentWorld();
		return name == null || name.isEmpty() || name.equals("unknown") ? null : name + "|" + mc.level.dimension().identifier();
	}

	private static BlockPos parsePos(String s) {
		try {
			String[] p = s.split(",");
			return new BlockPos(Integer.parseInt(p[0]), Integer.parseInt(p[1]), Integer.parseInt(p[2]));
		} catch (Exception e) {
			return null;
		}
	}

	private static Path file() {
		return FabricLoader.getInstance().getGameDir().resolve("femboyware").resolve("lootdrop-spawners.json");
	}

	private void loadFile() {
		saved = new HashMap<>();
		Path path = file();
		if (!Files.exists(path)) return;
		try {
			Map<String, Map<String, String>> loaded = GSON.fromJson(Files.readString(path), FILE_TYPE);
			if (loaded != null) saved = loaded;
		} catch (Exception e) {
			ChatUtil.info("Couldn't read the saved spawner list.");
		}
	}

	private void saveFile() {
		saveTimer = 0;
		if (!dirty) return;
		dirty = false;
		if (currentKey == null) return;
		Map<String, String> map = new LinkedHashMap<>();
		for (Map.Entry<BlockPos, String> e : known.entrySet()) {
			BlockPos p = e.getKey();
			map.put(p.getX() + "," + p.getY() + "," + p.getZ(), e.getValue());
		}
		if (map.isEmpty()) saved.remove(currentKey);
		else saved.put(currentKey, map);
		try {
			Files.createDirectories(file().getParent());
			Files.writeString(file(), GSON.toJson(saved, FILE_TYPE));
		} catch (IOException e) {
			ChatUtil.info("Couldn't save the spawner list.");
		}
	}
}
