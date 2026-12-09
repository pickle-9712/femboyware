package dev.femboyware.module.themes;

import dev.femboyware.FemboyWare;
import dev.femboyware.module.Category;
import dev.femboyware.module.Module;
import dev.femboyware.setting.BoolSetting;
import dev.femboyware.setting.EnumSetting;
import dev.femboyware.setting.NumberSetting;
import dev.femboyware.util.ChatUtil;
import dev.femboyware.util.Mc;

import java.time.LocalDate;

/**
 * Seasons: the themes taking turns by themselves. Spring is Sakura, summer plain (or Synthwave),
 * autumn Autumn and winter Winter, going by in-game days or by the real date. It only switches
 * theme when the season changes, so you can still pick another theme in between.
 */
public class SeasonsModule extends Module {
	public enum Clock { GAME_DAYS, REAL_DATE }

	public enum Summer { NONE, SYNTHWAVE }

	private enum Season {
		SPRING(SakuraThemeModule.class), SUMMER(null), AUTUMN(AutumnThemeModule.class), WINTER(WinterThemeModule.class);

		final Class<? extends ThemeModule> theme;

		Season(Class<? extends ThemeModule> theme) {
			this.theme = theme;
		}
	}

	private final EnumSetting<Clock> clock = add(new EnumSetting<>("Clock", "Go by days in the world, or by today's real date", Clock.GAME_DAYS));
	private final NumberSetting daysPerSeason = add(new NumberSetting("Days Per Season", "How many in-game days each season lasts", 7, 1, 30, 1)).visibleWhen(() -> clock.is(Clock.GAME_DAYS));
	private final EnumSetting<Summer> summer = add(new EnumSetting<>("Summer", "What summer looks like: no theme, or Synthwave", Summer.NONE));
	private final BoolSetting announce = add(new BoolSetting("Announce", "Say in chat when the season changes", true));

	private Season current;
	private Class<? extends ThemeModule> turnedOn;

	public SeasonsModule() {
		super("Seasons", "The themes change with the seasons: Sakura in spring, Autumn, then Winter, by game days or the real date", Category.THEMES);
	}

	@Override
	public String getInfo() {
		return current == null ? null : EnumSetting.prettify(current.name());
	}

	@Override
	protected void onEnable() {
		current = null;
	}

	@Override
	protected void onDisable() {
		// Takes away the theme it put on, if it's still on
		ThemeModule theme = turnedOn == null ? null : FemboyWare.getModules().get(turnedOn);
		if (theme != null && theme.isEnabled()) theme.setEnabled(false);
		turnedOn = null;
		current = null;
	}

	@Override
	public void onTick() {
		if (mc.level == null) return;
		Season season = season();
		if (season == current) return;
		boolean first = current == null;
		current = season;
		Class<? extends ThemeModule> wanted = season == Season.SUMMER && summer.is(Summer.SYNTHWAVE) ? SynthwaveThemeModule.class : season.theme;
		if (wanted == null) {
			for (Module module : FemboyWare.getModules().getModules()) {
				if (module instanceof ThemeModule theme && theme.isEnabled()) theme.setEnabled(false);
			}
		} else {
			ThemeModule theme = FemboyWare.getModules().get(wanted);
			if (theme != null && !theme.isEnabled()) theme.setEnabled(true);
		}
		turnedOn = wanted;
		if (announce.get() && !first) ChatUtil.info("It's " + EnumSetting.prettify(season.name()).toLowerCase() + " now");
	}

	private Season season() {
		if (clock.is(Clock.REAL_DATE)) {
			return switch (LocalDate.now().getMonthValue()) {
				case 3, 4, 5 -> Season.SPRING;
				case 6, 7, 8 -> Season.SUMMER;
				case 9, 10, 11 -> Season.AUTUMN;
				default -> Season.WINTER;
			};
		}
		long day = Math.max(0, Mc.dayTime()) / 24000;
		return Season.values()[(int) ((day / daysPerSeason.getInt()) % 4)];
	}
}
