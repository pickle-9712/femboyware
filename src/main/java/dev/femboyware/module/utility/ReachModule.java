package dev.femboyware.module.utility;

import dev.femboyware.module.Category;
import dev.femboyware.module.Module;
import dev.femboyware.setting.NumberSetting;

/**
 * Adds to how far you can reach blocks and entities, up to 200 blocks more. It's added to the
 * game's own reach and to every module's own reach setting (Aura's Range, Auto Crystal's place
 * and break ranges, Nuker's Range...), so Aura on 3 with Reach on 5 hits from 8. Servers check reach
 * too, so on most of them only small amounts work, and Paper rejects all of it.
 * Ported from Meteor Client's Reach (https://github.com/MeteorDevelopment/meteor-client), GPL-3.0.
 */
public class ReachModule extends Module {
	private final NumberSetting blockReach = add(new NumberSetting("Block Reach", "Blocks added to block reach: placing, breaking, mining, and every module's own place and break range", 0.5, 0, 200, 0.1));
	private final NumberSetting entityReach = add(new NumberSetting("Entity Reach", "Blocks added to entity reach: hitting, and every module's own attack range", 0.5, 0, 200, 0.1));

	public ReachModule() {
		super("Reach", "Lets you reach further", Category.PLAYER);
	}

	public double blockReach() {
		return isEnabled() ? blockReach.get() : 0;
	}

	public double entityReach() {
		return isEnabled() ? entityReach.get() : 0;
	}

	private static ReachModule instance;

	private static ReachModule get() {
		if (instance == null) instance = dev.femboyware.FemboyWare.getModules().get(ReachModule.class);
		return instance;
	}

	/** A module's own attack range with Entity Reach added while Reach is on. */
	public static double entity(double base) {
		ReachModule reach = get();
		return reach == null ? base : base + reach.entityReach();
	}

	/** A module's own place, break or mine range with Block Reach added while Reach is on. */
	public static double block(double base) {
		ReachModule reach = get();
		return reach == null ? base : base + reach.blockReach();
	}
}
