package dev.femboyware.test;

import dev.femboyware.FemboyWare;
import dev.femboyware.gui.StarGuiScreen;
import dev.femboyware.module.Category;
import dev.femboyware.module.client.ClickGuiModule;
import dev.femboyware.module.render.GlassItemsModule;
import dev.femboyware.module.render.GlassPlayersModule;
import dev.femboyware.module.theme.BrandingModule;
import dev.femboyware.module.theme.ColorsModule;
import dev.femboyware.setting.Setting;
import dev.femboyware.util.Mc;
import dev.femboyware.visor.VisorController;
import dev.femboyware.visor.browser.BrowserSession;
import dev.femboyware.visor.ui.TextField;
import java.lang.reflect.Field;
import java.util.concurrent.TimeUnit;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.client.CameraType;
import org.lwjgl.glfw.GLFW;

/** Screenshots of the menus, glass and HUD, and the VR headset's typing, to check by eye. */
public class GuiTest implements FabricClientGameTest {
	private static Object field(Object o, String name) throws Exception {
		Class<?> c = o.getClass();
		while (c != null) {
			try {
				Field f = c.getDeclaredField(name);
				f.setAccessible(true);
				return f.get(o);
			} catch (NoSuchFieldException e) {
				c = c.getSuperclass();
			}
		}
		throw new NoSuchFieldException(name);
	}

	private static void setField(Object o, String name, Object value) throws Exception {
		Class<?> c = o.getClass();
		while (c != null) {
			try {
				Field f = c.getDeclaredField(name);
				f.setAccessible(true);
				f.set(o, value);
				return;
			} catch (NoSuchFieldException e) {
				c = c.getSuperclass();
			}
		}
		throw new NoSuchFieldException(name);
	}

	@SuppressWarnings("unchecked")
	private static void theme(String name) throws Exception {
		ColorsModule colors = FemboyWare.getModules().get(ColorsModule.class);
		((Setting<String>) field(colors, "theme")).set(name);
	}

	private static void starlight(ClientGameTestContext context, Category.Group group, String shot) throws Exception {
		context.runOnClient(mc -> {
			StarGuiScreen screen = new StarGuiScreen(FemboyWare.getModules().get(ClickGuiModule.class));
			setField(screen, "group", group);
			Mc.setScreen(screen);
		});
		context.waitTicks(40);
		context.takeScreenshot(shot);
	}

	private static boolean textInputOn(net.minecraft.client.Minecraft mc) throws Exception {
		return (boolean) field(mc.textInputManager(), "textInputEnabled");
	}

	private static void log(String s) {
		System.out.println("GUITEST " + s);
	}

	@Override
	public void runTest(ClientGameTestContext context) {
		try {
			run(context);
		} catch (Exception e) {
			throw new RuntimeException(e);
		}
	}

	private void run(ClientGameTestContext context) throws Exception {
		// ---------------------------------------------------------------- menus, default look
		context.waitTicks(60);
		context.takeScreenshot("gui_01_title");
		starlight(context, Category.Group.PVP, "gui_02_star_combat");
		starlight(context, Category.Group.VISUAL, "gui_03_star_visual");
		context.runOnClient(mc -> Mc.setScreen(null));

		// ---------------------------------------------------------------- White Storm
		context.runOnClient(mc -> theme("White Storm"));
		context.waitTicks(5);
		starlight(context, Category.Group.PVP, "gui_04_storm_combat");
		starlight(context, Category.Group.VISUAL, "gui_05_storm_visual");
		context.runOnClient(mc -> theme("Midnight"));
		starlight(context, Category.Group.VISUAL, "gui_05b_midnight_visual");
		context.runOnClient(mc -> theme("Sakura"));
		starlight(context, Category.Group.VISUAL, "gui_05c_sakura_visual");
		context.runOnClient(mc -> theme("White Storm"));
		context.runOnClient(mc -> {
			FemboyWare.getModules().get(GlassPlayersModule.class).setEnabled(true);
			Mc.setScreen(null);
		});
		context.waitTicks(40);
		context.takeScreenshot("gui_06_storm_title_glass");
		context.runOnClient(mc -> {
			@SuppressWarnings("unchecked")
			Setting<String> tagline = (Setting<String>) field(FemboyWare.getModules().get(BrandingModule.class), "tagline");
			tagline.set("");
		});
		context.waitTicks(10);
		context.takeScreenshot("gui_07_storm_title_no_tagline");

		// ---------------------------------------------------------------- in a world
		try (TestSingleplayerContext world = context.worldBuilder().create()) {
			world.getServer().runCommand("gamemode creative @a");
			world.getServer().runCommand("time set 6000");
			world.getServer().runCommand("gamerule doDaylightCycle false");
			world.getServer().runCommand("item replace entity @a weapon.mainhand with diamond_sword");
			context.waitTicks(100);

			// Notifications: a couple of toggles and an alert
			context.runOnClient(mc -> {
				FemboyWare.getModules().get(GlassItemsModule.class).setEnabled(true);
				dev.femboyware.util.ChatUtil.info("Auto Tunnel: found a stash of 42 storage blocks at 120 -30 400");
			});
			context.waitTicks(12);
			context.takeScreenshot("gui_08_toasts_glass_hand");
			// With a screen effect on (like a server resource pack's), the hand draws into its own depth: only the hand should be glass
			context.runOnClient(mc -> {
				try {
					setField(mc.gameRenderer, "spectatedEntityPostEffect", net.minecraft.resources.Identifier.withDefaultNamespace("spider"));
					setField(mc.gameRenderer, "spectatedEntityEffectActive", true);
				} catch (Exception e) {
					throw new RuntimeException(e);
				}
			});
			context.waitTicks(10);
			context.takeScreenshot("gui_08b_glass_hand_with_effect");
			context.runOnClient(mc -> mc.gameRenderer.clearSpectatedEntityPostEffect());

			// Glass on yourself, third person
			context.runOnClient(mc -> {
				@SuppressWarnings("unchecked")
				Setting<Boolean> yourself = (Setting<Boolean>) field(FemboyWare.getModules().get(GlassPlayersModule.class), "yourself");
				yourself.set(true);
				mc.options.setCameraType(CameraType.THIRD_PERSON_FRONT);
			});
			context.waitTicks(20);
			context.takeScreenshot("gui_09_glass_self");
			// Up close, filling most of the screen: no skin colours should show through the middle
			context.runOnClient(mc -> mc.options.fov().set(30));
			context.waitTicks(10);
			context.takeScreenshot("gui_09b_glass_close");
			context.runOnClient(mc -> {
				mc.options.fov().set(70);
				mc.options.setCameraType(CameraType.FIRST_PERSON);
			});
			context.waitTicks(10);

			// Fog from up high, looking down: the ground should fade by distance, not under a flat sheet
			world.getServer().runCommand("fill -6 -60 -6 6 -50 6 stone");
			world.getServer().runCommand("fill 20 -60 20 26 -40 26 oak_log");
			world.getServer().runCommand("effect give @a slow_falling 60 0 true");
			world.getServer().runCommand("tp @a 0.5 -25 0.5 0 70");
			context.runOnClient(mc -> {
				FemboyWare.getModules().get(GlassItemsModule.class).setEnabled(false);
				FemboyWare.getModules().get(dev.femboyware.module.effects.FogModule.class).setEnabled(true);
				mc.player.getAbilities().flying = true;
			});
			context.waitTicks(30);
			context.takeScreenshot("gui_10_fog_looking_down");
			world.getServer().runCommand("tp @a 0.5 -25 0.5 0 10");
			context.waitTicks(10);
			context.takeScreenshot("gui_11_fog_ahead");
			context.runOnClient(mc -> FemboyWare.getModules().get(dev.femboyware.module.effects.FogModule.class).setEnabled(false));
			world.getServer().runCommand("tp @a -20.5 -60 -20.5 0 0");
			context.waitTicks(10);

			// ---------------------------------------------------------------- the VR headset
			context.runOnClient(mc -> FemboyWare.getModules().get(dev.femboyware.visor.VrHeadsetModule.class).setEnabled(true));
			for (int i = 0; i < 200; i++) {
				String[] st = new String[1];
				context.runOnClient(mc -> st[0] = VisorController.get().state().name());
				if (st[0].equals("ON")) break;
				context.waitTicks(5);
			}
			context.waitTicks(20);
			context.takeScreenshot("vr_01_home");

			// Search bar: focus it and type
			context.runOnClient(mc -> VisorController.get().focusText((TextField) field(VisorController.get().mainPanel, "search")));
			context.waitTicks(2);
			context.runOnClient(mc -> log("text input on while typing in the search bar: " + textInputOn(mc)));
			context.getInput().typeChars("aura");
			context.waitTicks(10);
			context.runOnClient(mc -> log("search bar text: '" + ((TextField) field(VisorController.get().mainPanel, "search")).text() + "'"));
			context.takeScreenshot("vr_02_search_typed");
			context.getInput().pressKey(GLFW.GLFW_KEY_ESCAPE);
			context.waitTicks(5);
			context.runOnClient(mc -> log("after Escape in the search bar, state " + VisorController.get().state() + ", captures " + VisorController.get().capturesKeyboard()));

			// Browser: a page with a text box, typed into without clicking it
			context.runOnClient(mc -> VisorController.get().showBrowser("data:text/html,<body style='background:%23fff;font:40px sans-serif'><input id=q autofocus style='font:40px sans-serif'></body>"));
			boolean ready = false;
			for (int i = 0; i < 120; i++) {
				boolean[] r = new boolean[1];
				context.runOnClient(mc -> r[0] = BrowserSession.get().running() && "READY".equals(String.valueOf(field(BrowserSession.get(), "status"))));
				if (r[0]) {
					ready = true;
					break;
				}
				context.waitTicks(10);
			}
			log("browser ready: " + ready);
			context.waitTicks(60);
			context.runOnClient(mc -> log("text input on in the browser: " + textInputOn(mc) + ", captures " + VisorController.get().capturesKeyboard()));
			context.getInput().typeChars("hello vr");
			context.waitTicks(30);
			String[] value = {"?"};
			context.runOnClient(mc -> {
				try {
					value[0] = BrowserSession.get().evaluate("document.getElementById('q').value").get(5, TimeUnit.SECONDS);
				} catch (Exception e) {
					value[0] = "error " + e;
				}
			});
			log("browser text box: '" + value[0] + "'");
			context.takeScreenshot("vr_03_browser_typed");

			// Escape takes the headset off
			context.getInput().pressKey(GLFW.GLFW_KEY_ESCAPE);
			context.waitTicks(10);
			context.runOnClient(mc -> log("after Escape in the browser, state " + VisorController.get().state() + ", screen " + Mc.screen()));
			context.waitTicks(80);
			context.takeScreenshot("vr_04_after_escape");
			context.runOnClient(mc -> log("text input after the headset is off: " + textInputOn(mc)));
		} catch (Exception e) {
			log("world part failed early: " + e);
		}
	}
}
