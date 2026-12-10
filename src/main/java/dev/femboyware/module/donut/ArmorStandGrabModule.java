package dev.femboyware.module.donut;

import dev.femboyware.FemboyWare;
import dev.femboyware.event.Render3DEvent;
import dev.femboyware.module.Category;
import dev.femboyware.module.Module;
import dev.femboyware.setting.BoolSetting;
import dev.femboyware.setting.ColorSetting;
import dev.femboyware.setting.NumberSetting;
import dev.femboyware.util.InventoryUtil;
import dev.femboyware.util.RenderUtil;
import dev.femboyware.util.Rotation;
import net.minecraft.core.BlockPos;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.entity.player.Input;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.Vec3;

/**
 * Takes dragon heads and elytras (and optionally netherite and mob heads) off nearby armor stands.
 * Ported as close to 1:1 as possible from a friend's Meteor addon, with their permission.
 */
public class ArmorStandGrabModule extends Module {
	private static final int BEAM_BOTTOM_Y = -64;
	private static final double SPIN_STEP = 30.0;
	private static final double SPIN_RANGE = 3.1;

	private final NumberSetting range = add(new NumberSetting("Range", "How close an armor stand has to be, in blocks", 3.5, 1.0, 6.0, 0.1));
	private final NumberSetting delay = add(new NumberSetting("Delay", "Ticks between each grab (20 ticks = 1 second)", 5, 5, 40, 1));
	private final BoolSetting takeElyAndDragonHead = add(new BoolSetting("Take Ely + Dragon Head", "Grab elytras and dragon heads off armor stands. Elytras first, since they're worth more", true));
	private final BoolSetting takeNetherite = add(new BoolSetting("Take Netherite", "Grab netherite helmets, chestplates, leggings and boots off armor stands", false));
	private final BoolSetting takeMobHeads = add(new BoolSetting("Take Mob Heads", "Grab mob heads and skulls off armor stands (skeleton, zombie, creeper, piglin)", false));
	private final BoolSetting spin = add(new BoolSetting("Spin 360", "Spin a full 360 while an armor stand you want is within 3.1 blocks and its upper half is covered by solid blocks, until the grab works", false));
	private final BoolSetting showBeams = add(new BoolSetting("Show Beams", "Draw a beam on armor stands that have a dragon head or an elytra", true));
	private final NumberSetting beamWidth = add(new NumberSetting("Beam Width", "Thickness of the beams in blocks", 0.3, 0.05, 1.0, 0.01)).visibleWhen(showBeams::get);
	private final ColorSetting dragonBeamColor = add(new ColorSetting("Dragon Head Color", "Beam color for armor stands with a dragon head", 0x78AA00FF)).visibleWhen(showBeams::get);
	private final ColorSetting elytraBeamColor = add(new ColorSetting("Elytra Color", "Beam color for armor stands with an elytra", 0x78FF0000)).visibleWhen(showBeams::get);
	private final BoolSetting showTraces = add(new BoolSetting("Show Traces", "Draw a line from you to armor stands with a dragon head or elytra, for people who don't want the full beam", false));
	private final NumberSetting tracerWidth = add(new NumberSetting("Tracer Width", "Thickness of the tracers in blocks", 0.01, 0.005, 0.02, 0.001)).visibleWhen(showTraces::get);
	private final ColorSetting dragonTracerColor = add(new ColorSetting("Tracer Dragon Head Color", "Tracer color for armor stands with a dragon head", 0xFFAA00FF)).visibleWhen(showTraces::get);
	private final ColorSetting elytraTracerColor = add(new ColorSetting("Tracer Elytra Color", "Tracer color for armor stands with an elytra", 0xFFFF0000)).visibleWhen(showTraces::get);

	private int cooldown;
	/** The last tick a stand had something to take and a hand was free for it. */
	private int busyTick = Integer.MIN_VALUE;
	private double spinProgress;
	private double spinYaw;

	public ArmorStandGrabModule() {
		super("Armor Stand Grab", "Automatically takes dragon heads and elytras off nearby armor stands", Category.AUTO);
	}

	@Override
	protected void onEnable() {
		cooldown = 0;
		spinProgress = 0.0;
	}

	@Override
	public void onTick() {
		if (mc.player == null || mc.level == null || mc.gameMode == null) return;
		Vec3 eye = mc.player.getEyePosition();
		double maxDist = range.get();
		ArmorStand bestStand = null;
		EquipmentSlot bestSlot = null;
		double bestDist = Double.MAX_VALUE;
		int bestRank = Integer.MAX_VALUE;

		for (Entity entity : mc.level.entitiesForRendering()) {
			if (!(entity instanceof ArmorStand stand) || stand.isMarker()) continue;
			double dist = eye.distanceTo(stand.getBoundingBox().getCenter());
			if (dist > maxDist) continue;
			EquipmentSlot slot = pickSlot(stand);
			if (slot == null) continue;
			int rank = rankOf(stand, slot);
			if (rank < bestRank || rank == bestRank && dist < bestDist) {
				bestStand = stand;
				bestSlot = slot;
				bestDist = dist;
				bestRank = rank;
			}
		}

		if (bestStand != null) setSneakInput(false);

		if (bestStand != null && spin.get() && !(bestDist > SPIN_RANGE) && isBoxedIn(bestStand)) spin();
		else spinProgress = 0.0;

		if (bestStand == null) return;
		if (mc.player.getMainHandItem().isEmpty() || InventoryUtil.findHotbar(ItemStack::isEmpty) != -1) busyTick = mc.player.tickCount;
		if (cooldown > 0) {
			cooldown--;
			return;
		}
		if (!mc.player.getMainHandItem().isEmpty()) {
			int empty = InventoryUtil.findHotbar(ItemStack::isEmpty);
			if (empty == -1) return;
			InventoryUtil.select(empty);
		}
		grab(bestStand, bestSlot);
		cooldown = (int) Math.round(delay.get());
	}

	/** Whether it has a stand to take from right now; Spawner Beam's mining waits for it. */
	public boolean busy() {
		return isEnabled() && mc.player != null && mc.player.tickCount - busyTick <= 2;
	}

	@Override
	public void onRender3D(Render3DEvent event) {
		if ((!showBeams.get() && !showTraces.get()) || mc.level == null) return;
		double top = mc.level.getMinY() + mc.level.getHeight();
		double bottom = Math.max(BEAM_BOTTOM_Y, mc.level.getMinY());
		for (Entity entity : mc.level.entitiesForRendering()) {
			if (!(entity instanceof ArmorStand stand)) continue;
			boolean dragon = stand.getItemBySlot(EquipmentSlot.HEAD).is(Items.DRAGON_HEAD);
			boolean elytra = stand.getItemBySlot(EquipmentSlot.CHEST).is(Items.ELYTRA);
			if (!dragon && !elytra) continue;
			double x = stand.getX();
			double z = stand.getZ();
			if (showBeams.get()) {
				double half = beamWidth.get() / 2.0;
				if (dragon) drawBeam(event, x, z, half, bottom, top, dragonBeamColor.get());
				if (elytra) drawBeam(event, x, z, dragon ? half * 0.5 : half, bottom, top, elytraBeamColor.get());
			}
			if (showTraces.get()) drawTrace(event, stand, dragon ? dragonTracerColor.get() : elytraTracerColor.get());
		}
	}

	private void drawBeam(Render3DEvent event, double x, double z, double half, double bottom, double top, int color) {
		int outline = color | 0xFF000000;
		RenderUtil.drawBox(event, new AABB(x - half, bottom, z - half, x + half, top, z + half), color, outline, 1.0f);
	}

	private void drawTrace(Render3DEvent event, ArmorStand stand, int color) {
		Vec3 from = RenderUtil.tracerOrigin(event);
		Vec3 to = stand.getBoundingBox().getCenter();
		if (to.subtract(from).lengthSqr() < 1.0E-6) return;
		// Their tracer is a strip this many blocks wide; a line of about the same thickness up close
		RenderUtil.drawLine(event, from, to, color, (float) Math.max(1.0, tracerWidth.get() * 200.0));
	}

	private void setSneakInput(boolean sneaking) {
		mc.player.setShiftKeyDown(sneaking);
		mc.options.keyShift.setDown(sneaking);
		Input in = mc.player.input.keyPresses;
		mc.player.input.keyPresses = new Input(in.forward(), in.backward(), in.left(), in.right(), in.jump(), sneaking, in.sprint());
	}

	private void grab(ArmorStand stand, EquipmentSlot slot) {
		boolean small = stand.isSmall();
		// The stand reads the slot from the click's height over its size, feet first, then chest, legs
		// and head, each only if that slot holds something. A small stand's feet reach up to 0.45 and
		// its chest to 0.95, so its legs sit in between at 0.45-0.6 and its head above 0.95; 0.4 and
		// 0.9 would land on its boots and chestplate instead.
		double y = switch (slot) {
			case HEAD -> small ? 0.975 : 1.7;
			case CHEST -> small ? 0.7 : 1.2;
			case LEGS -> small ? 0.52 : 0.8;
			case FEET -> small ? 0.1 : 0.2;
			default -> small ? 0.7 : 1.2;
		};
		Vec3 hitPos = new Vec3(stand.getX(), stand.getY() + y * stand.getScale(), stand.getZ());
		EntityHitResult hit = new EntityHitResult(stand, hitPos);
		//? if >=26.1 {
		/*mc.gameMode.interact(mc.player, stand, hit, InteractionHand.MAIN_HAND);
		*///?} else {
		mc.gameMode.interactAt(mc.player, stand, hit, InteractionHand.MAIN_HAND);
		//?}
	}

	private boolean isBoxedIn(ArmorStand stand) {
		AABB box = stand.getBoundingBox();
		BlockPos base = stand.blockPosition();
		int top = (int) Math.floor(box.maxY - 0.001);
		BlockPos upper = new BlockPos(base.getX(), top, base.getZ());
		if (isOpen(upper.north()) || isOpen(upper.south()) || isOpen(upper.east()) || isOpen(upper.west())) return false;
		return !isOpen(upper.above());
	}

	private boolean isOpen(BlockPos pos) {
		return mc.level.getBlockState(pos).getCollisionShape(mc.level, pos).isEmpty();
	}

	private void spin() {
		if (spinProgress >= 360.0) spinProgress = 0.0;
		if (spinProgress == 0.0) spinYaw = mc.player.getYRot();
		spinYaw += SPIN_STEP;
		spinProgress += SPIN_STEP;
		FemboyWare.getRotations().request(new Rotation((float) spinYaw, mc.player.getXRot()), 100, 180f, true, false);
		mc.player.setYRot((float) spinYaw);
	}

	private int rankOf(ArmorStand stand, EquipmentSlot slot) {
		ItemStack stack = stand.getItemBySlot(slot);
		if (stack.is(Items.ELYTRA)) return 0;
		if (stack.is(Items.DRAGON_HEAD)) return 1;
		return isMobHead(stack) ? 3 : 2;
	}

	private EquipmentSlot pickSlot(ArmorStand stand) {
		EquipmentSlot best = null;
		int bestRank = Integer.MAX_VALUE;
		for (EquipmentSlot slot : new EquipmentSlot[] {EquipmentSlot.CHEST, EquipmentSlot.HEAD, EquipmentSlot.LEGS, EquipmentSlot.FEET}) {
			if (!wanted(stand, slot)) continue;
			int rank = rankOf(stand, slot);
			if (rank < bestRank) {
				best = slot;
				bestRank = rank;
			}
		}
		return best;
	}

	private boolean wanted(ArmorStand stand, EquipmentSlot slot) {
		ItemStack stack = stand.getItemBySlot(slot);
		if (stack.isEmpty()) return false;
		return switch (slot) {
			case HEAD -> takeElyAndDragonHead.get() && stack.is(Items.DRAGON_HEAD)
				|| takeMobHeads.get() && isMobHead(stack)
				|| takeNetherite.get() && stack.is(Items.NETHERITE_HELMET);
			case CHEST -> takeElyAndDragonHead.get() && stack.is(Items.ELYTRA) || takeNetherite.get() && stack.is(Items.NETHERITE_CHESTPLATE);
			case LEGS -> takeNetherite.get() && stack.is(Items.NETHERITE_LEGGINGS);
			case FEET -> takeNetherite.get() && stack.is(Items.NETHERITE_BOOTS);
			default -> false;
		};
	}

	private boolean isMobHead(ItemStack stack) {
		return stack.is(Items.SKELETON_SKULL) || stack.is(Items.ZOMBIE_HEAD) || stack.is(Items.CREEPER_HEAD) || stack.is(Items.PIGLIN_HEAD);
	}
}
