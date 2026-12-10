package dev.femboyware.module.donut;

import dev.femboyware.FemboyWare;
import dev.femboyware.event.Render3DEvent;
import dev.femboyware.module.Category;
import dev.femboyware.module.Module;
import dev.femboyware.setting.BoolSetting;
import dev.femboyware.setting.ColorSetting;
import dev.femboyware.setting.EnumSetting;
import dev.femboyware.setting.NumberSetting;
import dev.femboyware.util.ChatUtil;
import dev.femboyware.util.Grim;
import dev.femboyware.util.InventoryUtil;
import dev.femboyware.util.LocalMenu;
import dev.femboyware.util.Mc;
import dev.femboyware.util.RenderUtil;
import dev.femboyware.util.Rotation;
import dev.femboyware.util.Timer;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.protocol.game.ServerboundPlayerActionPacket;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.entity.decoration.ItemFrame;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ChestMenu;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.inventory.ShulkerBoxMenu;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.ChestBlock;
import net.minecraft.world.level.block.entity.BarrelBlockEntity;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.minecraft.world.level.block.entity.ShulkerBoxBlockEntity;
import net.minecraft.world.level.block.entity.SpawnerBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.ChestType;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.Vec3;

/**
 * Clears a lootdrop as fast as the server takes it. Takes the gear off armor stands and knocks
 * items out of item frames through walls (the server checks reach, not sight, for entity clicks),
 * opens and empties chests, barrels and shulkers best items first, and throws junk when you're
 * full. Spawners get a beacon beam coloured by mob, and every bit of loot left gets a box, a label
 * and a tracer to the nearest one.
 */
public class LootDropModule extends Module {
	public enum Page { GRAB, SPAWNERS, CHESTS, VISUALS }

	/** Height of a spawner or loot beam, in blocks. */
	private static final int BEAM_HEIGHT = 160;
	/** How long a grab waits for the server before it may be tried again. */
	private static final long RETRY_MILLIS = 900;
	/** Grabs on one slot before it's given up on (a locked stand or a fixed frame never gives). */
	private static final int MAX_TRIES = 3;
	/** How long a just-opened container gets to show up. */
	private static final long OPEN_WAIT_MILLIS = 1500;
	private static final EquipmentSlot[] STAND_SLOTS = {
		EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET, EquipmentSlot.MAINHAND, EquipmentSlot.OFFHAND};

	private final EnumSetting<Page> page = add(new EnumSetting<>("Page", "Settings page", Page.GRAB));
	private final BoolSetting armorStands = add(new BoolSetting("Armor Stand Grab", "Take the armour and held items off armor stands, through walls", true)).visibleWhen(() -> page.is(Page.GRAB));
	private final BoolSetting itemFrames = add(new BoolSetting("Item Frame Grab", "Knock the items out of item frames, through walls (the frame stays up)", true)).visibleWhen(() -> page.is(Page.GRAB));
	private final NumberSetting range = add(new NumberSetting("Grab Range", "How far to grab from, to the edge of the stand or frame (servers take about 3, vanilla up to 6)", 4.5, 1, 6, 0.1)).visibleWhen(() -> page.is(Page.GRAB));
	private final NumberSetting perTick = add(new NumberSetting("Per Tick", "Most grabs in one tick", 3, 1, 9, 1)).visibleWhen(() -> page.is(Page.GRAB));
	private final NumberSetting delay = add(new NumberSetting("Grab Delay", "Milliseconds between rounds of grabs", 50, 0, 500, 10)).visibleWhen(() -> page.is(Page.GRAB));
	private final BoolSetting bestFirst = add(new BoolSetting("Best First", "Grab elytras, the dragon head, netherite armour and mob heads before the rest", true)).visibleWhen(() -> page.is(Page.GRAB));
	private final BoolSetting makeRoom = add(new BoolSetting("Make Room", "A stand only hands gear to an empty hand: shift your hotbar's worst item into your inventory when there's no empty slot", true)).visibleWhen(() -> page.is(Page.GRAB));
	private final BoolSetting rotate = add(new BoolSetting("Rotate", "Look at what you grab (sends a look packet first)", false)).visibleWhen(() -> page.is(Page.GRAB));
	private final BoolSetting log = add(new BoolSetting("Log Grabs", "Say in chat what you took", false)).visibleWhen(() -> page.is(Page.GRAB));
	private final BoolSetting grim = addGrim(() -> page.is(Page.GRAB));

	private final BoolSetting spawnerMine = add(new BoolSetting("Spawner Mine", "Mine spawners in reach with your silk touch pickaxe, through walls (only while there's room in your inventory for them)", true)).visibleWhen(() -> page.is(Page.SPAWNERS));
	private final BoolSetting crouchMine = add(new BoolSetting("Crouch Mine", "Crouch while mining a spawner: on DonutSMP that breaks the whole stack at once", true)).visibleWhen(() -> page.is(Page.SPAWNERS));
	private final NumberSetting mineRange = add(new NumberSetting("Mine Range", "How far to mine spawners from, to the edge of the block (vanilla takes up to 5.5)", 4.5, 1, 5.5, 0.1)).visibleWhen(() -> page.is(Page.SPAWNERS));

	private final BoolSetting openContainers = add(new BoolSetting("Loot Containers", "Open chests, barrels and shulkers in reach through walls and empty them, best items first", true)).visibleWhen(() -> page.is(Page.CHESTS));
	private final NumberSetting chestRange = add(new NumberSetting("Chest Range", "How far to open containers from", 4.5, 1, 6, 0.1)).visibleWhen(() -> page.is(Page.CHESTS));
	private final NumberSetting lootDelay = add(new NumberSetting("Loot Delay", "Milliseconds between items taken from a container", 40, 0, 300, 10)).visibleWhen(() -> page.is(Page.CHESTS));
	private final BoolSetting dropJunk = add(new BoolSetting("Drop Junk", "When you're full and there's loot left, throw out cobblestone, dirt, rotten flesh and the like", true)).visibleWhen(() -> page.is(Page.CHESTS));

	private final BoolSetting spawnerBeams = add(new BoolSetting("Spawner Beams", "A beacon beam over every spawner, coloured by its mob, with its name", true)).visibleWhen(() -> page.is(Page.SPAWNERS));
	private final NumberSetting beamRange = add(new NumberSetting("Beam Range", "Furthest spawner to beam, in blocks", 96, 16, 256, 8)).visibleWhen(() -> page.is(Page.SPAWNERS));
	private final BoolSetting valuableBeams = add(new BoolSetting("Valuable Beams", "Beacon beams over dropped elytras, dragon heads, netherite, spawners and other big loot, coloured by the item", true)).visibleWhen(() -> page.is(Page.VISUALS));
	private final BoolSetting lootEsp = add(new BoolSetting("Loot Esp", "Boxes and labels on loaded armor stands, full item frames and containers you haven't looted", true)).visibleWhen(() -> page.is(Page.VISUALS));
	private final BoolSetting tracer = add(new BoolSetting("Nearest Tracer", "A line to the nearest loot", true)).visibleWhen(() -> page.is(Page.VISUALS));
	private final ColorSetting lootColor = add(new ColorSetting("Loot Color", "Colour of loot boxes and the tracer", 0xFFFFC23D)).visibleWhen(() -> page.is(Page.VISUALS));
	private final ColorSetting lootedColor = add(new ColorSetting("Looted Color", "Colour of containers you've emptied", 0x60808080)).visibleWhen(() -> page.is(Page.VISUALS));

	private record Grab(Entity entity, EquipmentSlot slot, ItemStack stack, Vec3 hit, int value) {}

	private record Container(BlockPos pos, boolean looted) {}

	private record Beam(BlockPos pos, String label, int color) {}

	private final Timer grabTimer = new Timer();
	private final Timer lootTimer = new Timer();
	/** Entity id and slot ordinal of a grab sent, to when it went. */
	private final Map<Long, Long> pending = new HashMap<>();
	private final Map<Long, Integer> tries = new HashMap<>();
	/** Hotbar slots a grab is filling, to when; the client doesn't see the item land until the server says. */
	private final Map<Integer, Long> filling = new HashMap<>();
	private final Set<BlockPos> looted = new HashSet<>();
	private BlockPos opening;
	private long openedAt;
	private int grabbed;
	/** The spawner being mined, the tick it was started, and once finished, the slot to go back to. */
	private BlockPos minePos;
	private Direction mineSide;
	private int mineStart;
	private int finishedAt = -1;
	private int heldSince;
	/** Whether we're holding crouch for a spawner, and since when the server has had it. */
	private boolean crouching;
	private int crouchSince;
	private int slotBefore = -1;
	/** Spawners the server wouldn't let us break (claims, protection): left alone. */
	private final Set<BlockPos> unbreakable = new HashSet<>();
	private final Map<BlockPos, Integer> mineFails = new HashMap<>();

	private List<Grab> grabs = List.of();
	private List<Container> containers = List.of();
	private List<Beam> beams = List.of();

	public LootDropModule() {
		super("Loot Drop", "Grabs lootdrop loot through walls: armor stands, item frames, chests, with spawner beams", Category.AUTO);
	}

	@Override
	public String getInfo() {
		int left = grabs.size();
		for (Container container : containers) {
			if (!container.looted) left++;
		}
		return left + " left";
	}

	@Override
	protected void onEnable() {
		grabbed = 0;
	}

	@Override
	protected void onDisable() {
		pending.clear();
		tries.clear();
		filling.clear();
		looted.clear();
		unbreakable.clear();
		mineFails.clear();
		if (minePos != null && finishedAt < 0 && mc.getConnection() != null) sendAction(ServerboundPlayerActionPacket.Action.ABORT_DESTROY_BLOCK);
		if (slotBefore >= 0 && mc.player != null) InventoryUtil.select(slotBefore);
		if (mc.player != null) releaseCrouch();
		crouching = false;
		minePos = null;
		finishedAt = -1;
		slotBefore = -1;
		opening = null;
		grabs = List.of();
		containers = List.of();
		beams = List.of();
	}

	@Override
	public void onTick() {
		if (mc.player == null || mc.level == null) return;
		long now = System.currentTimeMillis();
		pending.values().removeIf(time -> now - time > RETRY_MILLIS);
		filling.entrySet().removeIf(entry -> now - entry.getValue() > RETRY_MILLIS || !mc.player.getInventory().getItem(entry.getKey()).isEmpty());
		scanEntities();
		scanBlocks();

		AbstractContainerMenu menu = mc.player.containerMenu;
		if (menu != mc.player.inventoryMenu) {
			lootOpen(menu);
			return;
		}
		if (Mc.screen() != null) return;
		if (opening != null && now - openedAt > OPEN_WAIT_MILLIS) opening = null;
		if (dropJunk.get()) dropJunk();
		// While a spawner's break is landing the silk pickaxe stays in hand: nothing may switch slots
		if (finishedAt >= 0) {
			awaitBreak();
			return;
		}
		boolean grabbedAny = false;
		if (grabTimer.passed(delay.get()) && grab()) {
			grabTimer.reset();
			grabbedAny = true;
		}
		if (spawnerMine.get() || minePos != null) mineSpawner();
		if (!grabbedAny && finishedAt < 0 && openContainers.get() && opening == null) openNearest();
	}

	// ---------------------------------------------------------------- spawners

	/**
	 * Mines one spawner at a time with packets, which the server takes through walls. The server
	 * counts the break from the start packet and checks the held tool only when the finish packet
	 * comes, so the pickaxe is only needed at the start and the finish, and grabs carry on in
	 * between. The finish goes only once the break is surely done: a finish that comes too early
	 * makes the server finish the break by itself later, with whatever is in hand by then, which
	 * would lose the spawner.
	 */
	private void mineSpawner() {
		if (minePos != null) {
			if (!mc.level.getBlockState(minePos).is(Blocks.SPAWNER)) {
				stopMining();
				return;
			}
			int pick = silkPickaxe();
			if (pick < 0 || pick >= Inventory.SELECTION_SIZE || spawnerDistance(minePos) > mineReach()) {
				sendAction(ServerboundPlayerActionPacket.Action.ABORT_DESTROY_BLOCK);
				stopMining();
				return;
			}
			// The pickaxe stays in hand the whole way: its Efficiency only counts once it's been held a tick
			if (mc.player.getInventory().getSelectedSlot() != pick) {
				InventoryUtil.select(pick);
				heldSince = mc.player.tickCount;
			}
			if (mc.player.tickCount - heldSince < 2) return;
			if (crouchMine.get() && !holdCrouch()) return;
			float perTick = mc.level.getBlockState(minePos).getDestroyProgress(mc.player, mc.level, minePos);
			if (perTick * (mc.player.tickCount - mineStart + 1) < 1.25f) return;
			// Done with room to spare: finish it, and keep holding the pickaxe till it's gone
			sendAction(ServerboundPlayerActionPacket.Action.STOP_DESTROY_BLOCK);
			mc.player.swing(InteractionHand.MAIN_HAND);
			finishedAt = mc.player.tickCount;
			return;
		}
		if (!spawnerMine.get() || !roomForSpawner()) return;
		BlockPos target = nearestSpawner();
		if (target == null) return;
		int pick = silkPickaxe();
		if (pick < 0) return;
		if (pick >= Inventory.SELECTION_SIZE) {
			// In the inventory: bring it down to the hotbar first, over the hotbar's least valuable item
			int hotbar = worstHotbar();
			if (hotbar >= 0 && mc.player.containerMenu == mc.player.inventoryMenu) InventoryUtil.swapWithHotbar(pick, hotbar);
			return;
		}
		Vec3 eyes = mc.player.getEyePosition();
		Direction side = Direction.getApproximateNearest(eyes.subtract(Vec3.atCenterOf(target)));
		if (grim.get()) {
			// Grim wants to see the face it's mined from: wait for the server look to meet it
			BlockHitResult hit = Grim.placement(new BlockHitResult(Vec3.atCenterOf(target).add(Vec3.atLowerCornerOf(side.getUnitVec3i()).scale(0.5)), side, target, false));
			if (hit == null) return;
			side = hit.getDirection();
		} else if (rotate.get()) {
			FemboyWare.getRotations().sendPacketRotation(Rotation.between(eyes, Vec3.atCenterOf(target)));
		}
		// Hold the pickaxe from the start (a break that's instant on the server is still silk touched) to the end
		slotBefore = mc.player.getInventory().getSelectedSlot();
		if (slotBefore != pick) InventoryUtil.select(pick);
		heldSince = slotBefore == pick ? mc.player.tickCount - 2 : mc.player.tickCount;
		minePos = target;
		mineSide = side;
		mineStart = mc.player.tickCount;
		if (crouchMine.get()) holdCrouch();
		sendAction(ServerboundPlayerActionPacket.Action.START_DESTROY_BLOCK);
		mc.player.swing(InteractionHand.MAIN_HAND);
	}

	/**
	 * Keeps crouch held for the spawner; true once the server has surely had it for a tick or two
	 * (the client sends it with its movement input at the end of the tick).
	 */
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
		dev.femboyware.util.KeyUtil.sync(mc.options.keyShift);
	}

	/** Gives up on the spawner being mined and puts back the slot held before. */
	private void stopMining() {
		releaseCrouch();
		if (slotBefore >= 0) InventoryUtil.select(slotBefore);
		slotBefore = -1;
		minePos = null;
	}

	/** Holds the pickaxe until the finished spawner is gone, then puts the old slot back. */
	private void awaitBreak() {
		boolean gone = minePos == null || !mc.level.getBlockState(minePos).is(Blocks.SPAWNER);
		int waited = mc.player.tickCount - finishedAt;
		if (!gone && waited < 40) {
			if (crouching) mc.options.keyShift.setDown(true);
			return;
		}
		releaseCrouch();
		if (!gone && minePos != null && mineFails.merge(minePos, 1, Integer::sum) >= 2) {
			// The server didn't take it twice (a claim, or protection): leave this one alone
			unbreakable.add(minePos);
		}
		if (slotBefore >= 0) InventoryUtil.select(slotBefore);
		if (gone) grabbed++;
		slotBefore = -1;
		finishedAt = -1;
		minePos = null;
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

		private BlockPos nearestSpawner() {
		BlockPos best = null;
		double bestDistance = Double.MAX_VALUE;
		double reach = mineReach();
		for (Beam beam : beams) {
			if (unbreakable.contains(beam.pos) || !mc.level.getBlockState(beam.pos).is(Blocks.SPAWNER)) continue;
			double distance = spawnerDistance(beam.pos);
			if (distance <= reach && distance < bestDistance) {
				best = beam.pos;
				bestDistance = distance;
			}
		}
		return best;
	}

	private double mineReach() {
		return grim.get() ? Math.min(mineRange.get(), mc.player.blockInteractionRange()) : mineRange.get();
	}

	private double spawnerDistance(BlockPos pos) {
		return distanceTo(new AABB(pos), mc.player.getEyePosition());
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


	private void sendAction(ServerboundPlayerActionPacket.Action action) {
		mc.getConnection().send(new ServerboundPlayerActionPacket(action, minePos, mineSide));
	}

	// ---------------------------------------------------------------- finding loot

	private void scanEntities() {
		List<Grab> found = new ArrayList<>();
		for (Entity entity : mc.level.entitiesForRendering()) {
			if (entity instanceof ArmorStand stand && !stand.isMarker()) {
				for (EquipmentSlot slot : STAND_SLOTS) {
					ItemStack stack = stand.getItemBySlot(slot);
					if (stack.isEmpty() || skipped(stack)) continue;
					// Hands can only be taken from a stand that shows its arms
					if (slot.getType() == EquipmentSlot.Type.HAND && !stand.showArms()) continue;
					if (slot == EquipmentSlot.OFFHAND && !stand.getItemBySlot(EquipmentSlot.MAINHAND).isEmpty()) {
						// The off hand is only reachable once the main hand is empty; list it so it shows, but after
						found.add(new Grab(stand, slot, stack, null, value(stack) - 1000));
						continue;
					}
					found.add(new Grab(stand, slot, stack, standHit(stand, slot), value(stack)));
				}
			} else if (entity instanceof ItemFrame frame && !frame.getItem().isEmpty() && !skipped(frame.getItem())) {
				found.add(new Grab(frame, null, frame.getItem(), frame.getBoundingBox().getCenter(), value(frame.getItem())));
			}
		}
		grabs = found;
	}

	private void scanBlocks() {
		List<Container> foundContainers = new ArrayList<>();
		List<Beam> foundBeams = new ArrayList<>();
		Vec3 player = mc.player.position();
		double beamMax = beamRange.get();
		int chunks = (int) Math.ceil(beamMax / 16) + 1;
		int cx = Mc.chunkX(mc.player.chunkPosition()), cz = Mc.chunkZ(mc.player.chunkPosition());
		for (int dx = -chunks; dx <= chunks; dx++) {
			for (int dz = -chunks; dz <= chunks; dz++) {
				if (!mc.level.getChunkSource().hasChunk(cx + dx, cz + dz)) continue;
				LevelChunk chunk = mc.level.getChunk(cx + dx, cz + dz);
				for (BlockEntity be : chunk.getBlockEntities().values()) {
					BlockPos pos = be.getBlockPos();
					double distanceSq = player.distanceToSqr(Vec3.atCenterOf(pos));
					if (be instanceof SpawnerBlockEntity spawner) {
						if (distanceSq > beamMax * beamMax) continue;
						Entity mob = spawner.getSpawner().getOrCreateDisplayEntity(mc.level, pos);
						String name = mob == null ? "Empty" : mob.getType().getDescription().getString();
						int color = mob == null ? 0xFFAAAAAA : mobColor(BuiltInRegistries.ENTITY_TYPE.getKey(mob.getType()).getPath());
						foundBeams.add(new Beam(pos, name + " Spawner", color));
					} else if (isLootContainer(be) && distanceSq < 48 * 48) {
						foundContainers.add(new Container(pos, looted.contains(pos)));
					}
				}
			}
		}
		containers = foundContainers;
		beams = foundBeams;
	}

	private static boolean isLootContainer(BlockEntity be) {
		return be instanceof ChestBlockEntity || be instanceof BarrelBlockEntity || be instanceof ShulkerBoxBlockEntity;
	}

	/**
	 * Where to click a stand for one slot, worked back from the heights the stand reads a click at
	 * (feet low, then legs, chest and head; a hand below all of them). Small stands read them
	 * differently, and the stand divides by its size first.
	 */
	private static Vec3 standHit(ArmorStand stand, EquipmentSlot slot) {
		boolean small = stand.isSmall();
		double y = switch (slot) {
			case FEET -> small ? 0.2 : 0.3;
			case LEGS -> small ? 1.0 : 0.7;
			case CHEST -> small ? 1.5 : 1.2;
			case HEAD -> small ? 1.95 : 1.8;
			default -> 0.02;
		};
		return stand.position().add(0, y * stand.getScale() * stand.getAgeScale(), 0);
	}

	// ---------------------------------------------------------------- grabbing

	/** Sends this tick's grabs; true if any went. */
	private boolean grab() {
		Vec3 eyes = mc.player.getEyePosition();
		double reach = grim.get() ? Grim.reach(range.get()) : range.get();
		List<Grab> ready = new ArrayList<>();
		for (Grab grab : grabs) {
			if (grab.hit == null) continue;
			boolean stand = grab.entity instanceof ArmorStand;
			if (stand ? !armorStands.get() : !itemFrames.get()) continue;
			long key = key(grab);
			if (pending.containsKey(key) || tries.getOrDefault(key, 0) >= MAX_TRIES) continue;
			if (distanceTo(grab.entity.getBoundingBox(), eyes) > reach) continue;
			ready.add(grab);
		}
		if (ready.isEmpty()) return false;
		Comparator<Grab> nearest = Comparator.comparingDouble(grab -> grab.entity.distanceToSqr(mc.player));
		ready.sort(bestFirst.get() ? Comparator.<Grab>comparingInt(grab -> -grab.value).thenComparing(nearest) : nearest);

		int previous = mc.player.getInventory().getSelectedSlot();
		int limit = grim.get() ? 1 : perTick.getInt();
		int sent = 0;
		for (Grab grab : ready) {
			if (sent >= limit) break;
			if (grim.get() || rotate.get()) {
				Rotation look = Rotation.between(eyes, grab.hit);
				if (grim.get()) {
					// Grim wants the look in a movement packet before the click: turn now, grab next tick
					if (FemboyWare.getRotations().getServerRotation().distanceTo(look) > 15f) {
						Grim.turnTo(grab.hit);
						break;
					}
				} else {
					FemboyWare.getRotations().sendPacketRotation(look);
				}
			}
			if (grab.entity instanceof ArmorStand stand) {
				int hand = emptyHotbar();
				// The swap click reaches the server before the grab, so the freed slot can take it this tick
				if (hand < 0 && makeRoom.get() && makeRoom()) hand = emptyHotbar();
				if (hand < 0) break;
				if (mc.player.getInventory().getSelectedSlot() != hand) InventoryUtil.select(hand);
				EntityHitResult hit = new EntityHitResult(stand, grab.hit);
				//? if >=26.1 {
				/*mc.gameMode.interact(mc.player, stand, hit, InteractionHand.MAIN_HAND);
				*///?} else {
				mc.gameMode.interactAt(mc.player, stand, hit, InteractionHand.MAIN_HAND);
				//?}
				filling.put(hand, System.currentTimeMillis());
			} else {
				mc.gameMode.attack(mc.player, grab.entity);
			}
			mc.player.swing(InteractionHand.MAIN_HAND);
			long key = key(grab);
			pending.put(key, System.currentTimeMillis());
			tries.merge(key, 1, Integer::sum);
			grabbed++;
			if (log.get()) ChatUtil.info("Took " + grab.stack.getHoverName().getString() + (grab.stack.getCount() > 1 ? " x" + grab.stack.getCount() : "")
				+ " from " + (grab.entity instanceof ArmorStand ? "an armor stand" : "an item frame"));
			sent++;
		}
		if (mc.player.getInventory().getSelectedSlot() != previous) InventoryUtil.select(previous);
		return sent > 0;
	}

	private static long key(Grab grab) {
		return ((long) grab.entity.getId() << 8) | (grab.slot == null ? 255 : grab.slot.ordinal());
	}

	/** An empty hotbar slot no grab is already filling, preferring the one held. */
	private int emptyHotbar() {
		Inventory inventory = mc.player.getInventory();
		int selected = inventory.getSelectedSlot();
		if (inventory.getItem(selected).isEmpty() && !filling.containsKey(selected)) return selected;
		for (int slot = 0; slot < Inventory.SELECTION_SIZE; slot++) {
			if (inventory.getItem(slot).isEmpty() && !filling.containsKey(slot)) return slot;
		}
		return -1;
	}

	/**
	 * Moves the hotbar's least valuable item up into an empty inventory slot, if there is one. Swapped
	 * across with a hotbar-key click rather than shift-clicked, which would put on armour instead.
	 */
	private boolean makeRoom() {
		int free = InventoryUtil.findMain(ItemStack::isEmpty);
		int worst = worstHotbar();
		if (free < 0 || worst < 0 || filling.containsKey(worst)) return false;
		InventoryUtil.swapWithHotbar(free, worst);
		return true;
	}

	/** The hotbar slot holding the least valuable item (an empty one first), skipping slots a grab is filling. */
	private int worstHotbar() {
		Inventory inventory = mc.player.getInventory();
		int worst = -1, worstValue = Integer.MAX_VALUE;
		for (int slot = 0; slot < Inventory.SELECTION_SIZE; slot++) {
			if (filling.containsKey(slot)) continue;
			ItemStack stack = inventory.getItem(slot);
			// Never shuffle the pickaxe away
			if (stack.is(ItemTags.PICKAXES) && InventoryUtil.getEnchantmentLevel(stack, Enchantments.SILK_TOUCH) > 0) continue;
			int value = value(stack);
			if (value < worstValue) {
				worst = slot;
				worstValue = value;
			}
		}
		return worst;
	}

	// ---------------------------------------------------------------- containers

	private void openNearest() {
		Vec3 eyes = mc.player.getEyePosition();
		double reach = grim.get() ? Math.min(chestRange.get(), mc.player.blockInteractionRange()) : chestRange.get();
		Container best = null;
		double bestDistance = Double.MAX_VALUE;
		for (Container container : containers) {
			if (container.looted) continue;
			double distance = distanceTo(new AABB(container.pos), eyes);
			if (distance <= reach && distance < bestDistance) {
				best = container;
				bestDistance = distance;
			}
		}
		if (best == null || mc.player.isShiftKeyDown()) return;
		BlockHitResult hit = new BlockHitResult(Vec3.atCenterOf(best.pos).add(0, 0.5, 0), Direction.UP, best.pos, false);
		if (grim.get()) {
			// Grim wants a click it can see; this waits until the server look meets the container
			hit = Grim.placement(hit);
			if (hit == null) return;
		} else if (rotate.get()) {
			FemboyWare.getRotations().sendPacketRotation(Rotation.between(eyes, hit.getLocation()));
		}
		markLooted(best.pos);
		mc.gameMode.useItemOn(mc.player, InteractionHand.MAIN_HAND, hit);
		mc.player.swing(InteractionHand.MAIN_HAND);
		opening = best.pos;
		openedAt = System.currentTimeMillis();
	}

	/** Marks a container done, and the other half of a double chest with it. */
	private void markLooted(BlockPos pos) {
		looted.add(pos);
		BlockState state = mc.level.getBlockState(pos);
		if (state.getBlock() instanceof ChestBlock && state.getValue(ChestBlock.TYPE) != ChestType.SINGLE) {
			looted.add(pos.relative(ChestBlock.getConnectedDirection(state)));
		}
	}

	/** Empties a container this module opened, best items first, then closes it. */
	private void lootOpen(AbstractContainerMenu menu) {
		if (opening == null || menu instanceof LocalMenu || !(menu instanceof ChestMenu || menu instanceof ShulkerBoxMenu)) return;
		if (!lootTimer.passed(lootDelay.get())) return;
		int containerSlots = menu.slots.size() - 36;
		Slot best = null;
		int bestValue = Integer.MIN_VALUE;
		for (int i = 0; i < containerSlots; i++) {
			Slot slot = menu.slots.get(i);
			if (!slot.hasItem() || skipped(slot.getItem())) continue;
			int value = value(slot.getItem());
			if (best == null || value > bestValue) {
				best = slot;
				bestValue = value;
			}
		}
		boolean full = mc.player.getInventory().getFreeSlot() < 0;
		if (best == null || full) {
			mc.player.closeContainer();
			opening = null;
			return;
		}
		mc.gameMode.handleInventoryMouseClick(menu.containerId, best.index, 0, ClickType.QUICK_MOVE, mc.player);
		lootTimer.reset();
	}

	/** Throws out one stack of junk when the inventory is full and there's still loot in reach. */
	private void dropJunk() {
		if (mc.player.getInventory().getFreeSlot() >= 0 || (grabs.isEmpty() && containers.stream().allMatch(Container::looted))) return;
		if (!lootTimer.passed(Math.max(lootDelay.get(), 100))) return;
		int junk = InventoryUtil.findInventory(LootDropModule::isJunk);
		if (junk < 0) return;
		InventoryUtil.click(InventoryUtil.screenSlot(junk), 1, ClickType.THROW);
		lootTimer.reset();
	}

	// ---------------------------------------------------------------- value

	/** How much a stack is worth to a looter: the bigger, the sooner it's grabbed. */
	static int value(ItemStack stack) {
		if (stack.isEmpty()) return Integer.MIN_VALUE;
		if (isJunk(stack)) return -10;
		String id = BuiltInRegistries.ITEM.getKey(stack.getItem()).getPath();
		int value;
		// Elytra, the dragon head, netherite blocks, netherite armour, spawners, other netherite, maces,
		// golden apples, mob heads, then the rest; tiers sit far enough apart that an enchantment never jumps one
		if (stack.is(Items.ELYTRA)) value = 140;
		else if (stack.is(Items.DRAGON_HEAD)) value = 130;
		else if (stack.is(Items.NETHERITE_BLOCK)) value = 128;
		else if (id.startsWith("netherite_") && (id.endsWith("_helmet") || id.endsWith("_chestplate") || id.endsWith("_leggings") || id.endsWith("_boots"))) value = 120;
		else if (stack.is(Items.SPAWNER) || stack.is(Items.TRIAL_SPAWNER)) value = 114;
		else if (id.contains("netherite")) value = 108;
		else if (stack.is(Items.MACE)) value = 102;
		else if (stack.is(Items.ENCHANTED_GOLDEN_APPLE) || stack.is(Items.GOLDEN_APPLE)) value = 96;
		else if (stack.is(Items.PLAYER_HEAD) || stack.is(Items.ZOMBIE_HEAD) || stack.is(Items.SKELETON_SKULL) || stack.is(Items.WITHER_SKELETON_SKULL)
			|| stack.is(Items.CREEPER_HEAD) || stack.is(Items.PIGLIN_HEAD)) value = 90;
		else if (stack.is(Items.NETHER_STAR) || stack.is(Items.BEACON) || stack.is(Items.DRAGON_EGG)) value = 85;
		else if (id.endsWith("shulker_box")) value = 80;
		else if (stack.is(Items.ANCIENT_DEBRIS) || stack.is(Items.HEAVY_CORE)) value = 75;
		else if (id.contains("diamond")) value = 60;
		else if (stack.is(Items.ENCHANTED_BOOK) || stack.is(Items.END_CRYSTAL) || stack.is(Items.EXPERIENCE_BOTTLE)) value = 50;
		else if (id.contains("emerald") || id.contains("gold")) value = 30;
		else if (id.contains("iron")) value = 20;
		else value = 10;
		if (stack.isEnchanted()) value += 5;
		return value;
	}

	/** Never taken: totems aren't worth a slot. */
	private static boolean skipped(ItemStack stack) {
		return stack.is(Items.TOTEM_OF_UNDYING);
	}

	/** A beam colour for a dropped item: what the item looks like, more or less. */
	private static int beamColor(ItemStack stack) {
		String id = BuiltInRegistries.ITEM.getKey(stack.getItem()).getPath();
		if (stack.is(Items.ELYTRA)) return 0xFFC9B8FF;
		if (stack.is(Items.DRAGON_HEAD) || stack.is(Items.DRAGON_EGG)) return 0xFFB040FF;
		if (id.contains("netherite") || stack.is(Items.ANCIENT_DEBRIS)) return 0xFFFF5A46;
		if (stack.is(Items.SPAWNER) || stack.is(Items.TRIAL_SPAWNER)) return 0xFF3CB4FF;
		if (stack.is(Items.MACE) || stack.is(Items.HEAVY_CORE)) return 0xFFB8C4D0;
		if (stack.is(Items.ENCHANTED_GOLDEN_APPLE) || stack.is(Items.GOLDEN_APPLE)) return 0xFFFFD84A;
		if (id.endsWith("_head") || id.endsWith("_skull")) return 0xFF6CFF5A;
		if (id.endsWith("shulker_box")) return 0xFFFF7FD0;
		if (stack.is(Items.NETHER_STAR) || stack.is(Items.BEACON)) return 0xFFFFFFFF;
		return 0xFFFFD84A;
	}

	private static boolean isJunk(ItemStack stack) {
		return stack.is(Items.COBBLESTONE) || stack.is(Items.DIRT) || stack.is(Items.NETHERRACK) || stack.is(Items.ROTTEN_FLESH)
			|| stack.is(Items.COBBLED_DEEPSLATE) || stack.is(Items.GRAVEL) || stack.is(Items.SAND) || stack.is(Items.ANDESITE)
			|| stack.is(Items.DIORITE) || stack.is(Items.GRANITE) || stack.is(Items.TUFF) || stack.is(Items.STRING)
			|| stack.is(Items.SPIDER_EYE) || stack.is(Items.POISONOUS_POTATO) || stack.is(Items.BONE) || stack.is(Items.WHEAT_SEEDS);
	}

	/** A beam colour for a spawner's mob. */
	private static int mobColor(String mob) {
		return switch (mob) {
			case "skeleton", "stray" -> 0xFFE8E8E8;
			case "zombie", "husk", "drowned" -> 0xFF3FAF4F;
			case "creeper" -> 0xFF62FF4A;
			case "spider", "cave_spider" -> 0xFFB0263A;
			case "blaze", "magma_cube" -> 0xFFFF9A1F;
			case "iron_golem" -> 0xFFC8D2DC;
			case "pig", "zombified_piglin", "piglin" -> 0xFFFF8FB8;
			case "cow", "mooshroom" -> 0xFF9A6A3C;
			case "chicken" -> 0xFFFFF4C2;
			case "sheep" -> 0xFFFFFFFF;
			case "slime" -> 0xFF7CE37A;
			case "enderman" -> 0xFFB25CFF;
			case "witch" -> 0xFF8A3FD1;
			case "wither_skeleton" -> 0xFF3A3A3A;
			case "guardian", "elder_guardian" -> 0xFF4FD6C2;
			case "rabbit" -> 0xFFD8B48A;
			default -> 0xFF000000 | java.awt.Color.HSBtoRGB((mob.hashCode() & 0xFFFF) / 65535f, 0.65f, 1f);
		};
	}

	private static double distanceTo(AABB box, Vec3 point) {
		double dx = Math.max(Math.max(box.minX - point.x, point.x - box.maxX), 0);
		double dy = Math.max(Math.max(box.minY - point.y, point.y - box.maxY), 0);
		double dz = Math.max(Math.max(box.minZ - point.z, point.z - box.maxZ), 0);
		return Math.sqrt(dx * dx + dy * dy + dz * dz);
	}

	// ---------------------------------------------------------------- drawing

	@Override
	public void onRender3D(Render3DEvent event) {
		if (mc.player == null || mc.level == null) return;
		if (spawnerBeams.get()) {
			for (Beam beam : beams) {
				RenderUtil.drawBeaconBeam(event, Vec3.atBottomCenterOf(beam.pos.above()), beam.color, BEAM_HEIGHT);
				Vec3 center = Vec3.atCenterOf(beam.pos);
				RenderUtil.drawBox(event, new AABB(beam.pos), (beam.color & 0x00FFFFFF) | 0x30000000, beam.color, 1.5f, true);
				int distance = (int) Math.round(mc.player.position().distanceTo(center));
				RenderUtil.drawText(event, beam.label + "  " + distance + "m", center.add(0, 1.1, 0), beam.color | 0xFF000000, 0.5f);
			}
		}

		float tickDelta = mc.getDeltaTracker().getGameTimeDeltaPartialTick(true);
		if (valuableBeams.get()) {
			for (Entity entity : mc.level.entitiesForRendering()) {
				if (!(entity instanceof ItemEntity item) || value(item.getItem()) < 75) continue;
				Vec3 pos = entity.getPosition(tickDelta);
				ItemStack stack = item.getItem();
				int beamColor = beamColor(stack);
				RenderUtil.drawBeaconBeam(event, pos, beamColor, BEAM_HEIGHT);
				RenderUtil.drawText(event, stack.getHoverName().getString() + (stack.getCount() > 1 ? " x" + stack.getCount() : ""), pos.add(0, 0.8, 0), beamColor | 0xFF000000, 0.5f);
			}
		}

		Vec3 nearest = null;
		double nearestSq = Double.MAX_VALUE;
		int color = lootColor.get();
		if (lootEsp.get() || tracer.get()) {
			Map<Entity, List<Grab>> byEntity = new HashMap<>();
			for (Grab grab : grabs) byEntity.computeIfAbsent(grab.entity, e -> new ArrayList<>()).add(grab);
			for (Map.Entry<Entity, List<Grab>> entry : byEntity.entrySet()) {
				Entity entity = entry.getKey();
				Vec3 offset = entity.getPosition(tickDelta).subtract(entity.position());
				AABB box = entity.getBoundingBox().move(offset);
				if (lootEsp.get()) {
					RenderUtil.drawBox(event, box, (color & 0x00FFFFFF) | 0x30000000, color, 1.5f, true);
					List<Grab> items = entry.getValue();
					items.sort(Comparator.comparingInt(grab -> -grab.value));
					String label = items.get(0).stack.getHoverName().getString() + (items.size() > 1 ? " +" + (items.size() - 1) : "");
					RenderUtil.drawText(event, label, new Vec3(box.getCenter().x, box.maxY + 0.3, box.getCenter().z), color | 0xFF000000, 0.45f);
				}
				double distanceSq = entity.distanceToSqr(mc.player);
				if (distanceSq < nearestSq) {
					nearestSq = distanceSq;
					nearest = box.getCenter();
				}
			}
			for (Container container : containers) {
				if (container.looted) {
					if (lootEsp.get()) RenderUtil.drawBox(event, new AABB(container.pos), lootedColor.get(), lootedColor.get() | 0xFF000000, 1f, true);
					continue;
				}
				if (lootEsp.get()) RenderUtil.drawBox(event, new AABB(container.pos), (color & 0x00FFFFFF) | 0x30000000, color, 1.5f, true);
				double distanceSq = mc.player.distanceToSqr(Vec3.atCenterOf(container.pos));
				if (distanceSq < nearestSq) {
					nearestSq = distanceSq;
					nearest = Vec3.atCenterOf(container.pos);
				}
			}
		}
		if (tracer.get() && nearest != null) RenderUtil.drawLine(event, RenderUtil.tracerOrigin(event), nearest, color, 2f, true);
	}

}
