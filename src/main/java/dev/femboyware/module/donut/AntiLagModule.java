package dev.femboyware.module.donut;

import dev.femboyware.FemboyWare;
import dev.femboyware.module.Category;
import dev.femboyware.module.Module;
import dev.femboyware.setting.BoolSetting;
import dev.femboyware.setting.NumberSetting;
import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;

/**
 * Hides distant players, mobs and items, sign text and weather to cut lag; armor stands and nearby
 * loot stay visible. Read by EntityRenderManagerMixin, SignTextMixin and WeatherRenderingMixin.
 * Ported as close to 1:1 as possible from a friend's Meteor addon, with their permission.
 */
public class AntiLagModule extends Module {
	private final BoolSetting players = add(new BoolSetting("Players", "Hide players past the range", true));
	private final BoolSetting mobs = add(new BoolSetting("Mobs", "Hide mobs past the range", true));
	private final BoolSetting items = add(new BoolSetting("Dropped Items", "Hide dropped items past the range", false));
	private final BoolSetting signText = add(new BoolSetting("Sign Text", "Hide sign text", true));
	private final BoolSetting weather = add(new BoolSetting("Weather", "Hide rain/snow and the water-splash droplets", true));
	private final NumberSetting range = add(new NumberSetting("Range", "Entities farther than this many blocks are hidden", 24, 4, 128, 1));

	public AntiLagModule() {
		super("Anti Lag", "Hides distant players/mobs/items, sign text and weather to cut lag. Armor stands and nearby loot stay visible", Category.WORLD);
	}

	private static AntiLagModule active() {
		if (FemboyWare.getModules() == null) return null;
		AntiLagModule m = FemboyWare.getModules().get(AntiLagModule.class);
		return m != null && m.isEnabled() ? m : null;
	}

	public static boolean shouldHide(Entity entity) {
		AntiLagModule m = active();
		if (m == null) return false;
		Minecraft mc = Minecraft.getInstance();
		if (mc.player == null || entity == mc.player) return false;
		if (entity instanceof ArmorStand) return false;
		double max = m.range.get();
		if (entity.distanceToSqr(mc.player) <= max * max) return false;
		if (entity instanceof Player) return m.players.get();
		if (entity instanceof ItemEntity) return m.items.get();
		return entity instanceof LivingEntity && m.mobs.get();
	}

	public static boolean hideSignText() {
		AntiLagModule m = active();
		return m != null && m.signText.get();
	}

	public static boolean hideWeather() {
		AntiLagModule m = active();
		return m != null && m.weather.get();
	}
}
