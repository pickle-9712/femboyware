package dev.femboyware.visor.donut;

import dev.femboyware.visor.module.Category;
import dev.femboyware.visor.module.Module;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;

/**
 * Visor's DrDonutt (a dancing 3D character) isn't in femboyware: no dances in the client. This
 * stands in for him so the rest of Visor works as written: he's never summoned, never anywhere,
 * and can't be pointed at or carried.
 */
public final class DrDonutt extends Module {
	private static final DrDonutt INSTANCE = new DrDonutt();

	private DrDonutt() {
		super("drdonutt", "DrDonutt", "Not in femboyware", "disco-ball", Category.VISUAL);
	}

	public static DrDonutt get() {
		return INSTANCE;
	}

	@Override
	public boolean enabled() {
		return false;
	}

	@Override
	public void setEnabled(boolean enabled) {
	}

	public void summon() {
	}

	public double danceTime(double fallbackClock) {
		return fallbackClock;
	}

	public String animation() {
		return "";
	}

	public boolean following() {
		return false;
	}

	public @Nullable Vec3 feet() {
		return null;
	}

	public double radius() {
		return 0.0;
	}

	public void tick(Minecraft minecraft) {
	}

	public void pointedAt(boolean pointedAt) {
	}

	public double pick(Vec3 eye, Vec3 look) {
		return -1.0;
	}

	public boolean beginDrag(LocalPlayer player, float partialTick) {
		return false;
	}

	public boolean drag(LocalPlayer player, float partialTick) {
		return false;
	}

	public void push(float amount) {
	}

	public void endDrag() {
	}

	public @Nullable Vec3 grabPoint() {
		return null;
	}

	public void renderWorld() {
	}
}
