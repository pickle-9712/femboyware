package dev.femboyware.module.combat;

import dev.femboyware.FemboyWare;
import dev.femboyware.event.PacketEvent;
import dev.femboyware.event.Render3DEvent;
import dev.femboyware.module.Category;
import dev.femboyware.module.Module;
import dev.femboyware.module.utility.ReachModule;
import dev.femboyware.setting.BoolSetting;
import dev.femboyware.setting.ColorSetting;
import dev.femboyware.setting.NumberSetting;
import dev.femboyware.util.BlockUtil;
import dev.femboyware.util.DamageCalculator;
import dev.femboyware.util.InventoryUtil;
import dev.femboyware.util.InventoryUtil.SwitchMode;
import dev.femboyware.util.MineSpeed;
import dev.femboyware.util.RenderUtil;
import dev.femboyware.util.TickRate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.protocol.game.ServerboundPlayerActionPacket;
import net.minecraft.network.protocol.game.ServerboundPlayerActionPacket.Action;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * Packet-mines the blocks round an enemy so Auto Crystal can get at them, then keeps one of them open.
 *
 * <p>Relies on how the server tracks digging:
 * <ul>
 *   <li><b>Rebreak</b>: STOP_DESTROY_BLOCK only checks the position against the last started dig and
 *   times it from that start, so once a block could have been dug, whatever gets put back there breaks
 *   the instant STOP goes again. Starting a dig anywhere else throws that away, so nothing here does
 *   while the spot is still worth having.</li>
 *   <li><b>Strike</b>: packets sent together are handled in the same server tick. Auto Crystal sends that
 *   STOP right before every crystal it hits ({@link #openNow}), so the block is always gone when the
 *   blast goes off, however fast they put it back.</li>
 *   <li><b>Double mine</b>: stopping a dig early leaves the server finishing it in the background, so a
 *   second block can be dug at the same time. That one only breaks on a server tick where we hold the
 *   right tool, so we hold it once it's due.</li>
 * </ul>
 * Everything is timed in server ticks worked out from the clock and the server's tick rate, never in
 * client ticks: Timer speeds those up, and a lagging server falls behind them.
 */
public class AutoMineModule extends Module {
	/** How far along the server lets a dig be stopped and still breaks the block. */
	private static final float STOP_AT = 0.7f;
	/** Server ticks a tool has to be in hand for before its Efficiency surely counts. */
	private static final double SETTLE_TICKS = 2;
	private static final long SECOND = 1_000_000_000L;

	private final NumberSetting range = add(new NumberSetting("Range", "Max mining distance, to the nearest point of the block", 5, 1, 6, 0.1));
	private final NumberSetting targetRange = add(new NumberSetting("Target Range", "Max distance to an enemy", 8, 2, 12, 0.5));
	private final BoolSetting burrow = add(new BoolSetting("Burrow", "Mine a block the enemy is standing inside first", true));
	private final BoolSetting city = add(new BoolSetting("City", "Mine the blocks around the enemy's feet", true));
	private final BoolSetting head = add(new BoolSetting("Head And Roof", "Also mine the blocks round their head and the one over it, when opening one of those hurts more", true)).visibleWhen(city::get);
	private final BoolSetting crystalCheck = add(new BoolSetting("Crystal Check", "Only mine blocks a crystal can hurt them through afterwards", true));
	private final BoolSetting protectOwn = add(new BoolSetting("Protect Own", "Never mine a block that's part of your own surround", true));
	private final BoolSetting doubleMine = add(new BoolSetting("Double Mine", "Mine two blocks at the same time", true));
	private final BoolSetting rebreak = add(new BoolSetting("Instant Rebreak", "Once a block is mined, break whatever they put back there at once, for as long as they stay", true));
	private final BoolSetting strike = add(new BoolSetting("Strike", "Auto Crystal breaks their block and sets the crystal off in the same server tick, so they can't put it back in between", true)).visibleWhen(rebreak::get);
	private final BoolSetting holdTool = add(new BoolSetting("Hold Pickaxe", "Really hold the pickaxe while a block is about to break: newer servers don't count Efficiency for a tool that's only swapped in for a moment. Never interrupts eating", true));
	private final BoolSetting crystalOnBreak = add(new BoolSetting("Crystal On Break", "Tell Auto Crystal to place the moment a block breaks", true));
	private final BoolSetting render = add(new BoolSetting("Render", "Show mining progress", true));
	private final ColorSetting primaryColor = add(new ColorSetting("Primary", "Main dig colour", 0x60FF77C8)).visibleWhen(render::get);
	private final ColorSetting secondaryColor = add(new ColorSetting("Secondary", "Background dig colour", 0x6077B5FF)).visibleWhen(render::get);
	private final ColorSetting rebreakColor = add(new ColorSetting("Rebreak Color", "Instant rebreak spot colour", 0xA0FFFFFF)).visibleWhen(render::get);

	/** A dig the server is timing. */
	private static final class Dig {
		final BlockPos pos;
		final Direction face;
		/** When START went out, by the clock. */
		final long start = System.nanoTime();
		/** It has broken at least once, so the server really did take it. */
		boolean broken;
		/** The block's been there, ready to break, since; 0 while it's gone or not ready. */
		long readySince;
		/** The last sign that it really opens, and the STOPs sent at a block that stayed in since. */
		long proof = System.nanoTime();
		int unanswered;
		/** No crystal could use it since; 0 while one can. */
		long uselessSince;

		Dig(BlockPos pos, Direction face) {
			this.pos = pos;
			this.face = face;
		}

		/** Server ticks since it started. */
		double ticks() {
			return serverTicks(System.nanoTime() - start);
		}
	}

	private Player target;
	/** The dig the server would break on STOP. Kept after it breaks, to break it again. */
	private Dig primary;
	/** The one it finishes in the background. */
	private Dig secondary;
	private long secondaryDue;
	/** The block you clicked, to dig before anything else. */
	private BlockPos wanted;
	private long lastStop, lastPlan, lastScore;
	/** Our own START is going out: not somebody else's that takes the server's dig away. */
	private boolean sending;

	/** The slot to go back to once the tool is put away, or -1. */
	private int returnSlot = -1;
	private int heldSlot = -1;
	private long heldSince;

	public AutoMineModule() {
		super("Auto Mine", "Mines enemy surround blocks for Auto Crystal, keeps one open with instant rebreak, and has every crystal go off with it open", Category.ATTACK);
	}

	@Override
	public String getInfo() {
		if (target == null) return null;
		String state = primary == null ? "" : primary.broken ? " open" : " " + (int) (100 * Mth.clamp(progress(primary, true) / STOP_AT, 0, 1)) + "%";
		return target.getName().getString() + state;
	}

	@Override
	protected void onDisable() {
		if (!nullCheck() && primary != null && !primary.broken) send(Action.ABORT_DESTROY_BLOCK, primary.pos, primary.face);
		release();
		primary = null;
		secondary = null;
		target = null;
		wanted = null;
	}

	@Override
	public void onTick() {
		// The game's own digging would fight us over the server's dig
		if (mc.gameMode.isDestroying()) return;
		target = findTarget();
		updateSecondary();
		updatePrimary();
		if (primary == null && target != null) startDigging();
		updateHold();
	}

	@Override
	public void onBlockUpdate(BlockPos pos, BlockState state) {
		boolean broke = false;
		if (primary != null && pos.equals(primary.pos)) {
			if (state.isAir()) {
				broke = !primary.broken || primary.readySince != 0;
				primary.broken = true;
				primary.readySince = 0;
				primary.proof = System.nanoTime();
				primary.unanswered = 0;
				if (!rebreak.get()) primary = null;
			} else if (primary.broken) {
				// They put it back: out it goes again, unless a crystal is about to take it out
				updatePrimary();
			}
		}
		if (secondary != null && pos.equals(secondary.pos) && state.isAir()) {
			secondary = null;
			broke = true;
		}
		if (broke && crystalOnBreak.get()) FemboyWare.getModules().get(AutoCrystalModule.class).placeNow();
	}

	/** Another module (or you) starting a dig somewhere else takes the server's attention off ours. */
	@Override
	public void onPacketSend(PacketEvent event) {
		if (sending || primary == null || !mc.isSameThread()) return;
		if (event.getPacket() instanceof ServerboundPlayerActionPacket packet && packet.getAction() == Action.START_DESTROY_BLOCK) primary = null;
	}

	/** Clicking a block round the target digs that one next. */
	@Override
	public boolean onStartBreaking(BlockPos pos, Direction side) {
		if (!takes(pos)) return false;
		if (primary == null || !primary.pos.equals(pos)) {
			wanted = pos.immutable();
			if (primary != null && !primary.broken) send(Action.ABORT_DESTROY_BLOCK, primary.pos, primary.face);
			primary = null;
		}
		return true;
	}

	/** Whether a block you click is this module's to dig. */
	public boolean takes(BlockPos pos) {
		return isEnabled() && target != null && !mc.player.isCreative() && around(target).contains(pos) && isMineable(pos);
	}

	// ---------------------------------------------------------------- for Auto Crystal

	/** The block that can be broken at will right now, whether it's there or not, or null. */
	public BlockPos opens() {
		return isEnabled() && strike.get() && rebreak.get() && primary != null && ready(primary) && inRange(primary.pos) ? primary.pos : null;
	}

	/** Breaks the open spot's block right before a crystal goes off, in case it's been put back since we last heard. */
	public void openNow() {
		if (opens() == null) return;
		// Seen gone: one STOP a server tick is enough to catch it coming back
		if (mc.level.isEmptyBlock(primary.pos) && System.nanoTime() - lastStop < SECOND / 25) return;
		stop(primary);
	}

	// ---------------------------------------------------------------- digging

	private void updatePrimary() {
		if (primary == null) return;
		long now = System.nanoTime();
		if (!inRange(primary.pos) || primary.broken && !worthKeeping(now)) {
			if (!primary.broken) send(Action.ABORT_DESTROY_BLOCK, primary.pos, primary.face);
			primary = null;
			return;
		}
		if (mc.level.getBlockState(primary.pos).isAir()) {
			primary.broken = true;
			primary.readySince = 0;
			if (!rebreak.get()) primary = null;
			return;
		}
		if (!ready(primary)) return;
		if (primary.readySince == 0) primary.readySince = now;
		long waited = now - primary.readySince;
		if (!primary.broken && waited > SECOND * 3 / 2 + 2 * ping()) {
			// Never broke: the server must have lost it, so start over
			primary = null;
			return;
		}
		// Put back in the same tick, a block is never seen gone, so them getting hurt is the only other sign it works
		if (target != null && target.hurtTime > 0) {
			primary.proof = now;
			primary.unanswered = 0;
		}
		if (primary.broken && primary.unanswered >= 6 && now - primary.proof > 4 * SECOND + 2 * ping()) {
			// The server forgot it, as it does when you're moved or respawn
			primary = null;
			return;
		}
		if (crystalComing(primary, waited)) return;
		// Once a server tick until it's seen gone; more does nothing, and fewer leaves it in longer when one comes early
		if (now - lastStop >= SECOND / 22) stop(primary);
	}

	/**
	 * Whether to leave the block in for now. With a crystal on the way, the crystal takes it out itself, which
	 * beats opening it early. With none, opening it does nothing but drop another item, and those stop
	 * crystals being placed: so only where a crystal has to go in the gap itself, and then just now and
	 * again, giving the last item time to be picked up.
	 */
	private boolean crystalComing(Dig dig, long waited) {
		AutoCrystalModule crystals = FemboyWare.getModules().get(AutoCrystalModule.class);
		if (!strike.get() || !rebreak.get() || !crystals.isEnabled()) return false;
		Boolean coming = crystals.strikesAfter(dig.readySince);
		// Not looked yet: it does before this tick is out
		if (coming == null) return waited < SECOND / 10;
		if (coming) return waited < SECOND * 6 / 10 + 2 * ping();
		if (!dig.broken || target == null) return false;
		return System.nanoTime() - lastStop < SECOND * 7 / 10 || !crystals.onlyInGap(target, dig.pos) && waited < 3 * SECOND;
	}

	/** Whether the open spot still gets us at somebody. Giving it up means a whole new dig, so it gets a second's grace. */
	private boolean worthKeeping(long now) {
		if (now - lastScore < SECOND / 5) return true;
		lastScore = now;
		boolean useful = target != null && around(target).contains(primary.pos)
			&& (!crystalCheck.get() || FemboyWare.getModules().get(AutoCrystalModule.class).damageWithout(target, primary.pos) > 0);
		if (useful) primary.uselessSince = 0;
		else if (primary.uselessSince == 0) primary.uselessSince = now;
		return useful || now - primary.uselessSince < SECOND;
	}

	private void updateSecondary() {
		if (secondary == null) return;
		if (mc.level.getBlockState(secondary.pos).isAir() || !inRange(secondary.pos)) {
			secondary = null;
			return;
		}
		if (progress(secondary, true) < 1) return;
		if (secondaryDue == 0) secondaryDue = System.nanoTime();
		if (System.nanoTime() - secondaryDue > SECOND * 3 / 2 + 2 * ping()) secondary = null;
	}

	private void startDigging() {
		long now = System.nanoTime();
		// Looking for the best block takes a lot of raycasts, and nothing changes faster than this
		if (wanted == null && now - lastPlan < SECOND / 10) return;
		lastPlan = now;
		List<BlockPos> blocks = findBlocks(target);
		if (wanted != null) {
			if (isMineable(wanted)) {
				blocks.remove(wanted);
				blocks.add(0, wanted);
			}
			wanted = null;
		}
		if (secondary != null) blocks.remove(secondary.pos);
		if (blocks.isEmpty()) return;

		// The background one first: starting a dig is what makes it the one STOP breaks
		if (doubleMine.get() && secondary == null && blocks.size() >= 2) {
			secondary = start(blocks.get(1));
			secondaryDue = 0;
			send(Action.STOP_DESTROY_BLOCK, secondary.pos, secondary.face);
		}
		primary = start(blocks.get(0));
		mc.player.swing(InteractionHand.MAIN_HAND);
	}

	private Dig start(BlockPos pos) {
		Dig dig = new Dig(pos, closestFace(pos));
		sending = true;
		try {
			send(Action.START_DESTROY_BLOCK, pos, dig.face);
		} finally {
			sending = false;
		}
		return dig;
	}

	/** Breaks the dig's block, holding the tool for it just long enough for the server to judge by. */
	private void stop(Dig dig) {
		lastStop = System.nanoTime();
		if (!mc.level.isEmptyBlock(dig.pos)) dig.unanswered++;
		int slot = toolFor(dig.pos);
		InventoryUtil.withSlot(slot == -1 ? mc.player.getInventory().getSelectedSlot() : slot, SwitchMode.SILENT, () -> send(Action.STOP_DESTROY_BLOCK, dig.pos, dig.face));
	}

	private void send(Action action, BlockPos pos, Direction face) {
		mc.getConnection().send(new ServerboundPlayerActionPacket(action, pos, face));
	}

	// ---------------------------------------------------------------- timing

	private static double serverTicks(long nanos) {
		return nanos / (SECOND / 20.0) * TickRate.getTps() / 20;
	}

	private static long ping() {
		var info = mc.getConnection().getPlayerInfo(mc.player.getUUID());
		return (info == null ? 0 : Mth.clamp(info.getLatency(), 0, 1000)) * 1_000_000L;
	}

	/** Whether STOP breaks it now, with the tool as the server has it. */
	private boolean ready(Dig dig) {
		return progress(dig, settled(dig.pos)) >= STOP_AT && !eating();
	}

	/** How much of it the server counts as dug. */
	private float progress(Dig dig, boolean settled) {
		return perTick(dig.pos, settled) * (float) dig.ticks();
	}

	private float perTick(BlockPos pos, boolean settled) {
		// Judged as the obsidian it nearly always comes back as, while it's gone
		if (mc.level.isEmptyBlock(pos)) pos = lastSolid(pos);
		int slot = pos == null ? -1 : toolFor(pos);
		return slot == -1 ? 0 : MineSpeed.perTick(pos, mc.player.getInventory().getItem(slot), settled);
	}

	/** A block near {@code gone} that digs like the one that was there: their other obsidian, or null. */
	private BlockPos lastSolid(BlockPos gone) {
		for (Direction direction : Direction.values()) {
			for (int i = 1; i <= 2; i++) {
				BlockPos near = gone.relative(direction, i);
				if (mc.level.getBlockState(near).is(Blocks.OBSIDIAN)) return near;
			}
		}
		return null;
	}

	private int toolFor(BlockPos pos) {
		return MineSpeed.bestSlot(pos);
	}

	/** The tool for it has been in hand long enough for the server to count its Efficiency. */
	private boolean settled(BlockPos pos) {
		return heldSlot != -1 && mc.player.getInventory().getSelectedSlot() == heldSlot && serverTicks(System.nanoTime() - heldSince) >= SETTLE_TICKS;
	}

	/** A switch would stop you eating. */
	private static boolean eating() {
		return mc.player.isUsingItem() && mc.player.getUsedItemHand() == InteractionHand.MAIN_HAND;
	}

	// ---------------------------------------------------------------- holding the tool

	/**
	 * Holds the pickaxe from just before a dig is done until a quick swap would do: that works once enough
	 * time has gone by for the block to count as dug even without Efficiency.
	 */
	private void updateHold() {
		BlockPos dig = null;
		if (holdTool.get() && !eating()) {
			if (secondary != null && progress(secondary, true) >= 1 - SETTLE_TICKS * perTick(secondary.pos, true)) dig = secondary.pos;
			else if (primary != null && progress(primary, false) < STOP_AT && progress(primary, true) >= STOP_AT - (SETTLE_TICKS + 1) * perTick(primary.pos, true)) {
				dig = mc.level.isEmptyBlock(primary.pos) ? lastSolid(primary.pos) : primary.pos;
			}
		}
		int slot = dig == null ? -1 : toolFor(dig);
		if (slot == -1) {
			release();
			return;
		}
		int selected = mc.player.getInventory().getSelectedSlot();
		if (heldSlot == slot && selected == slot) return;
		if (returnSlot == -1) returnSlot = selected;
		heldSlot = slot;
		heldSince = System.nanoTime();
		if (selected != slot) InventoryUtil.select(slot);
	}

	private void release() {
		// Not if you've gone to another slot yourself since
		if (returnSlot != -1 && !nullCheck() && mc.player.getInventory().getSelectedSlot() == heldSlot && returnSlot != heldSlot) InventoryUtil.select(returnSlot);
		returnSlot = -1;
		heldSlot = -1;
	}

	// ---------------------------------------------------------------- targeting

	/** Whoever Auto Crystal is on, otherwise the nearest enemy. */
	private Player findTarget() {
		AutoCrystalModule crystals = FemboyWare.getModules().get(AutoCrystalModule.class);
		double limit = targetRange.get() * targetRange.get();
		Player crystalled = crystals.isEnabled() ? crystals.getTarget() : null;
		if (crystalled != null && !crystals.spares(crystalled) && crystalled.distanceToSqr(mc.player) < limit) return crystalled;
		Player best = null;
		double bestDistance = limit;
		for (Player player : mc.level.players()) {
			if (crystals.spares(player)) continue;
			double distance = player.distanceToSqr(mc.player);
			if (distance < bestDistance) {
				bestDistance = distance;
				best = player;
			}
		}
		return best;
	}

	private static Set<BlockPos> feetBlocks(Player player) {
		AABB box = player.getBoundingBox();
		int y = Mth.floor(player.getY() + 0.2);
		Set<BlockPos> set = new LinkedHashSet<>();
		for (int x = Mth.floor(box.minX); x <= Mth.floor(box.maxX - 1e-4); x++) {
			for (int z = Mth.floor(box.minZ); z <= Mth.floor(box.maxZ - 1e-4); z++) set.add(new BlockPos(x, y, z));
		}
		return set;
	}

	/** Every block that could be worth digging on {@code player}: inside them, and round them. */
	private Set<BlockPos> around(Player player) {
		Set<BlockPos> set = new LinkedHashSet<>();
		if (burrow.get()) set.addAll(feetBlocks(player));
		if (city.get()) set.addAll(TrapModule.trapPositions(player, true, head.get()));
		if (!head.get()) {
			int y = Mth.floor(player.getY() + 0.2);
			set.removeIf(pos -> pos.getY() != y);
		}
		return set;
	}

	/** Blocks to dig, best first: one they're standing in, then by what a crystal could do with it gone. */
	private List<BlockPos> findBlocks(Player player) {
		List<BlockPos> result = new ArrayList<>();
		Set<BlockPos> feet = feetBlocks(player);
		Set<BlockPos> own = protectOwn.get() ? ownShell() : Set.of();
		AutoCrystalModule crystals = FemboyWare.getModules().get(AutoCrystalModule.class);
		record Scored(BlockPos pos, float damage) {}
		List<Scored> scored = new ArrayList<>();
		for (BlockPos pos : around(player)) {
			if (own.contains(pos) || !isMineable(pos)) continue;
			if (feet.contains(pos)) {
				result.add(pos);
				continue;
			}
			float damage = crystals.damageWithout(player, pos);
			if (damage <= 0 && crystalCheck.get()) continue;
			// Nowhere to crystal from now: how much one right in the gap would do
			if (damage <= 0) damage = DamageCalculator.crystalDamage(player, Vec3.atBottomCenterOf(pos), false, false) / 100;
			scored.add(new Scored(pos, damage));
		}
		Vec3 eyes = mc.player.getEyePosition();
		scored.sort(Comparator.comparingDouble((Scored s) -> -Math.round(s.damage * 2)).thenComparingDouble(s -> eyes.distanceToSqr(Vec3.atCenterOf(s.pos))));
		for (Scored s : scored) result.add(s.pos);
		return result;
	}

	/** The blocks keeping you safe, while you're behind any. */
	private Set<BlockPos> ownShell() {
		int solid = 0;
		for (BlockPos pos : TrapModule.trapPositions(mc.player, true, false)) {
			if (pos.getY() == Mth.floor(mc.player.getY() + 0.2) && !mc.level.getBlockState(pos).canBeReplaced()) solid++;
		}
		return solid < 3 ? Set.of() : TrapModule.trapPositions(mc.player, true, true);
	}

	private boolean isMineable(BlockPos pos) {
		BlockState state = mc.level.getBlockState(pos);
		if (state.isAir() || state.canBeReplaced() || state.getDestroySpeed(mc.level, pos) < 0) return false;
		return inRange(pos) && toolFor(pos) != -1;
	}

	private boolean inRange(BlockPos pos) {
		Vec3 eyes = mc.player.getEyePosition();
		return eyes.distanceTo(BlockUtil.closestPoint(new AABB(pos), eyes)) <= ReachModule.block(range.get());
	}

	private Direction closestFace(BlockPos pos) {
		Vec3 eyes = mc.player.getEyePosition();
		Direction best = Direction.UP;
		double bestDistance = Double.MAX_VALUE;
		for (Direction direction : Direction.values()) {
			double distance = eyes.distanceToSqr(BlockUtil.faceCenter(pos, direction));
			if (distance < bestDistance) {
				bestDistance = distance;
				best = direction;
			}
		}
		return best;
	}

	// ---------------------------------------------------------------- drawing

	@Override
	public void onRender3D(Render3DEvent event) {
		if (!render.get()) return;
		if (primary != null) {
			if (primary.broken) RenderUtil.drawBox(event, new AABB(primary.pos), 0, rebreakColor.get(), 1.5f);
			else drawProgress(event, primary, STOP_AT, primaryColor);
		}
		if (secondary != null) drawProgress(event, secondary, 1, secondaryColor);
	}

	private void drawProgress(Render3DEvent event, Dig dig, float needed, ColorSetting color) {
		float progress = Mth.clamp(progress(dig, true) / needed, 0, 1);
		RenderUtil.drawBox(event, new AABB(dig.pos).deflate(0.5 * (1 - progress)), color.get(), color.withAlpha(255), 1.5f);
	}
}
