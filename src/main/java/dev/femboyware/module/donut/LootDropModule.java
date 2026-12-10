package dev.femboyware.module.donut;

import dev.femboyware.FemboyWare;
import dev.femboyware.event.Render3DEvent;
import dev.femboyware.module.Category;
import dev.femboyware.module.Module;
import dev.femboyware.module.utility.AutoToolModule;
import dev.femboyware.setting.BoolSetting;
import dev.femboyware.setting.ColorSetting;
import dev.femboyware.setting.EnumSetting;
import dev.femboyware.setting.NumberSetting;
import dev.femboyware.util.ChatUtil;
import dev.femboyware.util.InventoryUtil;
import dev.femboyware.util.KeyUtil;
import dev.femboyware.util.LocalMenu;
import dev.femboyware.util.Mc;
import dev.femboyware.util.RenderUtil;
import dev.femboyware.util.Rotation;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Random;
import java.util.Set;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.protocol.game.ServerboundPlayerActionPacket;
import net.minecraft.tags.FluidTags;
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
import net.minecraft.world.level.ClipContext;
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
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

/**
 * Clears a lootdrop the way a quick player would. One thing at a time, the most valuable first:
 * it turns to what it wants (armor stand gear, an item frame, a spawner, a chest), acts only once
 * the server has your look on it, and never past vanilla reach. Something in the way gets mined
 * first, with swings every tick like holding the mouse down; spawners are mined with your silk
 * touch pickaxe while crouching (DonutSMP then breaks the whole stack). Chests are emptied best
 * items first at a human pace. Spawners and dropped valuables get beacon beams, and what's left
 * gets boxes and a tracer.
 */
public class LootDropModule extends Module {
	public enum Page { GRAB, SPAWNERS, CHESTS, VISUALS }

	private enum Kind { STAND, FRAME, SPAWNER, CONTAINER }

	/** Height of a spawner or loot beam, in blocks. */
	private static final int BEAM_HEIGHT = 160;
	/** How long a grab waits for the server before it may be tried again. */
	private static final long RETRY_MILLIS = 900;
	/** Tries on one thing before it's given up on (a locked stand or a fixed frame never gives). */
	private static final int MAX_TRIES = 3;
	/** How long a just-opened container gets to show up. */
	private static final long OPEN_WAIT_MILLIS = 1500;
	/** Rotation priority: above idle look modules, below combat. */
	private static final int ROTATION_PRIORITY = 80;
	/** Chests can't be seen into: ranked like decent loot. */
	private static final int CONTAINER_VALUE = 55;
	/** Ticks between one block breaking and the next starting, as the game waits. */
	private static final int BREAK_COOLDOWN_TICKS = 6;
	private static final EquipmentSlot[] STAND_SLOTS = {
		EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET, EquipmentSlot.MAINHAND, EquipmentSlot.OFFHAND};

	private final EnumSetting<Page> page = add(new EnumSetting<>("Page", "Settings page", Page.GRAB));
	private final BoolSetting armorStands = add(new BoolSetting("Armor Stand Grab", "Take the armour and held items off armor stands", true)).visibleWhen(() -> page.is(Page.GRAB));
	private final BoolSetting itemFrames = add(new BoolSetting("Item Frame Grab", "Knock the items out of item frames (the frame stays up)", true)).visibleWhen(() -> page.is(Page.GRAB));
	private final BoolSetting throughWalls = add(new BoolSetting("Through Walls", "Grab stands and frames through blocks, like swimming over a cage (DonutSMP takes it)", true)).visibleWhen(() -> page.is(Page.GRAB));
	private final BoolSetting digToLoot = add(new BoolSetting("Dig To Loot", "Mine the blocks between you and loot you can't grab yet, with your best tool", true)).visibleWhen(() -> page.is(Page.GRAB));
	private final NumberSetting range = add(new NumberSetting("Grab Range", "How far to grab stands and frames from, to their edge (the server takes up to 6)", 5, 1, 5.9, 0.1)).visibleWhen(() -> page.is(Page.GRAB));
	private final NumberSetting perTick = add(new NumberSetting("Per Tick", "Grabs in one tick: the first is looked at in the movement packet before it, each one after with a look packet of its own", 1, 1, 5, 1)).visibleWhen(() -> page.is(Page.GRAB));
	private final NumberSetting grabDelay = add(new NumberSetting("Grab Delay", "Milliseconds between grabs (0: one every tick)", 0, 0, 500, 10)).visibleWhen(() -> page.is(Page.GRAB));
	private final NumberSetting turnSpeed = add(new NumberSetting("Turn Speed", "Most degrees to turn each tick when looking at a spawner, block or chest", 30, 10, 90, 1)).visibleWhen(() -> page.is(Page.GRAB));
	private final NumberSetting actionDelay = add(new NumberSetting("Action Delay", "Milliseconds between mining, opening and the like, roughly (each one varies a little)", 180, 50, 1000, 10)).visibleWhen(() -> page.is(Page.GRAB));
	private final BoolSetting bestFirst = add(new BoolSetting("Best First", "Go for elytras, the dragon head, netherite and the like before the rest", true)).visibleWhen(() -> page.is(Page.GRAB));
	private final BoolSetting makeRoom = add(new BoolSetting("Make Room", "A stand only hands gear to an empty hand: move your hotbar's worst item up into your inventory when there's no empty slot", true)).visibleWhen(() -> page.is(Page.GRAB));
	private final BoolSetting log = add(new BoolSetting("Log Grabs", "Say in chat what you took", false)).visibleWhen(() -> page.is(Page.GRAB));

	private final BoolSetting spawnerMine = add(new BoolSetting("Spawner Mine", "Mine spawners you can reach with your silk touch pickaxe (only while there's room in your inventory for them)", true)).visibleWhen(() -> page.is(Page.SPAWNERS));
	private final BoolSetting crouchMine = add(new BoolSetting("Crouch Mine", "Crouch while mining a spawner: on DonutSMP that breaks the whole stack at once", true)).visibleWhen(() -> page.is(Page.SPAWNERS));
	private final NumberSetting mineRange = add(new NumberSetting("Mine Range", "How far to mine from (vanilla reach is 4.5)", 4.5, 1, 4.5, 0.1)).visibleWhen(() -> page.is(Page.SPAWNERS));
	private final BoolSetting spawnerBeams = add(new BoolSetting("Spawner Beams", "A beacon beam over every spawner, coloured by its mob, with its name", true)).visibleWhen(() -> page.is(Page.SPAWNERS));
	private final NumberSetting beamRange = add(new NumberSetting("Beam Range", "Furthest spawner to beam, in blocks", 96, 16, 256, 8)).visibleWhen(() -> page.is(Page.SPAWNERS));

	private final BoolSetting openContainers = add(new BoolSetting("Loot Containers", "Open the chests, barrels and shulkers you're looking at and empty them, best items first", true)).visibleWhen(() -> page.is(Page.CHESTS));
	private final NumberSetting chestRange = add(new NumberSetting("Chest Range", "How far to open containers from (vanilla reach is 4.5)", 4.5, 1, 4.5, 0.1)).visibleWhen(() -> page.is(Page.CHESTS));
	private final NumberSetting clickDelay = add(new NumberSetting("Click Delay", "Milliseconds between items taken from a container, roughly (each one varies)", 160, 50, 500, 10)).visibleWhen(() -> page.is(Page.CHESTS));
	private final BoolSetting dropJunk = add(new BoolSetting("Drop Junk", "When you're full and there's loot left, throw out cobblestone, dirt, rotten flesh and the like (only while you stand still)", true)).visibleWhen(() -> page.is(Page.CHESTS));

	private final BoolSetting valuableBeams = add(new BoolSetting("Valuable Beams", "Beacon beams over dropped elytras, dragon heads, netherite, spawners and other big loot, coloured by the item", true)).visibleWhen(() -> page.is(Page.VISUALS));
	private final BoolSetting lootEsp = add(new BoolSetting("Loot Esp", "Boxes and labels on loaded armor stands, full item frames and containers you haven't looted", true)).visibleWhen(() -> page.is(Page.VISUALS));
	private final BoolSetting tracer = add(new BoolSetting("Nearest Tracer", "A line to the nearest loot", true)).visibleWhen(() -> page.is(Page.VISUALS));
	private final ColorSetting lootColor = add(new ColorSetting("Loot Color", "Colour of loot boxes and the tracer", 0xFFFFC23D)).visibleWhen(() -> page.is(Page.VISUALS));
	private final ColorSetting lootedColor = add(new ColorSetting("Looted Color", "Colour of containers you've emptied", 0x60808080)).visibleWhen(() -> page.is(Page.VISUALS));

	/** Something worth getting: a slot on a stand, a frame, a spawner or a container. */
	private record Target(Kind kind, Entity entity, EquipmentSlot slot, BlockPos pos, ItemStack stack, int value) {
		Object key() {
			return entity != null ? (long) entity.getId() << 8 | (slot == null ? 255 : slot.ordinal()) : pos;
		}
	}

	/** How to get a target: the point to look at, and the block to mine first if one is in the way. */
	private record Plan(Target target, Vec3 aim, BlockPos blocker) {}

	/** A block being mined: a spawner, or a block in the way of loot. */
	private static final class Break {
		final BlockPos pos;
		final Direction side;
		final Vec3 aim;
		final boolean spawner;
		final int tool;
		final int start;
		final int value;
		int heldSince;
		int offTarget;
		int finishedAt = -1;

		Break(BlockPos pos, Direction side, Vec3 aim, boolean spawner, int tool, int start, int value) {
			this.value = value;
			this.pos = pos;
			this.side = side;
			this.aim = aim;
			this.spawner = spawner;
			this.tool = tool;
			this.start = start;
		}
	}

	private record Container(BlockPos pos, boolean looted) {}

	private record Beam(BlockPos pos, String label, int color) {}

	private final Random random = new Random();
	private final Map<Object, Long> pending = new HashMap<>();
	private final Map<Object, Integer> tries = new HashMap<>();
	/** Hotbar slots a grab is filling, to when; the client doesn't see the item land until the server says. */
	private final Map<Integer, Long> filling = new HashMap<>();
	private final Set<BlockPos> looted = new HashSet<>();
	/** Blocks the server wouldn't let us break (claims, protection): left alone. */
	private final Set<BlockPos> unbreakable = new HashSet<>();
	private final Map<BlockPos, Integer> breakFails = new HashMap<>();

	private long nextActionAt;
	private long nextGrabAt;
	private long nextClickAt;
	private Target current;
	private Break breaking;
	private BlockPos opening;
	private long openedAt;
	private boolean crouching;
	private int crouchSince;
	/** The slot you held before the module first changed it, put back once it's idle. */
	private int originalSlot = -1;
	private int idleTicks;
	private int grabbed;

	private List<Target> targets = List.of();
	private List<Container> containers = List.of();
	private List<Beam> beams = List.of();

	public LootDropModule() {
		super("Loot Drop", "Clears lootdrops: armor stands, item frames, spawners and chests, best first, the way a player would", Category.AUTO);
	}

	@Override
	public String getInfo() {
		int left = targets.size();
		for (Container container : containers) {
			if (!container.looted) left++;
		}
		return left + " left";
	}

	@Override
	protected void onEnable() {
		grabbed = 0;
		idleTicks = 0;
	}

	@Override
	protected void onDisable() {
		if (breaking != null && breaking.finishedAt < 0 && mc.getConnection() != null) sendAction(breaking, ServerboundPlayerActionPacket.Action.ABORT_DESTROY_BLOCK);
		breaking = null;
		if (mc.player != null) {
			releaseCrouch();
			restoreSlot();
		}
		crouching = false;
		pending.clear();
		tries.clear();
		filling.clear();
		looted.clear();
		unbreakable.clear();
		breakFails.clear();
		current = null;
		opening = null;
		targets = List.of();
		containers = List.of();
		beams = List.of();
	}

	@Override
	public void onTick() {
		if (mc.player == null || mc.level == null) return;
		long now = System.currentTimeMillis();
		pending.values().removeIf(time -> now - time > RETRY_MILLIS);
		filling.entrySet().removeIf(entry -> now - entry.getValue() > RETRY_MILLIS || !mc.player.getInventory().getItem(entry.getKey()).isEmpty());
		scanBlocks();
		scanEntities();

		AbstractContainerMenu menu = mc.player.containerMenu;
		if (menu != mc.player.inventoryMenu) {
			lootOpen(menu);
			return;
		}
		if (Mc.screen() != null) return;
		if (opening != null && now - openedAt > OPEN_WAIT_MILLIS) opening = null;

		// Stands and frames first, quickly, each one looked at before it's clicked
		if (quickGrab()) {
			idleTicks = 0;
			return;
		}
		// A block being mined has the module to itself: nothing else happens till it's done
		if (breaking != null) {
			idleTicks = 0;
			continueBreak();
			return;
		}
		if (now < nextActionAt || opening != null) return;
		if (dropJunk.get() && dropJunk()) return;

		Plan plan = choose();
		if (plan == null) {
			current = null;
			if (++idleTicks == 40) restoreSlot();
			return;
		}
		idleTicks = 0;
		current = plan.target;
		lookAt(plan.aim);
		act(plan);
	}

	/** Whether Spawner Mine is on here, so other modules leave spawners to it. */
	public boolean minesSpawners() {
		return isEnabled() && spawnerMine.get();
	}

	/** Whether it's grabbing, mining or looting right now; Spawner Beam's mining waits for it. */
	public boolean busy() {
		if (!isEnabled() || mc.player == null || mc.level == null) return false;
		return breaking != null || opening != null || mc.player.containerMenu != mc.player.inventoryMenu || !quickTargets().isEmpty();
	}

	// ---------------------------------------------------------------- choosing

	/** The most valuable thing that can be got from here, and how. */
	private Plan choose() {
		boolean hand = handAvailable();
		boolean pick = spawnerMine.get() && silkPickaxe() >= 0 && roomForSpawner();
		boolean room = mc.player.getInventory().getFreeSlot() >= 0;
		List<Target> candidates = new ArrayList<>();
		for (Target target : targets) {
			if (target.kind == Kind.STAND && (!armorStands.get() || !hand)) continue;
			if (target.kind == Kind.FRAME && !itemFrames.get()) continue;
			if (target.kind == Kind.SPAWNER && !pick) continue;
			if (pending.containsKey(target.key()) || tries.getOrDefault(target.key(), 0) >= MAX_TRIES) continue;
			candidates.add(target);
		}
		if (openContainers.get() && room) {
			for (Container container : containers) {
				if (!container.looted) candidates.add(new Target(Kind.CONTAINER, null, null, container.pos, ItemStack.EMPTY, CONTAINER_VALUE));
			}
		}
		Comparator<Target> nearest = Comparator.comparingDouble(target -> center(target).distanceToSqr(mc.player.getEyePosition()));
		// The one being worked on stays first among equals, so the look doesn't flick between two
		Comparator<Target> sticky = Comparator.comparingInt(target -> current != null && target.key().equals(current.key()) ? 0 : 1);
		candidates.sort(bestFirst.get()
			? Comparator.<Target>comparingInt(target -> -target.value).thenComparing(sticky).thenComparing(nearest)
			: sticky.thenComparing(nearest));
		for (Target target : candidates) {
			Plan plan = plan(target);
			if (plan != null) return plan;
		}
		return null;
	}

	private static Vec3 center(Target target) {
		return target.entity != null ? target.entity.getBoundingBox().getCenter() : Vec3.atCenterOf(target.pos);
	}

	/** Where to look to get {@code target}, and what to mine first; null if it can't be got from here. */
	private Plan plan(Target target) {
		Vec3 eyes = mc.player.getEyePosition();
		Vec3 aim;
		if (target.entity instanceof ArmorStand stand) {
			aim = standAim(stand, target.slot, eyes);
			if (aim == null || eyes.distanceTo(aim) > entityReach()) return null;
		} else if (target.entity != null) {
			AABB box = target.entity.getBoundingBox();
			aim = nearestPoint(box.deflate(0.02), eyes);
			if (eyes.distanceTo(aim) > entityReach()) return null;
		} else {
			double reach = target.kind == Kind.CONTAINER ? chestReach() : mineReach();
			if (distanceTo(new AABB(target.pos), eyes) > reach) return null;
			aim = nearestPoint(new AABB(target.pos).deflate(0.1), eyes);
			// A chest with a block on it won't open: that block goes first
			if (target.kind == Kind.CONTAINER && mc.level.getBlockState(target.pos).getBlock() instanceof ChestBlock
				&& mc.level.getBlockState(target.pos.above()).isRedstoneConductor(mc.level, target.pos.above())) {
				return blockerPlan(target, target.pos.above(), null);
			}
		}
		// Stands and frames that can be grabbed are Quick Grab's; the queue only digs to the rest
		if (target.entity != null && throughWalls.get()) return null;
		BlockHitResult hit = mc.level.clip(new ClipContext(eyes, aim, ClipContext.Block.OUTLINE, ClipContext.Fluid.NONE, mc.player));
		if (hit.getType() != HitResult.Type.BLOCK || target.pos != null && hit.getBlockPos().equals(target.pos)) return target.entity != null ? null : new Plan(target, aim, null);
		return blockerPlan(target, hit.getBlockPos(), hit.getLocation());
	}

	/**
	 * A plan to mine {@code blocker} on the way to {@code target}, if it may be mined. It's looked at
	 * where the line of sight meets it ({@code at}, or its nearest point), nudged in; if another block
	 * is in front of that, that one goes first.
	 */
	private Plan blockerPlan(Target target, BlockPos blocker, Vec3 at) {
		Vec3 eyes = mc.player.getEyePosition();
		for (int i = 0; i < 4; i++) {
			if (!digToLoot.get() || !mineable(blocker)) return null;
			Vec3 point = at != null ? at : nearestPoint(new AABB(blocker).deflate(0.1), eyes);
			Vec3 aim = point.add(point.subtract(eyes).normalize().scale(0.05));
			BlockHitResult hit = mc.level.clip(new ClipContext(eyes, aim, ClipContext.Block.OUTLINE, ClipContext.Fluid.NONE, mc.player));
			if (hit.getType() != HitResult.Type.BLOCK || hit.getBlockPos().equals(blocker)) return new Plan(target, aim, blocker);
			blocker = hit.getBlockPos();
			at = hit.getLocation();
		}
		return null;
	}

	/** Whether a block in the way may be mined: breakable, in vanilla reach, not loot, and not letting lava in. */
	private boolean mineable(BlockPos pos) {
		BlockState state = mc.level.getBlockState(pos);
		if (state.isAir() || unbreakable.contains(pos) || state.getDestroySpeed(mc.level, pos) < 0) return false;
		if (state.is(Blocks.SPAWNER) || mc.level.getBlockEntity(pos) != null && isLootContainer(mc.level.getBlockEntity(pos))) return false;
		if (pos.equals(mc.player.blockPosition().below())) return false;
		if (distanceTo(new AABB(pos), mc.player.getEyePosition()) > mineReach()) return false;
		for (Direction direction : Direction.values()) {
			if (mc.level.getFluidState(pos.relative(direction)).is(FluidTags.LAVA)) return false;
		}
		return true;
	}

	/**
	 * The point to click a stand at for one slot: on the side facing you, at the height the stand
	 * reads that slot (feet low, then legs, chest, head; a hand below all of them; small stands
	 * differ, and the stand divides by its size first). From right above, only the head is
	 * reachable, through the top.
	 */
	private static Vec3 standAim(ArmorStand stand, EquipmentSlot slot, Vec3 eyes) {
		boolean small = stand.isSmall();
		double size = stand.getScale() * stand.getAgeScale();
		double y = switch (slot) {
			case FEET -> small ? 0.2 : 0.3;
			case LEGS -> small ? 1.0 : 0.7;
			case CHEST -> small ? 1.5 : 1.2;
			case HEAD -> small ? 1.95 : 1.8;
			default -> 0.02;
		};
		AABB box = stand.getBoundingBox();
		boolean above = eyes.x > box.minX && eyes.x < box.maxX && eyes.z > box.minZ && eyes.z < box.maxZ;
		if (above) return slot == EquipmentSlot.HEAD && eyes.y > box.maxY ? new Vec3(box.getCenter().x, box.maxY, box.getCenter().z) : null;
		double x = Math.clamp(eyes.x, box.minX + 0.04, box.maxX - 0.04);
		double z = Math.clamp(eyes.z, box.minZ + 0.04, box.maxZ - 0.04);
		if (eyes.x <= box.minX) x = box.minX;
		else if (eyes.x >= box.maxX) x = box.maxX;
		if (eyes.z <= box.minZ) z = box.minZ;
		else if (eyes.z >= box.maxZ) z = box.maxZ;
		return new Vec3(x, stand.getY() + y * size, z);
	}

	/** The slot a click at {@code localY} above a stand's feet takes, as the stand works it out. */
	private static EquipmentSlot slotAt(ArmorStand stand, double localY) {
		boolean small = stand.isSmall();
		double y = localY / (stand.getScale() * stand.getAgeScale());
		if (y >= 0.1 && y < 0.1 + (small ? 0.8 : 0.45) && has(stand, EquipmentSlot.FEET)) return EquipmentSlot.FEET;
		if (y >= 0.9 + (small ? 0.3 : 0) && y < 0.9 + (small ? 1.0 : 0.7) && has(stand, EquipmentSlot.CHEST)) return EquipmentSlot.CHEST;
		if (y >= 0.4 && y < 0.4 + (small ? 1.0 : 0.8) && has(stand, EquipmentSlot.LEGS)) return EquipmentSlot.LEGS;
		if (y >= 1.6 && has(stand, EquipmentSlot.HEAD)) return EquipmentSlot.HEAD;
		if (!has(stand, EquipmentSlot.MAINHAND) && has(stand, EquipmentSlot.OFFHAND)) return EquipmentSlot.OFFHAND;
		return EquipmentSlot.MAINHAND;
	}

	private static boolean has(ArmorStand stand, EquipmentSlot slot) {
		return !stand.getItemBySlot(slot).isEmpty();
	}

	// ---------------------------------------------------------------- quick grab

	/**
	 * Grabs from stands and frames as you pass, most valuable first. The server is always shown the
	 * look first: the grab's look goes out in the movement packet the tick before the click (and each
	 * extra grab in a tick sends its own look packet just before its click), and the click lands on
	 * that line of sight at the height of the slot it takes, so from above a chest slot elytra comes
	 * off as surely as from the side. Gives way to nothing but a spawner break that's landing; a
	 * spawner being mined is let go for anything worth more, and picked up again after.
	 */
	private boolean quickGrab() {
		if (System.currentTimeMillis() < nextGrabAt) return false;
		List<Target> ready = quickTargets();
		if (ready.isEmpty()) return false;
		Break b = breaking;
		if (b != null) {
			if (b.finishedAt >= 0 || ready.get(0).value <= b.value) return false;
			abortBreak();
			nextActionAt = 0;
		}
		Vec3 eyes = mc.player.getEyePosition();
		int sent = 0;
		for (int i = 0; i < ready.size() && sent < perTick.getInt(); i++) {
			Target target = ready.get(i);
			Vec3 aim = quickAim(target);
			Rotation want = Rotation.between(eyes, aim);
			if (sent == 0) {
				// The first one this tick: only once the server already has the look, from the last movement packet
				if (FemboyWare.getRotations().getServerRotation().distanceTo(want) > 2f) {
					FemboyWare.getRotations().request(want, ROTATION_PRIORITY + 5, 180f, false);
					return true;
				}
			} else {
				FemboyWare.getRotations().sendPacketRotation(want);
			}
			if (!quickClick(target, aim)) {
				if (sent == 0) {
					FemboyWare.getRotations().request(want, ROTATION_PRIORITY + 5, 180f, false);
					return true;
				}
				break;
			}
			sent++;
		}
		// Turn to the next one in this tick's movement packet, so it can go next tick
		List<Target> left = quickTargets();
		if (!left.isEmpty()) FemboyWare.getRotations().request(Rotation.between(eyes, quickAim(left.get(0))), ROTATION_PRIORITY + 5, 180f, false);
		if (grabDelay.get() > 0) nextGrabAt = System.currentTimeMillis() + (long) (grabDelay.get() * (0.8 + random.nextDouble() * 0.4));
		return true;
	}

	/** Stands and frames that can be grabbed from where you are, best first. */
	private List<Target> quickTargets() {
		Vec3 eyes = mc.player.getEyePosition();
		boolean hand = emptyHotbar() >= 0 || makeRoom.get() && InventoryUtil.findMain(ItemStack::isEmpty) >= 0 && worstHotbar() >= 0;
		List<Target> ready = new ArrayList<>();
		for (Target target : targets) {
			if (target.entity == null) continue;
			if (target.kind == Kind.STAND ? !armorStands.get() || !hand : !itemFrames.get()) continue;
			if (pending.containsKey(target.key()) || tries.getOrDefault(target.key(), 0) >= MAX_TRIES) continue;
			if (distanceTo(target.entity.getBoundingBox(), eyes) > Math.min(range.get(), 5.9)) continue;
			Vec3 aim = quickAim(target);
			if (!throughWalls.get()) {
				BlockHitResult hit = mc.level.clip(new ClipContext(eyes, aim, ClipContext.Block.OUTLINE, ClipContext.Fluid.NONE, mc.player));
				if (hit.getType() == HitResult.Type.BLOCK) continue;
			}
			ready.add(target);
		}
		Comparator<Target> nearest = Comparator.comparingDouble(target -> target.entity.distanceToSqr(mc.player));
		ready.sort(bestFirst.get() ? Comparator.<Target>comparingInt(target -> -target.value).thenComparing(nearest) : nearest);
		return ready;
	}

	/** Where to look for a quick grab: a stand's slot height on its middle, a frame's middle. */
	private static Vec3 quickAim(Target target) {
		if (target.entity instanceof ArmorStand stand) return standSlotPoint(stand, target.slot);
		return target.entity.getBoundingBox().getCenter();
	}

	/** A stand's middle at the height it reads {@code slot} at. */
	private static Vec3 standSlotPoint(ArmorStand stand, EquipmentSlot slot) {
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

	/** Clicks one stand slot or frame where the server's look meets it; false if the look isn't on it yet. */
	private boolean quickClick(Target target, Vec3 aim) {
		Vec3 eyes = mc.player.getEyePosition();
		Vec3 look = serverLook();
		// The point on the line of sight nearest the aim: where the click lands
		Vec3 click = eyes.add(look.scale(aim.subtract(eyes).dot(look)));
		if (click.distanceTo(aim) > 0.08) return false;
		if (target.entity instanceof ArmorStand stand) {
			if (slotAt(stand, click.y - stand.getY()) != target.slot) return false;
			int hand = emptyHotbar();
			if (hand < 0 && makeRoom.get() && makeRoom()) hand = emptyHotbar();
			if (hand < 0) return false;
			if (mc.player.getInventory().getSelectedSlot() != hand) selectSlot(hand);
			EntityHitResult hit = new EntityHitResult(stand, click);
			//? if >=26.1 {
			/*mc.gameMode.interact(mc.player, stand, hit, InteractionHand.MAIN_HAND);
			*///?} else {
			mc.gameMode.interactAt(mc.player, stand, hit, InteractionHand.MAIN_HAND);
			//?}
			// No swing: a vanilla client leaves that to the server for an armor stand
			filling.put(hand, System.currentTimeMillis());
			noteGrab(target, "an armor stand");
		} else {
			mc.gameMode.attack(mc.player, target.entity);
			mc.player.swing(InteractionHand.MAIN_HAND);
			noteGrab(target, "an item frame");
		}
		return true;
	}

	private void noteGrab(Target target, String from) {
		pending.put(target.key(), System.currentTimeMillis());
		tries.merge(target.key(), 1, Integer::sum);
		grabbed++;
		if (log.get()) ChatUtil.info("Took " + target.stack.getHoverName().getString() + (target.stack.getCount() > 1 ? " x" + target.stack.getCount() : "") + " from " + from);
	}

	// ---------------------------------------------------------------- acting

	private void lookAt(Vec3 point) {
		float speed = (float) (turnSpeed.get() * (0.85 + random.nextDouble() * 0.3));
		FemboyWare.getRotations().request(Rotation.between(mc.player.getEyePosition(), point), ROTATION_PRIORITY, speed, false);
	}

	private Vec3 serverLook() {
		return FemboyWare.getRotations().getServerRotation().toVector();
	}

	/** The block the server's look lands on within {@code reach}. */
	private BlockHitResult lookBlock(double reach) {
		Vec3 eyes = mc.player.getEyePosition();
		return mc.level.clip(new ClipContext(eyes, eyes.add(serverLook().scale(reach)), ClipContext.Block.OUTLINE, ClipContext.Fluid.NONE, mc.player));
	}

	/** Where the server's look meets {@code entity}, if it does within reach and (unless Through Walls) before any block. */
	private Vec3 lookEntity(Entity entity) {
		Vec3 eyes = mc.player.getEyePosition();
		Optional<Vec3> hit = entity.getBoundingBox().clip(eyes, eyes.add(serverLook().scale(entityReach())));
		if (hit.isEmpty()) return null;
		if (!throughWalls.get()) {
			BlockHitResult block = lookBlock(entityReach());
			if (block.getType() == HitResult.Type.BLOCK && block.getLocation().distanceToSqr(eyes) < hit.get().distanceToSqr(eyes)) return null;
		}
		return hit.get();
	}

	/** Acts on the plan if the server already has our look on it; otherwise the turn carries on next tick. */
	private void act(Plan plan) {
		Target target = plan.target;
		if (plan.blocker != null) {
			BlockHitResult hit = lookBlock(mineReach());
			if (hit.getType() == HitResult.Type.BLOCK && hit.getBlockPos().equals(plan.blocker)) {
				startBreak(plan.blocker, hit, false);
			}
			return;
		}
		switch (target.kind) {
			case STAND -> {
				ArmorStand stand = (ArmorStand) target.entity;
				Vec3 hit = lookEntity(stand);
				if (hit == null) return;
				EquipmentSlot slot = slotAt(stand, hit.y - stand.getY());
				ItemStack stack = stand.getItemBySlot(slot);
				if (stack.isEmpty() || skipped(stack) || slot.getType() == EquipmentSlot.Type.HAND && !stand.showArms()) return;
				int hand = emptyHotbar();
				if (hand < 0) {
					if (makeRoom.get() && canClickInventory() && makeRoom()) delay(actionDelay.get());
					return;
				}
				if (mc.player.getInventory().getSelectedSlot() != hand) selectSlot(hand);
				EntityHitResult click = new EntityHitResult(stand, hit);
				//? if >=26.1 {
				/*mc.gameMode.interact(mc.player, stand, click, InteractionHand.MAIN_HAND);
				*///?} else {
				mc.gameMode.interactAt(mc.player, stand, click, InteractionHand.MAIN_HAND);
				//?}
				// No swing: a vanilla client leaves that to the server for an armor stand
				filling.put(hand, System.currentTimeMillis());
				took(target, stack, "an armor stand");
			}
			case FRAME -> {
				if (lookEntity(target.entity) == null) return;
				mc.gameMode.attack(mc.player, target.entity);
				mc.player.swing(InteractionHand.MAIN_HAND);
				took(target, target.stack, "an item frame");
			}
			case SPAWNER -> {
				int pick = silkPickaxe();
				if (pick >= Inventory.SELECTION_SIZE) {
					// In the inventory: bring it down to the hotbar first, while you stand still
					int hotbar = worstHotbar();
					if (hotbar >= 0 && canClickInventory()) {
						InventoryUtil.swapWithHotbar(pick, hotbar);
						delay(actionDelay.get());
					}
					return;
				}
				BlockHitResult hit = lookBlock(mineReach());
				if (hit.getType() == HitResult.Type.BLOCK && hit.getBlockPos().equals(target.pos)) startBreak(target.pos, hit, true);
			}
			case CONTAINER -> {
				BlockHitResult hit = lookBlock(chestReach());
				if (hit.getType() != HitResult.Type.BLOCK || !hit.getBlockPos().equals(target.pos) || mc.player.isShiftKeyDown()) return;
				markLooted(target.pos);
				mc.gameMode.useItemOn(mc.player, InteractionHand.MAIN_HAND, hit);
				mc.player.swing(InteractionHand.MAIN_HAND);
				opening = target.pos;
				openedAt = System.currentTimeMillis();
				nextClickAt = openedAt + 250 + random.nextInt(200);
				delay(actionDelay.get());
			}
		}
	}

	private void took(Target target, ItemStack stack, String from) {
		pending.put(target.key(), System.currentTimeMillis());
		tries.merge(target.key(), 1, Integer::sum);
		grabbed++;
		if (log.get()) ChatUtil.info("Took " + stack.getHoverName().getString() + (stack.getCount() > 1 ? " x" + stack.getCount() : "") + " from " + from);
		delay(actionDelay.get());
	}

	/** Waits roughly {@code millis}, give or take a fifth, before the next action. */
	private void delay(double millis) {
		nextActionAt = System.currentTimeMillis() + (long) (millis * (0.8 + random.nextDouble() * 0.4));
	}

	// ---------------------------------------------------------------- mining

	/** Starts mining {@code pos} from the face the look lands on, holding the right tool. */
	private void startBreak(BlockPos pos, BlockHitResult hit, boolean spawner) {
		BlockState state = mc.level.getBlockState(pos);
		int tool = spawner ? silkPickaxe() : FemboyWare.getModules().get(AutoToolModule.class).bestSlot(state);
		if (tool < 0 || tool >= Inventory.SELECTION_SIZE) tool = mc.player.getInventory().getSelectedSlot();
		boolean switched = mc.player.getInventory().getSelectedSlot() != tool;
		if (switched) selectSlot(tool);
		breaking = new Break(pos, hit.getDirection(), hit.getLocation(), spawner, tool, mc.player.tickCount, current == null ? 0 : current.value);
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
			if (!there && b.spawner) grabbed++;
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

	private double entityReach() {
		return Math.min(range.get(), mc.player.entityInteractionRange());
	}

	private double mineReach() {
		return Math.min(mineRange.get(), mc.player.blockInteractionRange());
	}

	private double chestReach() {
		return Math.min(chestRange.get(), mc.player.blockInteractionRange());
	}

	// ---------------------------------------------------------------- inventory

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

	/** Whether a stand can be handed an empty hand: one's free, or Make Room can free one now. */
	private boolean handAvailable() {
		if (emptyHotbar() >= 0) return true;
		return makeRoom.get() && canClickInventory() && InventoryUtil.findMain(ItemStack::isEmpty) >= 0 && worstHotbar() >= 0;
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
	 * Moves the hotbar's least valuable item up into an empty inventory slot. Swapped across with a
	 * hotbar-key click rather than shift-clicked, which would put on armour instead.
	 */
	private boolean makeRoom() {
		int free = InventoryUtil.findMain(ItemStack::isEmpty);
		int worst = worstHotbar();
		if (free < 0 || worst < 0 || filling.containsKey(worst)) return false;
		InventoryUtil.swapWithHotbar(free, worst);
		return true;
	}

	/** The hotbar slot holding the least valuable item (an empty one first), never the silk pickaxe. */
	private int worstHotbar() {
		Inventory inventory = mc.player.getInventory();
		int worst = -1, worstValue = Integer.MAX_VALUE;
		for (int slot = 0; slot < Inventory.SELECTION_SIZE; slot++) {
			if (filling.containsKey(slot)) continue;
			ItemStack stack = inventory.getItem(slot);
			if (stack.is(ItemTags.PICKAXES) && InventoryUtil.getEnchantmentLevel(stack, Enchantments.SILK_TOUCH) > 0) continue;
			int value = value(stack);
			if (value < worstValue) {
				worst = slot;
				worstValue = value;
			}
		}
		return worst;
	}

	/** Throws out one stack of junk when the inventory is full and there's still loot near; true if it did. */
	private boolean dropJunk() {
		if (mc.player.getInventory().getFreeSlot() >= 0 || targets.isEmpty() && containers.stream().allMatch(Container::looted)) return false;
		if (!canClickInventory()) return false;
		int junk = InventoryUtil.findInventory(LootDropModule::isJunk);
		if (junk < 0) return false;
		InventoryUtil.click(InventoryUtil.screenSlot(junk), 1, ClickType.THROW);
		delay(actionDelay.get());
		return true;
	}

	// ---------------------------------------------------------------- containers

	/** Marks a container done, and the other half of a double chest with it. */
	private void markLooted(BlockPos pos) {
		looted.add(pos);
		BlockState state = mc.level.getBlockState(pos);
		if (state.getBlock() instanceof ChestBlock && state.getValue(ChestBlock.TYPE) != ChestType.SINGLE) {
			looted.add(pos.relative(ChestBlock.getConnectedDirection(state)));
		}
	}

	/** Empties a container this module opened, best items first at a human pace, then closes it. */
	private void lootOpen(AbstractContainerMenu menu) {
		if (opening == null || menu instanceof LocalMenu || !(menu instanceof ChestMenu || menu instanceof ShulkerBoxMenu)) return;
		long now = System.currentTimeMillis();
		if (now < nextClickAt) return;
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
			delay(actionDelay.get());
			return;
		}
		mc.gameMode.handleInventoryMouseClick(menu.containerId, best.index, 0, ClickType.QUICK_MOVE, mc.player);
		// A person's clicks are uneven: mostly near the delay, now and then a longer pause
		double wait = clickDelay.get() * (0.75 + random.nextDouble() * 0.5) + (random.nextInt(8) == 0 ? 120 + random.nextInt(180) : 0);
		nextClickAt = now + (long) wait;
	}

	// ---------------------------------------------------------------- scanning

	private void scanEntities() {
		List<Target> found = new ArrayList<>();
		for (Entity entity : mc.level.entitiesForRendering()) {
			if (entity instanceof ArmorStand stand && !stand.isMarker()) {
				for (EquipmentSlot slot : STAND_SLOTS) {
					ItemStack stack = stand.getItemBySlot(slot);
					if (stack.isEmpty() || skipped(stack)) continue;
					// Hands can only be taken from a stand that shows its arms, and the off hand once the main is empty
					if (slot.getType() == EquipmentSlot.Type.HAND && !stand.showArms()) continue;
					if (slot == EquipmentSlot.OFFHAND && has(stand, EquipmentSlot.MAINHAND)) continue;
					found.add(new Target(Kind.STAND, stand, slot, null, stack, value(stack)));
				}
			} else if (entity instanceof ItemFrame frame && !frame.getItem().isEmpty() && !skipped(frame.getItem())) {
				found.add(new Target(Kind.FRAME, frame, null, null, frame.getItem(), value(frame.getItem())));
			}
		}
		int spawnerValue = value(new ItemStack(Items.SPAWNER));
		for (Beam beam : beams) {
			if (!unbreakable.contains(beam.pos)) found.add(new Target(Kind.SPAWNER, null, null, beam.pos, ItemStack.EMPTY, spawnerValue));
		}
		targets = found;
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

	static boolean isLootContainer(BlockEntity be) {
		return be instanceof ChestBlockEntity || be instanceof BarrelBlockEntity || be instanceof ShulkerBoxBlockEntity;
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
	static boolean skipped(ItemStack stack) {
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
	static int mobColor(String mob) {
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
		return point.distanceTo(nearestPoint(box, point));
	}

	/** The point of {@code box} closest to {@code point}. */
	private static Vec3 nearestPoint(AABB box, Vec3 point) {
		return new Vec3(Math.clamp(point.x, box.minX, box.maxX), Math.clamp(point.y, box.minY, box.maxY), Math.clamp(point.z, box.minZ, box.maxZ));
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
			Map<Entity, List<Target>> byEntity = new HashMap<>();
			for (Target target : targets) {
				if (target.entity != null) byEntity.computeIfAbsent(target.entity, e -> new ArrayList<>()).add(target);
			}
			for (Map.Entry<Entity, List<Target>> entry : byEntity.entrySet()) {
				Entity entity = entry.getKey();
				Vec3 offset = entity.getPosition(tickDelta).subtract(entity.position());
				AABB box = entity.getBoundingBox().move(offset);
				if (lootEsp.get()) {
					RenderUtil.drawBox(event, box, (color & 0x00FFFFFF) | 0x30000000, color, 1.5f, true);
					List<Target> items = entry.getValue();
					items.sort(Comparator.comparingInt(target -> -target.value));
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
		Break b = breaking;
		if (b != null) RenderUtil.drawBox(event, new AABB(b.pos), 0x30FF4060, 0xFFFF4060, 2f, true);
		if (tracer.get() && nearest != null) RenderUtil.drawLine(event, RenderUtil.tracerOrigin(event), nearest, color, 2f, true);
	}
}
