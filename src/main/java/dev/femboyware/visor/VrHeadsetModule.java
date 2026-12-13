package dev.femboyware.visor;

import dev.femboyware.FemboyWare;
import dev.femboyware.module.Category;
import dev.femboyware.module.Module;

/**
 * Puts the Visor headset on while enabled and takes it off when disabled. Taking it off from the
 * headset itself turns the module off too, so the two always agree.
 */
public class VrHeadsetModule extends Module {
	/** Whether the headset has started going on since the module was enabled. */
	private boolean wentOn;

	public VrHeadsetModule() {
		super("VR Headset", "Puts on the Visor VR headset: browser, modules and VR video", Category.COSMETIC);
	}

	/** The headset is put on by hand each time, not when the game starts. */
	@Override
	public boolean persistsEnabled() {
		return false;
	}

	@Override
	protected void onEnable() {
		this.wentOn = false;
	}

	/**
	 * Every client tick, enabled or not (called by Visor). The headset only goes on once no screen is
	 * open, so turning the module on from the ClickGUI puts it on as soon as the menu closes.
	 */
	static void sync() {
		if (FemboyWare.getModules() == null) {
			return;
		}
		VrHeadsetModule module = FemboyWare.getModules().get(VrHeadsetModule.class);
		if (module == null) {
			return;
		}
		VisorController controller = VisorController.get();
		dev.femboyware.util.VrLock.set(() -> controller.state() != VisorController.State.OFF);
		VisorController.State state = controller.state();
		if (module.isEnabled()) {
			if (mc.player == null) {
				module.setEnabled(false);
			} else if (!module.wentOn) {
				if (state == VisorController.State.OFF) {
					controller.equip();
				} else {
					module.wentOn = true;
				}
			} else if (state == VisorController.State.OFF) {
				module.setEnabled(false);
			}
		} else if (state == VisorController.State.ON) {
			controller.remove();
		}
	}
}
