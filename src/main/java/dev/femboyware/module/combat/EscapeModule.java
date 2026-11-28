package dev.femboyware.module.combat;

import dev.femboyware.FemboyWare;
import dev.femboyware.module.Category;
import dev.femboyware.module.Module;
import dev.femboyware.module.movement.NoFallModule;
import dev.femboyware.setting.BoolSetting;
import dev.femboyware.setting.NumberSetting;
import dev.femboyware.util.ChatUtil;
import dev.femboyware.util.InventoryUtil;
import net.minecraft.core.BlockPos;
import net.minecraft.network.protocol.game.ServerboundMovePlayerPacket;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * Gets you out of a fight you're about to lose: when your totems run low (or your health does)
 * while you're taking damage, it teleports you straight up, holds you there a moment, and turns
 * No Fall on for the way down.
 */
public class EscapeModule extends Module {
	private static final double BLOCKS_PER_PACKET = 10;

	private final NumberSetting minTotems = add(new NumberSetting("Min Totems", "Escape when you have fewer totems than this", 2, 0, 10, 1));
	private final NumberSetting health = add(new NumberSetting("Health", "Also escape at or below this much health, in hearts (0 = off)", 0, 0, 10, 0.5));
	private final BoolSetting onlyWhenHurt = add(new BoolSetting("Only When Hurt", "Only while you're taking damage, so it doesn't go off while you're building", true));
	private final NumberSetting height = add(new NumberSetting("Height", "How many blocks to go up", 50, 5, 100, 1));
	private final NumberSetting floatSeconds = add(new NumberSetting("Float", "Seconds to hang in the air up there", 3, 0, 15, 0.5));
	private final BoolSetting noFall = add(new BoolSetting("No Fall", "Turn No Fall on until you land again", true));
	private final NumberSetting cooldown = add(new NumberSetting("Cooldown", "Seconds before it can escape again", 5, 0, 30, 0.5));

	private long lastEscape;
	private long lastHurt;
	private int floatTicks;
	/** No Fall was turned on by us and goes back off once we land. */
	private boolean ownNoFall;

	public EscapeModule() {
		super("Escape", "Teleports you up out of danger when your totems run low", Category.RAGE);
	}

	@Override
	protected void onDisable() {
		floatTicks = 0;
		releaseNoFall();
	}

	@Override
	public void onTick() {
		if (nullCheck()) return;
		long now = System.currentTimeMillis();
		if (mc.player.hurtTime > 0) lastHurt = now;

		if (floatTicks > 0) {
			floatTicks--;
			Vec3 v = mc.player.getDeltaMovement();
			mc.player.setDeltaMovement(v.x * 0.5, 0, v.z * 0.5);
			mc.player.fallDistance = 0;
		}
		if (ownNoFall && floatTicks == 0 && mc.player.onGround()) releaseNoFall();

		if (!mc.player.isAlive() || now - lastEscape < cooldown.get() * 1000) return;
		if (onlyWhenHurt.get() && now - lastHurt > 2000) return;
		int totems = InventoryUtil.count(stack -> stack.is(Items.TOTEM_OF_UNDYING));
		boolean lowTotems = totems < minTotems.getInt();
		boolean lowHealth = health.get() > 0 && mc.player.getHealth() + mc.player.getAbsorptionAmount() <= health.get() * 2;
		if (!lowTotems && !lowHealth) return;

		Vec3 to = spot();
		if (to == null) return;
		escape(to);
		lastEscape = now;
		ChatUtil.info("Escape: up " + Math.round(to.y - mc.player.getY()) + " blocks (" + totems + (totems == 1 ? " totem" : " totems") + " left)");
	}

	/** The highest open spot straight above you, up to Height blocks, or null if there's no room. */
	private Vec3 spot() {
		Vec3 from = mc.player.position();
		AABB box = mc.player.getBoundingBox();
		for (int up = height.getInt(); up >= 3; up--) {
			if (mc.level.isOutsideBuildHeight(BlockPos.containing(from.x, from.y + up, from.z))) continue;
			if (mc.level.noCollision(mc.player, box.move(0, up, 0))) return from.add(0, up, 0);
		}
		return null;
	}

	private void escape(Vec3 to) {
		int padding = (int) Math.ceil(mc.player.position().distanceTo(to) / BLOCKS_PER_PACKET) - 1;
		for (int i = 0; i < padding; i++) mc.player.connection.send(new ServerboundMovePlayerPacket.StatusOnly(false, mc.player.horizontalCollision));
		mc.player.connection.send(new ServerboundMovePlayerPacket.Pos(to.x, to.y, to.z, false, mc.player.horizontalCollision));
		mc.player.setPos(to);
		mc.player.setDeltaMovement(0, 0, 0);
		mc.player.fallDistance = 0;
		floatTicks = (int) Math.round(floatSeconds.get() * 20);
		if (noFall.get()) {
			NoFallModule module = FemboyWare.getModules().get(NoFallModule.class);
			if (!module.isEnabled()) {
				module.setEnabled(true);
				ownNoFall = true;
			}
		}
	}

	private void releaseNoFall() {
		if (!ownNoFall) return;
		ownNoFall = false;
		NoFallModule module = FemboyWare.getModules().get(NoFallModule.class);
		if (module.isEnabled()) module.setEnabled(false);
	}
}
