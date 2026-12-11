package dev.femboyware.module.utility;

import dev.femboyware.module.Category;
import dev.femboyware.module.Module;
import dev.femboyware.setting.BoolSetting;
import dev.femboyware.setting.NumberSetting;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.core.particles.ParticleType;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.world.attribute.EnvironmentAttribute;
import net.minecraft.world.attribute.EnvironmentAttributes;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.ExperienceOrb;
import net.minecraft.world.entity.LightningBolt;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.boss.enderdragon.EndCrystal;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.entity.item.FallingBlockEntity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;

/**
 * Turns off distracting overlays, effects, sounds, weather, fog and entities, to make the game
 * easier to play and look at. Each toggle is checked by a render, particle or sound mixin.
 */
public class NoRenderModule extends Module {
	private final BoolSetting hurtCam = add(new BoolSetting("Hurt Cam", "No camera shake when hurt", true));
	private final BoolSetting fire = add(new BoolSetting("Fire", "No fire overlay", true));
	private final BoolSetting liquid = add(new BoolSetting("Liquid", "No underwater overlay", true));
	private final BoolSetting inWall = add(new BoolSetting("In Wall", "No overlay while your head is inside a block", true));
	private final BoolSetting pumpkin = add(new BoolSetting("Pumpkin", "No pumpkin and powder snow overlays", true));
	private final BoolSetting vignette = add(new BoolSetting("Vignette", "No darkened screen edges", false));
	private final BoolSetting portal = add(new BoolSetting("Portal", "No nether portal and nausea overlays", true));
	private final BoolSetting bossBar = add(new BoolSetting("Boss Bar", "Hide boss bars", false));
	private final BoolSetting scoreboard = add(new BoolSetting("Scoreboard", "Hide the sidebar scoreboard", false));
	private final BoolSetting explosions = add(new BoolSetting("Explosions", "No explosion particles", true));
	private final BoolSetting totemParticles = add(new BoolSetting("Totem Particles", "No green and yellow burst when a totem pops", false));
	private final BoolSetting potionParticles = add(new BoolSetting("Potion Particles", "No swirling particles from potion effects", false));
	private final BoolSetting weather = add(new BoolSetting("Weather", "No rain or snow, and no rain sounds or splashes", false));
	private final BoolSetting fog = add(new BoolSetting("Fog", "No fog in the distance", false));
	private final BoolSetting titles = add(new BoolSetting("Titles", "Hide big title and subtitle text", false));
	private final BoolSetting armor = add(new BoolSetting("Player Armor", "Hide the armour players wear", false));
	private final BoolSetting items = add(new BoolSetting("Dropped Items", "Hide items lying on the ground", false));
	private final BoolSetting xpOrbs = add(new BoolSetting("XP Orbs", "Hide experience orbs", false));
	private final BoolSetting armorStands = add(new BoolSetting("Armor Stands", "Hide armour stands", false));
	private final BoolSetting fallingBlocks = add(new BoolSetting("Falling Blocks", "Hide falling sand, gravel and anvils", true));
	private final BoolSetting liquidFog = add(new BoolSetting("Liquid Fog", "No thick fog underwater, in lava or in powder snow: see as far as on land", true));
	private final BoolSetting effectFog = add(new BoolSetting("Effect Fog", "No blindness or darkness fog closing in", true));
	private final BoolSetting entityFire = add(new BoolSetting("Entity Fire", "No flames drawn on burning players and mobs", true));
	private final BoolSetting crystalSounds = add(new BoolSetting("Crystal Sounds", "No explosion sound when an end crystal blows up", true));
	private final BoolSetting explosionSounds = add(new BoolSetting("Explosion Sounds", "No explosion sounds at all: crystals, TNT, creepers, anchors", false));
	private final BoolSetting loudSounds = add(new BoolSetting("Loud Sounds", "No wither, ender dragon, thunder, raid horn, goat horn or elder guardian sounds", false));
	private final BoolSetting toasts = add(new BoolSetting("Toasts", "No advancement, recipe and tutorial pop-ups in the corner", true));
	private final BoolSetting totemAnimation = add(new BoolSetting("Totem Animation", "No totem flying up the screen when one pops", false));
	private final BoolSetting elderGuardian = add(new BoolSetting("Elder Guardian", "No elder guardian face jumping onto the screen", true));
	private final BoolSetting fireworks = add(new BoolSetting("Fireworks", "No firework sparks and flashes", false));
	private final BoolSetting blockParticles = add(new BoolSetting("Block Particles", "No bits flying off blocks being broken, walked or landed on", false));
	private final BoolSetting campfireSmoke = add(new BoolSetting("Campfire Smoke", "No campfire smoke columns", true));
	private final BoolSetting lightning = add(new BoolSetting("Lightning", "Hide lightning bolts", false));
	private final BoolSetting signText = add(new BoolSetting("Sign Text", "Signs drawn without their writing: a lot of signs is a lot of lag", false));
	private final BoolSetting farPlayers = add(new BoolSetting("Far Players", "Hide players further than Hide Distance, to cut lag", false));
	private final BoolSetting farMobs = add(new BoolSetting("Far Mobs", "Hide mobs further than Hide Distance, to cut lag", false));
	private final BoolSetting farItems = add(new BoolSetting("Far Items", "Hide dropped items further than Hide Distance, to cut lag", false));
	private final NumberSetting hideDistance = add(new NumberSetting("Hide Distance", "How far players, mobs and items stay drawn with Far Players, Far Mobs or Far Items on (armor stands always are)", 24, 4, 128, 1))
		.visibleWhen(() -> farPlayers.get() || farMobs.get() || farItems.get());

	/** End crystals seen lately, to when: an explosion sound where one just was is its. */
	private record Crystal(Vec3 pos, int tick) {}

	private final List<Crystal> crystals = new ArrayList<>();
	/** How long a crystal is remembered after it's gone, in ticks. */
	private static final int CRYSTAL_MEMORY_TICKS = 10;

	public NoRenderModule() {
		super("No Render", "Stops overlays, effects, sounds, weather, fog and chosen entities, to make the game easier to play and look at", Category.WORLD);
	}

	@Override
	public void onTick() {
		if (mc.level == null || mc.player == null || !crystalSounds.get()) {
			crystals.clear();
			return;
		}
		int now = mc.player.tickCount;
		crystals.removeIf(c -> now - c.tick > CRYSTAL_MEMORY_TICKS || c.tick > now);
		for (var entity : mc.level.entitiesForRendering()) {
			if (entity instanceof EndCrystal crystal) crystals.add(new Crystal(crystal.position(), now));
		}
		// One entry per crystal per tick is plenty: keep the list from growing with many crystals
		if (crystals.size() > 512) crystals.subList(0, crystals.size() - 512).clear();
	}

	@Override
	protected void onDisable() {
		crystals.clear();
	}

	public boolean liquidFog() {
		return isEnabled() && liquidFog.get();
	}

	public boolean effectFog() {
		return isEnabled() && effectFog.get();
	}

	public boolean entityFire() {
		return isEnabled() && entityFire.get();
	}

	public boolean toasts() {
		return isEnabled() && toasts.get();
	}

	public boolean totemAnimation() {
		return isEnabled() && totemAnimation.get();
	}

	public boolean signText() {
		return isEnabled() && signText.get();
	}

	public boolean blockParticles() {
		return isEnabled() && blockParticles.get();
	}

	/** Whether {@code sound} should be kept quiet; read by SoundSystemMixin. */
	public boolean mutes(SoundInstance sound) {
		if (!isEnabled()) return false;
		String id = sound.getIdentifier().getPath();
		if (id.equals("entity.generic.explode")) {
			if (explosionSounds.get()) return true;
			if (crystalSounds.get()) {
				Vec3 at = new Vec3(sound.getX(), sound.getY(), sound.getZ());
				for (Crystal crystal : crystals) {
					if (crystal.pos.distanceToSqr(at) < 4.0) return true;
				}
			}
			return false;
		}
		return loudSounds.get() && (id.equals("entity.wither.spawn") || id.equals("entity.wither.death") || id.equals("entity.ender_dragon.death")
			|| id.equals("entity.ender_dragon.growl") || id.equals("entity.lightning_bolt.thunder") || id.equals("event.raid.horn")
			|| id.equals("entity.elder_guardian.curse") || id.startsWith("item.goat_horn.sound"));
	}
	public boolean hurtCam() {
		return isEnabled() && hurtCam.get();
	}

	public boolean fire() {
		return isEnabled() && fire.get();
	}

	public boolean liquid() {
		return isEnabled() && liquid.get();
	}

	public boolean inWall() {
		return isEnabled() && inWall.get();
	}

	public boolean pumpkin() {
		return isEnabled() && pumpkin.get();
	}

	public boolean vignette() {
		return isEnabled() && vignette.get();
	}

	public boolean portal() {
		return isEnabled() && portal.get();
	}

	public boolean bossBar() {
		return isEnabled() && bossBar.get();
	}

	public boolean scoreboard() {
		return isEnabled() && scoreboard.get();
	}

	public boolean explosions() {
		return isEnabled() && explosions.get();
	}

	public boolean weather() {
		return isEnabled() && weather.get();
	}

	public boolean titles() {
		return isEnabled() && titles.get();
	}

	public boolean playerArmor() {
		return isEnabled() && armor.get();
	}

	/** Whether a particle of {@code type} should be skipped; read by ParticleManagerMixin. */
	public boolean hidesParticle(ParticleType<?> type) {
		if (!isEnabled()) return false;
		if (explosions.get() && (type == ParticleTypes.EXPLOSION || type == ParticleTypes.EXPLOSION_EMITTER)) return true;
		if (totemParticles.get() && type == ParticleTypes.TOTEM_OF_UNDYING) return true;
		if (elderGuardian.get() && type == ParticleTypes.ELDER_GUARDIAN) return true;
		if (fireworks.get() && (type == ParticleTypes.FIREWORK || type == ParticleTypes.FLASH)) return true;
		if (blockParticles.get() && (type == ParticleTypes.BLOCK || type == ParticleTypes.DUST_PILLAR)) return true;
		if (campfireSmoke.get() && (type == ParticleTypes.CAMPFIRE_COSY_SMOKE || type == ParticleTypes.CAMPFIRE_SIGNAL_SMOKE)) return true;
		return potionParticles.get() && (type == ParticleTypes.ENTITY_EFFECT || type == ParticleTypes.EFFECT || type == ParticleTypes.INSTANT_EFFECT);
	}

	/** Whether {@code entity} should be left undrawn; read by EntityRenderManagerMixin. */
	public boolean hidesEntity(Entity entity) {
		if (!isEnabled()) return false;
		return (items.get() && entity instanceof ItemEntity)
			|| (xpOrbs.get() && entity instanceof ExperienceOrb)
			|| (armorStands.get() && entity instanceof ArmorStand)
			|| (fallingBlocks.get() && entity instanceof FallingBlockEntity)
			|| (lightning.get() && entity instanceof LightningBolt)
			|| far(entity);
	}

	/** Far Players, Far Mobs and Far Items: past Hide Distance, never you or an armor stand. */
	private boolean far(Entity entity) {
		if (mc.player == null || entity == mc.player || entity instanceof ArmorStand) return false;
		boolean hide = entity instanceof Player ? farPlayers.get() : entity instanceof ItemEntity ? farItems.get() : entity instanceof LivingEntity && farMobs.get();
		double max = hideDistance.get();
		return hide && entity.distanceToSqr(mc.player) > max * max;
	}

	/** Fog distances pushed far out of sight while Fog is on; read by EnvironmentAttributeInterpolatorMixin. */
	public Object modify(EnvironmentAttribute<?> attribute, Object value) {
		if (!isEnabled() || !fog.get() || !(value instanceof Float)) return value;
		if (attribute == EnvironmentAttributes.FOG_START_DISTANCE || attribute == EnvironmentAttributes.FOG_END_DISTANCE
			|| attribute == EnvironmentAttributes.SKY_FOG_END_DISTANCE || attribute == EnvironmentAttributes.CLOUD_FOG_END_DISTANCE) {
			return 1_000_000f;
		}
		return value;
	}
}
