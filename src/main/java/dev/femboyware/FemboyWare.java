package dev.femboyware;

import dev.femboyware.event.Render3DEvent;
import dev.femboyware.module.render.PinkSkyModule;
import dev.femboyware.manager.CommandManager;
import dev.femboyware.manager.ConfigManager;
import dev.femboyware.manager.FriendManager;
import dev.femboyware.manager.RotationManager;
import dev.femboyware.manager.WaypointManager;
import dev.femboyware.module.Module;
import dev.femboyware.module.ModuleManager;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import dev.femboyware.event.WorldBuffers;
//? if >=26.1 {
/*import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderEvents;
*///?} else {
import net.fabricmc.fabric.api.client.rendering.v1.world.WorldRenderEvents;
//?}
import net.minecraft.resources.Identifier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class FemboyWare implements ClientModInitializer {
	public static final String NAME = "femboyware";
	/** From the jar's fabric.mod.json (mod.version in stonecutter.properties.toml), minus the "+mc version" suffix. */
	public static final String VERSION = net.fabricmc.loader.api.FabricLoader.getInstance().getModContainer(NAME)
		.map(c -> c.getMetadata().getVersion().getFriendlyString().split("\\+")[0]).orElse("dev");
	public static final Logger LOGGER = LoggerFactory.getLogger(NAME);

	private static ModuleManager modules;
	private static RotationManager rotations;
	private static ConfigManager config;
	private static FriendManager friends;
	private static WaypointManager waypoints;
	private static CommandManager commands;

	@Override
	public void onInitializeClient() {
		rotations = new RotationManager();
		modules = new ModuleManager();
		friends = new FriendManager();
		friends.load();
		waypoints = new WaypointManager();
		waypoints.load();
		commands = new CommandManager();
		config = new ConfigManager();
		config.load();

		ClientTickEvents.START_CLIENT_TICK.register(client -> {
			// Grim: clicks after the movement packet are impossible for a vanilla client, so those go now
			modules.runDeferredPostMotion();
			modules.onTick();
			dev.femboyware.util.TextInput.sync();
		});
		HudElementRegistry.addLast(Identifier.fromNamespaceAndPath(NAME, "hud"), (context, tickCounter) ->
			modules.onRender2D(context, tickCounter.getGameTimeDeltaPartialTick(true)));
		//? if >=26.1 {
		/*// World drawing is collected before the frame renders, so the pink grade (run after it) tints ESP too
		LevelRenderEvents.COLLECT_SUBMITS.register(context -> {
			WorldBuffers buffers = new WorldBuffers(context.submitNodeCollector());
			modules.onRender3D(new Render3DEvent(context.poseStack(), buffers, context.levelState().cameraRenderState));
			buffers.endBatch();
		});
		LevelRenderEvents.END_MAIN.register(context -> {
			modules.get(dev.femboyware.module.render.StormSkyModule.class).apply();
			modules.get(dev.femboyware.module.render.GlassPlayersModule.class).apply(false);
			modules.get(PinkSkyModule.class).gradeWorld();
			modules.get(dev.femboyware.module.render.MotionBlurModule.class).apply();
		});
		*///?} else {
		WorldRenderEvents.END_MAIN.register(context -> {
			// Grade the world pink first, so ESP and labels drawn after keep their own colours
			WorldBuffers buffers = new WorldBuffers(context.consumers());
			buffers.endBatch();
			modules.get(dev.femboyware.module.render.StormSkyModule.class).apply();
			modules.get(dev.femboyware.module.render.GlassPlayersModule.class).apply(false);
			modules.get(PinkSkyModule.class).gradeWorld();
			modules.get(dev.femboyware.module.render.MotionBlurModule.class).apply();
			modules.onRender3D(new Render3DEvent(context.matrices(), buffers, context.worldState().cameraRenderState));
			buffers.endBatch();
		});
		//?}
		ClientLifecycleEvents.CLIENT_STOPPING.register(client -> config.save());

		LOGGER.info("{} {} loaded", NAME, VERSION);
	}

	/** Null-safe check for mixins, which can run before the client finished initialising. */
	public static boolean isEnabled(Class<? extends Module> type) {
		return modules != null && modules.get(type).isEnabled();
	}

	public static ModuleManager getModules() {
		return modules;
	}

	public static FriendManager getFriends() {
		return friends;
	}

	public static WaypointManager getWaypoints() {
		return waypoints;
	}

	public static CommandManager getCommands() {
		return commands;
	}

	public static RotationManager getRotations() {
		return rotations;
	}

	public static ConfigManager getConfig() {
		return config;
	}
}
