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
import dev.femboyware.util.FastBreak;
import dev.femboyware.util.InventoryUtil;
import dev.femboyware.util.InventoryUtil.SwitchMode;
import dev.femboyware.util.MineSpeed;
import dev.femboyware.util.RenderUtil;
import dev.femboyware.util.TickRate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.protocol.game.ClientboundAddEntityPacket;
import net.minecraft.network.protocol.game.ServerboundPlayerActionPacket;
import net.minecraft.network.protocol.game.ServerboundPlayerActionPacket.Action;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EntityType;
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
 * client ticks: Timer speeds those up, and a lagging server falls behind them. That's only an estimate
 * though (Paper makes up for its own lag when it times a dig), so STOP goes every server tick from a
 * little before it says so until the block's really gone: one that's early costs nothing.
 */
public class AutoMineModule extends Module {
	/** How far along the server lets a dig be stopped and still breaks the block. */
	private static final float STOP_AT = 0.7f;
	/** Server ticks a tool has to be in hand for before its Efficiency surely counts. */
	private static final double SETTLE_TICKS = 2;
	private static final long SECOND = 1_000_000_000L;
	/** Further into a block than this counts as phased into it: standing against one can look a hair inside. */
	private static final double INSIDE = 0.01;
	/** A block that would take longer than this many ticks isn't worth starting on: there's no pickaxe for it. */
	private static final float SLOWEST = 400;

	private final NumberSetting range = add(new NumberSetting("Range", "Max mining distance, to the middle of the block. 5 is as far as you could mine by hand", 5, 1, 6, 0.1));
	private final NumberSetting targetRange = add(new NumberSetting("Target Range", "Max distance to an enemy", 8, 2, 12, 0.5));
	private final BoolSetting burrow = add(new BoolSetting("Burrow", "Mine the blocks an enemy has phased into first: the ones their lower half is in, before anything round them", true));
	private final BoolSetting city = add(new BoolSetting("City", "Mine the blocks around the enemy's feet", true));
	private final BoolSetting head = add(new BoolSetting("Head And Roof", "Also mine the blocks round their head, the ones it's in and the one over it, when opening one of those hurts more", true)).visibleWhen(city::get);
	private final BoolSetting crystalCheck = add(new BoolSetting("Crystal Check", "Mine the blocks a crystal can hurt them through first. With none of those it still mines the next best, instead of doing nothing", true));
	private final BoolSetting protectOwn = add(new BoolSetting("Protect Own", "Never mine a block that's part of your own surround, unless an enemy is inside it", true));
	private final BoolSetting doubleMine = add(new BoolSetting("Double Mine", "Mine two blocks at the same time", true));
	private final BoolSetting rebreak = add(new BoolSetting("Instant Rebreak", "Once a block is mined, break whatever they put back there at once, for as long as they stay", true));
	private final BoolSetting strike = add(new BoolSetting("Strike", "Auto Crystal breaks their block and sets the crystal off in the same server tick, so they can't put it back in between", true)).visibleWhen(rebreak::get);
	private final BoolSetting fastBreak = add(new BoolSetting("Fast Break", "Break blocks at 70% and hide your cracks, the way Psyop does for 9b9t. If the server refuses, blocks are mined at normal speed for a while instead, then it tries again. Off always mines at normal speed", true));
	private final BoolSetting holdTool = add(new BoolSetting("Hold Pickaxe", "Really hold the pickaxe while a block is about to break: newer servers don't count Efficiency for a tool that's only swapped in for a moment. Never interrupts eating", true));
	private final BoolSetting crystalOnBreak = add(new BoolSetting("Crystal On Break", "Tell Auto Crystal to place the moment a block breaks", true));
	private final BoolSetting render = add(new BoolSetting("Render", "Show the blocks being mined, through walls: the box fills up as the block gets dug", true));
	private final BoolSetting label = add(new BoolSetting("Progress Text", "Write how far along each block is on it", true)).visibleWhen(render::get);
	private final ColorSetting primaryColor = add(new ColorSetting("Primary", "Main dig colour", 0x60FF77C8)).visibleWhen(render::get);
	private final ColorSetting secondaryColor = add(new ColorSetting("Secondary", "Background dig colour", 0x6077B5FF)).visibleWhen(render::get);
	private final ColorSetting rebreakColor = add(new ColorSetting("Rebreak Color", "Colour of a block that's been mined and breaks at once if it's put back", 0xA0FFFFFF)).visibleWhen(render::get);

	/** A dig the server is timing. */
	private static final class Dig {
		final BlockPos pos;
		final Direction face;
		final BlockState state;
		/** When START went out, by the clock. */
		final long start = System.nanoTime();
		/** The target was inside it: nothing can go back there while they are, so it's done once it's gone. */
		final boolean inside;
		/** No crystal could use it when it was picked; it was just the best there was. */
		final boolean makeDo;
		/** The server finishes this one on its own, whatever else is started. */
		boolean background;
		/** It has broken at least once, so the server really did take it. */
		boolean broken;
		/** The block's been there, ready to break, since; 0 while it's gone or not ready. */
		long readySince;
		/** The last sign that it really opens, and the STOPs sent at a block that stayed in since. */
		long proof = System.nanoTime();
		int unanswered;
		/** When it was last stopped, by the clock. */
		long stopped = start;
		/** No crystal could use it since, or the target's moved away from it; 0 while neither. */
		long uselessSince;

		Dig(BlockPos pos, Direction face, boolean inside, boolean makeDo) {
			this.pos = pos;
			this.face = face;
			this.state = mc.level.getBlockState(pos);
			this.inside = inside;
			this.makeDo = makeDo;
		}

		/** Server ticks since it started. */
		double ticks() {
			return serverTicks(System.nanoTime() - start);
		}

		/** The same if the server isn't lagging, or makes up for it as Paper does. */
		double clockTicks() {
			return (System.nanoTime() - start) / (SECOND / 20.0);
		}

		/** A block they were in, and now aren't: there's nothing more to get out of it. */
		boolean spent() {
			return inside && broken && mc.level.isEmptyBlock(pos);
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
	/** The dig going on is one you clicked. */
	private boolean wantedDig;
	/** The last block dug for want of a better one, so the next one is another. */
	private BlockPos lastMakeDo;
	/** The blocks last found were only the best there was. */
	private boolean makeDo;
	private long lastStop, lastPlan, lastScore;
	/** When the target was last seen getting hurt. */
	private long lastHurt;
	/** When a mined block's item last appeared, and where: proof it broke, even if something was back in its place at once. */
	private volatile long lastDrop;
	private volatile Vec3 dropAt = Vec3.ZERO;
	/** Our own START is going out: not somebody else's that takes the server's dig away. */
	private boolean sending;

	/** The slot to go back to once the tool is put away, or -1. */
	private int returnSlot = -1;
	/** Why nothing's being mined, for the module list. */
	private String idle = "";
	private int heldSlot = -1;
	private long heldSince;

	public AutoMineModule() {
		super("Auto Mine", "Mines enemy surround blocks for Auto Crystal, keeps one open with instant rebreak, and has every crystal go off with it open", Category.ATTACK);
	}

	@Override
	public String getInfo() {
		if (target == null) return null;
		String state = primary == null ? secondary == null ? idle : "" : primary.broken ? " open" : " " + (int) (100 * Mth.clamp(progress(primary, true) / STOP_AT, 0, 1)) + "%";
		return target.getName().getString() + state;
	}

	@Override
	protected void onDisable() {
		if (!nullCheck()) dropPrimary();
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
		pickTarget();
		if (target != null && target.hurtTime > 0) lastHurt = System.nanoTime();
		updateSecondary();
		updatePrimary();
		makeWayForInside();
		if (primary == null || primary.spent()) startDigging();
		updateHold();
	}

	@Override
	public void onBlockUpdate(BlockPos pos, BlockState state) {
		boolean broke = false;
		if (primary != null && pos.equals(primary.pos)) {
			if (state.isAir()) {
				broke = !primary.broken;
				boolean again = primary.broken && primary.readySince != 0;
				primary.broken = true;
				primary.readySince = 0;
				primary.proof = System.nanoTime();
				primary.unanswered = 0;
				if (broke) {
					report(primary, "broke");
					if (fast() && primary.clockTicks() * perTick(pos, true) < 0.95) FastBreak.worked();
				}
				broke |= again;
				if (!rebreak.get()) primary = null;
			} else if (primary.broken) {
				// They put it back: out it goes again, unless a crystal is about to take it out
				updatePrimary();
			}
		}
		if (secondary != null && pos.equals(secondary.pos) && state.isAir()) {
			report(secondary, "broke in the background");
			secondary = null;
			broke = true;
		}
		if (broke && crystalOnBreak.get()) FemboyWare.getModules().get(AutoCrystalModule.class).placeNow();
	}

	@Override
	public void onPacketReceive(PacketEvent event) {
		if (event.getPacket() instanceof ClientboundAddEntityPacket add && add.getType() == EntityType.ITEM) {
			dropAt = new Vec3(add.getX(), add.getY(), add.getZ());
			lastDrop = System.nanoTime();
		}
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
			dropPrimary();
		}
		return true;
	}

	/** Whether it has somebody's block to dig, and the server's attention with it. */
	public boolean isDigging() {
		return isEnabled() && target != null && (primary != null || secondary != null);
	}

	/** Whether a block you click is this module's to dig. */
	public boolean takes(BlockPos pos) {
		return isEnabled() && target != null && !mc.player.isCreative() && target.getBoundingBox().inflate(2).intersects(new AABB(pos)) && isMineable(pos);
	}

	// ---------------------------------------------------------------- for Auto Crystal

	/** The block that can be broken at will right now, whether it's there or not, or null. */
	public BlockPos opens() {
		return isEnabled() && strike.get() && rebreak.get() && primary != null && ready(primary) && inRange(primary.pos) ? primary.pos : null;
	}

	/** Whether blocks are broken early; otherwise each one takes as long as it would by hand. */
	private boolean fast() {
		return fastBreak.get() && !FastBreak.careful();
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
		if (!inRange(primary.pos) || !worthKeeping(now)) {
			dropPrimary();
			return;
		}
		if (mc.level.getBlockState(primary.pos).isAir()) {
			primary.broken = true;
			primary.readySince = 0;
			if (!rebreak.get()) primary = null;
			return;
		}
		if (!ready(primary)) {
			if (fast() && !primary.broken && !strikeComes(primary) && nearlyReady(primary) && now - lastStop >= SECOND / 22) stop(primary);
			return;
		}
		if (primary.readySince == 0) primary.readySince = now;
		long waited = now - primary.readySince;
		boolean refused = fast() && primary.unanswered >= 10 && waited > SECOND * 6 / 10 + 2 * ping() && !eating();
		if (!primary.broken && (refused || waited > SECOND * 3 / 2 + 2 * ping()) && (fast() || primary.unanswered >= 5)) {
			// Never broke: the server lost it, or doesn't like how it was done, so start over
			report(primary, "never broke");
			if (fast() && !eating()) {
				FastBreak.refused();
				secondary = null;
			}
			primary = null;
			return;
		}
		// Put back in the same tick, a block is never seen gone, so them getting hurt is the only other sign it works
		if (target != null && target.hurtTime > 0 || lastDrop > primary.proof && dropAt.distanceToSqr(Vec3.atCenterOf(primary.pos)) < 2) {
			primary.proof = now;
			primary.unanswered = 0;
		}
		if (primary.broken && primary.unanswered >= 6 && now - primary.proof > 2 * SECOND + 2 * ping() && !eating()) {
			// The server forgot it, as it does when you're moved or respawn, or won't have it
			report(primary, "stopped breaking again");
			if (fast()) FastBreak.refused();
			primary = null;
			return;
		}
		if (crystalComing(primary, waited)) return;
		// Once a server tick until it's seen gone; more does nothing, and fewer leaves it in longer when one comes early
		if (now - lastStop >= SECOND / 22) stop(primary);
	}

	/** Whether Auto Crystal should get its crystal down before this opens: opened early, the spot on top of it is gone. Not worth waiting for on a server that lags. */
	private boolean strikeComes(Dig dig) {
		return !dig.inside && strike.get() && rebreak.get() && FemboyWare.getModules().get(AutoCrystalModule.class).isEnabled() && TickRate.getTps() > 18;
	}

	/** Gives up the main dig. One the server finishes on its own carries on in the background. */
	private void dropPrimary() {
		if (primary == null) return;
		if (!primary.broken) {
			if (primary.background && secondary == null && inRange(primary.pos)) {
				secondary = primary;
				secondaryDue = 0;
			} else send(Action.ABORT_DESTROY_BLOCK, primary.pos, primary.face);
		}
		primary = null;
	}

	/** What a dig came to, in the log: the only way to tell afterwards what a server did with it. */
	private void report(Dig dig, String what) {
		FemboyWare.LOGGER.info("Auto Mine: {} at {} {} after {} ms, {} STOPs unanswered ({} tps, {} ms ping, {}{})", dig.state.getBlock().getName().getString(), dig.pos.toShortString(), what,
			(System.nanoTime() - dig.start) / 1_000_000, dig.unanswered, Math.round(TickRate.getTps()), ping() / 1_000_000, mc.player.getMainHandItem().getHoverName().getString(), dig.inside ? ", they were inside it" : "");
	}

	/**
	 * Whether to leave the block in for now. With a crystal on the way, the crystal takes it out itself, which
	 * beats opening it early. With none, opening it does nothing but drop another item, and those stop
	 * crystals being placed: so only where a crystal has to go in the gap itself, and then just now and
	 * again, giving the last item time to be picked up.
	 */
	private boolean crystalComing(Dig dig, long waited) {
		AutoCrystalModule crystals = FemboyWare.getModules().get(AutoCrystalModule.class);
		if (dig.inside || !strike.get() || !rebreak.get() || !crystals.isEnabled()) return false;
		Boolean coming = crystals.strikesAfter(dig.readySince);
		// Not looked yet: it does before this tick is out
		if (coming == null) return waited < SECOND / 10;
		if (coming) return waited < SECOND * 6 / 10 + 2 * ping();
		if (!dig.broken || target == null) return false;
		return System.nanoTime() - lastStop < SECOND * 7 / 10 || !crystals.onlyInGap(target, dig.pos) && waited < 3 * SECOND;
	}

	/**
	 * Whether the main dig still gets us at somebody. Giving it up means a whole new dig, so it gets a
	 * second's grace, or longer when there was nothing better to begin with.
	 */
	private boolean worthKeeping(long now) {
		if (now - lastScore < SECOND / 5) return true;
		lastScore = now;
		boolean near = target != null && (wantedDig && !primary.broken || around(target).contains(primary.pos));
		boolean useful = near && (!primary.broken || !crystalCheck.get()
			|| FemboyWare.getModules().get(AutoCrystalModule.class).damageWithout(target, primary.pos) > 0);
		if (useful) primary.uselessSince = 0;
		else if (primary.uselessSince == 0) primary.uselessSince = now;
		return useful || now - primary.uselessSince < (near && primary.makeDo ? 5 * SECOND / 2 : SECOND);
	}

	private void updateSecondary() {
		if (secondary == null) return;
		if (mc.level.getBlockState(secondary.pos).isAir() || !inRange(secondary.pos)) {
			secondary = null;
			return;
		}
		if (progress(secondary, true) < 1) return;
		if (secondaryDue == 0) secondaryDue = System.nanoTime();
		if (System.nanoTime() - secondaryDue > SECOND * 3 / 2 + 2 * ping()) {
			report(secondary, "never broke in the background");
			secondary = null;
		}
	}

	/** They've phased into a block: that comes before one round them, unless crystals are getting through as it is. */
	private void makeWayForInside() {
		if (primary == null || primary.inside || target == null || wantedDig || System.nanoTime() - lastHurt < SECOND * 3 / 2) return;
		if (insideBlocks(target).stream().allMatch(pos -> secondary != null && secondary.pos.equals(pos))) return;
		dropPrimary();
		lastPlan = 0;
	}

	private void startDigging() {
		long now = System.nanoTime();
		// Looking for the best block takes a lot of raycasts, and nothing changes faster than this
		if (wanted == null && now - lastPlan < SECOND / 10 || !FastBreak.canStart()) return;
		lastPlan = now;
		wantedDig = wanted != null;
		List<BlockPos> blocks = List.of();
		for (Player player : targets()) {
			blocks = findBlocks(player);
			if (secondary != null) blocks.remove(secondary.pos);
			if (blocks.isEmpty() && wanted == null) continue;
			target = player;
			break;
		}
		if (target == null) return;
		if (wanted != null) {
			if (isMineable(wanted)) {
				if (blocks.isEmpty()) blocks = new ArrayList<>();
				blocks.remove(wanted);
				blocks.add(0, wanted);
			}
			wanted = null;
		}
		if (blocks.isEmpty()) {
			idle = MineSpeed.hasPickaxe() ? " nothing in reach" : " no pickaxe";
			return;
		}

		// The background one first: starting a dig is what makes it the one STOP breaks
		if (doubleMine.get() && fast() && secondary == null && blocks.size() >= 2) {
			secondary = start(blocks.get(1));
			secondaryDue = 0;
		}
		primary = start(blocks.get(0));
		lastScore = System.nanoTime();
		if (primary.makeDo) lastMakeDo = primary.pos;
		mc.player.swing(InteractionHand.MAIN_HAND);
	}

	private Dig start(BlockPos pos) {
		Dig dig = new Dig(pos, closestFace(pos), feetBlocks(target).contains(pos), makeDo);
		// Stopping it straight away has the server finish it by itself, if it isn't already doing that with another
		dig.background = fast() && secondary == null;
		sending = true;
		try {
			FastBreak.start(pos, dig.face, fast());
		} finally {
			sending = false;
		}
		return dig;
	}

	/** Breaks the dig's block, holding the tool for it just long enough for the server to judge by. */
	private void stop(Dig dig) {
		lastStop = dig.stopped = System.nanoTime();
		if (!mc.level.isEmptyBlock(dig.pos)) dig.unanswered++;
		int slot = toolFor(dig.pos);
		// Changing slots stops you eating; swapping the tool into your hand and back in one go doesn't
		SwitchMode mode = eating() ? SwitchMode.ALT : SwitchMode.SILENT;
		InventoryUtil.withSlot(slot == -1 ? mc.player.getInventory().getSelectedSlot() : slot, mode, () -> FastBreak.stop(dig.pos, dig.face, fast()));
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
		if (progress(dig, settled(dig.pos)) < STOP_AT || !canUseTool()) return false;
		// By hand, the tool's in your hand and the whole dig goes by, each time
		return fast() || !eating() && (!holdTool.get() || settled(dig.pos)) && System.nanoTime() - dig.stopped >= FastBreak.fullTime(perTick(dig.pos, settled(dig.pos)));
	}

	/** Whether STOP could already break it, if the server's further along than it looks from here. */
	private boolean nearlyReady(Dig dig) {
		float speed = perTick(dig.pos, true);
		return speed * (Math.max(dig.ticks(), dig.clockTicks()) + 2) >= STOP_AT && !eating();
	}

	/** While you eat, the tool can only be swapped in by clicking in your inventory, which a chest or a held item gets in the way of. */
	private static boolean canUseTool() {
		return !eating() || mc.player.containerMenu == mc.player.inventoryMenu && mc.player.inventoryMenu.getCarried().isEmpty();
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
			else if (!fast()) {
				if (primary != null && !primary.spent() && !mc.level.isEmptyBlock(primary.pos)
					&& System.nanoTime() - primary.stopped >= FastBreak.fullTime(perTick(primary.pos, true)) - (long) ((SETTLE_TICKS + 1) * SECOND / 20)) dig = primary.pos;
			} else if (primary != null && !primary.spent() && progress(primary, false) < STOP_AT
				&& perTick(primary.pos, true) * (Math.max(primary.ticks(), primary.clockTicks()) + SETTLE_TICKS + 2) >= STOP_AT) {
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

	/** Stays on whoever's being dug at while there's a dig going, otherwise takes the first of {@link #targets}. */
	private void pickTarget() {
		List<Player> players = targets();
		if (target != null && players.contains(target) && (primary != null || secondary != null)) return;
		target = players.isEmpty() ? null : players.get(0);
	}

	/**
	 * Every enemy in range, best first: whoever a block can be reached inside of, then whoever Auto Crystal
	 * is on, then the nearest. Digging goes to the first with anything to dig.
	 */
	private List<Player> targets() {
		AutoCrystalModule crystals = FemboyWare.getModules().get(AutoCrystalModule.class);
		double limit = targetRange.get() * targetRange.get();
		Player crystalled = crystals.isEnabled() ? crystals.getTarget() : null;
		List<Player> players = new ArrayList<>();
		for (Player player : mc.level.players()) {
			if (!crystals.spares(player) && player.distanceToSqr(mc.player) < limit) players.add(player);
		}
		if (players.size() > 1) {
			players.sort(Comparator.comparing((Player player) -> insideBlocks(player).isEmpty())
				.thenComparing(player -> player != crystalled)
				.thenComparingDouble(player -> player.distanceToSqr(mc.player)));
		}
		return players;
	}

	/** The blocks {@code player}'s lower half is in that can be dug from here. */
	private List<BlockPos> insideBlocks(Player player) {
		if (!burrow.get()) return List.of();
		List<BlockPos> blocks = new ArrayList<>();
		for (BlockPos pos : feetBlocks(player)) if (isMineable(pos)) blocks.add(pos);
		return blocks;
	}

	/** The blocks {@code player}'s lower half is in. */
	private static Set<BlockPos> feetBlocks(Player player) {
		AABB box = body(player);
		int y = Mth.floor(player.getY() + 0.2);
		Set<BlockPos> set = new LinkedHashSet<>();
		for (int x = Mth.floor(box.minX); x <= Mth.floor(box.maxX); x++) {
			for (int z = Mth.floor(box.minZ); z <= Mth.floor(box.maxZ); z++) set.add(new BlockPos(x, y, z));
		}
		return set;
	}

	private static AABB body(Player player) {
		return player.getBoundingBox().inflate(-INSIDE, 0, -INSIDE);
	}

	/** Every block that could be worth digging on {@code player}: inside them, and round them. */
	private Set<BlockPos> around(Player player) {
		Set<BlockPos> set = new LinkedHashSet<>();
		if (burrow.get()) set.addAll(feetBlocks(player));
		if (city.get()) {
			set.addAll(TrapModule.trapPositions(body(player), player.getY(), true, head.get()));
			if (head.get()) for (BlockPos pos : feetBlocks(player)) set.add(pos.above());
		}
		if (!head.get()) {
			int y = Mth.floor(player.getY() + 0.2);
			set.removeIf(pos -> pos.getY() != y);
		}
		return set;
	}

	/** Blocks to dig, best first: one they're standing in, then by what a crystal could do with it gone. */
	private List<BlockPos> findBlocks(Player player) {
		List<BlockPos> result = insideBlocks(player);
		// The ones round them count with those gone, or none would look any good while they're in there
		Set<BlockPos> inside = Set.copyOf(result);
		Vec3 eyes = mc.player.getEyePosition();
		Set<BlockPos> feet = feetBlocks(player);
		Set<BlockPos> own = protectOwn.get() ? ownShell() : Set.of();
		AutoCrystalModule crystals = FemboyWare.getModules().get(AutoCrystalModule.class);
		if (result.size() > 1) {
			// Whichever lets a crystal at them soonest, then the nearest
			Map<BlockPos, Float> damage = new HashMap<>();
			for (BlockPos pos : result) damage.put(pos, crystals.damageWithout(player, pos));
			result.sort(Comparator.comparingDouble((BlockPos pos) -> -Math.round(damage.get(pos) * 2)).thenComparingDouble(pos -> eyes.distanceToSqr(Vec3.atCenterOf(pos))));
		}
		record Scored(BlockPos pos, float damage) {}
		List<Scored> scored = new ArrayList<>();
		for (BlockPos pos : around(player)) {
			if (own.contains(pos) || feet.contains(pos) || !isMineable(pos)) continue;
			float damage = crystals.damageWithout(player, pos, inside);
			if (damage <= 0 && crystalCheck.get()) continue;
			// Nowhere to crystal from now: how much one right in the gap would do
			if (damage <= 0) damage = DamageCalculator.crystalDamage(player, Vec3.atBottomCenterOf(pos), false, false) / 100;
			scored.add(new Scored(pos, damage));
		}
		scored.sort(Comparator.comparingDouble((Scored s) -> -Math.round(s.damage * 2)).thenComparingDouble(s -> eyes.distanceToSqr(Vec3.atCenterOf(s.pos))));
		for (Scored s : scored) result.add(s.pos);
		makeDo = false;
		if (result.isEmpty()) {
			// No crystal could get at them, whichever went: too close to you, or no room. Opening them up still beats
			// standing there, and what it opens may change that, so on to the next side if it doesn't
			for (BlockPos pos : around(player)) {
				if (own.contains(pos) || feet.contains(pos) || !isMineable(pos)) continue;
				scored.add(new Scored(pos, pos.equals(lastMakeDo) ? -1 : crystals.roughDamage(player, pos)));
			}
			scored.sort(Comparator.comparingDouble((Scored s) -> -Math.round(s.damage * 2)).thenComparingDouble(s -> eyes.distanceToSqr(Vec3.atCenterOf(s.pos))));
			for (Scored s : scored) result.add(s.pos);
			makeDo = !result.isEmpty();
		}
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
		if (!inRange(pos)) return false;
		int slot = toolFor(pos);
		return slot != -1 && MineSpeed.perTick(pos, mc.player.getInventory().getItem(slot), true) * SLOWEST >= 1;
	}

	private boolean inRange(BlockPos pos) {
		return mc.player.getEyePosition().distanceTo(Vec3.atCenterOf(pos)) <= ReachModule.block(range.get());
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
			if (primary.broken) {
				RenderUtil.drawBox(event, new AABB(primary.pos), 0, rebreakColor.get(), 2, true);
				if (label.get()) RenderUtil.drawText(event, "open", Vec3.atCenterOf(primary.pos), 0xFFFFFFFF, 0.4f);
			} else drawProgress(event, primary, STOP_AT, primaryColor);
		}
		if (secondary != null) drawProgress(event, secondary, 1, secondaryColor);
	}

	private void drawProgress(Render3DEvent event, Dig dig, float needed, ColorSetting color) {
		float progress = Mth.clamp(progress(dig, true) / needed, 0, 1);
		// Through walls: it starts out inside a solid block, with more of them in front
		RenderUtil.drawBox(event, new AABB(dig.pos), 0, color.withAlpha(255), 2, true);
		RenderUtil.drawBox(event, new AABB(dig.pos).deflate(0.5 * (1 - progress)), color.get(), 0, 1.5f, true);
		if (label.get()) RenderUtil.drawText(event, (int) (100 * progress) + "%", Vec3.atCenterOf(dig.pos), 0xFFFFFFFF, 0.4f);
	}
}
