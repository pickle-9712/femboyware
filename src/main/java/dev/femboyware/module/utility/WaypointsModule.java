package dev.femboyware.module.utility;

import dev.femboyware.FemboyWare;
import dev.femboyware.event.Render3DEvent;
import dev.femboyware.manager.WaypointManager;
import dev.femboyware.module.Category;
import dev.femboyware.module.Module;
import dev.femboyware.setting.BoolSetting;
import dev.femboyware.setting.ButtonSetting;
import dev.femboyware.setting.ColorSetting;
import dev.femboyware.setting.EnumSetting;
import dev.femboyware.setting.KeySetting;
import dev.femboyware.setting.StringSetting;
import dev.femboyware.util.ChatUtil;
import dev.femboyware.util.RenderUtil;
import java.util.Locale;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * Shows your saved spots in the world: a beam of light and a label with the name and distance,
 * visible from any distance. Save where you stand with the Add Key, or any coordinates with the
 * New Waypoint settings or {@code .waypoint add <name> <x> <z> [overworld|nether|end]}; with
 * Death Waypoints on, the spot where you last died is saved for you. Overworld ones show at the
 * matching spot in the Nether, and Nether ones in the overworld.
 */
public class WaypointsModule extends Module {
	/** Labels and beams further than this are drawn at this distance along the way, so the far plane never hides them. */
	private static final double LABEL_DISTANCE = 48;
	/** How tall a far-off beam is at least at that distance: a real one would shrink to nothing on the horizon. */
	private static final double FAR_BEAM = 24;

	/** Which dimension typed coordinates are for. */
	public enum For { CURRENT, OVERWORLD, NETHER, END }

	private final KeySetting addKey = add(new KeySetting("Add Key", "Press to save a waypoint where you stand", -1));
	private final StringSetting newName = add(new StringSetting("New Waypoint", "Name for a waypoint at coordinates you type, or empty for the next number", ""));
	private final StringSetting newCoords = add(new StringSetting("Coordinates", "x z, or x y z, like 12000 -3500", ""));
	private final EnumSetting<For> newFor = add(new EnumSetting<>("Coordinates For", "Which dimension the coordinates are for", For.OVERWORLD));
	private final ButtonSetting addTyped = add(new ButtonSetting("Add Waypoint", "Save a waypoint at the coordinates above", this::addTyped));
	private final BoolSetting translate = add(new BoolSetting("Nether Link", "Show overworld waypoints in the Nether and Nether ones in the overworld, at the matching spot (8 blocks to 1)", true));
	private final BoolSetting deaths = add(new BoolSetting("Death Waypoints", "Save the spot where you last died", true));
	private final BoolSetting beam = add(new BoolSetting("Beam", "A column of light at each waypoint", true));
	private final BoolSetting distance = add(new BoolSetting("Distance", "Show how far away each waypoint is", true));
	private final ColorSetting color = add(new ColorSetting("Color", "Colour of your waypoints", 0xFFFF77C8));
	private final ColorSetting deathColor = add(new ColorSetting("Death Color", "Colour of the death waypoint", 0xFFFF4060));

	private boolean wasDead;

	public WaypointsModule() {
		super("Waypoints", "Shows saved spots with a beam and label; saves where you died", Category.WORLD);
		setEnabled(true);
	}

	@Override
	public String getInfo() {
		return Integer.toString(FemboyWare.getWaypoints().here(translate.get()).size());
	}

	@Override
	public void onKey(int key) {
		if (!addKey.is(key)) return;
		var waypoints = FemboyWare.getWaypoints();
		saved(waypoints.add(waypoints.freeName(), mc.player.blockPosition(), false));
	}

	private void addTyped() {
		if (mc.player == null) return;
		// Only coordinates go in this box, so whatever's typed as the name can't be read as one
		String which = newFor.is(For.CURRENT) ? "" : " " + newFor.get().name();
		var waypoint = FemboyWare.getWaypoints().addTyped(newName.get().trim(), newCoords.get().trim() + which);
		if (waypoint == null) {
			ChatUtil.info("Type the coordinates first, like 12000 -3500 or 12000 70 -3500");
			return;
		}
		saved(waypoint);
		newName.set("");
		newCoords.set("");
	}

	private static void saved(WaypointManager.Waypoint waypoint) {
		ChatUtil.info("Saved waypoint \"" + waypoint.name() + "\" at " + WaypointManager.describe(waypoint));
	}

	@Override
	public void onTick() {
		boolean dead = mc.player.isDeadOrDying();
		if (dead && !wasDead && deaths.get()) {
			FemboyWare.getWaypoints().add("Death", mc.player.blockPosition(), true);
			ChatUtil.info("Saved where you died: " + ChatUtil.coords(mc.player.blockPosition()));
		}
		wasDead = dead;
	}

	@Override
	public void onRender3D(Render3DEvent event) {
		Vec3 camera = event.camera().pos;
		for (WaypointManager.Spot spot : FemboyWare.getWaypoints().here(translate.get())) {
			WaypointManager.Waypoint waypoint = spot.waypoint();
			boolean column = !spot.hasHeight();
			int tint = waypoint.death() ? deathColor.get() : color.get();
			// Without a height it's the whole column, labelled at eye level
			Vec3 base = column ? new Vec3(spot.at().x, camera.y - 1.5, spot.at().z) : spot.at();
			if (beam.get()) drawBeam(event, camera, base.x, column ? mc.level.getMinY() : base.y, base.z, tint);

			// Labels keep about the same size on screen however far away the waypoint is
			Vec3 head = base.add(0, 2, 0);
			double away = camera.distanceTo(head);
			Vec3 label = away > LABEL_DISTANCE ? camera.add(head.subtract(camera).normalize().scale(LABEL_DISTANCE)) : head;
			float scale = (float) Math.max(0.6, camera.distanceTo(label) * 0.045);
			Vec3 you = mc.player.position();
			double blocks = column ? Math.hypot(base.x - you.x, base.z - you.z) : you.distanceTo(base);
			String text = waypoint.name() + (spot.from() != null ? " [" + spot.from().label + "]" : "") + (distance.get() ? String.format(Locale.ROOT, " (%.0fm)", blocks) : "");
			RenderUtil.drawText(event, text, label, tint | 0xFF000000, scale);
		}
	}

	/** A column of light up from {@code bottom}, through walls. Far ones are brought closer, looking the same size on screen but never too small to see. */
	private void drawBeam(Render3DEvent event, Vec3 camera, double x, double bottom, double z, int tint) {
		double top = Math.max(mc.level.getMaxY(), bottom + FAR_BEAM), away = Math.hypot(x - camera.x, z - camera.z);
		if (away > LABEL_DISTANCE) {
			double closer = LABEL_DISTANCE / away;
			x = camera.x + (x - camera.x) * closer;
			z = camera.z + (z - camera.z) * closer;
			bottom = camera.y + (bottom - camera.y) * closer;
			top = Math.max(camera.y + (top - camera.y) * closer, bottom + FAR_BEAM);
		}
		RenderUtil.drawBox(event, new AABB(x - 0.12, bottom, z - 0.12, x + 0.12, top, z + 0.12), (tint & 0xFFFFFF) | 0x50000000, 0, 1, true);
	}
}
