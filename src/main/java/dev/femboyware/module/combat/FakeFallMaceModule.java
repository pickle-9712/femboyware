package dev.femboyware.module.combat;

import dev.femboyware.FemboyWare;
import dev.femboyware.event.PacketEvent;
import dev.femboyware.module.Category;
import dev.femboyware.module.Module;
import net.minecraft.world.entity.Entity;

/**
 * Aura's Mace Kill (Fake Fall) as a module of its own, for every hit you make: your own clicks or
 * any module's. Port of Trouser-Streak's MaceKill (credit: etianl). Steps aside while Aura's own
 * Mace Kill fakes falls, so one hit never gets two fake falls (the server rubberbands the second).
 */
public class FakeFallMaceModule extends Module {
	private final MaceKill maceKill = new MaceKill(s -> add(s), () -> true, true);
	private final PopSnipe popSnipe = new PopSnipe(s -> add(s), () -> true);
	private boolean active;

	public FakeFallMaceModule() {
		super("Fake Fall Mace", "Fakes a fall with packets before each mace hit so it lands as a smash", Category.ATTACK);
	}

	/** Aura's Mace page is doing the fake falls itself. */
	private static boolean auraHasIt() {
		AuraModule aura = FemboyWare.getModules().get(AuraModule.class);
		return aura.isEnabled() && aura.fakesMaceFalls();
	}

	@Override
	protected void onDisable() {
		maceKill.reset();
		active = false;
	}

	@Override
	public void onTick() {
		maceKill.onTick();
		if (mc.player != null && !auraHasIt()) popSnipe.tick(mc.player.entityInteractionRange(), false);
	}

	/** The fake fall in front of each hit. */
	public int fallHeight() {
		return maceKill.fakeFallHeight();
	}

	@Override
	public void onPacketReceive(PacketEvent event) {
		maceKill.onPacketReceive(event);
	}

	@Override
	public void onPreAttack(Entity target) {
		// NoClip Mace's falls are real: a fake one on top would only get rubberbanded
		active = !auraHasIt() && !FemboyWare.getModules().get(NoClipMaceModule.class).flying();
		if (active) maceKill.onPreAttack(target);
	}

	@Override
	public void onPostAttack(Entity target) {
		if (active) maceKill.onPostAttack(target);
		active = false;
	}
}
