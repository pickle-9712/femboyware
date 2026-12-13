package dev.femboyware.arch;

import dev.femboyware.mixin.KeyMappingClickAccessor;
import dev.femboyware.setting.NumberSetting;
import dev.femboyware.setting.Setting;
import dev.femboyware.util.Mc;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

/**
 * Arch client's BlockInteractionController (FamilyFunction, used with permission), as written: aims at
 * a block target through the rotation settings, switches the hotbar to what it needs (and back after),
 * and right clicks only once a trace along the rotation the server has lands on the target.
 */
public abstract class BlockInteractionController<T extends BlockInteractionController.BlockTarget> {
	private static final int AIM_GRACE_TICKS = 5;
	private static final float CAMERA_TOLERANCE = 0.5F;
	private static final float AIM_SETTLE_DEGREES = 45.0F;
	private final NumberSetting placeDelay = new NumberSetting("Place delay", "Ticks between placements", 1, 0, 20, 1);
	private final NumberSetting switchDelay = new NumberSetting("Switch delay", "Ticks after a slot swap", 1, 0, 20, 1);
	private final RotationSettings rotations;
	private final Object owner;
	private final BooleanSupplier enabled;
	private final boolean refreshMovingTarget;
	private LocalPlayer swappedPlayer;
	private T target;
	private int originalSlot = -1;
	private int selectedSlot = -1;
	private long ticks;
	private long switchTick;
	private long nextPlace;
	private long manualUseTick = -1L;
	private long useTick = -1L;
	private boolean suppressHeldUse;
	private boolean restorePending;
	private long tickBoundary;
	private long useBoundary = -1L;
	private Rotation lastAim;
	private long lastAimTick;

	protected BlockInteractionController(Object owner, BooleanSupplier enabled, Consumer<Setting<?>> register, boolean refreshMovingTarget) {
		this.owner = owner;
		this.enabled = enabled;
		this.refreshMovingTarget = refreshMovingTarget;
		register.accept(this.placeDelay);
		register.accept(this.switchDelay);
		this.rotations = new RotationSettings(register);
	}

	public boolean hasTarget() {
		return this.target != null;
	}

	public RotationSettings rotations() {
		return this.rotations;
	}

	public int placeDelayTicks() {
		return this.placeDelay.getInt();
	}

	public int switchDelayTicks() {
		return this.switchDelay.getInt();
	}

	public int predictionWaitTicks() {
		long switchWait = this.originalSlot < 0 ? (long) this.switchDelay.getInt() : Math.max(0L, (long) this.switchDelay.getInt() - (this.ticks - this.switchTick));
		return (int) Math.min(3L, Math.max(switchWait, this.nextPlace - this.ticks));
	}

	protected abstract T findTarget(Minecraft client);

	protected abstract boolean validTarget(Minecraft client, T target);

	protected abstract boolean matches(T target, BlockHitResult hit);

	protected abstract BlockHitResult traceTarget(Minecraft client, T target, Rotation rotation);

	protected Rotation adjustAim(Minecraft client, T target, Rotation aim) {
		return aim;
	}

	protected boolean restoreAfterUse() {
		return true;
	}

	public void setDefaultDelays(int place, int swap) {
		this.placeDelay.set((double) place);
		this.switchDelay.set((double) swap);
	}

	protected int rotationPriority() {
		return 3;
	}

	protected boolean holdSelection() {
		return false;
	}

	protected boolean holdLastAim() {
		return true;
	}

	protected boolean keepAimingBetweenInteractions() {
		return false;
	}

	protected boolean useCamera() {
		return true;
	}

	protected InteractionResult interact(Minecraft client, T target, InteractionHand hand, BlockHitResult hit, Rotation rotation) {
		AttackUtils.beforeInteraction(client);
		AttackUtils.lockRotation();
		return client.gameMode.useItemOn(client.player, hand, hit);
	}

	private void refreshAimTarget(Minecraft client) {
		boolean continueAiming = this.keepAimingBetweenInteractions();
		if (this.refreshMovingTarget || this.target == null && (this.originalSlot < 0 || continueAiming) || continueAiming && this.target != null && !this.validTarget(client, this.target)) {
			this.target = this.findTarget(client);
		}
	}

	private boolean refreshInputTarget(Minecraft client) {
		if (this.refreshMovingTarget) {
			this.target = this.findTarget(client);
			if (this.target == null && this.originalSlot >= 0 && !this.holdSelection()) {
				this.restore(client);
			}
			return this.target != null;
		} else {
			if (this.target != null && !this.validTarget(client, this.target)) {
				this.restore(client);
			}
			if (this.target == null) {
				this.target = this.findTarget(client);
			}
			return this.target != null;
		}
	}

	public void disable() {
		this.target = null;
		this.lastAim = null;
		if (this.originalSlot >= 0 && SlotSelection.owns(this.owner, this.swappedPlayer == null ? null : this.swappedPlayer.getInventory())) {
			SlotSelection.complete(this.owner, this.originalSlot);
		}
		this.originalSlot = this.selectedSlot = -1;
		this.swappedPlayer = null;
		this.restorePending = false;
		this.suppressHeldUse = false;
		ArchRotations.clear();
	}

	public void tickSwap(Minecraft client) {
		++this.ticks;
		KeyMapping use = client.options.keyUse;
		if (!use.isDown() || ((KeyMappingClickAccessor) use).femboyware$getPendingClicks() > 0) {
			this.suppressHeldUse = false;
		}
		if (!this.restorePending && this.target == null && this.originalSlot >= 0 && !this.restoreAfterUse() && this.enabled.getAsBoolean() && active(client) && this.ownsSelection(client)) {
			this.target = this.findTarget(client);
		}
		if (this.restorePending || this.originalSlot >= 0 && (!this.enabled.getAsBoolean() || this.target == null && !this.holdSelection() || !active(client) || !this.ownsSelection(client))) {
			this.restore(client);
		}
	}

	public boolean allowManualUse(Minecraft client) {
		if (this.originalSlot < 0 && this.useTick != this.ticks && (!this.enabled.getAsBoolean() || !this.suppressHeldUse)) {
			this.manualUseTick = this.ticks;
			return true;
		} else {
			return false;
		}
	}

	public void afterTickBoundary() {
		++this.tickBoundary;
	}

	public void tick(Minecraft client) {
		if (active(client) && (!this.restorePending || this.keepAimingBetweenInteractions()) && (!SlotSelection.isOwned() || SlotSelection.owns(this.owner, client.player.getInventory()))) {
			this.refreshAimTarget(client);
			if (this.target != null && this.validTarget(client, this.target)) {
				this.rotate(client);
			} else if (this.keepAimingBetweenInteractions() && this.holdLastAim() && this.lastAim != null && this.ticks - this.lastAimTick <= AIM_GRACE_TICKS) {
				this.rotations.request(client, this.lastAim, this.rotationPriority());
			}
		}
	}

	public void tickInput(Minecraft client) {
		if (!this.restorePending && this.manualUseTick != this.ticks && this.prepare(client)) {
			if (this.ticks >= this.nextPlace && this.ticks - this.switchTick >= (long) this.switchDelay.getInt() && this.holding(client, this.target)) {
				Rotation camera = new Rotation(client.player.getYRot(), client.player.getXRot());
				Rotation current = this.rotations.current(client);
				boolean currentOnTarget = this.matches(this.target, this.traceTarget(client, this.target, current));
				boolean diverted = Math.abs(RotationUtils.yawDifference(current.yaw(), camera.yaw())) > CAMERA_TOLERANCE || Math.abs(current.pitch() - camera.pitch()) > CAMERA_TOLERANCE;
				boolean cameraOnTarget = !currentOnTarget && !diverted && this.useCamera() && this.matches(this.target, this.traceTarget(client, this.target, camera));
				Rotation rotation = cameraOnTarget ? camera : current;
				BlockHitResult hit = this.traceTarget(client, this.target, rotation);
				if (this.matches(this.target, hit)) {
					Rotation sent = ArchRotations.serverRotation();
					if (sent == null || rotation == camera || !(Math.abs(RotationUtils.yawDifference(rotation.yaw(), sent.yaw())) > AIM_SETTLE_DEGREES)) {
						BlockState clicked = client.level.getBlockState(hit.getBlockPos());
						boolean bucket = this.target.item() == Items.BUCKET;
						if (bucket || !clicked.isAir() && clicked.getFluidState().isEmpty()) {
							if (TickActions.mayRightClick()) {
								if (cameraOnTarget) {
									this.rotations.holdLocalRotation(client);
								}
								InteractionHand hand = InteractionHand.MAIN_HAND;
								this.useTick = this.ticks;
								this.useBoundary = this.tickBoundary;
								this.suppressHeldUse = client.options.keyUse.isDown();
								InteractionResult result = this.interact(client, this.target, hand, hit, rotation);
								this.nextPlace = this.ticks + (long) this.placeDelay.getInt();
								if (ArchCompat.clientSwings(result)) {
									ArchCompat.swingInteract(client.player, hand);
								}
								this.target = null;
								this.restorePending = this.restoreAfterUse();
							}
						}
					}
				}
			}
		}
	}

	private boolean holding(Minecraft client, T target) {
		return target.slot() >= 0 ? client.player.getInventory().getSelectedSlot() == target.slot() : client.player.getMainHandItem().is(target.item());
	}

	private int slotFor(Minecraft client, T target) {
		return target.slot() >= 0 ? target.slot() : InventoryUtils.findHotbar(client.player.getInventory(), target.item());
	}

	private boolean prepare(Minecraft client) {
		if (!active(client)) {
			return false;
		} else if (this.originalSlot >= 0 && !this.ownsSelection(client)) {
			this.restore(client);
			return false;
		} else if (SlotSelection.isOwned() && !SlotSelection.owns(this.owner, client.player.getInventory())) {
			return false;
		} else if (!this.refreshInputTarget(client)) {
			return false;
		} else if (this.originalSlot >= 0) {
			if (this.holding(client, this.target)) {
				return true;
			} else {
				int next = this.slotFor(client, this.target);
				if (next >= 0 && !this.restoreAfterUse()) {
					this.selectedSlot = next;
					SlotSelection.select(this.owner, client.player.getInventory(), this.selectedSlot);
					SlotSelection.syncCarriedItem(client);
					this.switchTick = this.ticks;
					return true;
				} else {
					this.restore(client);
					return false;
				}
			}
		} else {
			int slot = this.slotFor(client, this.target);
			Inventory inventory = client.player.getInventory();
			if (slot >= 0 && SlotSelection.begin(this.owner, inventory)) {
				this.swappedPlayer = client.player;
				this.originalSlot = inventory.getSelectedSlot();
				this.selectedSlot = slot;
				SlotSelection.select(this.owner, inventory, this.selectedSlot);
				SlotSelection.syncCarriedItem(client);
				this.switchTick = this.ticks;
				return true;
			} else {
				this.target = null;
				return false;
			}
		}
	}

	private void rotate(Minecraft client) {
		Rotation camera = new Rotation(client.player.getYRot(), client.player.getXRot());
		if (this.keepAimingBetweenInteractions() || !this.useCamera() || !this.matches(this.target, this.traceTarget(client, this.target, camera))) {
			this.lastAim = this.adjustAim(client, this.target, RotationUtils.lookAt(client.player.getEyePosition(), this.target.aim()));
			this.lastAimTick = this.ticks;
			this.rotations.request(client, this.lastAim, this.rotationPriority());
		}
	}

	public static boolean active(Minecraft client) {
		LocalPlayer player = client.player;
		return player != null && client.level != null && client.gameMode != null && player.isAlive() && !player.isSpectator() && !player.isUsingItem() && !player.isHandsBusy() && Mc.screen() == null && ArchCompat.windowFocused(client) && player.containerMenu == player.inventoryMenu;
	}

	private boolean ownsSelection(Minecraft client) {
		return client.player == this.swappedPlayer && this.swappedPlayer != null && client.level == this.swappedPlayer.level() && SlotSelection.owns(this.owner, this.swappedPlayer.getInventory()) && this.swappedPlayer.getInventory().getSelectedSlot() == this.selectedSlot;
	}

	private void restore(Minecraft client) {
		this.target = null;
		if (this.useTick != this.ticks && (this.useBoundary != this.tickBoundary || this.ticks - this.useTick > 2L)) {
			if (this.originalSlot < 0) {
				this.restorePending = false;
			} else {
				if (client.player == this.swappedPlayer && this.swappedPlayer != null && client.level == this.swappedPlayer.level() && this.ownsSelection(client)) {
					SlotSelection.select(this.owner, this.swappedPlayer.getInventory(), this.originalSlot);
					SlotSelection.syncCarriedItem(client);
				}
				SlotSelection.complete(this.owner, -1);
				this.swappedPlayer = null;
				this.originalSlot = this.selectedSlot = -1;
				this.restorePending = false;
			}
		} else {
			this.restorePending = true;
		}
	}

	public interface BlockTarget {
		BlockPos position();

		BlockHitResult hit();

		Vec3 aim();

		Item item();

		default int slot() {
			return -1;
		}
	}
}
