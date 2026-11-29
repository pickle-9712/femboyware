/*
 * Based on MaceKill from Trouser-Streak by etianl (https://github.com/etianl/Trouser-Streak).
 * Credit to etianl for the technique: before a mace hit, spam rotation packets to raise the
 * server's move allowance, report a position high above you, report your real position again so
 * the server counts the drop as a fall, then let the attack through as a smash. Follow-up hits
 * from higher up get past totems. Rewritten for femboyware's own module and attack hooks.
 */
package dev.femboyware.module.combat;

import dev.femboyware.module.Category;
import dev.femboyware.module.Module;
import dev.femboyware.setting.BoolSetting;
import dev.femboyware.setting.NumberSetting;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.network.protocol.game.ServerboundInteractPacket;
import net.minecraft.network.protocol.game.ServerboundMovePlayerPacket;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * Turns every mace hit into a smash from a fake fall. Port of Trouser-Streak's MaceKill (credit:
 * etianl). Mace damage scales with fall distance, so a 22 block fake fall hits very hard.
 */
public class MaceAuraModule extends Module {
	private final NumberSetting fallHeight = add(new NumberSetting("Fall Height", "Fakes a fall from this many blocks (over 22 needs Paper/Spigot and more spam packets)", 22, 1, 169, 1));
	private final NumberSetting spamPackets = add(new NumberSetting("Spam Packets", "Rotation packets sent first: 4 allows the vanilla max of 22 blocks, Paper allows 10 blocks per packet", 4, 1, 17, 1));
	private final BoolSetting ceilingCheck = add(new BoolSetting("Ceiling Check", "Lower the fall height to the free space above you so the server doesn't rubberband you", true));
	private final BoolSetting disableWhenBlocked = add(new BoolSetting("Disable When Blocked", "Don't fake the fall if the target is blocking or can't be hurt (a blocked smash leaves you with the fall damage)", true));
	private final BoolSetting swing = add(new BoolSetting("Swing", "Swing your arm on follow-up hits", true));
	private final BoolSetting bypassTotems = add(new BoolSetting("Bypass Totems", "Hit again from higher up so each hit beats the last one's invulnerability (Paper only; e.g. 49 height, 8 spam, 3 attacks, 9 increase)", false));
	private final NumberSetting attacks = add(new NumberSetting("Attacks", "Hits per swing with Bypass Totems", 3, 1, 3, 1)).visibleWhen(bypassTotems::get);
	private final NumberSetting heightIncrease = add(new NumberSetting("Height Increase", "Blocks added to the fall for each follow-up hit", 9, 1, 100, 1)).visibleWhen(bypassTotems::get);
	private final BoolSetting useOffset = add(new BoolSetting("Use Offset", "Nudge your position after the hits so a lost packet doesn't land you with the fall damage", true));
	private final NumberSetting offsetHorizontal = add(new NumberSetting("Horizontal Offset", "Sideways nudge after the hits", 0.05, 0, 0.99, 0.01)).visibleWhen(useOffset::get);
	private final NumberSetting offsetY = add(new NumberSetting("Y Offset", "Upward nudge after the hits (keep some to avoid fall damage)", 0.01, 0, 0.99, 0.01)).visibleWhen(useOffset::get);

	private Vec3 home;
	private LivingEntity pending;
	private int height;

	public MaceAuraModule() {
		super("Mace Aura", "Fakes a big fall before every mace hit for huge smash damage (port of Trouser-Streak's MaceKill by etianl)", Category.ATTACK);
	}

	@Override
	public String getInfo() {
		return fallHeight.getInt() + "";
	}

	@Override
	protected void onDisable() {
		pending = null;
	}

	@Override
	public void onPreAttack(Entity target) {
		pending = null;
		if (mc.player.isPassenger() || !mc.player.getMainHandItem().is(Items.MACE)) return;
		if (!(target instanceof LivingEntity living) || !living.isAlive()) return;
		if (disableWhenBlocked.get() && (living.isBlocking() || living.isInvulnerable() || living.hasInfiniteMaterials())) return;

		height = fallHeight.getInt();
		if (ceilingCheck.get()) height = Math.min(height, freeSpaceAbove(height + (bypassTotems.get() ? (attacks.getInt() - 1) * heightIncrease.getInt() : 0)));
		if (height < 2) return;

		home = mc.player.position();
		for (int i = 0; i < spamPackets.getInt(); i++) {
			mc.getConnection().send(new ServerboundMovePlayerPacket.Rot(mc.player.getYRot(), mc.player.getXRot(), false, mc.player.horizontalCollision));
		}
		fakeFall(height);
		pending = living;
	}

	@Override
	public void onPostAttack(Entity target) {
		LivingEntity living = pending;
		pending = null;
		if (living == null || living != target) return;

		if (bypassTotems.get()) {
			int limit = ceilingCheck.get() ? freeSpaceAbove(fallHeight.getInt() + (attacks.getInt() - 1) * heightIncrease.getInt()) : Integer.MAX_VALUE;
			for (int i = 1; i < attacks.getInt(); i++) {
				height += heightIncrease.getInt();
				if (height > limit) break;
				fakeFall(height);
				if (swing.get()) mc.player.swing(InteractionHand.MAIN_HAND);
				sendAttack(living);
			}
		}

		if (useOffset.get()) {
			Vec3 offset = offsetHome();
			sendMove(offset);
			mc.player.setPos(offset);
		}
	}

	/** Reports a spot {@code blocks} above home, then home again, so the server sees the drop as a fall. */
	private void fakeFall(int blocks) {
		sendMove(home.add(0, blocks, 0));
		sendMove(home);
		mc.player.setPos(home);
	}

	private void sendMove(Vec3 pos) {
		mc.getConnection().send(new ServerboundMovePlayerPacket.PosRot(pos.x, pos.y, pos.z, mc.player.getYRot(), mc.player.getXRot(), false, mc.player.horizontalCollision));
	}

	private void sendAttack(Entity target) {
		//? if >=26.1 {
		/*mc.getConnection().send(new net.minecraft.network.protocol.game.ServerboundAttackPacket(target.getId()));
		*///?} else {
		mc.getConnection().send(ServerboundInteractPacket.createAttackPacket(target, mc.player.isShiftKeyDown()));
		//?}
	}

	/** Whole blocks your hitbox can rise straight up before hitting something, up to {@code max}. */
	private int freeSpaceAbove(int max) {
		AABB box = mc.player.getBoundingBox();
		for (int i = 1; i <= max; i++) {
			if (!mc.level.noCollision(mc.player, box.move(0, i, 0))) return i - 1;
		}
		return max;
	}

	/** A nearby spot just above home that is safe to stand in, tried in a random order. */
	private Vec3 offsetHome() {
		double dx = offsetHorizontal.get();
		double dy = offsetY.get();
		List<Vec3> spots = new ArrayList<>(List.of(
			home.add(dx, dy, 0), home.add(-dx, dy, 0), home.add(0, dy, dx), home.add(0, dy, -dx),
			home.add(dx, dy, dx), home.add(-dx, dy, -dx), home.add(-dx, dy, dx), home.add(dx, dy, -dx)));
		Collections.shuffle(spots);
		for (Vec3 spot : spots) if (safe(spot)) return spot;
		Vec3 up = home.add(0, dy, 0);
		return safe(up) ? up : home;
	}

	private boolean safe(Vec3 pos) {
		BlockPos center = BlockPos.containing(pos);
		if (mc.level.getChunkSource().getChunkNow(center.getX() >> 4, center.getZ() >> 4) == null) return false;
		for (BlockPos p : BlockPos.betweenClosed(center.offset(-1, -1, -1), center.offset(1, 1, 1))) {
			BlockState state = mc.level.getBlockState(p);
			if (state.is(Blocks.LAVA) || state.is(Blocks.FIRE) || state.is(Blocks.SOUL_FIRE) || state.is(Blocks.MAGMA_BLOCK)
				|| state.is(Blocks.CAMPFIRE) || state.is(Blocks.SWEET_BERRY_BUSH) || state.is(Blocks.POWDER_SNOW)) return false;
		}
		AABB box = mc.player.getBoundingBox().move(pos.subtract(mc.player.position()));
		for (Entity e : mc.level.getEntities(mc.player, box)) if (e.canBeCollidedWith(mc.player)) return false;
		return mc.level.noCollision(mc.player, box);
	}
}
