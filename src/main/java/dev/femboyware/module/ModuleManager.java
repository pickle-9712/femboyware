package dev.femboyware.module;

import dev.femboyware.FemboyWare;
import dev.femboyware.event.PacketEvent;
import dev.femboyware.event.Render3DEvent;
import dev.femboyware.gui.UiScale;
import dev.femboyware.module.client.ClickGuiModule;
import dev.femboyware.module.client.FakePlayerModule;
import dev.femboyware.module.client.MoveFixModule;
import dev.femboyware.module.combat.AuraModule;
import dev.femboyware.module.combat.TpAuraModule;
import dev.femboyware.module.combat.AutoAnchorModule;
import dev.femboyware.module.combat.GrimAnchorModule;
import dev.femboyware.module.combat.GrimCrystalModule;
import dev.femboyware.module.combat.AutoCrystalModule;
import dev.femboyware.module.combat.AutoDripstoneModule;
import dev.femboyware.module.combat.AutoGappleModule;
import dev.femboyware.module.combat.AutoMineModule;
import dev.femboyware.module.combat.AutoNetheriteScrapModule;
import dev.femboyware.module.combat.AutoSweetBerriesModule;
import dev.femboyware.module.combat.AutoTotemModule;
import dev.femboyware.module.combat.AutoWebModule;
import dev.femboyware.module.combat.CreeperAuraModule;
import dev.femboyware.module.combat.BlockerModule;
import dev.femboyware.module.combat.BreachSwapModule;
import dev.femboyware.module.combat.BurrowModule;
import dev.femboyware.module.combat.CriticalsModule;
import dev.femboyware.module.combat.HoleFillerModule;
import dev.femboyware.module.combat.LegitAnchorModule;
import dev.femboyware.module.combat.BodyguardModule;
import dev.femboyware.module.combat.LegitAuraModule;
import dev.femboyware.module.combat.LegitCrystalModule;
import dev.femboyware.module.combat.LegitPotModule;
import dev.femboyware.module.combat.LegitTotemModule;
import dev.femboyware.module.combat.MaceKillerModule;
import dev.femboyware.module.combat.MainhandTotemModule;
import dev.femboyware.module.combat.MoreKnockbackModule;
import dev.femboyware.module.combat.OffhandModule;
import dev.femboyware.module.combat.QuiverModule;
import dev.femboyware.module.combat.SelfTrapModule;
import dev.femboyware.module.combat.SurroundModule;
import dev.femboyware.module.combat.TrapModule;
import dev.femboyware.module.effects.AuraParticlesModule;
import dev.femboyware.module.effects.AuroraModule;
import dev.femboyware.module.effects.ComboCounterModule;
import dev.femboyware.module.effects.ConeHatModule;
import dev.femboyware.module.effects.CryptoOrbitModule;
import dev.femboyware.module.effects.FairyCompanionModule;
import dev.femboyware.module.effects.FirefliesModule;
import dev.femboyware.module.effects.HaloModule;
import dev.femboyware.module.effects.JumpCirclesModule;
import dev.femboyware.module.effects.KillEffectsModule;
import dev.femboyware.module.effects.LightningLinkModule;
import dev.femboyware.module.effects.MagicCircleModule;
import dev.femboyware.module.effects.NekoModule;
import dev.femboyware.module.effects.PetalRainModule;
import dev.femboyware.module.effects.PlanetModule;
import dev.femboyware.module.effects.RainbowModule;
import dev.femboyware.module.effects.RibbonTrailModule;
import dev.femboyware.module.effects.SkyLanternsModule;
import dev.femboyware.module.effects.SkySwirlsModule;
import dev.femboyware.module.effects.StarfieldModule;
import dev.femboyware.module.effects.SwingTrailModule;
import dev.femboyware.module.effects.TotemPopsModule;
import dev.femboyware.module.effects.WingsModule;
import dev.femboyware.module.hud.ArmorModule;
import dev.femboyware.module.hud.CoordinatesModule;
import dev.femboyware.module.hud.InfoModule;
import dev.femboyware.module.hud.ImageModule;
import dev.femboyware.module.hud.KeystrokesModule;
import dev.femboyware.module.hud.IslandModule;
import dev.femboyware.module.hud.LyricsModule;
import dev.femboyware.module.hud.MediaPlayerModule;
import dev.femboyware.module.hud.ModuleListModule;
import dev.femboyware.module.hud.PotionEffectsModule;
import dev.femboyware.module.hud.TargetHudModule;
import dev.femboyware.module.hud.WatermarkModule;
import dev.femboyware.module.movement.AirJumpModule;
import dev.femboyware.module.movement.WindBurstModule;
import dev.femboyware.module.movement.NoClipModule;
import dev.femboyware.module.combat.NoClipAuraModule;
import dev.femboyware.module.movement.AntiKnockBackModule;
import dev.femboyware.module.movement.AntiVoidModule;
import dev.femboyware.module.movement.AntiWebModule;
import dev.femboyware.module.movement.AutoWalkModule;
import dev.femboyware.module.movement.AvoidModule;
import dev.femboyware.module.movement.BlinkModule;
import dev.femboyware.module.movement.BoatFlyModule;
import dev.femboyware.module.movement.ElytraBoostModule;
import dev.femboyware.module.movement.ElytraFreezeModule;
import dev.femboyware.module.movement.ElytraPlusModule;
import dev.femboyware.module.movement.ElytraRecastModule;
import dev.femboyware.module.movement.ElytraTargetModule;
import dev.femboyware.module.movement.EntitySpeedModule;
import dev.femboyware.module.movement.FastClimbModule;
import dev.femboyware.module.movement.FlightModule;
import dev.femboyware.module.movement.GuiMoveModule;
import dev.femboyware.module.movement.HighJumpModule;
import dev.femboyware.module.movement.HoleAnchorModule;
import dev.femboyware.module.movement.InfiniteElytraModule;
import dev.femboyware.module.movement.JesusModule;
import dev.femboyware.module.movement.LegitStrafeModule;
import dev.femboyware.module.movement.LevitationControlModule;
import dev.femboyware.module.movement.LongJumpModule;
import dev.femboyware.module.movement.MaceElytraTargetModule;
import dev.femboyware.module.movement.NoFallModule;
import dev.femboyware.module.movement.NoPushModule;
import dev.femboyware.module.movement.NoSlowModule;
import dev.femboyware.module.movement.ParkourModule;
import dev.femboyware.module.movement.PhaseModule;
import dev.femboyware.module.movement.ReverseStepModule;
import dev.femboyware.module.movement.SafeWalkModule;
import dev.femboyware.module.movement.ScaffoldModule;
import dev.femboyware.module.movement.ClutchModule;
import dev.femboyware.module.movement.SneakModule;
import dev.femboyware.module.movement.SpeedModule;
import dev.femboyware.module.movement.SpiderModule;
import dev.femboyware.module.movement.SprintModule;
import dev.femboyware.module.movement.StepModule;
import dev.femboyware.module.movement.TimerModule;
import dev.femboyware.module.movement.TridentBoostModule;
import dev.femboyware.module.movement.WaterSpeedModule;
import dev.femboyware.module.movement.WindHopModule;
import dev.femboyware.module.render.AspectModule;
import dev.femboyware.module.render.BaseEspModule;
import dev.femboyware.module.render.BetterTabModule;
import dev.femboyware.module.render.BlockEspModule;
import dev.femboyware.module.render.BlockOutlineModule;
import dev.femboyware.module.render.BreakIndicatorsModule;
import dev.femboyware.module.render.BreadcrumbsModule;
import dev.femboyware.module.render.CapeModule;
import dev.femboyware.module.render.CleanFontModule;
import dev.femboyware.module.render.CosmeticsModule;
import dev.femboyware.module.render.EmotesModule;
import dev.femboyware.module.render.CrosshairModule;
import dev.femboyware.module.render.CrystalChamsModule;
import dev.femboyware.module.render.DamageParticlesModule;
import dev.femboyware.module.render.DamageTintModule;
import dev.femboyware.module.render.DismembermentModule;
import dev.femboyware.module.render.EspModule;
import dev.femboyware.module.render.FarmEspModule;
import dev.femboyware.module.render.FreeLookModule;
import dev.femboyware.module.render.FullBrightModule;
import dev.femboyware.module.render.FurryModule;
import dev.femboyware.module.render.GeodeEspModule;
import dev.femboyware.module.render.HandChamsModule;
import dev.femboyware.module.render.HitFxModule;
import dev.femboyware.module.render.HoleEspModule;
import dev.femboyware.module.render.ItemPhysicsModule;
import dev.femboyware.module.render.KelpEspModule;
import dev.femboyware.module.render.LogoutSpotsModule;
import dev.femboyware.module.render.MainMenuModule;
import dev.femboyware.module.render.NametagsModule;
import dev.femboyware.module.render.NewChunksModule;
import dev.femboyware.module.render.NoCameraClipModule;
import dev.femboyware.module.render.ParticlesModule;
import dev.femboyware.module.render.PinkSkyModule;
import dev.femboyware.module.render.PopChamsModule;
import dev.femboyware.module.render.PortalEspModule;
import dev.femboyware.module.render.RainbowArmorModule;
import dev.femboyware.module.render.SpawnerEspModule;
import dev.femboyware.module.render.SpinbotModule;
import dev.femboyware.module.render.StashEspModule;
import dev.femboyware.module.render.StorageEspModule;
import dev.femboyware.module.render.SwingAnimationsModule;
import dev.femboyware.module.render.ThrowPetardModule;
import dev.femboyware.module.render.TimeChangerModule;
import dev.femboyware.module.render.TotemAnimationModule;
import dev.femboyware.module.render.TracersModule;
import dev.femboyware.module.render.TrajectoriesModule;
import dev.femboyware.module.render.TungSahurModule;
import dev.femboyware.module.render.ViewModelModule;
import dev.femboyware.module.render.WorldRendererModule;
import dev.femboyware.module.theme.BackgroundModule;
import dev.femboyware.module.theme.ColorsModule;
import dev.femboyware.module.theme.GlassModule;
import dev.femboyware.module.theme.ShineModule;
import dev.femboyware.module.utility.AirPlaceModule;
import dev.femboyware.module.utility.AntiAfkModule;
import dev.femboyware.module.utility.AutoArmorModule;
import dev.femboyware.module.utility.AutoBoneMealModule;
import dev.femboyware.module.utility.AutoClickerModule;
import dev.femboyware.module.utility.AutoEatModule;
import dev.femboyware.module.utility.AutoFishModule;
import dev.femboyware.module.utility.AutoFlirtModule;
import dev.femboyware.module.utility.HeadpatModule;
import dev.femboyware.module.utility.AutoHugModule;
import dev.femboyware.module.utility.AutoLandModule;
import dev.femboyware.module.utility.AutoMendModule;
import dev.femboyware.module.utility.AutoMeowModule;
import dev.femboyware.module.utility.AutoMoanModule;
import dev.femboyware.module.utility.AutoReconnectModule;
import dev.femboyware.module.utility.AutoReplenishModule;
import dev.femboyware.module.utility.AutoRespawnModule;
import dev.femboyware.module.utility.AutoShearModule;
import dev.femboyware.module.utility.AutoSignModule;
import dev.femboyware.module.utility.AutoToolModule;
import dev.femboyware.module.utility.ChatPlusModule;
import dev.femboyware.module.utility.FastUseModule;
import dev.femboyware.module.utility.FreeCamModule;
import dev.femboyware.module.utility.FriendsModule;
import dev.femboyware.module.utility.FtHelperModule;
import dev.femboyware.module.utility.LiquidInteractModule;
import dev.femboyware.module.utility.MiddleClickExtraModule;
import dev.femboyware.module.utility.NameProtectModule;
import dev.femboyware.module.utility.NoMiningTraceModule;
import dev.femboyware.module.utility.NoRenderModule;
import dev.femboyware.module.utility.NoRotateModule;
import dev.femboyware.module.utility.NukerModule;
import dev.femboyware.module.utility.PacketMineModule;
import dev.femboyware.module.utility.PearlChaserModule;
import dev.femboyware.module.utility.PotionSaverModule;
import dev.femboyware.module.utility.ReachModule;
import dev.femboyware.module.utility.SoilRipperModule;
import dev.femboyware.module.utility.SoundBlockerModule;
import dev.femboyware.module.utility.SpeedMineModule;
import dev.femboyware.module.utility.TpsSyncModule;
import dev.femboyware.module.utility.WaypointsModule;
import dev.femboyware.module.utility.ZoomModule;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.block.state.BlockState;

public class ModuleManager {
	private final List<Module> modules = new ArrayList<>();
	private final Map<Class<? extends Module>, Module> byType = new HashMap<>();

	public ModuleManager() {
		// Pvp: Attack
		register(new AutoAnchorModule());
		register(new AuraModule());
		register(new TpAuraModule());
		register(new LegitAuraModule());
		register(new dev.femboyware.module.combat.ElytraMaceAuraModule());
		register(new dev.femboyware.module.combat.BacktrackModule());
		register(new LegitCrystalModule());
		register(new dev.femboyware.module.combat.HitCrystalModule());
		register(new dev.femboyware.module.combat.CrystalBotModule());
		register(new dev.femboyware.module.combat.AutoWebEscapeModule());
		register(new dev.femboyware.module.combat.AutoFireStopModule());
		register(new dev.femboyware.module.combat.LegitSurroundModule());
		register(new dev.femboyware.module.combat.LegitSelfTrapModule());
		register(new LegitAnchorModule());
		register(new LegitTotemModule());
		register(new LegitPotModule());
		register(new BodyguardModule());
		register(new AutoCrystalModule());
		register(new GrimCrystalModule());
		register(new GrimAnchorModule());
		register(new AutoDripstoneModule());
		register(new AutoMineModule());
		register(new AutoNetheriteScrapModule());
		register(new AutoSweetBerriesModule());
		register(new AutoWebModule());
		register(new CreeperAuraModule());
		register(new BreachSwapModule());
		register(new CriticalsModule());
		register(new dev.femboyware.module.combat.FakeFallMaceModule());
		register(new HoleFillerModule());
		register(new MaceKillerModule());
		register(new MoreKnockbackModule());
		register(new dev.femboyware.module.combat.ReverseKbDisplaceModule());
		register(new dev.femboyware.module.combat.KbSteerModule());
		register(new TrapModule());
		register(new dev.femboyware.module.combat.TriggerBotModule());
		register(new dev.femboyware.module.combat.AimAssistModule());
		register(new dev.femboyware.module.combat.HitBoxesModule());
		register(new dev.femboyware.module.combat.CrystalOptimizerModule());
		register(new dev.femboyware.module.combat.CrystalTapModule());
		register(new dev.femboyware.module.combat.RodSwapModule());
		register(new dev.femboyware.module.combat.ShieldBreakerModule());
		register(new dev.femboyware.module.combat.TotemHitModule());
		register(new dev.femboyware.module.combat.LungeSwapModule());
		register(new dev.femboyware.module.combat.SpearMaceBotModule());
		register(new dev.femboyware.module.combat.SpearFlyerModule());
		register(new dev.femboyware.module.combat.AutoCartModule());
		register(new dev.femboyware.module.combat.WTapModule());
		register(new dev.femboyware.module.combat.AntiTrapModule());
		register(new dev.femboyware.module.combat.HoverTotemModule());
		register(new dev.femboyware.module.combat.PvpInventoryModule());
		register(new dev.femboyware.module.combat.EscapeModule());
		// Pvp: Protect
		register(new AutoGappleModule());
		register(new AutoTotemModule());
		register(new BlockerModule());
		register(new BurrowModule());
		register(new MainhandTotemModule());
		register(new OffhandModule());
		register(new QuiverModule());
		register(new SelfTrapModule());
		register(new SurroundModule());
		// Movement: Basic
		register(new FastClimbModule());
		register(new ParkourModule());
		register(new SneakModule());
		register(new AutoWalkModule());
		register(new SafeWalkModule());
		register(new AntiKnockBackModule());
		register(new AvoidModule());
		register(new ElytraRecastModule());
		register(new GuiMoveModule());
		register(new HoleAnchorModule());
		register(new InfiniteElytraModule());
		register(new LegitStrafeModule());
		register(new MoveFixModule());
		register(new NoPushModule());
		register(new SprintModule());
		register(new WindHopModule());
		// Movement: Rage
		register(new LongJumpModule());
		register(new ElytraBoostModule());
		register(new HighJumpModule());
		register(new AirJumpModule());
		register(new JesusModule());
		register(new AntiVoidModule());
		register(new AntiWebModule());
		register(new BlinkModule());
		register(new dev.femboyware.module.movement.FakeLagModule());
		register(new dev.femboyware.module.utility.ServerLarpModule());
		register(new dev.femboyware.module.larp.ForceDispenserModule());
		register(new dev.femboyware.module.render.ScoreboardEditModule());
		register(new BoatFlyModule());
		register(new ElytraFreezeModule());
		register(new ElytraPlusModule());
		register(new ElytraTargetModule());
		register(new EntitySpeedModule());
		register(new FlightModule());
		register(new LevitationControlModule());
		register(new MaceElytraTargetModule());
		register(new NoFallModule());
		register(new WindBurstModule());
		register(new NoClipModule());
		register(new NoClipAuraModule());
		register(new dev.femboyware.module.combat.NoClipMaceModule());
		register(new NoSlowModule());
		register(new PhaseModule());
		register(new ReverseStepModule());
		register(new ScaffoldModule());
		register(new ClutchModule());
		register(new SpeedModule());
		register(new SpiderModule());
		register(new StepModule());
		register(new TimerModule());
		register(new TridentBoostModule());
		register(new WaterSpeedModule());
		register(new dev.femboyware.module.movement.WaspModule());
		// Visual: Cosmetic
		register(new ItemPhysicsModule());
		register(new MainMenuModule());
		register(new TimeChangerModule());
		register(new BetterTabModule());
		register(new BreadcrumbsModule());
		register(new CleanFontModule());
		register(new CapeModule());
		register(new FurryModule());
		register(new CosmeticsModule());
		register(new EmotesModule());
		register(new dev.femboyware.module.larp.LedgerModule());
		register(new dev.femboyware.module.larp.CinematicCameraModule());
		register(new dev.femboyware.module.larp.PhoneModule());
		register(new dev.femboyware.module.larp.PaparazziModule());
		register(new dev.femboyware.module.larp.CarsModule());
		register(new dev.femboyware.module.larp.JetModule());
		register(new dev.femboyware.module.larp.HelicopterModule());
		register(new dev.femboyware.module.larp.HangarModule());
		register(new dev.femboyware.module.larp.YachtModule());
		register(new dev.femboyware.module.larp.TvModule());
		register(new dev.femboyware.module.larp.FbiRaidModule());
		register(new dev.femboyware.module.larp.MansionModule());
		register(new dev.femboyware.module.larp.CoinbaseAgentModule());
		register(new CrosshairModule());
		register(new BlockOutlineModule());
		register(new BreakIndicatorsModule());
		register(new NewChunksModule());
		register(new ColorsModule());
		register(new GlassModule());
		register(new ShineModule());
		register(new BackgroundModule());
		register(new dev.femboyware.module.theme.MenuBackgroundModule());
		register(new dev.femboyware.module.theme.GuiBackgroundModule());
		register(new dev.femboyware.module.theme.WallpaperModule());
		register(new dev.femboyware.module.theme.BrandingModule());
		register(new AspectModule());
		register(new CrystalChamsModule());
		register(new DamageParticlesModule());
		register(new DamageTintModule());
		register(new DismembermentModule());
		register(new FreeLookModule());
		register(new FullBrightModule());
		// Visor isn't in the 26.2 build
		//? if <26.2 || >=26.3 {
		register(new dev.femboyware.visor.VrHeadsetModule());
		//?}
		register(new HandChamsModule());
		register(new HitFxModule());
		register(new NoCameraClipModule());
		register(new ParticlesModule());
		register(new PopChamsModule());
		register(new RainbowArmorModule());
		register(new dev.femboyware.module.render.SwordModelsModule());
		register(new dev.femboyware.module.render.WalkStyleModule());
		register(new dev.femboyware.module.render.PetsModule());
		register(new dev.femboyware.module.render.GuiAnimationModule());
		register(new dev.femboyware.module.render.SelfVisualsModule());
		register(new dev.femboyware.module.render.SkinChangerModule());
		register(new dev.femboyware.module.render.PlayerModelModule());
		register(new dev.femboyware.module.render.CustomFovModule());
		register(new SpinbotModule());
		register(new SwingAnimationsModule());
		register(new ThrowPetardModule());
		register(new TotemAnimationModule());
		register(new TrajectoriesModule());
		register(new TungSahurModule());
		register(new dev.femboyware.module.tung.SahurPetModule());
		register(new dev.femboyware.module.tung.TungHitsModule());
		register(new dev.femboyware.module.tung.SahurCallModule());
		register(new dev.femboyware.module.tung.SahurJumpscareModule());
		register(new ViewModelModule());
		register(new WorldRendererModule());
		// Visual: Esp
		register(new BaseEspModule());
		register(new GeodeEspModule());
		register(new KelpEspModule());
		register(new PortalEspModule());
		register(new SpawnerEspModule());
		register(new StashEspModule());
		register(new BlockEspModule());
		register(new EspModule());
		register(new FarmEspModule());
		register(new HoleEspModule());
		register(new LogoutSpotsModule());
		register(new NametagsModule());
		register(new dev.femboyware.module.render.MaceDamageModule());
		register(new StorageEspModule());
		register(new TracersModule());
		register(new dev.femboyware.module.render.XRayModule());
		register(new dev.femboyware.module.render.ItemEspModule());
		// Customize: Targets
		register(new dev.femboyware.module.effects.TargetParticlesModule());
		register(new dev.femboyware.module.effects.SpellHitsModule());
		register(new dev.femboyware.module.effects.KillAnimationsModule());
		register(new dev.femboyware.module.effects.SpectralAuraModule());
		register(new dev.femboyware.module.effects.StarHitsModule());
		register(new dev.femboyware.module.effects.IsraelAuraModule());
		register(new dev.femboyware.module.larp.FakeSpawnerModule());
		register(new dev.femboyware.module.larp.FakePayModule());
		register(new dev.femboyware.module.larp.CasinoModule());
		register(new KillEffectsModule());
		register(new LightningLinkModule());
		register(new ComboCounterModule());
		register(new TotemPopsModule());
		register(new dev.femboyware.module.render.TotemTrackerModule());
		register(new dev.femboyware.module.effects.KillCamModule());
		// Customize: Effects
		register(new WingsModule());
		register(new CryptoOrbitModule());
		register(new HaloModule());
		register(new ConeHatModule());
		register(new MagicCircleModule());
		register(new JumpCirclesModule());
		register(new RibbonTrailModule());
		register(new dev.femboyware.module.effects.ClickPulseModule());
		register(new dev.femboyware.module.effects.FlameHandsModule());
		register(new dev.femboyware.module.effects.PearlParticlesModule());
		register(new dev.femboyware.module.effects.SnowGroundModule());
		register(new dev.femboyware.module.effects.WetGroundModule());
		register(new dev.femboyware.module.effects.FogModule());
		register(new dev.femboyware.module.effects.CreamyKeysModule());
		register(new dev.femboyware.module.effects.WorldColorModule());
		register(new dev.femboyware.module.effects.AstralArmorModule());
		register(new dev.femboyware.module.effects.AstralItemsModule());
		register(new dev.femboyware.module.effects.AstralSkyModule());
		register(new dev.femboyware.module.effects.PlayerTrailModule());
		register(new dev.femboyware.module.effects.CelestialWeatherModule());
		register(new dev.femboyware.module.effects.SkyShaderModule());
		register(new dev.femboyware.module.effects.RealisticWaterModule());
		register(new dev.femboyware.module.effects.CustomSkyModule());
		register(new dev.femboyware.module.render.NoBlockRotationModule());
		register(new dev.femboyware.module.render.ThreeDUiModule());
		register(new dev.femboyware.module.render.MotionBlurModule());
		register(new dev.femboyware.module.hud.StaffListModule());
		register(new dev.femboyware.module.larp.LarpAsModule());
		register(new dev.femboyware.module.utility.FakeFpsModule());
		register(new dev.femboyware.module.movement.NoJumpDelayModule());
		register(new dev.femboyware.module.utility.NoBreakDelayModule());
		register(new dev.femboyware.module.movement.AirStuckModule());
		register(new dev.femboyware.module.utility.AutoDisconnectModule());
		register(new dev.femboyware.module.utility.HomeMacroModule());
		register(new dev.femboyware.module.utility.ChestStealerModule());
		register(new dev.femboyware.module.utility.InvCleanerModule());
		register(new dev.femboyware.module.movement.AutoMlgModule());
		register(new dev.femboyware.module.utility.AutoDrainModule());
		register(new dev.femboyware.module.utility.AutoFarmModule());
		register(new dev.femboyware.module.utility.EChestFarmerModule());
		register(new dev.femboyware.module.movement.AutoElytraSwapModule());
		register(new dev.femboyware.module.movement.AutoPearlCatchModule());
		register(new dev.femboyware.module.movement.GrimSpeedModule());
		register(new dev.femboyware.module.utility.AutoTunnelModule());
		register(new dev.femboyware.module.utility.AutoSellModule());
		register(new dev.femboyware.module.utility.IgnoreEntityModule());
		register(new dev.femboyware.module.render.BaseFinderModule());
		register(new dev.femboyware.module.render.LightDebugModule());
		register(new dev.femboyware.module.render.MotionScannerModule());
		register(new dev.femboyware.module.render.ActivityFinderModule());
		register(new dev.femboyware.module.render.ExcludeNaturalStructuresModule());
		register(new dev.femboyware.module.render.SusChunkFinderModule());
		register(new dev.femboyware.module.render.AnchorHunterModule());
		register(new dev.femboyware.module.utility.OrderDropperModule());
		register(new dev.femboyware.module.utility.AutoAreaMinerModule());
		register(new dev.femboyware.module.utility.AutoBuilderModule());
		register(new dev.femboyware.module.utility.DrawingModule());
		register(new dev.femboyware.module.utility.BlockTextModule());
		register(new dev.femboyware.module.movement.AutoElytraPilotModule());
		register(new NekoModule());
		register(new FairyCompanionModule());
		register(new AuraParticlesModule());
		register(new SwingTrailModule());
		register(new dev.femboyware.module.effects.AstralTrailsModule());
		register(new dev.femboyware.module.effects.LineGlyphsModule());
		register(new dev.femboyware.module.effects.EchoHandModule());
		// Customize: Sky
		register(new PinkSkyModule());
		register(new dev.femboyware.module.render.StormSkyModule());
		register(new dev.femboyware.module.render.GlassItemsModule());
		register(new dev.femboyware.module.render.GlassPlayersModule());
		register(new SkySwirlsModule());
		register(new AuroraModule());
		register(new StarfieldModule());
		register(new PlanetModule());
		register(new dev.femboyware.module.effects.AuraSkyModule());
		register(new RainbowModule());
		register(new SkyLanternsModule());
		register(new PetalRainModule());
		register(new FirefliesModule());
		// Utility: World
		register(new AutoBoneMealModule());
		register(new AutoLandModule());
		register(new AutoShearModule());
		register(new AutoSignModule());
		register(new FakePlayerModule());
		register(new dev.femboyware.module.client.ClientSyncModule());
		register(new FreeCamModule());
		register(new FtHelperModule());
		register(new NoRenderModule());
		register(new dev.femboyware.module.utility.ItemDataModule());
		register(new dev.femboyware.module.utility.ModuleReplicatorModule());
		register(new NukerModule());
		register(new PacketMineModule());
		register(new PearlChaserModule());
		register(new dev.femboyware.module.movement.PearlRushModule());
		register(new SoilRipperModule());
		register(new dev.femboyware.module.utility.SeedCrackerModule());
		register(new SpeedMineModule());
		register(new TpsSyncModule());
		register(new ZoomModule());
		// Utility: Auto / Equip
		register(new AutoArmorModule());
		register(new AutoEatModule());
		register(new AutoRespawnModule());
		register(new dev.femboyware.module.utility.DeathRecapModule());
		register(new AutoToolModule());
		register(new AirPlaceModule());
		register(new LiquidInteractModule());
		register(new NoMiningTraceModule());
		register(new PotionSaverModule());
		register(new AutoClickerModule());
		register(new AutoFishModule());
		register(new AutoMendModule());
		register(new AutoReplenishModule());
		register(new MiddleClickExtraModule());
		register(new FriendsModule());
		register(new dev.femboyware.module.utility.AntiBotModule());
		register(new WaypointsModule());
		register(new ChatPlusModule());
		register(new NoRotateModule());
		register(new ReachModule());
		register(new AntiAfkModule());
		register(new FastUseModule());
		// Utility: Misc
		register(new AutoMeowModule());
		register(new AutoFlirtModule());
		register(new HeadpatModule());
		register(new AutoHugModule());
		register(new AutoMoanModule());
		// Hit Sounds is hidden for now; register it again to bring it back
		// register(new HitSoundsModule());
		register(new AutoReconnectModule());
		register(new NameProtectModule());
		register(new SoundBlockerModule());
		register(new dev.femboyware.module.utility.StreamProofModule());
		register(new dev.femboyware.module.utility.PerformanceModule());
		register(new ClickGuiModule());
		register(new dev.femboyware.module.client.ConfigsModule());
		register(new dev.femboyware.module.client.MarketplaceModule());
		register(new dev.femboyware.module.client.AntiVanishModule());
		register(new dev.femboyware.module.utility.SpawnerProtectModule());
		register(new dev.femboyware.module.utility.PlayerDetectionModule());
		register(new dev.femboyware.module.utility.CoordSnapperModule());
		register(new dev.femboyware.module.render.ChunkScannerModule());
		register(new dev.femboyware.module.render.SpawnerNametagsModule());
		register(new dev.femboyware.module.render.PrimeChunkFinderModule());
		register(new dev.femboyware.module.utility.RenderDistanceToggleModule());
		register(new dev.femboyware.module.donut.AutoTpaHereModule());
		register(new dev.femboyware.module.donut.AhSellModule());
		register(new dev.femboyware.module.donut.AhSniperModule());
		register(new dev.femboyware.module.donut.TorchFlipModule());
		register(new dev.femboyware.module.donut.LootDropModule());
		register(new dev.femboyware.module.donut.LootBeamsModule());
		register(new dev.femboyware.module.donut.AutoTpaModule());
		register(new dev.femboyware.module.movement.AutoRiptideModule());
		register(new dev.femboyware.module.donut.OrderAhSellerModule());
		register(new dev.femboyware.module.utility.PlayerBypassModule());
		register(new dev.femboyware.module.donut.PlayerFinderModule());
		register(new dev.femboyware.module.client.NoInvLeakModule());
		register(new dev.femboyware.module.render.GlowEspModule());
		register(new dev.femboyware.module.render.BlockEntityDebugModule());
		register(new dev.femboyware.module.render.BetterSusChunkModule());
		register(new dev.femboyware.module.render.TotemSpiritModule());
		register(new dev.femboyware.module.render.FloatingRelicsModule());
		register(new dev.femboyware.module.render.HandModelModule());
		register(new dev.femboyware.module.render.CustomGlintModule());
		register(new dev.femboyware.module.movement.EntityControlModule());
		register(new dev.femboyware.module.movement.BoatNoclipModule());
		register(new dev.femboyware.module.world.AntiGhostBlockModule());
		register(new dev.femboyware.module.render.AmethystBypassModule());
		register(new dev.femboyware.module.utility.MediaBaseFinderModule());
		register(new dev.femboyware.module.client.DiscordPresenceModule());
		register(new dev.femboyware.module.hud.StaffLiveModule());
		register(new dev.femboyware.module.render.NetheriteFinderModule());
		register(new dev.femboyware.module.utility.GoliathRtpModule());
		register(new dev.femboyware.module.hud.RadarModule());
		register(new dev.femboyware.module.hud.HotkeysModule());
		register(new dev.femboyware.module.hud.RegionMapModule());
		register(new dev.femboyware.module.combat.KnockbackDelayModule());
		register(new dev.femboyware.module.combat.KeyThrowModule());
		register(new dev.femboyware.module.render.LowHealthWarningModule());
		register(new dev.femboyware.module.utility.WeatherNotifierModule());
		register(new dev.femboyware.module.movement.AutoJumpModule());
		register(new dev.femboyware.module.movement.ClickTpModule());
		register(new dev.femboyware.module.utility.BlockNotifierModule());
		register(new dev.femboyware.module.utility.ChatMacroModule());
		register(new dev.femboyware.module.utility.SpamModule());
		register(new dev.femboyware.module.utility.TpMacroModule());
		register(new dev.femboyware.module.client.LarpOnlyModule());
		register(new WatermarkModule());
		register(new ModuleListModule());
		register(new CoordinatesModule());
		register(new TargetHudModule());
		register(new PotionEffectsModule());
		register(new ArmorModule());
		register(new InfoModule());
		register(new ImageModule());
		register(new dev.femboyware.module.hud.StatsCardModule());
		register(new dev.femboyware.module.hud.CompassBarModule());
		register(new KeystrokesModule());
		register(new MediaPlayerModule());
		register(new IslandModule());
		register(new LyricsModule());
		register(new dev.femboyware.module.hud.GuardHudModule());
		register(new dev.femboyware.module.hud.SessionStatsModule());
		register(new dev.femboyware.module.combat.GuardCommandModule());
		register(new dev.femboyware.module.hud.ModuleNotificationsModule());
		register(new dev.femboyware.module.larp.NotificationsModule());
		// Themes last: they switch on and set the modules above, so those must exist (and load from the config) first
		register(new dev.femboyware.module.themes.WinterThemeModule());
		register(new dev.femboyware.module.themes.SakuraThemeModule());
		register(new dev.femboyware.module.themes.SynthwaveThemeModule());
		register(new dev.femboyware.module.themes.AutumnThemeModule());
		register(new dev.femboyware.module.themes.AstralThemeModule());
		register(new dev.femboyware.module.themes.SeasonsModule());
	}

	private void register(Module module) {
		modules.add(module);
		byType.put(module.getClass(), module);
	}

	public List<Module> getModules() {
		return Collections.unmodifiableList(modules);
	}

	/** Modules in one tab, alphabetically. */
	public List<Module> getModules(Category category) {
		return modules.stream().filter(module -> module.getCategory() == category)
			.sorted(Comparator.comparing(Module::getName, String.CASE_INSENSITIVE_ORDER)).toList();
	}

	/** Map lookup, so mixins on hot paths can afford to call it. */
	@SuppressWarnings("unchecked")
	public <T extends Module> T get(Class<T> type) {
		Module module = byType.get(type);
		if (module == null) throw new IllegalArgumentException("Unknown module " + type.getName());
		return (T) module;
	}

	public Module get(String name) {
		for (Module module : modules) {
			if (module.getName().equalsIgnoreCase(name)) return module;
		}
		return null;
	}

	public void onKey(int key) {
		for (Module module : modules) {
			if (module.hasKey(key)) module.toggle();
		}
		dispatch(module -> module.onKey(key));
	}

	public void onTick() {
		// Player Bypass light tracker: always on, like Anubis, so it has history when you turn the module on
		dev.femboyware.util.playerbypass.PlayerBypassLightTracker.onTick();
		// The phone and Ledger items open on right-click whether or not their modules are on
		dev.femboyware.module.larp.LarpItems.tick();
		// Right-clicking the laptop you've put down opens it
		dev.femboyware.module.larp.LaptopProp.tick();
		// Sipping champagne, before the game reads the click
		dev.femboyware.module.larp.JetLounge.tick();
		// Your mansion, cars and the rest, kept for each world across logging out and restarts
		dev.femboyware.module.larp.LarpSave.tick();
		// Which goliath you come across people on, for Player Finder
		dev.femboyware.manager.PlayerSightings.tick();
		dispatch(Module::onTick);
	}

	public void onInput() {
		dispatch(Module::onInput);
	}

	public void onFrame() {
		if (profiling) {
			long now = System.nanoTime();
			if (lastProfiledFrame != 0) profileFrames.add(now - lastProfiledFrame);
			lastProfiledFrame = now;
			if (profileEnds != 0 && now >= profileEnds) finishProfile();
		}
		dispatch(Module::onFrame);
	}

	public void onPreMotion() {
		dispatch(Module::onPreMotion);
	}

	private final java.util.List<Module> deferredPostMotion = new java.util.ArrayList<>();

	/** Modules with Grim on (and Scaffold) act at the start of the next tick instead, before its movement packet. */
	public void onPostMotion() {
		deferredPostMotion.clear();
		dispatch(module -> {
			if (module.actsBeforeMovement()) deferredPostMotion.add(module);
			else module.onPostMotion();
		});
	}

	/** Start of the tick: the post-motion of the modules that held it back for Grim. */
	public void runDeferredPostMotion() {
		if (deferredPostMotion.isEmpty()) return;
		java.util.List<Module> due = new java.util.ArrayList<>(deferredPostMotion);
		deferredPostMotion.clear();
		dispatch(module -> {
			if (due.contains(module)) module.onPostMotion();
		});
	}

	public void onMovementInput() {
		dispatch(Module::onMovementInput);
	}

	public void onPreAttack(Entity target) {
		dispatch(module -> module.onPreAttack(target));
	}

	public void onPostAttack(Entity target) {
		dispatch(module -> module.onPostAttack(target));
	}

	public void onBlockChange(BlockPos pos, BlockState previous, BlockState state) {
		if (previous != state) dispatch(module -> module.onBlockChange(pos, previous, state));
	}

	public void onBlockUpdate(BlockPos pos, BlockState state) {
		dispatch(module -> module.onBlockUpdate(pos, state));
	}

	/** Every enabled module sees the break, even after one has cancelled it. */
	public boolean onStartBreaking(BlockPos pos, Direction side) {
		boolean[] cancelled = {false};
		dispatch(module -> {
			if (module.onStartBreaking(pos, side)) cancelled[0] = true;
		});
		return cancelled[0];
	}

	public void onRender3D(Render3DEvent event) {
		// Where the camera is, for the larp props' day and night lighting
		dev.femboyware.module.larp.LarpLight.frame(event.camera().pos);
		// Our labels and nametags use the clean font even though Minecraft's in-game text doesn't
		UiScale.beginClient();
		try {
			// Aura Sky first, flushed on its own: drawn in the same batch it could paint over ESP and tracers
			var sky = get(dev.femboyware.module.effects.AuraSkyModule.class);
			if (sky != null && sky.isEnabled() && !Module.nullCheck()) {
				sky.renderSky(event);
				event.consumers().endBatch();
			}
			dispatch(module -> module.onRender3D(event));
			// Champagne glasses in people's hands
			dev.femboyware.module.larp.JetLounge.draw(event);
			// Draw everything solid now, so see-through effects drawn late aren't painted over
			event.consumers().endBatch();
			dispatch(module -> module.onRender3DLate(event));
		} finally {
			UiScale.endClient();
		}
	}

	public void onRender2D(GuiGraphics context, float tickDelta) {
		UiScale.beginClient();
		try {
			var raid = get(dev.femboyware.module.larp.FbiRaidModule.class);
			// The raid's end card, and its film shots: nothing else drawn over them but the letterbox
			// Kill Cam's replay: only its film bars and banner
			if (dev.femboyware.module.effects.KillCamModule.playing()) {
				get(dev.femboyware.module.effects.KillCamModule.class).onRender2D(context, tickDelta);
				return;
			}
			if (raid.seizedScreenShowing() || raid.hidesHud()) {
				raid.onRender2D(context, tickDelta);
				return;
			}
			dispatch(module -> module.onRender2D(context, tickDelta));
		} finally {
			UiScale.endClient();
		}
	}

	public boolean onPacketReceive(PacketEvent event) {
		// Block Entity Debug's tracker listens all the time, so it knows chunks loaded before you turn it on
		dev.femboyware.util.BlockEntityLeakTracker.ingest(event.getPacket());
		// Tpahere Kill Bot's tab-completion lookups: drop the replies to its own requests so they don't reach the chat box
		if (dev.femboyware.module.donut.CompletionChannel.onReceive(event.getPacket())) {
			event.cancel();
			return true;
		}
		// .media debug: what the server says about players, from the moment you join
		dev.femboyware.module.utility.MediaBaseFinderModule.ingest(event.getPacket());
		// Pop Snipe tracks every player's totem pops, whichever mace module is on
		dev.femboyware.module.combat.PopSnipe.ingest(event.getPacket());
		dispatch(module -> module.onPacketReceive(event));
		return event.isCancelled();
	}

	public boolean onPacketSend(PacketEvent event) {
		// The fake balance's commands (/fakebal, /bal, and /sell and /shop while larping), whatever's on
		if (!Module.nullCheck() && dev.femboyware.module.utility.FakeEconomy.intercept(event.getPacket())) {
			event.cancel();
			return true;
		}
		dev.femboyware.module.donut.CompletionChannel.onSend(event.getPacket());
		dispatch(module -> module.onPacketSend(event));
		// Arch's TickActions: what's gone out this tick, for GrimAnchor and GrimCrystal
		if (!event.isCancelled() && !Module.nullCheck()) dev.femboyware.arch.TickActions.onSent(net.minecraft.client.Minecraft.getInstance().player, event.getPacket());
		return event.isCancelled();
	}

	private void dispatch(Consumer<Module> action) {
		if (Module.nullCheck()) return;
		dev.femboyware.module.combat.SpearFlyerModule flyer = get(dev.femboyware.module.combat.SpearFlyerModule.class);
		for (Module module : modules) {
			if (!module.isEnabled() || flyer != null && flyer.silences(module)) continue;
			// Dispatches nest (a module's click fires the packet events), so put back whoever was running
			Module outer = dev.femboyware.util.Grim.running(module);
			long start = profiling ? System.nanoTime() : 0;
			try {
				action.accept(module);
			} catch (Exception e) {
				// A broken module must never take the game down with it
				FemboyWare.LOGGER.error("Module {} threw an exception", module.getName(), e);
			} finally {
				dev.femboyware.util.Grim.running(outer);
				if (profiling) profile.merge(module.getName(), System.nanoTime() - start, Long::sum);
			}
		}
	}

	/** Time each module spends in its hooks, in nanoseconds, while {@link #profiling} is on. */
	public static boolean profiling;
	public static final java.util.Map<String, Long> profile = new java.util.HashMap<>();
	public static final java.util.List<Long> profileFrames = new java.util.ArrayList<>();
	public static long lastProfiledFrame;
	/** When {@code .perf}'s measuring stops, in {@link System#nanoTime()}; 0 when it isn't running. */
	private static long profileEnds;

	/** {@code .perf [seconds]}: measures for a few seconds, then says the frame rate and which modules cost the most. */
	public void startProfile(String seconds) {
		double length = 5;
		try {
			if (seconds != null) length = Math.max(1, Math.min(60, Double.parseDouble(seconds)));
		} catch (NumberFormatException ignored) {
		}
		profile.clear();
		profileFrames.clear();
		lastProfiledFrame = 0;
		profileEnds = System.nanoTime() + (long) (length * 1e9);
		profiling = true;
		dev.femboyware.util.ChatUtil.info("Measuring for " + (int) length + "s, keep playing...");
	}

	private void finishProfile() {
		profiling = false;
		profileEnds = 0;
		int frames = profileFrames.size();
		if (frames == 0) return;
		java.util.List<Long> sorted = new java.util.ArrayList<>(profileFrames);
		sorted.sort(null);
		double total = 0;
		for (long frame : profileFrames) total += frame;
		double average = total / frames / 1e6;
		double spikes = sorted.get(Math.min(frames - 1, (int) (frames * 0.99))) / 1e6;
		double modules = 0;
		for (long time : profile.values()) modules += time;
		dev.femboyware.util.ChatUtil.info(String.format(java.util.Locale.ROOT, "%.0f FPS (%.1f ms a frame, worst 1%%: %.1f ms). Modules: %.1f ms a frame of that",
			1000 / average, average, spikes, modules / frames / 1e6));
		var limiter = net.minecraft.client.Minecraft.getInstance().getFramerateLimitTracker();
		int cap = limiter.getFramerateLimit();
		if (cap < net.minecraft.client.Minecraft.getInstance().options.framerateLimit().get()) {
			dev.femboyware.util.ChatUtil.info("Minecraft is capping you at " + cap + " FPS right now (AFK, minimised or a menu: Video Settings > Reduce FPS when)");
		}
		profile.entrySet().stream().sorted(java.util.Map.Entry.<String, Long>comparingByValue().reversed()).limit(6)
			.filter(entry -> entry.getValue() / frames / 1e6 >= 0.05)
			.forEach(entry -> dev.femboyware.util.ChatUtil.info(String.format(java.util.Locale.ROOT, "  %s: %.2f ms", entry.getKey(), entry.getValue() / frames / 1e6)));
	}
}
