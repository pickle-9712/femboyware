package dev.femboyware.module.combat;

import dev.femboyware.FemboyWare;
import dev.femboyware.setting.BoolSetting;
import dev.femboyware.setting.NumberSetting;
import dev.femboyware.setting.Setting;
import dev.femboyware.util.InventoryUtil;
import dev.femboyware.util.MaceDamage;
import dev.femboyware.util.Rotation;
import dev.femboyware.util.TargetUtil;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.BooleanSupplier;
import java.util.function.Function;
import net.minecraft.client.Minecraft;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientboundEntityEventPacket;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * Pop Snipe, for every mace module: after a player pops a totem there's a gap until their Auto Totem
 * (or their hand) puts a new one in. While they hold no totem and their damage cooldown is over
 * (they can take a full hit again), a mace hit that kills them goes out right away, without waiting
 * for your attack cooldown or the module's own timing. Pops are tracked for everyone all the time
 * (from the entity event the server sends), so a pop someone else caused counts too.
 */
public class PopSnipe {
	private static final Minecraft mc = Minecraft.getInstance();
	/** Entity id to when they last popped a totem (ms). */
	private static final Map<Integer, Long> POPS = new ConcurrentHashMap<>();
	/** Entity id to when anything last sniped them, so two modules never double up on one gap. */
	private static final Map<Integer, Long> SNIPED = new ConcurrentHashMap<>();
	/** The totem-pop entity event. */
	private static final byte TOTEM_POP = 35;

	private final BooleanSupplier on;
	private final NumberSetting window;
	private final BoolSetting lethalOnly;

	/** "Pop Snipe" (on by default), "Snipe Window" and "Lethal Only" on a module page. */
	public PopSnipe(Function<Setting<?>, Setting<?>> add, BooleanSupplier page) {
		BoolSetting enabled = (BoolSetting) add.apply(new BoolSetting("Pop Snipe",
			"Right after a player pops a totem, while they hold no totem and can take a full hit again, hit them with your mace straight away if it kills (no waiting for your attack cooldown). Beats a slow or legit Auto Totem and players who swap by hand; a fast Auto Totem is beaten only by Bypass Totems", true).visibleWhen(page));
		on = enabled::get;
		BooleanSupplier visible = () -> page.getAsBoolean() && enabled.get();
		window = (NumberSetting) add.apply(new NumberSetting("Snipe Window", "Ticks after a pop it keeps looking for the gap", 40, 5, 200, 1).visibleWhen(visible));
		lethalOnly = (BoolSetting) add.apply(new BoolSetting("Lethal Only", "Only snipe when the hit kills them (off: any hit in the gap)", true).visibleWhen(visible));
	}

	/** Every packet we receive, from the module manager (netty thread). */
	public static void ingest(Packet<?> packet) {
		if (packet instanceof ClientboundEntityEventPacket event && event.getEventId() == TOTEM_POP && mc.level != null) {
			var entity = event.getEntity(mc.level);
			if (entity instanceof Player) POPS.put(entity.getId(), System.currentTimeMillis());
		}
	}

	public boolean isOn() {
		return on.getAsBoolean();
	}

	/** They popped within Snipe Window, hold no totem, aren't blocking, and their damage cooldown has run out. */
	public boolean open(Player player) {
		if (!on.getAsBoolean() || player == null || !player.isAlive() || player.isBlocking()) return false;
		Long popped = POPS.get(player.getId());
		long now = System.currentTimeMillis();
		if (popped == null || now - popped > window.getInt() * 50L) return false;
		Long sniped = SNIPED.get(player.getId());
		if (sniped != null && now - sniped < 600) return false;
		return !MaceDamage.totem(player) && player.hurtTime <= 0;
	}

	/** The nearest player in {@code range} with a gap open, or null. */
	public Player find(double range, boolean teamCheck) {
		if (!on.getAsBoolean() || mc.player == null || mc.level == null) return null;
		Player best = null;
		double bestDistance = range * range;
		for (Player player : mc.level.players()) {
			if (!TargetUtil.isValid(player, teamCheck) || !open(player)) continue;
			double distance = mc.player.distanceToSqr(player);
			if (distance <= bestDistance) {
				bestDistance = distance;
				best = player;
			}
		}
		return best;
	}

	/**
	 * Snipes the nearest player in reach with a gap open, when the hit kills (or Lethal Only is off).
	 * The hit goes through the game's attack, so Mace Kill's fake fall, Breach Swap and the rest apply.
	 * True if it hit.
	 */
	public boolean tick(double reach, boolean teamCheck) {
		if (!on.getAsBoolean() || mc.player == null || mc.gameMode == null || dev.femboyware.util.Mc.screen() != null) return false;
		Player target = find(reach + 3, teamCheck);
		if (target == null) return false;
		Vec3 eyes = mc.player.getEyePosition();
		AABB box = target.getBoundingBox();
		Vec3 near = new Vec3(Math.clamp(eyes.x, box.minX, box.maxX), Math.clamp(eyes.y, box.minY, box.maxY), Math.clamp(eyes.z, box.minZ, box.maxZ));
		if (eyes.distanceTo(near) > reach) return false;
		int mace = mc.player.getMainHandItem().is(Items.MACE) ? mc.player.getInventory().getSelectedSlot() : MaceDamage.bestMace(mc.player, target, expectedFall());
		if (mace < 0) return false;
		if (lethalOnly.get() && !kills(target, mc.player.getInventory().getItem(mace))) return false;
		int previous = mc.player.getInventory().getSelectedSlot();
		if (mace != previous) InventoryUtil.select(mace);
		FemboyWare.getRotations().sendPacketRotation(Rotation.between(eyes, box.getCenter()));
		SNIPED.put(target.getId(), System.currentTimeMillis());
		mc.gameMode.attack(mc.player, target);
		mc.player.swing(InteractionHand.MAIN_HAND);
		if (mace != previous) InventoryUtil.select(previous);
		return true;
	}

	/** Marks a hit a module made itself on a sniped target, so no other module snipes the same gap. */
	public static void sniped(Player target) {
		SNIPED.put(target.getId(), System.currentTimeMillis());
	}

	/** Whether a hit with {@code mace} right now kills them, worked out like the server does. */
	public boolean kills(Player target, ItemStack mace) {
		double fall = expectedFall();
		float strength = mc.player.getAttackStrengthScale(0.5f);
		boolean fake = fakeFalling();
		boolean crit = strength > 0.9f && (fake ? !mc.player.isSprinting() && !mc.player.isInWater() && !mc.player.onClimbable() : MaceDamage.canCrit(mc.player));
		double swing = MaceDamage.swing(mc.player, mace) * (0.2 + strength * strength * 0.8);
		return MaceDamage.defended(target, mace, MaceDamage.raw(swing, mace, fall, crit)) >= MaceDamage.health(target);
	}

	/** A fake fall goes in front of the hit: Aura's Mace Kill or the Fake Fall Mace module. */
	private static boolean fakeFalling() {
		return fakeFallHeight() > 0;
	}

	private static int fakeFallHeight() {
		AuraModule aura = FemboyWare.getModules().get(AuraModule.class);
		if (aura.isEnabled() && aura.fakesMaceFalls()) return aura.maceFallHeight();
		FakeFallMaceModule fake = FemboyWare.getModules().get(FakeFallMaceModule.class);
		return fake.isEnabled() ? fake.fallHeight() : 0;
	}

	/** The fall the server will count for the hit: a fake fall's height, or how far you're really falling. */
	private static double expectedFall() {
		int fake = fakeFallHeight();
		return fake > 0 ? Math.max(fake, mc.player.fallDistance) : mc.player.fallDistance;
	}
}
