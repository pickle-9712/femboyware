package dev.femboyware.module.combat;

import dev.femboyware.arch.AttackUtils;
import dev.femboyware.arch.Gameplay;
import dev.femboyware.arch.InventoryUtils;
import dev.femboyware.arch.Rotation;
import dev.femboyware.arch.RotationRaycast;
import dev.femboyware.arch.SlotSelection;
import dev.femboyware.module.Category;
import dev.femboyware.module.Module;
import dev.femboyware.setting.BoolSetting;
import dev.femboyware.setting.EnumSetting;
import dev.femboyware.setting.NumberSetting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.boss.enderdragon.EndCrystal;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ClipContext.Fluid;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.HitResult.Type;

/**
 * Arch client's AutoCrystal (by FamilyFunction, used with permission), as written. Works off what
 * you're looking at: a crystal gets hit, obsidian or bedrock gets a crystal placed on it, switching to
 * crystals (offhand first) with a wait after the switch.
 */
public class GrimCrystalModule extends Module {
	public enum Raycast { NORMAL, TARGET }

	private final NumberSetting switchDelay = add(new NumberSetting("Switch delay", "Ticks to wait after switching hotbar slots", 1, 0, 20, 1));
	private final NumberSetting placeDelay = add(new NumberSetting("Place delay", "Ticks between placements", 1, 1, 20, 1));
	private final NumberSetting breakDelay = add(new NumberSetting("Break delay", "Ticks between breaks", 1, 1, 20, 1));
	private final BoolSetting obby = add(new BoolSetting("Obby", "Also place obsidian to form a crystal base", false));
	private final EnumSetting<Raycast> raycast = add(new EnumSetting<>("Raycast", "Normal traces line of sight, Target pins one block", Raycast.NORMAL));
	private long ticks;
	private long switchTick;
	private long nextPlace;
	private long nextBreak;
	private int selectedSlot = -1;
	private boolean pendingObby;

	public GrimCrystalModule() {
		super("GrimCrystal", "Places and breaks crystals (Arch's AutoCrystal)", Category.ATTACK);
	}

	@Override
	protected void onEnable() {
		this.ticks = 0L;
		this.switchTick = 0L;
		this.nextPlace = 0L;
		this.nextBreak = 0L;
		this.selectedSlot = -1;
		this.pendingObby = this.obby.get();
	}

	/** Arch's onInputTick: at the start of the tick, before the game handles clicks. */
	@Override
	public void onTick() {
		Minecraft client = mc;
		LocalPlayer player = client.player;
		if (Gameplay.canAct(client) && client.gameMode != null && !player.isUsingItem() && !SlotSelection.isOwned()) {
			++this.ticks;
			int currentSlot = player.getInventory().getSelectedSlot();
			if (this.selectedSlot != currentSlot) {
				this.switchTick = this.selectedSlot < 0 ? this.ticks - (long) this.switchDelay.getInt() : this.ticks;
				this.selectedSlot = currentSlot;
			}
			HitResult inputHit = this.raycast.is(Raycast.TARGET) ? targetHit(client) : client.hitResult;
			if (inputHit instanceof EntityHitResult hit) {
				Entity entity = hit.getEntity();
				if (entity instanceof EndCrystal crystal) {
					if (this.ticks >= this.nextBreak && crystal.isAlive() && AttackUtils.isInRange(player, hit)) {
						ItemStack stack = player.getMainHandItem();
						if (player.isHandsBusy() || !stack.isItemEnabled(client.level.enabledFeatures()) || player.cannotAttackWithItem(stack, 0)) {
							return;
						}
						if (AttackUtils.attack(client, crystal)) {
							this.nextBreak = this.ticks + (long) this.breakDelay.getInt();
						}
					}
					return;
				}
			}
			if (inputHit instanceof BlockHitResult hit) {
				if (hit.getType() == Type.BLOCK && player.isWithinBlockInteractionRange(hit.getBlockPos(), 0.0)) {
					if (isBase(client.level.getBlockState(hit.getBlockPos()))) {
						this.pendingObby = false;
						if (this.ticks < this.nextPlace || !canPlaceCrystal(client, hit.getBlockPos())) {
							return;
						}
						InteractionHand hand = this.prepareItem(client, Items.END_CRYSTAL);
						if (hand != null) {
							this.place(client, hit, hand);
						}
					} else if (this.pendingObby && this.obby.get() && this.ticks >= this.nextPlace) {
						this.placeObsidian(client, hit);
					}
				}
			}
		}
	}

	public static boolean isBase(BlockState state) {
		return state.is(Blocks.OBSIDIAN) || state.is(Blocks.BEDROCK);
	}

	private static HitResult targetHit(Minecraft client) {
		LocalPlayer player = client.player;
		Rotation rotation = RotationRaycast.interactionRotation(client, 1.0F);
		HitResult crystal = RotationRaycast.entities(rotation, player.entityInteractionRange(), (entity) -> entity instanceof EndCrystal && entity.isAlive());
		if (crystal != null) {
			return crystal;
		} else {
			BlockHitResult base = RotationRaycast.blocks(rotation, player.blockInteractionRange(), Fluid.NONE);
			return base != null && base.getType() == Type.BLOCK && isBase(client.level.getBlockState(base.getBlockPos())) ? base : client.hitResult;
		}
	}

	static boolean canPlaceCrystal(Minecraft client, BlockPos base) {
		BlockPos above = base.above();
		if (!client.level.isEmptyBlock(above)) {
			return false;
		} else {
			AABB space = (new AABB(above)).expandTowards(0.0, 1.0, 0.0);
			return client.level.getEntities((Entity) null, space).isEmpty();
		}
	}

	private void placeObsidian(Minecraft client, BlockHitResult hit) {
		BlockState clicked = client.level.getBlockState(hit.getBlockPos());
		BlockPos position = clicked.canBeReplaced() ? hit.getBlockPos() : hit.getBlockPos().relative(hit.getDirection());
		if (client.level.getBlockState(position).canBeReplaced()) {
			if (!hasItem(client, Items.OBSIDIAN)) {
				this.pendingObby = false;
			} else {
				InteractionHand hand = this.prepareItem(client, Items.OBSIDIAN);
				if (hand != null) {
					this.pendingObby = false;
					this.place(client, hit, hand);
				}
			}
		}
	}

	private void place(Minecraft client, BlockHitResult hit, InteractionHand hand) {
		client.gameMode.useItemOn(client.player, hand, hit);
		this.nextPlace = this.ticks + (long) this.placeDelay.getInt();
	}

	private InteractionHand prepareItem(Minecraft client, Item item) {
		LocalPlayer player = client.player;
		if (!player.getMainHandItem().is(item)) {
			if (player.getOffhandItem().is(item)) {
				return InteractionHand.OFF_HAND;
			}
			int slot = InventoryUtils.findHotbar(client.player.getInventory(), item);
			if (slot < 0) {
				return null;
			}
			player.getInventory().setSelectedSlot(slot);
			SlotSelection.syncCarriedItem(client);
			this.selectedSlot = slot;
			this.switchTick = this.ticks;
		}
		return this.ticks - this.switchTick >= (long) this.switchDelay.getInt() ? InteractionHand.MAIN_HAND : null;
	}

	private static boolean hasItem(Minecraft client, Item item) {
		return client.player.getOffhandItem().is(item) || InventoryUtils.findHotbar(client.player.getInventory(), item) >= 0;
	}
}
