package dev.femboyware.module.donut;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.reflect.TypeToken;
import dev.femboyware.FemboyWare;
import dev.femboyware.event.PacketEvent;
import dev.femboyware.manager.WaypointManager;
import dev.femboyware.module.Category;
import dev.femboyware.module.Module;
import dev.femboyware.setting.BoolSetting;
import dev.femboyware.setting.NumberSetting;
import dev.femboyware.util.ChatUtil;
import dev.femboyware.util.Mc;
import dev.femboyware.util.Rotation;
import java.io.IOException;
import java.lang.reflect.Type;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Random;
import net.fabricmc.loader.api.FabricLoader;
import java.util.concurrent.ThreadLocalRandom;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ServerboundUseItemOnPacket;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ChestMenu;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.inventory.ShulkerBoxMenu;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.BarrelBlock;
import net.minecraft.world.level.block.ChestBlock;
import net.minecraft.world.level.block.entity.BarrelBlockEntity;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.minecraft.world.level.block.entity.ShulkerBoxBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.ChestType;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

/**
 * Takes everything out of a barrel (and optionally chests and shulkers), the most valuable first,
 * then closes it. From a friend's Meteor addon, with their permission. Auto Open turns to the
 * nearest one in vanilla reach that you can see and opens it once the server has your look on it.
 * It only ever empties a container block you just right-clicked (or it did), so a server menu
 * (shop, auction house, orders) can never be clicked by it, whatever its title. Totems are left.
 * Armor Stand Grab goes before it, and spawner mining after it. Containers it's emptied, and ones
 * it sees anyone else open (a barrel's open front, a chest or shulker's lid), are remembered per
 * server and dimension, across restarts, and never opened again; a container broken and placed
 * again where one was is new, and they're forgotten after Forget After. With Drop Trash, a full
 * inventory throws out its cheapest trash for anything worth more.
 */
public class BarrelGrabModule extends Module {
	/** How long after right-clicking a container block its menu may open. */
	private static final long OPEN_WINDOW_MILLIS = 3000;
	/** How long an open that hasn't shown up yet is waited on before trying the next. */
	private static final long OPEN_WAIT_MILLIS = 1500;
	/** Rotation priority: the same as Loot Drop's, above idle look modules, below combat. */
	private static final int ROTATION_PRIORITY = 80;
	private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
	private static final Type FILE_TYPE = new TypeToken<Map<String, Map<String, Long>>>() {}.getType();
	/** Ticks between looks for containers other players have open. */
	private static final int WATCH_EVERY_TICKS = 5;

	private final BoolSetting grabChests = add(new BoolSetting("Grab Shulkers And Chests", "Also empty shulker boxes and chests (single and double), not just barrels", true));
	private final BoolSetting autoOpen = add(new BoolSetting("Auto Open", "Turn to barrels (and chests and shulkers, if on) in reach that you can see and open them", true));
	private final NumberSetting openRange = add(new NumberSetting("Open Range", "How far to open from (vanilla reach is 4.5)", 4.5, 1, 4.5, 0.1)).visibleWhen(autoOpen::get);
	private final NumberSetting turnSpeed = add(new NumberSetting("Turn Speed", "Most degrees to turn each tick when looking at a container", 30, 10, 90, 1)).visibleWhen(autoOpen::get);
	private final NumberSetting minDelay = add(new NumberSetting("Min Delay", "Lowest possible ticks between each item taken (20 ticks = 1 second)", 1, 1, 20, 1));
	private final NumberSetting maxDelay = add(new NumberSetting("Max Delay", "Highest possible ticks between each item taken", 2, 1, 20, 1));
	private final BoolSetting priorityItems = add(new BoolSetting("Priority Items", "Takes the more expensive instead of the cheaper items", true));
	private final BoolSetting closeWhenEmpty = add(new BoolSetting("Close When Empty", "Close the container once everything has been taken out", true));
	private final BoolSetting dropTrash = add(new BoolSetting("Drop Trash", "When the next item won't fit, throw out your cheapest trash to make room, but only for something worth more (never tools, weapons, armour, food, totems or other gear)", true));
	private final NumberSetting trashValue = add(new NumberSetting("Trash Value", "Most a stack may be worth on the value table to count as trash (10: plain blocks and the like, 20: iron, 30: gold and emeralds, 60: diamonds); junk like cobblestone always counts", 20, 0, 60, 5)).visibleWhen(dropTrash::get);
	private final BoolSetting markOthers = add(new BoolSetting("Mark Others' Opens", "Count a container as grabbed when you see anyone else open it (a barrel's front opening, a chest or shulker's lid lifting)", true));
	private final BoolSetting logOthers = add(new BoolSetting("Log Others' Opens", "Say in chat when someone else opens a container", false)).visibleWhen(markOthers::get);
	private final NumberSetting forgetAfter = add(new NumberSetting("Forget After", "Hours before a grabbed container may be opened again (0: never)", 12, 0, 168, 1));

	private final Random random = new Random();
	/** Containers grabbed already (by you or someone else), to when: not opened again. */
	private final Map<BlockPos, Long> looted = new LinkedHashMap<>();
	private Map<String, Map<String, Long>> saved = new HashMap<>();
	private String currentKey;
	private boolean dirty;
	private int saveTimer;
	private int watchTimer;
	private AbstractContainerMenu active;
	private int activeSlots;
	private int cooldown;
	private volatile BlockPos clickedPos;
	private volatile long clickedAt;
	/** The container being turned to, and when the last open was sent. */
	private BlockPos target;
	private long openedAt;

	public BarrelGrabModule() {
		super("Barrel Grab", "Turns to barrels, chests and shulkers, opens them and takes everything out, best first", Category.AUTO);
	}

	private int randomDelay() {
		int lo = (int) Math.min(minDelay.get(), maxDelay.get());
		int hi = (int) Math.max(minDelay.get(), maxDelay.get());
		return ThreadLocalRandom.current().nextInt(lo, hi + 1);
	}

	@Override
	protected void onEnable() {
		loadFile();
		currentKey = null;
		looted.clear();
		active = null;
		cooldown = 0;
		target = null;
		openedAt = 0;
	}

	@Override
	protected void onDisable() {
		saveFile();
		looted.clear();
		currentKey = null;
		target = null;
	}

	/** Whether it's opening or emptying a container right now; Spawner Beam's mining waits for it. */
	public boolean busy() {
		return isEnabled() && (active != null || target != null || System.currentTimeMillis() - openedAt < OPEN_WAIT_MILLIS);
	}

	@Override
	public void onPacketSend(PacketEvent event) {
		if (event.getPacket() instanceof ServerboundUseItemOnPacket use) {
			//? if >=26.3 {
			/*clickedPos = use.hitResult().getBlockPos();
			*///?} else {
			clickedPos = use.getHitResult().getBlockPos();
			//?}
			clickedAt = System.currentTimeMillis();
		}
	}

	@Override
	public void onBlockChange(BlockPos pos, BlockState previous, BlockState state) {
		// A container placed where there wasn't one is a new one, even where a grabbed one stood
		if (looted.containsKey(pos) && !isContainerBlock(previous) && isContainerBlock(state)) {
			looted.remove(pos);
			dirty = true;
		}
	}

	@Override
	public void onTick() {
		if (mc.player == null || mc.gameMode == null || mc.level == null) return;
		tickMemory();
		AbstractContainerMenu handler = mc.player.containerMenu;
		boolean isGeneric = handler instanceof ChestMenu;
		boolean isShulker = handler instanceof ShulkerBoxMenu;
		if (!isGeneric && !isShulker) {
			active = null;
			if (handler == mc.player.inventoryMenu && Mc.screen() == null) tickOpen();
			return;
		}
		target = null;
		if (handler != active) {
			boolean barrel = isGeneric && isContainerNamed("container.barrel");
			boolean chest = isGeneric && (isContainerNamed("container.chest") || isContainerNamed("container.chestDouble"));
			if ((barrel || (chest || isShulker) && grabChests.get()) && openedByMe()) {
				active = handler;
				activeSlots = isGeneric ? ((ChestMenu) handler).getRowCount() * 9 : 27;
				markLooted(clickedPos);
			} else {
				active = null;
			}
			cooldown = 0;
		}
		if (active == null) return;
		if (cooldown > 0) {
			cooldown--;
			return;
		}
		// The container's items, best first (or in slot order): the first that fits is taken, and
		// for one that doesn't, trash worth less than it is thrown out to make room
		List<Integer> order = new ArrayList<>();
		for (int i = 0; i < activeSlots; i++) {
			Slot slot = active.getSlot(i);
			if (slot.hasItem() && !LootDropModule.skipped(slot.getItem())) order.add(i);
		}
		if (priorityItems.get()) order.sort(Comparator.comparingInt((Integer i) -> -priorityScore(active.getSlot(i).getItem())));
		for (int i : order) {
			ItemStack stack = active.getSlot(i).getItem();
			if (fits(stack)) {
				mc.gameMode.handleInventoryMouseClick(active.containerId, i, 0, ClickType.QUICK_MOVE, mc.player);
				cooldown = randomDelay();
				return;
			}
			int trash = dropTrash.get() && !LootDropModule.isJunk(stack) ? worstTrash(priorityScore(stack)) : -1;
			if (trash >= 0) {
				// Thrown from the open container screen, as Ctrl+Q over the slot would
				int menuSlot = activeSlots + (trash < Inventory.SELECTION_SIZE ? 27 + trash : trash - Inventory.SELECTION_SIZE);
				mc.gameMode.handleInventoryMouseClick(active.containerId, menuSlot, 1, ClickType.THROW, mc.player);
				cooldown = randomDelay();
				return;
			}
		}
		// Empty, or nothing left that fits or is worth making room for
		if (closeWhenEmpty.get()) mc.player.closeContainer();
		active = null;
	}

	/** Whether some of {@code stack} goes into your inventory: an empty slot, or a stack of it with room. */
	private boolean fits(ItemStack stack) {
		Inventory inventory = mc.player.getInventory();
		for (int slot = 0; slot < Inventory.INVENTORY_SIZE; slot++) {
			ItemStack have = inventory.getItem(slot);
			if (have.isEmpty() || ItemStack.isSameItemSameComponents(have, stack) && have.getCount() < have.getMaxStackSize()) return true;
		}
		return false;
	}

	/**
	 * Your least valuable stack that may be thrown out for something worth {@code worth}: junk
	 * (cobblestone, dirt, rotten flesh and the like) first, then anything at or under Trash Value,
	 * so long as it's worth less. Never gear: tools, weapons, armour, food, totems, pearls, potions,
	 * rockets, shulker boxes, nor the slot in your hand. -1 if there's none.
	 */
	private int worstTrash(int worth) {
		Inventory inventory = mc.player.getInventory();
		int worst = -1, worstScore = Integer.MAX_VALUE;
		for (int slot = 0; slot < Inventory.INVENTORY_SIZE; slot++) {
			if (slot == inventory.getSelectedSlot()) continue;
			ItemStack stack = inventory.getItem(slot);
			if (stack.isEmpty()) continue;
			boolean junk = LootDropModule.isJunk(stack);
			if (!junk && (kept(stack) || priorityScore(stack) > trashValue.get())) continue;
			int score = junk ? Integer.MIN_VALUE / 2 : priorityScore(stack);
			if (score >= worth || score >= worstScore) continue;
			worst = slot;
			worstScore = score;
		}
		return worst;
	}

	/** Never thrown out as trash, whatever it's worth on the value table. */
	private static boolean kept(ItemStack stack) {
		String id = BuiltInRegistries.ITEM.getKey(stack.getItem()).getPath();
		return stack.isDamageableItem() || stack.has(DataComponents.FOOD) || stack.has(DataComponents.POTION_CONTENTS)
			|| LootDropModule.skipped(stack) || id.endsWith("shulker_box")
			|| stack.is(Items.ENDER_PEARL) || stack.is(Items.FIREWORK_ROCKET) || stack.is(Items.WIND_CHARGE) || stack.is(Items.END_CRYSTAL)
			|| stack.is(Items.OBSIDIAN) || stack.is(Items.RESPAWN_ANCHOR) || stack.is(Items.GLOWSTONE) || stack.is(Items.EXPERIENCE_BOTTLE)
			|| stack.is(Items.TOTEM_OF_UNDYING) || stack.is(Items.COBWEB);
	}

	/** Whether there's trash to throw out for loot, so a container is worth opening with a full inventory. */
	private boolean hasTrash() {
		return dropTrash.get() && worstTrash(Integer.MAX_VALUE) >= 0;
	}

	// ---------------------------------------------------------------- opening

	/**
	 * Turns to the nearest container in reach and opens it once the server's look is on it. Armor
	 * Stand Grab goes first: nothing's opened while a stand still has an elytra, dragon head or
	 * netherite for it to take.
	 */
	private void tickOpen() {
		ArmorStandGrabModule standGrab = FemboyWare.getModules().get(ArmorStandGrabModule.class);
		if (!autoOpen.get() || System.currentTimeMillis() - openedAt < OPEN_WAIT_MILLIS || mc.player.getInventory().getFreeSlot() < 0 && !hasTrash()
			|| standGrab != null && standGrab.busy()) {
			target = null;
			return;
		}
		Vec3 eyes = mc.player.getEyePosition();
		BlockPos best = null;
		Vec3 bestAim = null;
		double bestDist = Double.MAX_VALUE;
		int cx = Mc.chunkX(mc.player.chunkPosition()), cz = Mc.chunkZ(mc.player.chunkPosition());
		for (int dx = -1; dx <= 1; dx++) {
			for (int dz = -1; dz <= 1; dz++) {
				if (!mc.level.getChunkSource().hasChunk(cx + dx, cz + dz)) continue;
				LevelChunk chunk = mc.level.getChunk(cx + dx, cz + dz);
				for (BlockEntity be : chunk.getBlockEntities().values()) {
					if (!wanted(be)) continue;
					BlockPos pos = be.getBlockPos();
					if (looted.containsKey(pos)) continue;
					Vec3 aim = nearestPoint(new AABB(pos).deflate(0.1), eyes);
					double dist = eyes.distanceTo(aim);
					if (dist > reach() || dist >= bestDist || blockedAbove(pos)) continue;
					// Only what you can see: the line to it hits it before anything else
					BlockHitResult hit = mc.level.clip(new ClipContext(eyes, aim, ClipContext.Block.OUTLINE, ClipContext.Fluid.NONE, mc.player));
					if (hit.getType() == HitResult.Type.BLOCK && !hit.getBlockPos().equals(pos)) continue;
					best = pos.immutable();
					bestAim = aim;
					bestDist = dist;
				}
			}
		}
		target = best;
		if (best == null) return;
		float speed = (float) (turnSpeed.get() * (0.85 + random.nextDouble() * 0.3));
		FemboyWare.getRotations().request(Rotation.between(eyes, bestAim), ROTATION_PRIORITY, speed, false);
		// Crouching with an item in hand would use the item instead of opening it
		if (mc.player.isShiftKeyDown()) return;
		Vec3 look = FemboyWare.getRotations().getServerRotation().toVector();
		BlockHitResult hit = mc.level.clip(new ClipContext(eyes, eyes.add(look.scale(reach())), ClipContext.Block.OUTLINE, ClipContext.Fluid.NONE, mc.player));
		if (hit.getType() != HitResult.Type.BLOCK || !hit.getBlockPos().equals(best)) return;
		mc.gameMode.useItemOn(mc.player, InteractionHand.MAIN_HAND, hit);
		mc.player.swing(InteractionHand.MAIN_HAND);
		markLooted(best);
		openedAt = System.currentTimeMillis();
		target = null;
	}

	private boolean wanted(BlockEntity be) {
		return be instanceof BarrelBlockEntity || grabChests.get() && (be instanceof ChestBlockEntity || be instanceof ShulkerBoxBlockEntity);
	}

	/** A chest with a solid block on it won't open. */
	private boolean blockedAbove(BlockPos pos) {
		return mc.level.getBlockState(pos).getBlock() instanceof ChestBlock && mc.level.getBlockState(pos.above()).isRedstoneConductor(mc.level, pos.above());
	}

	/** Marks a container done, and the other half of a double chest with it. */
	private void markLooted(BlockPos pos) {
		if (pos == null || mc.level == null) return;
		long now = System.currentTimeMillis();
		looted.put(pos.immutable(), now);
		BlockState state = mc.level.getBlockState(pos);
		if (state.getBlock() instanceof ChestBlock && state.getValue(ChestBlock.TYPE) != ChestType.SINGLE) {
			looted.put(pos.relative(ChestBlock.getConnectedDirection(state)).immutable(), now);
		}
		dirty = true;
	}

	// ---------------------------------------------------------------- memory

	/**
	 * Keeps the grabbed list: switches it with the server or dimension, forgets old ones and ones
	 * that are gone, marks containers anyone else has open, and saves now and then.
	 */
	private void tickMemory() {
		String key = worldKey();
		if (key == null) return;
		if (!key.equals(currentKey)) {
			saveFile();
			currentKey = key;
			looted.clear();
			Map<String, Long> map = saved.get(key);
			if (map != null) {
				for (Map.Entry<String, Long> e : map.entrySet()) {
					BlockPos pos = parsePos(e.getKey());
					if (pos != null && e.getValue() != null) looted.put(pos, e.getValue());
				}
			}
		}
		if (++watchTimer >= WATCH_EVERY_TICKS) {
			watchTimer = 0;
			long now = System.currentTimeMillis();
			long keep = (long) (forgetAfter.get() * 3_600_000L);
			Iterator<Map.Entry<BlockPos, Long>> it = looted.entrySet().iterator();
			while (it.hasNext()) {
				Map.Entry<BlockPos, Long> e = it.next();
				BlockPos pos = e.getKey();
				boolean old = keep > 0 && now - e.getValue() > keep;
				boolean gone = mc.level.getChunkSource().hasChunk(pos.getX() >> 4, pos.getZ() >> 4) && !isContainerBlock(mc.level.getBlockState(pos));
				if (old || gone) {
					it.remove();
					dirty = true;
				}
			}
			if (markOthers.get()) watchOthers();
		}
		if (dirty && ++saveTimer >= 100) saveFile();
	}

	/** Marks every loaded container that's open right now: a barrel's open front, a chest or shulker's lid up. */
	private void watchOthers() {
		int chunks = Math.min(mc.options.renderDistance().get(), 8);
		int cx = Mc.chunkX(mc.player.chunkPosition()), cz = Mc.chunkZ(mc.player.chunkPosition());
		BlockPos mine = clickedPos;
		boolean mineRecent = mine != null && System.currentTimeMillis() - clickedAt < OPEN_WINDOW_MILLIS * 3;
		for (int dx = -chunks; dx <= chunks; dx++) {
			for (int dz = -chunks; dz <= chunks; dz++) {
				if (!mc.level.getChunkSource().hasChunk(cx + dx, cz + dz)) continue;
				LevelChunk chunk = mc.level.getChunk(cx + dx, cz + dz);
				for (BlockEntity be : chunk.getBlockEntities().values()) {
					if (!openNow(be)) continue;
					BlockPos pos = be.getBlockPos();
					if (looted.containsKey(pos)) continue;
					markLooted(pos);
					boolean byMe = mineRecent && (pos.equals(mine) || mc.player.containerMenu != mc.player.inventoryMenu && pos.distSqr(mine) <= 1);
					if (logOthers.get() && !byMe) ChatUtil.info("Someone opened the " + be.getBlockState().getBlock().getName().getString().toLowerCase(java.util.Locale.ROOT) + " at " + ChatUtil.coords(pos) + ": marked as grabbed");
				}
			}
		}
	}

	/** Whether a container is open right now, by anyone: how it looks from outside. */
	private static boolean openNow(BlockEntity be) {
		if (be instanceof BarrelBlockEntity) {
			BlockState state = be.getBlockState();
			return state.hasProperty(BarrelBlock.OPEN) && state.getValue(BarrelBlock.OPEN);
		}
		if (be instanceof ChestBlockEntity chest) return chest.getOpenNess(1f) > 0;
		if (be instanceof ShulkerBoxBlockEntity shulker) return shulker.getProgress(1f) > 0;
		return false;
	}

	private static boolean isContainerBlock(BlockState state) {
		return state.getBlock() instanceof BarrelBlock || state.getBlock() instanceof ChestBlock || state.getBlock() instanceof net.minecraft.world.level.block.ShulkerBoxBlock;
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
		return FabricLoader.getInstance().getGameDir().resolve("femboyware").resolve("barrel-grab.json");
	}

	private void loadFile() {
		saved = new HashMap<>();
		Path path = file();
		if (!Files.exists(path)) return;
		try {
			Map<String, Map<String, Long>> loaded = GSON.fromJson(Files.readString(path), FILE_TYPE);
			if (loaded != null) saved = loaded;
		} catch (Exception e) {
			ChatUtil.info("Couldn't read Barrel Grab's grabbed list.");
		}
	}

	private void saveFile() {
		saveTimer = 0;
		if (!dirty) return;
		dirty = false;
		if (currentKey == null) return;
		Map<String, Long> map = new LinkedHashMap<>();
		for (Map.Entry<BlockPos, Long> e : looted.entrySet()) {
			BlockPos p = e.getKey();
			map.put(p.getX() + "," + p.getY() + "," + p.getZ(), e.getValue());
		}
		if (map.isEmpty()) saved.remove(currentKey);
		else saved.put(currentKey, map);
		try {
			Files.createDirectories(file().getParent());
			Files.writeString(file(), GSON.toJson(saved, FILE_TYPE));
		} catch (IOException e) {
			ChatUtil.info("Couldn't save Barrel Grab's grabbed list.");
		}
	}

	private double reach() {
		return Math.min(openRange.get(), mc.player.blockInteractionRange());
	}

	private static Vec3 nearestPoint(AABB box, Vec3 point) {
		return new Vec3(Math.clamp(point.x, box.minX, box.maxX), Math.clamp(point.y, box.minY, box.maxY), Math.clamp(point.z, box.minZ, box.maxZ));
	}

	/** Whether this menu came from a barrel, chest or shulker box just right-clicked. */
	private boolean openedByMe() {
		BlockPos pos = clickedPos;
		if (pos == null || System.currentTimeMillis() - clickedAt > OPEN_WINDOW_MILLIS || mc.level == null) return false;
		BlockEntity be = mc.level.getBlockEntity(pos);
		return be instanceof BarrelBlockEntity || be instanceof ChestBlockEntity || be instanceof ShulkerBoxBlockEntity;
	}

	// ---------------------------------------------------------------- priority

	/**
	 * Your value table with the addon's fixed list worked in: elytra, dragon head, netherite block,
	 * netherite armour, spawner, netherite ingot, other netherite, mace, ancient debris, gilded
	 * blackstone, god apple, golden apple, mob heads, nether star, then everything else by the value
	 * table (beacons, shulkers, diamond gear and so on). Higher goes first.
	 */
	static int priorityScore(ItemStack stack) {
		String id = BuiltInRegistries.ITEM.getKey(stack.getItem()).getPath();
		if (stack.is(Items.ELYTRA)) return 140;
		if (stack.is(Items.DRAGON_HEAD)) return 130;
		if (stack.is(Items.NETHERITE_BLOCK)) return 128;
		if (isNetheriteArmor(stack)) return 120;
		if (stack.is(Items.SPAWNER) || stack.is(Items.TRIAL_SPAWNER)) return 114;
		if (stack.is(Items.NETHERITE_INGOT)) return 110;
		if (id.contains("netherite")) return 108;
		if (stack.is(Items.MACE)) return 102;
		if (stack.is(Items.ANCIENT_DEBRIS)) return 100;
		if (stack.is(Items.GILDED_BLACKSTONE)) return 98;
		if (stack.is(Items.ENCHANTED_GOLDEN_APPLE)) return 97;
		if (stack.is(Items.GOLDEN_APPLE)) return 96;
		if (stack.is(Items.PIGLIN_HEAD) || stack.is(Items.ZOMBIE_HEAD) || stack.is(Items.SKELETON_SKULL) || stack.is(Items.WITHER_SKELETON_SKULL)
			|| stack.is(Items.CREEPER_HEAD) || stack.is(Items.PLAYER_HEAD)) return 90;
		if (stack.is(Items.NETHER_STAR)) return 86;
		return Math.min(85, LootDropModule.value(stack));
	}

	private static boolean isNetheriteArmor(ItemStack stack) {
		return stack.is(Items.NETHERITE_HELMET) || stack.is(Items.NETHERITE_CHESTPLATE) || stack.is(Items.NETHERITE_LEGGINGS) || stack.is(Items.NETHERITE_BOOTS);
	}

	private boolean isContainerNamed(String translationKey) {
		if (Mc.screen() == null) return false;
		Component title = Mc.screen().getTitle();
		return title != null && title.getString().equals(Component.translatable(translationKey).getString());
	}
}
