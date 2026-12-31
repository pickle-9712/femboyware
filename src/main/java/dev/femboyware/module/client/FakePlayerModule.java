package dev.femboyware.module.client;

import dev.femboyware.util.Mc;
import com.mojang.authlib.GameProfile;
import com.mojang.math.Transformation;
import dev.femboyware.FemboyWare;
import dev.femboyware.event.PacketEvent;
import dev.femboyware.gui.FormationMakerScreen;
import dev.femboyware.manager.CommandManager;
import dev.femboyware.manager.WaypointManager;
import dev.femboyware.mixin.AvatarAccessor;
import dev.femboyware.mixin.PlayerListEntryAccessor;
import dev.femboyware.module.Category;
import dev.femboyware.module.Module;
import dev.femboyware.module.render.TungSahurModule;
import dev.femboyware.module.utility.NameProtectModule;
import dev.femboyware.module.utility.ServerLarpModule;
import dev.femboyware.setting.BoolSetting;
import dev.femboyware.setting.EnumSetting;
import dev.femboyware.setting.NumberSetting;
import dev.femboyware.setting.StringSetting;
import dev.femboyware.util.AccountSkins;
import dev.femboyware.util.ChatUtil;
import dev.femboyware.util.DamageCalculator;
import dev.femboyware.util.LegacyText;
import it.unimi.dsi.fastutil.objects.Object2IntMap;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import dev.femboyware.module.render.NametagsModule;
import dev.femboyware.module.render.ScoreboardEditModule;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.multiplayer.PlayerInfo;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.player.RemotePlayer;
import net.minecraft.client.resources.DefaultPlayerSkin;
import net.minecraft.core.Holder;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.world.entity.player.PlayerModelPart;
import net.minecraft.world.scores.PlayerTeam;
import net.minecraft.network.protocol.game.ClientboundExplodePacket;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Brightness;
import net.minecraft.util.Mth;
import net.minecraft.world.damagesource.CombatRules;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Display;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.player.PlayerSkin;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.level.ServerExplosion;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * Spawns client-side players that stand still and take damage, so combat modules can be
 * tested without a second account. Melee hits never reach the server (see the interaction
 * manager mixin) and explosions are applied from the server's explosion packets.
 */
public class FakePlayerModule extends Module {
	private static final int FIRST_ENTITY_ID = -1337;
	/** Put together to guess at real usernames once Name Protect's list runs out. Mojang confirms each one before it's used. */
	private static final String[] NAME_STARTS = {"Sleepy", "Cozy", "Happy", "Silver", "Tiny", "Minty", "Shadow", "Ice", "Pixel", "Nova", "Sky", "Luna", "Ghost", "Fire", "Blaze", "Dark", "Golden", "Lucky", "Crazy", "Super", "Red", "Blue", "Green", "Pink", "Purple", "Black", "White", "Sweet", "Wild", "Night", "Storm", "Frost", "Mad", "Big", "Little", "Epic", "Cool", "Toxic", "Angry", "Lazy"};
	private static final String[] NAME_ENDS = {"Moon", "Bear", "Panda", "Fox", "Duck", "Cat", "Wolf", "Dragon", "King", "Ninja", "Storm", "Tiger", "Angel", "Hero", "Star", "Knight", "Gamer", "Boy", "Girl", "Bunny", "Dog", "Lion", "Hawk", "Rider", "Hunter", "Wizard", "Pirate", "Shark", "Monkey", "Queen", "Slayer", "Sniper", "Ghost", "Fire", "Rose", "Sky", "Bee", "Frog", "Owl", "Pig"};
	/** DonutSMP's media badge, right before the name. The colour comes with the real one, once somebody with it has been seen. */
	private static final String MEDIA_BADGE = "\uD83D\uDCF9";
	private static final String DEFAULT_MEDIA_TAG = "&f" + MEDIA_BADGE + "{name}";
	/** The default before 1.0.357, still saved in everyone's config. */
	private static final String OLD_MEDIA_TAG = "&d&lMEDIA &d{name}";
	private static final int BADGE_CHECK_TICKS = 100;
	private static final int PLACES_TICKS = 20;
	/** Less than this isn't moving: settling onto the ground after a relog doesn't change where they belong. */
	private static final double MOVED = 0.3, TURNED = 5;
	private static final long PLACES_SAVE_MILLIS = 10_000;
	/** How far away players can be to line up with, how far off the row, and the widest gap in it. */
	private static final double LINEUP_RANGE = 24, LINEUP_OFF = 0.4, LINEUP_GAP = 4;
	private static final double LINEUP_SPACING = 0.9;
	/** Nametag entities count down from here, well away from the fake players' own ids. */
	private static final int TAG_ID_OFFSET = -100_000;
	/** Something riding a standing player sits this far above their feet. */
	private static final double RIDING_HEIGHT = 1.8;
	private static final int MIN_PING = 20;
	private static final int MAX_PING = 90;
	private static final EquipmentSlot[] ARMOR_SLOTS = {EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET};

	private final StringSetting names = add(new StringSetting("Names", "One fake player for each name, separated by commas. Or use " + CommandManager.PREFIX + "fp add <names>", "FakePlayer"));
	private final BoolSetting accountSkins = add(new BoolSetting("Account Skins", "Each fake player wears the real skin of the account with its name", true));
	private final EnumSetting<Rank> rank = add(new EnumSetting<>("Rank", "Rank shown on fake players without one of their own, in nametags, tab and chat (anyone on Anti Vanish's staff list is always staff). Or use " + CommandManager.PREFIX + "fp rank", Rank.NONE));
	private final StringSetting staffTag = add(new StringSetting("Staff Tag", "How staff look: & colour codes (&#rrggbb for any colour) with {name} for the name. "
		+ CommandManager.PREFIX + "fp rank copy staff <player> copies a real player's look", "&c&lSTAFF &c{name}"));
	private final StringSetting mediaTag = add(new StringSetting("Media Tag", "How media look: & colour codes (&#rrggbb for any colour) with {name} for the name. "
		+ CommandManager.PREFIX + "fp rank copy media <player> copies a real player's look", DEFAULT_MEDIA_TAG));
	/** The media badge as last seen on a real player here, copied for {@link #mediaTag} while that is untouched. */
	private final StringSetting seenMediaTag = add(new StringSetting("Seen Media Tag", "", "")).visibleWhen(() -> false);
	/** Where they stand on each world and dimension, as JSON, so they're still there after a relog. */
	private final StringSetting savedPlaces = add(new StringSetting("Saved Places", "", "")).visibleWhen(() -> false);
	/** The {@link TagLook} of the last real player's nametag seen here. */
	private final StringSetting seenNametag = add(new StringSetting("Seen Nametag", "", "")).visibleWhen(() -> false);
	private final BoolSetting money = add(new BoolSetting("Money", "Shows a balance under their names, like on DonutSMP", true));
	private final StringSetting moneyAmount = add(new StringSetting("Money Amount", "Balance of the fake players without one of their own, like 950, 50k or 1.5m. Or use " + CommandManager.PREFIX + "fp money", "0")).visibleWhen(money::get);
	/** Balances given to particular fake players, as name=amount pairs; everyone else gets {@link #moneyAmount}. */
	private final StringSetting moneys = add(new StringSetting("Moneys", "", "")).visibleWhen(() -> false);
	/** Ranks given to particular fake players, as name=rank pairs; everyone else gets {@link #rank}. */
	private final StringSetting ranks = add(new StringSetting("Ranks", "", "")).visibleWhen(() -> false);
	/** Whose skin fake and real players wear when it's not their own account's, as name=account pairs. */
	private final StringSetting skins = add(new StringSetting("Skins", "", "")).visibleWhen(() -> false);
	private final NumberSetting health = add(new NumberSetting("Health", "Health the fake player spawns with", 20, 1, 20, 1));
	private final BoolSetting copyArmor = add(new BoolSetting("Copy Armor", "Give them your armor and held items once, then keep that set even if you change yours. "
		+ CommandManager.PREFIX + "fp armor reset takes your current gear again", true));
	/** The gear fake players wear, saved the first time it's copied from you, as slot -> item JSON. */
	private final StringSetting savedGear = add(new StringSetting("Saved Gear", "", "")).visibleWhen(() -> false);
	private final BoolSetting respawn = add(new BoolSetting("Respawn", "Respawn after dying, in the same spot or on the Crowd circle", true));
	private final NumberSetting respawnDelay = add(new NumberSetting("Respawn Delay", "Ticks to wait before respawning", 40, 0, 200, 1)).visibleWhen(respawn::get);
	private final BoolSetting fightBack = add(new BoolSetting("Fight Back", "Idle until you hit one; then it fights you back for a while (chasing, circling and swinging with its weapon) and goes idle again. Its hits hurt you while Server Larp is on", false));
	private final EnumSetting<FightBack> fightHits = add(new EnumSetting<>("Fight Back Hits", "How much it fights back: one hit for each time you hit it, a random number of hits, or swinging for a while", FightBack.FOR_A_WHILE)).visibleWhen(fightBack::get);
	private final NumberSetting fightMin = add(new NumberSetting("Min Hits", "Fewest hits it fights back with", 1, 1, 20, 1)).visibleWhen(() -> fightBack.get() && fightHits.is(FightBack.RANDOM_HITS));
	private final NumberSetting fightMax = add(new NumberSetting("Max Hits", "Most hits it fights back with", 4, 1, 20, 1)).visibleWhen(() -> fightBack.get() && fightHits.is(FightBack.RANDOM_HITS));
	private final BoolSetting invincible = add(new BoolSetting("Invincible", "Takes hits and flinches but never loses health", false));
	private final BoolSetting crowd = add(new BoolSetting("Crowd", "Fake players spawn in a circle, walk around inside it, jump, crouch and go up to people to say hi", false));
	private final NumberSetting wanderRadius = add(new NumberSetting("Wander Radius", "Size of the circle they spawn on and wander inside, in blocks", 6, 2, 32, 1)).visibleWhen(crowd::get);
	private final BoolSetting crowdChat = add(new BoolSetting("Crowd Chat", "They talk in your chat, which only you can see", true)).visibleWhen(crowd::get);
	private final NumberSetting crowdChatEvery = add(new NumberSetting("Crowd Chat Every", "About how many seconds between each one's messages", 30, 5, 300, 5)).visibleWhen(() -> crowd.get() && crowdChat.get());
	private final StringSetting crowdMessages = add(new StringSetting("Crowd Messages", "What they say, separated by ;. {player} is who they're with, and those lines only get used when they're with someone", "hi :3; hii :3; heyy :3; hi chat :3; hewwo :3; hi {player} :3; hey {player} :3; i see you {player} :3; uwu; owo; :3; nya~; i like your skin :3; who wants to be friends :3; im so sleepy :3; you're cute :3")).visibleWhen(() -> crowd.get() && crowdChat.get());
	private final StringSetting greetMessages = add(new StringSetting("Greet Messages", "What they say to whoever they walk up to, and when someone says hi to them, separated by ;. {player} is their name", "hi {player} :3; hii {player} :3; heyy {player} :3; hewwo {player} :3; {player} hii :3; i like your skin {player} :3; {player} wanna be friends :3; boop {player} :3")).visibleWhen(() -> crowd.get() && crowdChat.get());
	private final EnumSetting<FakeFormations.Shape> formation = add(new EnumSetting<>("Formation", "A shape they walk to and stand in, instead of wandering", FakeFormations.Shape.NONE));
	private final StringSetting customFormation = add(new StringSetting("Custom Formation", "Name of the formation to use, made with " + CommandManager.PREFIX + "fp maker", "")).visibleWhen(() -> formation.is(FakeFormations.Shape.CUSTOM));
	private final NumberSetting formationSpacing = add(new NumberSetting("Formation Spacing", "Blocks between neighbours in the formation", 2, 1, 8, 0.5)).visibleWhen(this::inFormation);
	private final BoolSetting formationFollow = add(new BoolSetting("Formation Follow", "The formation moves with you, instead of staying where you started it", false)).visibleWhen(this::inFormation);
	private final BoolSetting formationTurn = add(new BoolSetting("Formation Turn", "The formation also turns when you look around", false)).visibleWhen(() -> inFormation() && formationFollow.get());
	private final BoolSetting openMaker = add(new BoolSetting("Open Formation Maker", "Opens the screen for drawing your own formations. Or use " + CommandManager.PREFIX + "fp maker", false)).visibleWhen(this::isEnabled);
	private final StringSetting formationText = add(new StringSetting("Formation Text", "What they spell out, with / for a new line. Adds as many fake players as it takes", "hi")).visibleWhen(() -> formation.is(FakeFormations.Shape.TEXT));
	/** The formations you've made. Only saved, never shown: the maker edits them. */
	private final StringSetting savedFormations = add(new StringSetting("Saved Formations", "", "")).visibleWhen(() -> false);

	public enum Rank { NONE, STAFF, MEDIA }

	/** How much a fake player fights back: one hit, a random number of hits, or for a while. */
	public enum FightBack { ONE_HIT, RANDOM_HITS, FOR_A_WHILE }

	/** How the server draws its nametags: how far its bottom edge is above the player's feet, and the text display's own options. */
	private record TagLook(float bottom, float scale, byte flags, int background, byte opacity, int brightness, int billboard) {
		/** From a screenshot of DonutSMP, until a real one has been seen. */
		static final TagLook DEFAULT = new TagLook(2.165f, 1, (byte) (Display.TextDisplay.FLAG_SEE_THROUGH), Display.TextDisplay.INITIAL_BACKGROUND, (byte) -1,
			Brightness.FULL_BRIGHT.pack(), Display.BillboardConstraints.CENTER.ordinal());

		String write() {
			return String.format(Locale.ROOT, "%.3f %.3f %d %d %d %d %d", bottom, scale, flags, background, opacity, brightness, billboard);
		}

		static TagLook read(String text) {
			String[] parts = text.split(" ");
			if (parts.length != 7) return DEFAULT;
			try {
				int billboard = Integer.parseInt(parts[6]);
				if (billboard < 0 || billboard >= Display.BillboardConstraints.values().length) return DEFAULT;
				return new TagLook(Float.parseFloat(parts[0]), Float.parseFloat(parts[1]), Byte.parseByte(parts[2]), Integer.parseInt(parts[3]), Byte.parseByte(parts[4]),
					Integer.parseInt(parts[5]), billboard);
			} catch (NumberFormatException e) {
				return DEFAULT;
			}
		}
	}

	/** One fake player; the entity is null while it waits to respawn. */
	private static final class Fake {
		final String name;
		final int id;
		final GameProfile profile;
		/** Its row in the tab list, there even while it waits to respawn, like a real player's. */
		final PlayerInfo listEntry;
		/** The rank template its tab row was last given, so it's only rebuilt when that changes. */
		String shownTag = "";
		/** The balance under its name, and the text it was made from. */
		Component moneyLine;
		String shownMoney;
		/** Its nametag with the balance, like the server's own: a text display riding it. And what that was last made to show. */
		Display.TextDisplay nametag;
		String nametagFor;
		RemotePlayer entity;
		Vec3 spawnPos;
		float spawnYaw;
		/** The middle of its group's circle, and its place around it. */
		Vec3 home;
		double ringAngle;
		/** Its spot in the formation, or -1 if it has none. */
		int slot = -1;
		float lastDamage;
		int invulnerableTicks;
		int deadTicks;
		/** Just spawned, and not put on the ground yet. */
		boolean landing;
		FakeWanderer wanderer = new FakeWanderer();
		long nextChat;
		/** Someone just said hi: who to answer, and in how many ticks. */
		Player replyTo;
		int replyTicks;
		/** Who hit it, when Fight Back is on: it fights them until this runs out. */
		Player angryAt;
		int angryTicks, swingCooldown;
		/** Hits it has left to give back, or -1 to keep going until it calms down. */
		int hitsLeft = -1;

		Fake(String name, int id) {
			this.name = name;
			this.id = id;
			profile = new GameProfile(UUID.randomUUID(), name);
			listEntry = new PlayerInfo(profile, false);
			((PlayerListEntryAccessor) listEntry).femboyware$setLatency(ThreadLocalRandom.current().nextInt(MIN_PING, MAX_PING));
		}
	}

	private static final int MIN_REPLY_TICKS = 20;
	private static final int REPLY_TICKS_RANGE = 30;
	private static final int LISTEN_TICKS = 25;
	private static final double CHAT_NEAR = 10;
	private static final int MOST_LAND_LIFT = 8;

	private final List<Fake> fakes = new ArrayList<>();
	/** The same fake players by UUID: skins and tab rows ask about each one every frame, which adds up with a lot of them. */
	private final Map<UUID, Fake> fakesById = new HashMap<>();
	private List<String> namesParsed = List.of();
	private String namesParsedFrom;
	/** How many names the search for real accounts is working up to, and whether it should keep at it. */
	private int namesGoal;
	private volatile boolean findingNames;
	private boolean finderRunning;
	private boolean announceFound;
	/**
	 * Names added only to fill out the Text formation (lower case), taken away again when it ends, and
	 * whether the running search is adding more of them.
	 */
	private final Set<String> textNames = new HashSet<>();
	private boolean fillingText;
	/** Ticks the formation has been on Text. Clicking through the options passes it, so it only fills up after a moment. */
	private int textTicks;
	private static final int TEXT_FILL_DELAY = 20;
	private int nextId = FIRST_ENTITY_ID;
	private int badgeTicks;
	private boolean spawned;
	/** The world they were last spawned in, and what {@link #savedPlaces} calls it (null if it can't tell). */
	private ClientLevel spawnedIn;
	private String placesKey;
	private com.google.gson.JsonObject places;
	private String placesParsedFrom;
	private int placesTicks;
	private boolean placesUnsaved;
	private long placesSavedAt;
	private String syncedFrom = "";
	/** The running formation: where its middle is, which way it faces, and its spots. A null middle means it hasn't started. */
	private Vec3 formationCenter;
	private float formationYaw;
	/** For Lineup: how far along the row the people already in it stand, in spacings, and that spacing in blocks. Null until it's looked. */
	private double[] row;
	private double rowSpacing;
	private List<FakeFormations.Spot> slots = List.of();
	/** What {@link #slots} were worked out for, so they're only handed out again when it changes. */
	private String slotsFor;

	public FakePlayerModule() {
		super("Fake Player", "Spawns stationary fake players to test modules on", Category.WORLD);
	}

	@Override
	public String getInfo() {
		if (fakes.size() != 1) return fakes.isEmpty() ? null : String.valueOf(fakes.size());
		RemotePlayer entity = fakes.getFirst().entity;
		return entity == null ? null : String.format("%.1f", entity.getHealth());
	}

	@Override
	protected void onEnable() {
		// May be enabled from the config before a world exists; onTick spawns them then, where they were
		spawned = false;
		if (!nullCheck()) spawnAll(true);
	}

	@Override
	protected void onDisable() {
		findingNames = false;
		despawnAll();
		spawned = false;
		spawnedIn = null;
	}

	@Override
	public void onTick() {
		if (openMaker.get()) {
			openMaker.set(false);
			Mc.setScreen(new FormationMakerScreen(this));
		}
		// After a relog, a world change or a dimension switch: back where they were there, or next to us if that's nowhere
		if (!spawned || spawnedIn != mc.level) {
			spawnAll(false);
			return;
		}
		// Not while a screen is open, so typing a name doesn't spawn every half of it
		if (Mc.screen() == null && !names.get().equals(syncedFrom)) sync();
		tickFormation();
		if (badgeTicks-- <= 0) {
			badgeTicks = BADGE_CHECK_TICKS;
			if (mediaTag.get().equals(OLD_MEDIA_TAG)) mediaTag.set(DEFAULT_MEDIA_TAG);
			findMediaBadge();
			findNametagLook();
		}
		tickMoney();
		for (Fake fake : fakes) {
			String tag = tagFor(fake.name);
			if (tag.equals(fake.shownTag)) continue;
			fake.shownTag = tag;
			fake.listEntry.setTabListDisplayName(tag.isEmpty() ? null : ranked(tag, fake.name));
		}
		for (Fake fake : fakes) tickNametag(fake);

		boolean removed = false;
		for (Iterator<Fake> iterator = fakes.iterator(); iterator.hasNext(); ) {
			Fake fake = iterator.next();
			if (fake.invulnerableTicks > 0) fake.invulnerableTicks--;
			if (fake.entity != null && !fake.entity.isDeadOrDying()) {
				if (fake.landing) {
					fake.landing = !land(fake);
					if (fake.landing) continue;
				}
				if (fake.angryAt != null && (!fightBack.get() || --fake.angryTicks <= 0 || fake.angryAt.isRemoved() || fake.angryAt.isDeadOrDying()
					|| fake.angryAt.level() != mc.level || fake.angryAt.distanceToSqr(fake.entity) > 32 * 32)) fake.angryAt = null;
				if (fake.angryAt != null) {
					fight(fake);
					continue;
				}
				Vec3 spot = formationSpot(fake);
				if (spot != null) fake.wanderer.tickFormation(fake.entity, mc.level, spot, formationYaw);
				else if (crowd.get()) tickCrowd(fake);
				else fake.wanderer.stop(fake.entity, mc.level);
				continue;
			}

			// Leave the body for the death animation, and for Tung Sahur's bonking, before removing it
			if (fake.entity != null && (fake.deadTicks < 20 || FemboyWare.getModules().get(TungSahurModule.class).holdsBody(fake.entity))) {
				fake.deadTicks = Math.min(fake.deadTicks + 1, 20);
				continue;
			}
			if (fake.entity != null) despawn(fake);
			fake.deadTicks++;
			if (!respawn.get()) {
				iterator.remove();
				fakesById.remove(fake.profile.id());
				removed = true;
			} else if (fake.deadTicks >= 20 + respawnDelay.getInt()) spawn(fake, spawnSpot(fake), fake.spawnYaw);
		}
		if (++placesTicks >= PLACES_TICKS) {
			placesTicks = 0;
			rememberPlaces();
		}
		if (removed && fakes.isEmpty()) setEnabled(false);
	}

	/** Drops a fresh spawn onto whatever's below it, or lifts it out if it's inside something. Returns false to try again, while its chunk hasn't arrived. */
	private boolean land(Fake fake) {
		RemotePlayer entity = fake.entity;
		if (!FakeWanderer.loaded(mc.level, entity.position())) return false;
		AABB box = entity.getBoundingBox();
		for (int up = 0; up < MOST_LAND_LIFT && !mc.level.noCollision(entity, box); up++) box = box.move(0, 1, 0);
		double range = box.minY - mc.level.getMinY();
		double fall = Entity.collideBoundingBox(entity, new Vec3(0, -range, 0), box, mc.level, List.of()).y;
		// Nothing but void below: stay up, rather than falling out of the world
		double y = fall <= -range ? box.minY : box.minY + fall;
		entity.snapTo(entity.getX(), y, entity.getZ(), entity.getYRot(), entity.getXRot());
		// So it doesn't count as lost for being far below the middle of its circle
		if (y < fake.home.y) fake.home = new Vec3(fake.home.x, y, fake.home.z);
		// It picks up where it is from the entity, the next time it moves
		fake.wanderer = new FakeWanderer();
		return true;
	}

	private boolean inFormation() {
		return !formation.is(FakeFormations.Shape.NONE);
	}

	/** Starts, follows and ends the formation, and hands out new spots when the shape or the group changes. */
	private void tickFormation() {
		if (formation.is(FakeFormations.Shape.TEXT)) textTicks++;
		else {
			textTicks = 0;
			if (fillingText || !textNames.isEmpty()) dropTextFakes();
		}
		if (!inFormation()) {
			if (formationCenter != null) endFormation();
			return;
		}
		boolean lineup = formation.is(FakeFormations.Shape.LINEUP) && !formationFollow.get();
		if (!lineup) row = null;
		else if (row == null || formationCenter == null) findRow();
		if (formationCenter == null || (formationFollow.get() && formationTurn.get())) formationYaw = mc.player.getYRot();
		if (formationCenter == null || formationFollow.get()) formationCenter = mc.player.position();
		boolean textReady = textTicks >= TEXT_FILL_DELAY;
		String wanted = formation.get() + "/" + customFormation.get() + "/" + formationText.get() + "/" + savedFormations.get() + "/" + fakes.size() + "/" + textReady + "/" + lineup;
		if (wanted.equals(slotsFor)) return;
		slotsFor = wanted;
		if (formation.is(FakeFormations.Shape.TEXT)) {
			Set<FakeFormations.Cell> letters = FakeFormations.textCells(formationText.get());
			if (textReady) addFakesUpTo(letters.size(), false, true);
			slots = FakeFormations.spots(letters, fakes.size());
		} else if (formation.is(FakeFormations.Shape.CUSTOM)) {
			Set<FakeFormations.Cell> custom = customFormations().get(customFormation.get());
			slots = custom == null ? List.of() : FakeFormations.spots(custom, fakes.size());
		} else if (lineup) slots = FakeFormations.lineup(row, fakes.size());
		else slots = FakeFormations.spots(formation.get(), fakes.size());
		assignSlots();
	}

	/**
	 * For Lineup: finds the most people standing in a row near you, and starts the formation on that row,
	 * facing the way they do and as far apart as they are. With no row it's you they line up beside.
	 */
	private void findRow() {
		List<Player> people = new ArrayList<>();
		for (Player player : mc.level.players()) {
			if (fakesById.containsKey(player.getUUID()) || player.isInvisible() || player.isDeadOrDying()) continue;
			if (Math.abs(player.getY() - mc.player.getY()) < 3 && player.distanceTo(mc.player) < LINEUP_RANGE) people.add(player);
		}
		people.sort(java.util.Comparator.comparingDouble(player -> player.distanceToSqr(mc.player)));
		if (people.size() > 40) people = people.subList(0, 40);
		List<Player> best = List.of();
		Vec3 along = null;
		for (Player a : people) {
			for (Player b : people) {
				Vec3 way = new Vec3(b.getX() - a.getX(), 0, b.getZ() - a.getZ());
				if (a.getId() >= b.getId() || way.length() < 0.4 || way.length() > LINEUP_GAP * 4) continue;
				List<Player> line = inRow(people, a, way.normalize());
				if (line.size() > best.size() && line.contains(b)) {
					best = line;
					along = way.normalize();
				}
			}
		}
		slotsFor = null;
		// Two of you standing anywhere make a line, so that has to be two others
		if (best.stream().filter(player -> player != mc.player).count() < 2) {
			formationCenter = mc.player.position();
			formationYaw = mc.player.getYRot();
			row = new double[]{0};
			rowSpacing = LINEUP_SPACING;
			return;
		}
		Vec3 looking = Vec3.ZERO;
		double y = 0;
		for (Player player : best) {
			looking = looking.add(Vec3.directionFromRotation(0, player.getYRot()));
			y += player.getY() / best.size();
		}
		// Square on to the row, on the side they're looking
		Vec3 facing = new Vec3(-along.z, 0, along.x);
		if (facing.dot(looking) < 0) facing = facing.scale(-1);
		formationYaw = (float) Math.toDegrees(Math.atan2(-facing.x, facing.z));
		Vec3 right = new Vec3(-facing.z, 0, facing.x), first = best.getFirst().position();
		double[] places = best.stream().mapToDouble(player -> player.position().subtract(first).dot(right)).sorted().toArray();
		double[] gaps = new double[places.length - 1];
		for (int i = 0; i < gaps.length; i++) gaps[i] = places[i + 1] - places[i];
		java.util.Arrays.sort(gaps);
		rowSpacing = Mth.clamp(gaps[(gaps.length - 1) / 2], 0.7, 3);
		formationCenter = new Vec3(first.x, y, first.z);
		row = java.util.Arrays.stream(places).map(place -> place / rowSpacing).toArray();
	}

	/** Who stands on the line through {@code from}, without too big a gap to the next one. */
	private static List<Player> inRow(List<Player> people, Player from, Vec3 along) {
		java.util.function.ToDoubleFunction<Player> place = player -> (player.getX() - from.getX()) * along.x + (player.getZ() - from.getZ()) * along.z;
		List<Player> line = new ArrayList<>();
		for (Player player : people) {
			double off = (player.getX() - from.getX()) * -along.z + (player.getZ() - from.getZ()) * along.x;
			if (Math.abs(off) < LINEUP_OFF && Math.abs(player.getY() - from.getY()) < 1.5) line.add(player);
		}
		line.sort(java.util.Comparator.comparingDouble(place));
		int start = line.indexOf(from), end = start + 1;
		while (start > 0 && place.applyAsDouble(line.get(start)) - place.applyAsDouble(line.get(start - 1)) < LINEUP_GAP) start--;
		while (end < line.size() && place.applyAsDouble(line.get(end)) - place.applyAsDouble(line.get(end - 1)) < LINEUP_GAP) end++;
		return new ArrayList<>(line.subList(start, end));
	}

	/** Gives each fake player the closest spot still free, so they don't all cross over each other. Any left over carry on as they were. */
	private void assignSlots() {
		boolean[] taken = new boolean[slots.size()];
		Vec3[] spots = new Vec3[taken.length];
		for (int i = 0; i < spots.length; i++) spots[i] = worldSpot(slots.get(i));
		for (Fake fake : fakes) {
			fake.slot = -1;
			Vec3 from = fake.entity != null ? fake.entity.position() : fake.spawnPos;
			double closest = Double.MAX_VALUE;
			for (int i = 0; i < taken.length; i++) {
				double distance = taken[i] ? Double.MAX_VALUE : from.distanceToSqr(spots[i]);
				if (distance < closest) {
					closest = distance;
					fake.slot = i;
				}
			}
			if (fake.slot >= 0) taken[fake.slot] = true;
		}
	}

	/** Everyone stays where the formation left them, and wanders from there if Crowd is on. */
	private void endFormation() {
		for (Fake fake : fakes) {
			fake.slot = -1;
			fake.home = formationCenter;
			if (fake.entity != null) fake.spawnPos = fake.entity.position();
		}
		formationCenter = null;
		row = null;
		slots = List.of();
		slotsFor = null;
	}

	private Vec3 formationSpot(Fake fake) {
		return formationCenter != null && fake.slot >= 0 && fake.slot < slots.size() ? worldSpot(slots.get(fake.slot)) : null;
	}

	private Vec3 worldSpot(FakeFormations.Spot spot) {
		double spacing = row != null ? rowSpacing : formationSpacing.get(), yaw = Math.toRadians(formationYaw);
		double forwardX = -Math.sin(yaw), forwardZ = Math.cos(yaw);
		// Facing south (+Z), your right hand is to the west (-X)
		double rightX = -forwardZ, rightZ = forwardX;
		return formationCenter.add((spot.right() * rightX + spot.forward() * forwardX) * spacing, 0, (spot.right() * rightZ + spot.forward() * forwardZ) * spacing);
	}

	/** The maker's saved formations, by name. */
	public Map<String, Set<FakeFormations.Cell>> customFormations() {
		return FakeFormations.decode(savedFormations.get());
	}

	public void saveFormation(String name, Set<FakeFormations.Cell> cells) {
		Map<String, Set<FakeFormations.Cell>> saved = customFormations();
		saved.put(name, new LinkedHashSet<>(cells));
		savedFormations.set(FakeFormations.encode(saved));
		FemboyWare.getConfig().save();
	}

	public void deleteFormation(String name) {
		Map<String, Set<FakeFormations.Cell>> saved = customFormations();
		saved.remove(name);
		savedFormations.set(FakeFormations.encode(saved));
		if (formation.is(FakeFormations.Shape.CUSTOM) && customFormation.get().equals(name)) formation.set(FakeFormations.Shape.NONE);
		FemboyWare.getConfig().save();
	}

	/** Switches to a built-in or saved formation by name; false if there's none called that. */
	public boolean useFormation(String name) {
		FakeFormations.Shape shape = FakeFormations.builtIn(name);
		String custom = null;
		for (String saved : customFormations().keySet()) {
			if (saved.equalsIgnoreCase(name)) custom = saved;
		}
		if (custom != null) {
			customFormation.set(custom);
			shape = FakeFormations.Shape.CUSTOM;
		}
		if (shape == null) return false;
		formation.set(shape);
		moveFormationHere();
		if (!isEnabled()) setEnabled(true);
		return true;
	}

	/** Has them spell {@code text}; false if there's nothing in it that can be spelled. */
	public boolean spellText(String text) {
		int needed = FakeFormations.textCells(text).size();
		if (needed == 0) return false;
		formationText.set(text);
		formation.set(FakeFormations.Shape.TEXT);
		moveFormationHere();
		if (!isEnabled()) setEnabled(true);
		textTicks = TEXT_FILL_DELAY;
		addFakesUpTo(needed, false, true);
		return true;
	}

	/** The Text formation ended: stop finding names for it and take away the fake players it added. */
	private void dropTextFakes() {
		if (fillingText) findingNames = false;
		fillingText = false;
		if (textNames.isEmpty()) return;
		List<String> wanted = wantedNames();
		wanted.removeIf(name -> textNames.contains(name.toLowerCase(Locale.ROOT)));
		textNames.clear();
		names.set(String.join(", ", wanted));
		// Right away, even with the ClickGUI open
		sync();
	}

	/**
	 * Adds real accounts' names, in the background, until there are {@code total}: every name is checked with Mojang first, so
	 * each fake player has an account's skin to wear. They join a few at a time as they're found.
	 */
	private void addFakesUpTo(int total, boolean announce) {
		addFakesUpTo(total, announce, false);
	}

	/** With {@code forText}, the names found are the Text formation's, taken away when it ends. */
	private void addFakesUpTo(int total, boolean announce, boolean forText) {
		if (parsedNames().size() >= total) return;
		namesGoal = findingNames ? Math.max(namesGoal, total) : total;
		findingNames = true;
		fillingText = forText;
		announceFound |= announce;
		if (finderRunning) return;
		finderRunning = true;
		List<String> free = FemboyWare.getModules().get(NameProtectModule.class).unusedFakeNames();
		Collections.shuffle(free);
		Iterator<String> listed = free.iterator();
		Iterator<String> candidates = new Iterator<>() {
			@Override
			public boolean hasNext() {
				return true;
			}

			@Override
			public String next() {
				return listed.hasNext() ? listed.next() : madeUpName();
			}
		};
		AccountSkins.findAccounts(candidates, () -> findingNames, this::addFoundNames, this::nameSearchFinished);
	}

	private static String madeUpName() {
		ThreadLocalRandom random = ThreadLocalRandom.current();
		String start = NAME_STARTS[random.nextInt(NAME_STARTS.length)], end = NAME_ENDS[random.nextInt(NAME_ENDS.length)];
		return switch (random.nextInt(4)) {
			case 0 -> start + random.nextInt(100);
			case 1 -> end + random.nextInt(100);
			default -> start + end;
		};
	}

	private void addFoundNames(List<String> found) {
		if (!findingNames) return;
		List<String> wanted = wantedNames();
		Set<String> taken = new HashSet<>();
		for (String name : wanted) taken.add(name.toLowerCase(Locale.ROOT));
		// Real players here already have their names
		taken.add(mc.getUser().getName().toLowerCase(Locale.ROOT));
		if (mc.getConnection() != null) {
			for (PlayerInfo entry : mc.getConnection().getOnlinePlayers()) taken.add(entry.getProfile().name().toLowerCase(Locale.ROOT));
		}
		for (String name : found) {
			if (wanted.size() < namesGoal && taken.add(name.toLowerCase(Locale.ROOT))) {
				wanted.add(name);
				if (fillingText) textNames.add(name.toLowerCase(Locale.ROOT));
			}
		}
		names.set(String.join(", ", wanted));
		if (wanted.size() >= namesGoal) findingNames = false;
	}

	private void nameSearchFinished(boolean reachedGoal) {
		finderRunning = false;
		if (!reachedGoal && findingNames) ChatUtil.info("Couldn't find enough real accounts, Mojang stopped answering. Got " + parsedNames().size() + " of " + namesGoal + " fake players");
		else if (announceFound && reachedGoal && parsedNames().size() >= namesGoal) ChatUtil.info("Added them all: " + parsedNames().size() + " fake players");
		findingNames = false;
		announceFound = false;
		fillingText = false;
	}

	public void stopFormation() {
		formation.set(FakeFormations.Shape.NONE);
	}

	/** Starts the formation again around you, facing the way you are. */
	public void moveFormationHere() {
		formationCenter = null;
		row = null;
		slotsFor = null;
	}

	public int fakeCount() {
		return fakes.size();
	}

	/** The fake players standing in the world right now. */
	public List<RemotePlayer> fakeEntities() {
		List<RemotePlayer> entities = new ArrayList<>();
		if (!isEnabled()) return entities;
		for (Fake fake : fakes) {
			if (fake.entity != null && !fake.entity.isDeadOrDying()) entities.add(fake.entity);
		}
		return entities;
	}

	/** Whether the entity with this id is one of the fake players. */
	public boolean isFake(int entityId) {
		if (!isEnabled()) return false;
		for (Fake fake : fakes) {
			if (fake.entity != null && fake.entity.getId() == entityId) return true;
		}
		return false;
	}

	/** What's running, to show in the maker. */
	public String formationName() {
		if (formation.is(FakeFormations.Shape.CUSTOM)) return customFormation.get();
		return FakeFormations.displayName(formation.get());
	}

	private void tickCrowd(Fake fake) {
		fake.wanderer.tick(fake.entity, mc.level, fake.home, wanderRadius.get(), mc.level.players(), other -> {
			if (crowdChat.get()) say(fake, greetMessages.get(), other);
			// Another fake player stops to look and says hi back
			Fake them = fakeOf(other);
			if (them == null) return;
			them.wanderer.lookAt(fake.entity, LISTEN_TICKS);
			them.replyTo = fake.entity;
			them.replyTicks = MIN_REPLY_TICKS + ThreadLocalRandom.current().nextInt(REPLY_TICKS_RANGE);
		});
		if (fake.replyTo != null && --fake.replyTicks <= 0) {
			if (crowdChat.get() && !fake.replyTo.isRemoved()) say(fake, greetMessages.get(), fake.replyTo);
			fake.replyTo = null;
		}
		if (!crowdChat.get()) return;
		long now = System.currentTimeMillis();
		if (now >= fake.nextChat) {
			if (fake.nextChat != 0) say(fake, crowdMessages.get(), withWhom(fake));
			// Spread out, so they don't all talk at once
			fake.nextChat = now + (long) (crowdChatEvery.get() * (0.5 + ThreadLocalRandom.current().nextDouble()) * 1000);
		}
	}

	/** Who a fake player is talking to, or else whoever's closest; null if it's alone. */
	private Player withWhom(Fake fake) {
		Player talkingTo = fake.wanderer.talkingTo();
		if (talkingTo != null) return talkingTo;
		Player best = null;
		double bestDistance = CHAT_NEAR * CHAT_NEAR;
		for (Player player : mc.level.players()) {
			if (player == fake.entity || player.getUUID().equals(fake.profile.id())) continue;
			double distance = player.distanceToSqr(fake.entity);
			if (distance < bestDistance) {
				bestDistance = distance;
				best = player;
			}
		}
		return best;
	}

	/** Shows a random line as a chat message from {@code fake}. Only in your chat, and never sent to the server. */
	private void say(Fake fake, String lines, Player to) {
		List<String> usable = new ArrayList<>();
		for (String line : lines.split(";")) {
			if (!line.isBlank() && (to != null || !line.contains("{player}"))) usable.add(line.trim());
		}
		if (usable.isEmpty()) return;
		String line = usable.get(ThreadLocalRandom.current().nextInt(usable.size()));
		if (to != null) line = line.replace("{player}", to.getGameProfile().name());
		Mc.addChat(Component.literal("<").append(displayName(fake.name)).append("> " + line));
	}

	/** The Names setting: no blanks or repeats. A copy, for changing. */
	private List<String> wantedNames() {
		return new ArrayList<>(parsedNames());
	}

	private List<String> parsedNames() {
		if (names.get().equals(namesParsedFrom)) return namesParsed;
		namesParsedFrom = names.get();
		List<String> parsed = new ArrayList<>();
		Set<String> seen = new HashSet<>();
		for (String part : namesParsedFrom.split(",")) {
			String trimmed = part.trim();
			if (!trimmed.isEmpty() && seen.add(trimmed.toLowerCase(Locale.ROOT))) parsed.add(trimmed);
		}
		namesParsed = List.copyOf(parsed);
		return namesParsed;
	}

	/** The names on fake players right now, which Server Name Protect leaves for them. */
	public List<String> activeNames() {
		return isEnabled() ? parsedNames() : List.of();
	}

	private static boolean containsIgnoreCase(List<String> list, String name) {
		for (String other : list) {
			if (other.equalsIgnoreCase(name)) return true;
		}
		return false;
	}

	/** Spawns everyone: next to you if {@code here}, or else back where they last were in this world, if they've been. */
	private void spawnAll(boolean here) {
		despawnAll();
		nextId = FIRST_ENTITY_ID;
		spawned = true;
		spawnedIn = mc.level;
		syncedFrom = names.get();
		moveFormationHere();
		String world = WaypointManager.currentWorld();
		placesKey = world.equals("unknown") ? null : world + "|" + WaypointManager.currentDimension();
		com.google.gson.JsonObject saved = here || placesKey == null ? null : places().getAsJsonObject(placesKey);
		List<String> missing = wantedNames();
		if (saved != null) {
			missing.removeIf(name -> restore(name, saved.getAsJsonObject("fakes").getAsJsonObject(name.toLowerCase(Locale.ROOT))));
			if (saved.has("formation") && missing.size() < wantedNames().size()) restoreFormation(saved.getAsJsonObject("formation"));
		}
		spawnAround(missing);
	}

	private com.google.gson.JsonObject places() {
		if (places == null || !savedPlaces.get().equals(placesParsedFrom)) {
			placesParsedFrom = savedPlaces.get();
			try {
				places = com.google.gson.JsonParser.parseString(placesParsedFrom).getAsJsonObject();
			} catch (RuntimeException e) {
				places = new com.google.gson.JsonObject();
			}
		}
		return places;
	}

	private boolean restore(String name, com.google.gson.JsonObject place) {
		if (place == null) return false;
		Fake fake = new Fake(name, nextId--);
		fake.spawnPos = new Vec3(place.get("x").getAsDouble(), place.get("y").getAsDouble(), place.get("z").getAsDouble());
		fake.home = new Vec3(place.get("homeX").getAsDouble(), place.get("homeY").getAsDouble(), place.get("homeZ").getAsDouble());
		fake.ringAngle = place.get("ring").getAsDouble();
		fakes.add(fake);
		fakesById.put(fake.profile.id(), fake);
		spawn(fake, fake.spawnPos, place.get("yaw").getAsFloat());
		return true;
	}

	private void restoreFormation(com.google.gson.JsonObject saved) {
		formationCenter = new Vec3(saved.get("x").getAsDouble(), saved.get("y").getAsDouble(), saved.get("z").getAsDouble());
		formationYaw = saved.get("yaw").getAsFloat();
		if (!saved.has("row")) return;
		row = saved.getAsJsonArray("row").asList().stream().mapToDouble(com.google.gson.JsonElement::getAsDouble).toArray();
		rowSpacing = saved.get("spacing").getAsDouble();
	}

	private static double round(double value) {
		return Math.round(value * 1000) / 1000.0;
	}

	/** Notes where everyone is, for the next time you're in this world. */
	private void rememberPlaces() {
		if (placesKey == null) return;
		com.google.gson.JsonObject before = places().getAsJsonObject(placesKey), now = new com.google.gson.JsonObject(), people = new com.google.gson.JsonObject();
		for (Fake fake : fakes) {
			String name = fake.name.toLowerCase(Locale.ROOT);
			com.google.gson.JsonObject old = before == null ? null : before.getAsJsonObject("fakes").getAsJsonObject(name);
			Vec3 pos = fake.entity == null || fake.landing ? fake.spawnPos : fake.entity.position();
			if (old != null && (fake.entity == null || fake.landing || Math.hypot(pos.x - old.get("x").getAsDouble(), pos.z - old.get("z").getAsDouble()) < MOVED
				&& Math.abs(Mth.wrapDegrees(fake.entity.getYRot() - old.get("yaw").getAsFloat())) < TURNED)) {
				people.add(name, old);
				continue;
			}
			com.google.gson.JsonObject place = new com.google.gson.JsonObject();
			place.addProperty("x", round(pos.x));
			place.addProperty("y", round(pos.y));
			place.addProperty("z", round(pos.z));
			place.addProperty("yaw", round(fake.entity == null ? fake.spawnYaw : fake.entity.getYRot()));
			place.addProperty("homeX", round(fake.home.x));
			place.addProperty("homeY", round(fake.home.y));
			place.addProperty("homeZ", round(fake.home.z));
			place.addProperty("ring", round(fake.ringAngle));
			people.add(name, place);
		}
		now.add("fakes", people);
		if (formationCenter != null) {
			com.google.gson.JsonObject shape = new com.google.gson.JsonObject();
			shape.addProperty("x", round(formationCenter.x));
			shape.addProperty("y", round(formationCenter.y));
			shape.addProperty("z", round(formationCenter.z));
			shape.addProperty("yaw", round(formationYaw));
			if (row != null) {
				com.google.gson.JsonArray taken = new com.google.gson.JsonArray();
				for (double place : row) taken.add(round(place));
				shape.add("row", taken);
				shape.addProperty("spacing", round(rowSpacing));
			}
			now.add("formation", shape);
		}
		if (!now.equals(before)) {
			places().add(placesKey, now);
			writePlaces();
		}
		// Settings are otherwise only written when the game closes properly. A crowd is always moving, so that waits for then
		long time = System.currentTimeMillis();
		if (placesUnsaved && !crowd.get() && time - placesSavedAt > PLACES_SAVE_MILLIS) {
			placesUnsaved = false;
			placesSavedAt = time;
			FemboyWare.getConfig().save();
		}
	}

	private void writePlaces() {
		placesParsedFrom = places.toString();
		savedPlaces.set(placesParsedFrom);
		placesUnsaved = true;
	}

	/** Taken off the list, so if it's ever added again it starts next to you, not where it stood before. */
	private void forgetPlace(String name) {
		for (var world : places().entrySet()) world.getValue().getAsJsonObject().getAsJsonObject("fakes").remove(name.toLowerCase(Locale.ROOT));
		writePlaces();
	}

	/** Brings the fake players in line with an edited Names setting, leaving the ones still listed alone. */
	private void sync() {
		syncedFrom = names.get();
		slotsFor = null;
		List<String> wanted = wantedNames();
		for (Iterator<Fake> iterator = fakes.iterator(); iterator.hasNext(); ) {
			Fake fake = iterator.next();
			if (containsIgnoreCase(wanted, fake.name)) continue;
			despawn(fake);
			forgetPlace(fake.name);
			iterator.remove();
			fakesById.remove(fake.profile.id());
		}
		List<String> missing = new ArrayList<>();
		for (String name : wanted) {
			boolean exists = false;
			for (Fake fake : fakes) exists |= fake.name.equalsIgnoreCase(name);
			if (!exists) missing.add(name);
		}
		spawnAround(missing);
	}

	/** One goes where you're standing, and several go in a ring around you. A crowd always goes on the circle it wanders in. */
	private void spawnAround(List<String> toSpawn) {
		Vec3 center = mc.player.position();
		float yaw = mc.player.getYRot();
		double radius = Math.max(2, toSpawn.size() * 0.5);
		for (int i = 0; i < toSpawn.size(); i++) {
			double angle = Math.PI * 2 * i / toSpawn.size();
			Fake fake = new Fake(toSpawn.get(i), nextId--);
			fake.spawnPos = toSpawn.size() == 1 ? center : center.add(Math.cos(angle) * radius, 0, Math.sin(angle) * radius);
			fake.home = center;
			fake.ringAngle = angle;
			fakes.add(fake);
			fakesById.put(fake.profile.id(), fake);
			spawn(fake, spawnSpot(fake), yaw);
		}
	}

	private Vec3 spawnSpot(Fake fake) {
		Vec3 spot = formationSpot(fake);
		if (spot != null) return spot;
		if (!crowd.get()) return fake.spawnPos;
		double radius = wanderRadius.get();
		return fake.home.add(Math.cos(fake.ringAngle) * radius, 0, Math.sin(fake.ringAngle) * radius);
	}

	/** Handles {@code .fp <add|random|crowd|formation|maker|text|remove|list|clear>}. */
	public void command(String[] args) {
		String action = args.length > 1 ? args[1].toLowerCase(Locale.ROOT) : "list";
		List<String> wanted = wantedNames();
		switch (action) {
			case "add", "spawn" -> {
				if (args.length < 3) {
					ChatUtil.info("Usage: " + CommandManager.PREFIX + "fp add <names>");
					return;
				}
				for (int i = 2; i < args.length; i++) {
					String name = args[i].replace(",", "");
					if (!name.isEmpty() && !containsIgnoreCase(wanted, name)) wanted.add(name);
				}
				names.set(String.join(", ", wanted));
				if (!isEnabled()) setEnabled(true);
				ChatUtil.info(wanted.size() + (wanted.size() == 1 ? " fake player" : " fake players"));
			}
			case "random", "rand" -> {
				boolean all = args.length > 2 && args[2].equalsIgnoreCase("all");
				List<String> free = FemboyWare.getModules().get(NameProtectModule.class).unusedFakeNames();
				free.removeIf(name -> containsIgnoreCase(wanted, name));
				int count = 1;
				if (args.length > 2) {
					try {
						count = all ? free.size() : Integer.parseInt(args[2]);
					} catch (NumberFormatException e) {
						ChatUtil.info("Usage: " + CommandManager.PREFIX + "fp random [how many|all]");
						return;
					}
				}
				if (count <= 0) {
					ChatUtil.info(all ? "Every name in Name Protect's Fake Names is taken" : "Usage: " + CommandManager.PREFIX + "fp random [how many|all]");
					return;
				}
				if (!isEnabled()) setEnabled(true);
				addFakesUpTo(wanted.size() + count, true);
				ChatUtil.info("Looking up " + count + " real " + (count == 1 ? "account" : "accounts") + "...");
			}
			case "crowd" -> {
				crowd.set(args.length > 2 ? args[2].equalsIgnoreCase("on") : !crowd.get());
				ChatUtil.info(crowd.get() ? "Fake players are hanging out" : "Fake players are standing still");
			}
			case "formation", "form" -> {
				String choice = args.length > 2 ? args[2].toLowerCase(Locale.ROOT) : "list";
				switch (choice) {
					case "off", "none", "stop" -> {
						stopFormation();
						ChatUtil.info("Fake players broke formation");
					}
					case "here" -> {
						moveFormationHere();
						ChatUtil.info("Moved the formation to you");
					}
					case "list" -> {
						List<String> all = new ArrayList<>();
						for (FakeFormations.Shape shape : FakeFormations.Shape.values()) {
							if (FakeFormations.builtIn(shape.name()) != null) all.add(shape.name().toLowerCase(Locale.ROOT));
						}
						all.addAll(customFormations().keySet());
						ChatUtil.info("Formations: " + String.join(", ", all));
					}
					default -> ChatUtil.info(useFormation(args[2]) ? "Formation: " + formationName() : "No formation called \"" + args[2] + "\". Try " + CommandManager.PREFIX + "fp formation list");
				}
			}
			case "text", "spell" -> {
				String text = String.join(" ", List.of(args).subList(Math.min(2, args.length), args.length));
				ChatUtil.info(spellText(text) ? "Spelling \"" + text + "\" with " + FakeFormations.textCells(text).size() + " fake players" : "Usage: " + CommandManager.PREFIX + "fp text <words>  (letters, numbers and ! ? . , - : ')");
			}
			// The chat screen closes after sending, so open once that's done
			case "maker" -> mc.schedule(() -> Mc.setScreen(new FormationMakerScreen(this)));
			case "remove", "del", "delete" -> {
				if (args.length < 3) {
					ChatUtil.info("Usage: " + CommandManager.PREFIX + "fp remove <names>");
					return;
				}
				findingNames = false;
				for (int i = 2; i < args.length; i++) {
					String name = args[i];
					wanted.removeIf(other -> other.equalsIgnoreCase(name));
				}
				names.set(String.join(", ", wanted));
				ChatUtil.info(wanted.size() + (wanted.size() == 1 ? " fake player left" : " fake players left"));
			}
			case "clear" -> {
				findingNames = false;
				names.set("");
				ChatUtil.info("Removed all the fake players");
			}
			case "list" -> ChatUtil.info(wanted.isEmpty() ? "No fake players yet. Add some with " + CommandManager.PREFIX + "fp add <names>"
				: "Fake players (" + wanted.size() + "): " + String.join(", ", wanted));
			case "rank" -> rankCommand(args);
			// .fp media [names|all] and .fp media off [names|all]: short for .fp rank media and .fp rank none
			case "media" -> {
				boolean off = args.length > 2 && args[2].equalsIgnoreCase("off");
				List<String> rankArgs = new ArrayList<>(List.of("fp", "rank", off ? "none" : "media"));
				rankArgs.addAll(List.of(args).subList(Math.min(off ? 3 : 2, args.length), args.length));
				rankCommand(rankArgs.toArray(String[]::new));
			}
			case "money", "bal", "balance" -> moneyCommand(args);
			case "skin", "skins" -> skinCommand(args);
			case "armor", "armour", "gear" -> {
				String what = args.length > 2 ? args[2].toLowerCase(Locale.ROOT) : "";
				if (what.equals("reset") || what.equals("set")) resetGear();
				else ChatUtil.info(savedGear.get().isBlank() ? "No gear saved yet: they'll copy yours when they spawn. " + CommandManager.PREFIX + "fp armor reset copies it now"
					: "Fake players keep their saved gear. " + CommandManager.PREFIX + "fp armor reset gives them what you're wearing now");
			}
			default -> ChatUtil.info("Usage: " + CommandManager.PREFIX + "fp <add|random|crowd|formation|maker|text|rank|media|money|skin|armor|remove|list|clear> [names]");
		}
	}

	private void rankCommand(String[] args) {
		String usage = "Usage: " + CommandManager.PREFIX + "fp rank <staff|media|none> [names|all], or " + CommandManager.PREFIX + "fp rank copy <staff|media> <player>";
		if (args.length < 3) {
			ChatUtil.info(usage);
			return;
		}
		String what = args[2].toLowerCase(Locale.ROOT);
		if (what.equals("copy")) {
			Rank target = args.length > 3 ? parseRank(args[3]) : null;
			if (target == null || target == Rank.NONE || args.length < 5) {
				ChatUtil.info("Usage: " + CommandManager.PREFIX + "fp rank copy <staff|media> <player>  (someone online with that rank)");
				return;
			}
			copyRank(target, args[4]);
			return;
		}
		Rank chosen = parseRank(what);
		if (chosen == null) {
			ChatUtil.info(usage);
			return;
		}
		Map<String, Rank> given = rankMap();
		if (args.length < 4 || args[3].equalsIgnoreCase("all")) {
			rank.set(chosen);
			given.clear();
			ChatUtil.info(chosen == Rank.NONE ? "Fake players have no rank" : "Every fake player is " + rankName(chosen));
		} else {
			List<String> named = new ArrayList<>();
			for (int i = 3; i < args.length; i++) {
				String name = args[i].replace(",", "");
				if (name.isEmpty()) continue;
				given.put(name.toLowerCase(Locale.ROOT), chosen);
				named.add(name);
			}
			ChatUtil.info(String.join(", ", named) + (named.size() == 1 ? " is " : " are ") + (chosen == Rank.NONE ? "unranked" : rankName(chosen)));
			if (chosen != Rank.STAFF) {
				named.removeIf(name -> !AntiVanishModule.onStaffList(name));
				if (!named.isEmpty()) ChatUtil.info(String.join(", ", named) + " still shows as staff: on Anti Vanish's staff list");
			}
		}
		saveRankMap(given);
	}

	private static Rank parseRank(String text) {
		return switch (text.toLowerCase(Locale.ROOT)) {
			case "staff", "s" -> Rank.STAFF;
			case "media", "m" -> Rank.MEDIA;
			case "none", "off", "clear", "n" -> Rank.NONE;
			default -> null;
		};
	}

	private static String rankName(Rank rank) {
		return rank == Rank.STAFF ? "staff" : "media";
	}

	/** Copies how a real online player's name looks in the tab list, rank and colours and all, as the template for {@code target}. */
	private void copyRank(Rank target, String playerName) {
		if (mc.getConnection() == null) {
			ChatUtil.info("Join a server first");
			return;
		}
		PlayerInfo found = null;
		for (PlayerInfo entry : mc.getConnection().getOnlinePlayers()) {
			if (entry.getProfile().name().equalsIgnoreCase(playerName) && !fakesById.containsKey(entry.getProfile().id())) found = entry;
		}
		if (found == null) {
			ChatUtil.info(playerName + " isn't online here");
			return;
		}
		String realName = found.getProfile().name();
		Component shown = found.getTabListDisplayName() != null ? found.getTabListDisplayName()
			: PlayerTeam.formatNameForTeam(found.getTeam(), Component.literal(realName));
		String template = LegacyText.write(shown);
		int at = template.toLowerCase(Locale.ROOT).indexOf(realName.toLowerCase(Locale.ROOT));
		if (at < 0) {
			ChatUtil.info("Couldn't find " + realName + "'s name in how the tab list shows them");
			return;
		}
		template = template.substring(0, at) + "{name}" + template.substring(at + realName.length());
		if (template.replaceAll("&(#[0-9a-fA-F]{6}|.)", "").trim().equals("{name}")) {
			ChatUtil.info(realName + " has no rank showing in the tab list here");
			return;
		}
		(target == Rank.STAFF ? staffTag : mediaTag).set(template);
		Mc.addChat(Component.literal("[" + dev.femboyware.module.theme.BrandingModule.name() + "] " + EnumSetting.prettify(target.name()) + " now looks like: ").append(ranked(template, "Name")));
	}

	private Map<String, Rank> rankMap() {
		Map<String, Rank> map = new HashMap<>();
		for (String pair : ranks.get().split(",")) {
			int eq = pair.indexOf('=');
			if (eq <= 0) continue;
			Rank parsed = parseRank(pair.substring(eq + 1).trim());
			if (parsed != null) map.put(pair.substring(0, eq).trim().toLowerCase(Locale.ROOT), parsed);
		}
		return map;
	}

	private void saveRankMap(Map<String, Rank> map) {
		List<String> pairs = new ArrayList<>();
		map.forEach((name, given) -> pairs.add(name + "=" + given.name().toLowerCase(Locale.ROOT)));
		ranks.set(String.join(",", pairs));
	}

	/** The rank template for a fake player's name, or empty if it has none. */
	private String tagFor(String name) {
		// Named after someone on Anti Vanish's staff list: always staff
		if (AntiVanishModule.onStaffList(name)) return staffTag.get();
		Rank given = rankMap().getOrDefault(name.toLowerCase(Locale.ROOT), rank.get());
		return switch (given) {
			case STAFF -> staffTag.get();
			case MEDIA -> mediaTag.get().equals(DEFAULT_MEDIA_TAG) && !seenMediaTag.get().isEmpty() ? seenMediaTag.get() : mediaTag.get();
			case NONE -> "";
		};
	}

	/** Remembers how the server really shows media, from the first scoreboard team with the badge. */
	private void findMediaBadge() {
		if (!seenMediaTag.get().isEmpty() || mc.level == null) return;
		for (PlayerTeam team : mc.level.getScoreboard().getPlayerTeams()) {
			if (!team.getPlayerPrefix().getString().contains(MEDIA_BADGE)) continue;
			seenMediaTag.set(LegacyText.write(PlayerTeam.formatNameForTeam(team, Component.literal("{name}"))));
			return;
		}
	}

	/** Remembers how the server draws real players' nametags (text displays riding them), so fake ones look the same. */
	private void findNametagLook() {
		if (mc.level == null) return;
		for (Entity entity : mc.level.entitiesForRendering()) {
			if (!(entity instanceof Display.TextDisplay display) || display.renderState() == null || display.textRenderState() == null) continue;
			Player owner = NametagsModule.serverNametagOwner(display);
			if (owner == null || fakesById.containsKey(owner.getUUID()) || !owner.onGround() || owner.getPose() != Pose.STANDING || owner.getScale() != 1) continue;
			// Something else floating over them, like a chat bubble
			if (!display.textRenderState().text().getString().contains(owner.getGameProfile().name())) continue;
			var transformation = display.renderState().transformation().get(1);
			//? if >=26.1 {
			/*float raised = transformation.translation().y(), scale = transformation.scale().y();
			*///?} else {
			float raised = transformation.getTranslation().y(), scale = transformation.getScale().y();
			//?}
			float bottom = (float) (display.getY() - owner.getY()) + raised;
			if (bottom < 1 || bottom > 4 || scale < 0.1f || scale > 5) continue;
			String look = new TagLook(bottom, scale, display.textRenderState().flags(), display.textRenderState().backgroundColor().get(1), (byte) display.textRenderState().textOpacity().get(1),
				display.renderState().brightnessOverride(), display.renderState().billboardConstraints().ordinal()).write();
			if (!look.equals(seenNametag.get())) seenNametag.set(look);
			return;
		}
	}

	/** Gives a fake player with a balance the server's kind of nametag. One riding it also hides the vanilla label, the same as on real players. */
	private void tickNametag(Fake fake) {
		if (fake.entity == null || fake.moneyLine == null || fake.entity.level() != mc.level) {
			removeNametag(fake);
			return;
		}
		if (fake.nametag != null && (fake.nametag.isRemoved() || fake.nametag.getVehicle() != fake.entity)) removeNametag(fake);
		boolean fresh = fake.nametag == null;
		if (fresh) {
			fake.nametag = new Display.TextDisplay(EntityType.TEXT_DISPLAY, mc.level);
			fake.nametag.setId(fake.id + TAG_ID_OFFSET);
			fake.nametagFor = null;
		}
		String showing = fake.shownTag + "\n" + fake.shownMoney + "\n" + seenNametag.get();
		if (!showing.equals(fake.nametagFor)) {
			fake.nametagFor = showing;
			TagLook look = TagLook.read(seenNametag.get());
			fake.nametag.setText(Component.empty().append(displayName(fake.name)).append("\n").append(fake.moneyLine));
			fake.nametag.setFlags(look.flags);
			fake.nametag.setBackgroundColor(look.background);
			fake.nametag.setTextOpacity(look.opacity);
			fake.nametag.setBrightnessOverride(look.brightness == -1 ? null : Brightness.unpack(look.brightness));
			fake.nametag.setBillboardConstraints(Display.BillboardConstraints.values()[look.billboard]);
			fake.nametag.setTransformation(new Transformation(new Vector3f(0, (float) (look.bottom - RIDING_HEIGHT), 0), new Quaternionf(),
				new Vector3f(look.scale, look.scale, look.scale), new Quaternionf()));
		}
		if (fresh) {
			fake.nametag.snapTo(fake.entity.getX(), fake.entity.getY() + RIDING_HEIGHT, fake.entity.getZ(), 0, 0);
			mc.level.addEntity(fake.nametag);
			fake.nametag.startRiding(fake.entity, true, false);
		}
	}

	private void removeNametag(Fake fake) {
		if (fake.nametag == null) return;
		fake.nametag.stopRiding();
		if (mc.level != null && fake.nametag.level() == mc.level) mc.level.removeEntity(fake.nametag.getId(), Entity.RemovalReason.DISCARDED);
		fake.nametag = null;
	}

	/** {@link #moneys} read out, kept because every nametag asks each frame. */
	private Map<String, String> givenMoney = Map.of();
	private String givenMoneyFrom;
	/** {@link #skins} read out, kept for the same reason. */
	private Map<String, String> givenSkins = Map.of();
	private String givenSkinsFrom;

	private Map<String, String> moneyMap() {
		return pairs(moneys);
	}

	/** A setting's name=value pairs, by the name in lower case. */
	private static Map<String, String> pairs(StringSetting setting) {
		Map<String, String> map = new HashMap<>();
		for (String pair : setting.get().split(",")) {
			int eq = pair.indexOf('=');
			if (eq > 0) map.put(pair.substring(0, eq).trim().toLowerCase(Locale.ROOT), pair.substring(eq + 1).trim());
		}
		return map;
	}

	private void tickMoney() {
		Map<String, String> given = money.get() ? moneyMap() : Map.of();
		for (Fake fake : fakes) {
			String amount = money.get() ? given.getOrDefault(fake.name.toLowerCase(Locale.ROOT), moneyAmount.get()) : null;
			if (java.util.Objects.equals(amount, fake.shownMoney)) continue;
			fake.shownMoney = amount;
			String text = amount == null ? null : readMoney(amount);
			// Half-typed in the settings: leave the old one up
			if (amount != null && text == null) continue;
			fake.moneyLine = text == null ? null : LegacyText.parse("&#00ff00$ &f" + text);
		}
	}

	/** An amount like 50k or 1,500,000 the way DonutSMP shows it (50K, 1.5M), or null if it isn't one. */
	private static String readMoney(String text) {
		try {
			double amount = ServerLarpModule.parseMoney(text);
			return Double.isFinite(amount) && amount >= 0 ? ServerLarpModule.shortMoney(amount) : null;
		} catch (NumberFormatException e) {
			return null;
		}
	}

	private void moneyCommand(String[] args) {
		List<String> named = new ArrayList<>();
		for (int i = 2; i < args.length; i++) {
			// 5,000 keeps its comma, "Mia, Dream" doesn't
			String word = args[i].replaceAll("^,+|,+$", "");
			if (!word.isEmpty()) named.add(word);
		}
		String what = named.isEmpty() ? "" : named.getFirst().toLowerCase(Locale.ROOT);
		if (named.size() == 1 && (what.equals("on") || what.equals("off"))) {
			money.set(what.equals("on"));
			ChatUtil.info(money.get() ? "Fake players show their money" : "Fake players don't show money");
			return;
		}
		Map<String, String> given = moneyMap();
		if (what.equals("reset") || what.equals("off")) {
			named.removeFirst();
			if (named.isEmpty() || named.getFirst().equalsIgnoreCase("all")) given.clear();
			else named.forEach(name -> given.remove(name.toLowerCase(Locale.ROOT)));
			setMoneys(given);
			ChatUtil.info(given.isEmpty() ? "Nobody has a balance of their own any more" : String.join(", ", named) + (named.size() == 1 ? " has" : " have") + " their usual balance again");
			return;
		}
		// The amount can go first or last: .fp money 5m Mia, or .fp money Mia 5m
		if (named.size() > 1 && !what.equals("random") && readMoney(what) == null) what = named.removeLast().toLowerCase(Locale.ROOT);
		else if (!named.isEmpty()) named.removeFirst();
		boolean random = what.equals("random");
		String amount = random ? null : readMoney(what);
		if (!random && amount == null) {
			ChatUtil.info("Usage: " + CommandManager.PREFIX + "fp money <amount|random> [names|all], " + CommandManager.PREFIX + "fp money reset [names], or " + CommandManager.PREFIX + "fp money <on|off>");
			return;
		}
		List<String> wanted = wantedNames();
		boolean all = named.isEmpty() || named.getFirst().equalsIgnoreCase("all");
		if (all) {
			// Every fake one: real players keep what they were given
			named.clear();
			wanted.forEach(name -> given.remove(name.toLowerCase(Locale.ROOT)));
			if (random) named.addAll(wanted);
			else moneyAmount.set(amount);
		}
		// Random goes from about 1K to 100M, as many small balances as big ones
		for (String name : named) given.put(name.toLowerCase(Locale.ROOT), random
			? ServerLarpModule.shortMoney(Math.pow(10, ThreadLocalRandom.current().nextDouble(3, 8))) : amount);
		setMoneys(given);
		if (all || named.stream().anyMatch(name -> containsIgnoreCase(wanted, name))) money.set(true);
		String who = all ? "Every fake player" : String.join(", ", named);
		ChatUtil.info(who + (all || named.size() == 1 ? " has " : " have ") + (random ? "a random balance" : "$" + amount));
		if (!all) warnIfNotHere(named, wanted);
	}

	private void setMoneys(Map<String, String> given) {
		setPairs(moneys, given);
	}

	private static void setPairs(StringSetting setting, Map<String, String> given) {
		List<String> pairs = new ArrayList<>();
		given.forEach((name, value) -> pairs.add(name + "=" + value));
		setting.set(String.join(",", pairs));
	}

	/** {@code .fp skin <names|all> <account|me|reset>}; with no names it's everyone, and reset can go first too. */
	private void skinCommand(String[] args) {
		List<String> named = new ArrayList<>();
		for (int i = 2; i < args.length; i++) {
			for (String word : args[i].split(",")) if (!word.isEmpty()) named.add(word);
		}
		if (named.isEmpty()) {
			ChatUtil.info("Usage: " + CommandManager.PREFIX + "fp skin <names|all> <account|me|reset>, like " + CommandManager.PREFIX + "fp skin Mia Dream");
			return;
		}
		boolean resetFirst = isReset(named.getFirst());
		String account = resetFirst ? named.removeFirst() : named.removeLast();
		boolean reset = isReset(account);
		if (account.equalsIgnoreCase("me")) account = mc.getUser().getName();
		if (!reset && !account.matches("\\w{1,16}")) {
			ChatUtil.info("\"" + account + "\" can't be a Minecraft name");
			return;
		}
		List<String> wanted = wantedNames();
		boolean all = named.isEmpty() || named.getFirst().equalsIgnoreCase("all");
		Map<String, String> given = pairs(skins);
		if (all && reset) {
			setPairs(skins, Map.of());
			ChatUtil.info("Everyone has their own skin again");
			return;
		}
		// Everyone means every fake one; real players have to be named
		List<String> targets = all ? wanted : named;
		if (targets.isEmpty()) {
			ChatUtil.info("No fake players yet. Add some with " + CommandManager.PREFIX + "fp add <names>, or name a real player");
			return;
		}
		for (String name : targets) {
			if (reset) given.remove(name.toLowerCase(Locale.ROOT));
			else given.put(name.toLowerCase(Locale.ROOT), account);
		}
		setPairs(skins, given);
		String who = all ? "Every fake player" : String.join(", ", targets);
		boolean one = all || targets.size() == 1;
		ChatUtil.info(who + (reset ? (one ? " has" : " have") + " their own skin again" : (one ? " wears " : " wear ") + account + "'s skin"));
		if (!all && !reset) warnIfNotHere(named, wanted);
	}

	/** Points out names that are neither fake players nor online, which are probably typos. */
	private void warnIfNotHere(List<String> named, List<String> wanted) {
		if (mc.getConnection() == null) return;
		List<String> missing = new ArrayList<>(named);
		missing.removeIf(name -> containsIgnoreCase(wanted, name)
			|| mc.getConnection().getOnlinePlayers().stream().anyMatch(player -> player.getProfile().name().equalsIgnoreCase(name)));
		if (!missing.isEmpty()) ChatUtil.info(String.join(", ", missing) + (missing.size() == 1 ? " isn't" : " aren't") + " online right now, so check the spelling");
	}

	private static boolean isReset(String word) {
		return word.equalsIgnoreCase("reset") || word.equalsIgnoreCase("off") || word.equalsIgnoreCase("none");
	}

	/** Whose skin this fake or real player was given, or null if they wear their own. */
	public String givenSkin(String name) {
		if (skins.get().isEmpty()) return null;
		if (!skins.get().equals(givenSkinsFrom)) {
			givenSkinsFrom = skins.get();
			givenSkins = pairs(skins);
		}
		return givenSkins.get(name.toLowerCase(Locale.ROOT));
	}

	/** The skin to put on a fake player, or null while it loads or if it should have a default one. */
	private PlayerSkin wornSkin(Fake fake) {
		PlayerSkin given = givenSkinTextures(fake.name);
		if (given != null) return given;
		return accountSkins.get() ? AccountSkins.get(fake.name) : null;
	}

	/** Set while looking at somebody's own skin, so two players given each other's don't go round in circles. */
	private boolean ownSkinsOnly;

	/** The skin given to a fake or real player, or null if there's none or it's still loading. */
	private PlayerSkin givenSkinTextures(String name) {
		String given = givenSkin(name);
		if (given == null || ownSkinsOnly) return null;
		PlayerSkin account = AccountSkins.get(given);
		if (account != null) return account;
		// Not a real account, or not loaded yet: somebody here by that name has a skin already
		PlayerInfo online = mc.getConnection() == null ? null : mc.getConnection().getPlayerInfo(given);
		if (online == null) return null;
		ownSkinsOnly = true;
		try {
			return online.getSkin();
		} finally {
			ownSkinsOnly = false;
		}
	}

	/** Called from PlayerListEntryMixin, for real players' bodies and tab list rows: the skin you gave them, whether or not Fake Player is on. */
	public PlayerSkin withGivenSkin(String name, PlayerSkin textures) {
		PlayerSkin given = givenSkinTextures(name);
		return given != null ? given : textures;
	}

	/**
	 * Called from TextDisplayRendererMixin: a real player's nametag with the balance you gave them, on
	 * your screen only and whether or not Fake Player is on. The same text if you didn't, or it isn't one.
	 */
	public Component withGivenMoney(Display.TextDisplay display, Component text) {
		if (moneys.get().isEmpty() || !text.getString().contains("$")) return text;
		Player owner = NametagsModule.serverNametagOwner(display);
		if (owner == null || fakesById.containsKey(owner.getUUID())) return text;
		if (!moneys.get().equals(givenMoneyFrom)) {
			givenMoneyFrom = moneys.get();
			givenMoney = moneyMap();
		}
		String amount = givenMoney.get(owner.getGameProfile().name().toLowerCase(Locale.ROOT));
		Component swapped = amount == null ? null : ScoreboardEditModule.swapDollars(text, amount);
		return swapped == null ? text : swapped;
	}

	private static MutableComponent ranked(String template, String name) {
		return LegacyText.parse(template.contains("{name}") ? template.replace("{name}", name) : template + name);
	}

	/** A fake player's name with its rank, or plain if it has none. */
	private Component displayName(String name) {
		String tag = tagFor(name);
		return tag.isEmpty() ? Component.literal(name) : ranked(tag, name);
	}

	/** Called from PlayerEntityMixin: what's shown above a fake player's head. */
	public Component nametag(Player player, Component original) {
		if (!isEnabled()) return original;
		Fake fake = fakesById.get(player.getUUID());
		if (fake == null) return original;
		String tag = fake.shownTag;
		return tag.isEmpty() ? original : ranked(tag, fake.name);
	}

	/** For Client Sync: whether fake players wear the skins of the accounts they're named after. */
	public boolean usesAccountSkins() {
		return accountSkins.get();
	}

	/** Called from AbstractClientPlayerEntityMixin: a fake player wears the skin it was given, or that of the account with its name. */
	public PlayerSkin skinFor(AbstractClientPlayer player, PlayerSkin textures) {
		if (!isEnabled()) return textures;
		Fake fake = fakesById.get(player.getUUID());
		PlayerSkin account = fake == null ? null : wornSkin(fake);
		return account != null ? account : textures;
	}

	/** Called from PlayerListHudMixin: the tab list's players, plus ours. */
	public Collection<PlayerInfo> withTabEntries(Collection<PlayerInfo> entries) {
		if (!isEnabled() || fakes.isEmpty()) return entries;
		List<PlayerInfo> all = new ArrayList<>(entries);
		for (Fake fake : fakes) all.add(fake.listEntry);
		return all;
	}

	/** Called from PlayerListEntryMixin: the skin for a fake player's tab list row, or null if this isn't one. */
	public PlayerSkin tabSkin(GameProfile profile) {
		Fake fake = fakesById.get(profile.id());
		if (fake == null) return null;
		PlayerSkin account = wornSkin(fake);
		return account != null ? account : DefaultPlayerSkin.get(profile);
	}

	@Override
	public void onPacketReceive(PacketEvent event) {
		if (event.getPacket() instanceof ClientboundExplodePacket packet) {
			mc.execute(() -> onExplosion(packet.center(), packet.radius()));
		}
	}

	/** Called from EntityMixin: pushing against a fake player moves you on the client alone, which servers correct with a teleport. */
	public boolean ignoresPush(Entity first, Entity second) {
		return isEnabled() && (fakeOf(first) != null || fakeOf(second) != null);
	}

	/** Called from the interaction manager mixin. Returns true when the attack was handled locally. */
	public boolean onAttack(Player attacker, Entity target) {
		Fake fake = fakeOf(target);
		if (!isEnabled() || fake == null) return false;
		RemotePlayer entity = fake.entity;
		// Read the charge before resetting it, as vanilla does; resetting first made every hit uncharged
		float progress = attacker.getAttackStrengthScale(0.5f);
		attacker.resetAttackStrengthTicker();
		if (entity.isDeadOrDying()) return true;

		// Mirrors PlayerEntity#attack; enchantment damage bonuses are server-side and not included
		DamageSource source = mc.level.damageSources().playerAttack(attacker);
		float damage = (float) attacker.getAttributeValue(Attributes.ATTACK_DAMAGE) * (0.2f + progress * progress * 0.8f);
		damage += attacker.getWeaponItem().getItem().getAttackDamageBonus(entity, damage, source);
		boolean crit = progress > 0.9f && attacker.fallDistance > 0 && !attacker.onGround() && !attacker.onClimbable()
			&& !attacker.isInWater() && !attacker.hasEffect(MobEffects.BLINDNESS) && !attacker.isPassenger() && !attacker.isSprinting();
		if (crit) {
			damage *= 1.5f;
			mc.particleEngine.createTrackingEmitter(entity, ParticleTypes.CRIT);
		}

		damage = CombatRules.getDamageAfterAbsorb(entity, damage, source, entity.getArmorValue(), (float) entity.getAttributeValue(Attributes.ARMOR_TOUGHNESS));
		damage = CombatRules.getDamageAfterMagicAbsorb(damage, getProtection(entity));
		playSound(entity, crit ? SoundEvents.PLAYER_ATTACK_CRIT : progress > 0.9f ? SoundEvents.PLAYER_ATTACK_STRONG : SoundEvents.PLAYER_ATTACK_WEAK);
		boolean sprintHit = progress > 0.9f && attacker.isSprinting();
		if (!entity.isDeadOrDying()) provoke(fake, attacker);
		if (damage(fake, damage, source) && !entity.isDeadOrDying()) {
			// Every hit pushes away from the attacker; a sprint hit or the knockback attribute adds a shove the way they face
			fake.wanderer.knockback(entity, mc.level, 0.4, attacker.getX() - entity.getX(), attacker.getZ() - entity.getZ());
			float extra = (float) attacker.getAttributeValue(Attributes.ATTACK_KNOCKBACK) + (sprintHit ? 1 : 0);
			if (extra > 0) {
				float yaw = attacker.getYRot() * Mth.DEG_TO_RAD;
				fake.wanderer.knockback(entity, mc.level, extra * 0.5, Mth.sin(yaw), -Mth.cos(yaw));
			}
		}
		if (sprintHit) {
			// As vanilla: a sprint hit costs the attacker their sprint and some speed
			attacker.setDeltaMovement(attacker.getDeltaMovement().multiply(0.6, 1, 0.6));
			attacker.setSprinting(false);
		}
		return true;
	}

	/**
	 * One tick of a fake player fighting back: it closes in and circles, and swings when it's in reach
	 * and its weapon's ready. While you're larping, a hit on you takes health off you (Server Larp
	 * does the damage, knockback and dying); otherwise it's just the swing.
	 */
	private void fight(Fake fake) {
		RemotePlayer entity = fake.entity;
		boolean inReach = fake.wanderer.tickFight(entity, mc.level, fake.angryAt);
		if (fake.swingCooldown > 0) fake.swingCooldown--;
		// Given all its hits back: it circles a moment longer, then goes idle
		if (!inReach || fake.swingCooldown > 0 || fake.hitsLeft == 0) return;
		ItemStack weapon = entity.getMainHandItem();
		float damage = attackDamage(weapon);
		boolean crit = fake.wanderer.falling();
		if (crit) {
			damage *= 1.5f;
			mc.particleEngine.createTrackingEmitter(fake.angryAt, ParticleTypes.CRIT);
		}
		entity.swing(net.minecraft.world.InteractionHand.MAIN_HAND);
		playSound(entity, crit ? SoundEvents.PLAYER_ATTACK_CRIT : SoundEvents.PLAYER_ATTACK_STRONG);
		if (fake.angryAt == mc.player) FemboyWare.getModules().get(dev.femboyware.module.utility.ServerLarpModule.class).hitByFake(entity, damage);
		// Swings as often as its weapon recharges, give or take, like someone timing their hits
		fake.swingCooldown = attackTicks(weapon) + ThreadLocalRandom.current().nextInt(4);
		if (fake.hitsLeft > 0 && --fake.hitsLeft == 0) fake.angryTicks = Math.min(fake.angryTicks, 15 + ThreadLocalRandom.current().nextInt(25));
	}

	/** With Fight Back on, it turns on whoever hit it: for one hit back, a random number, or a while. */
	private void provoke(Fake fake, Player attacker) {
		if (!fightBack.get()) return;
		ThreadLocalRandom random = ThreadLocalRandom.current();
		if (fake.angryAt != attacker || fake.hitsLeft == 0) {
			fake.hitsLeft = switch (fightHits.get()) {
				case ONE_HIT -> 1;
				case RANDOM_HITS -> {
					int low = Math.min(fightMin.getInt(), fightMax.getInt()), high = Math.max(fightMin.getInt(), fightMax.getInt());
					yield low + random.nextInt(high - low + 1);
				}
				case FOR_A_WHILE -> -1;
			};
		}
		fake.angryAt = attacker;
		// Long enough to give its hits back; for a while, it keeps at it a few seconds after your last hit
		fake.angryTicks = 100 + random.nextInt(60) + (fake.hitsLeft > 0 ? fake.hitsLeft * 30 : 0);
		fake.swingCooldown = Math.max(fake.swingCooldown, 6);
	}

	/**
	 * From Server Larp: one of your larp arrows hit a fake player. It takes the arrow's damage
	 * (less its armour), gets knocked back along the arrow, more with Punch, and turns on you.
	 */
	public void hitByArrow(Entity target, float damage, Player shooter, Entity arrow, Vec3 velocity, int punch) {
		Fake fake = fakeOf(target);
		if (!isEnabled() || fake == null || fake.entity.isDeadOrDying()) return;
		RemotePlayer entity = fake.entity;
		DamageSource source = arrow instanceof net.minecraft.world.entity.projectile.arrow.AbstractArrow shot
			? mc.level.damageSources().arrow(shot, shooter) : mc.level.damageSources().playerAttack(shooter);
		damage = CombatRules.getDamageAfterAbsorb(entity, damage, source, entity.getArmorValue(), (float) entity.getAttributeValue(Attributes.ARMOR_TOUGHNESS));
		damage = CombatRules.getDamageAfterMagicAbsorb(damage, getProtection(entity));
		if (damage(fake, damage, source) && !entity.isDeadOrDying()) {
			fake.wanderer.knockback(entity, mc.level, 0.4, -velocity.x, -velocity.z);
			if (punch > 0) fake.wanderer.knockback(entity, mc.level, punch * 0.6, -velocity.x, -velocity.z);
		}
		if (!entity.isDeadOrDying()) provoke(fake, shooter);
	}

	/** A fully charged hit with {@code weapon}: a fist's 1 plus the weapon's attack damage and Sharpness. */
	private static float attackDamage(ItemStack weapon) {
		float damage = 1;
		var modifiers = weapon.get(net.minecraft.core.component.DataComponents.ATTRIBUTE_MODIFIERS);
		if (modifiers != null) {
			for (var entry : modifiers.modifiers()) {
				if (entry.attribute().is(Attributes.ATTACK_DAMAGE) && entry.modifier().operation() == net.minecraft.world.entity.ai.attributes.AttributeModifier.Operation.ADD_VALUE) {
					damage += (float) entry.modifier().amount();
				}
			}
		}
		for (Object2IntMap.Entry<Holder<Enchantment>> entry : weapon.getEnchantments().entrySet()) {
			if (entry.getKey().is(Enchantments.SHARPNESS)) damage += 0.5f * entry.getIntValue() + 0.5f;
		}
		return damage;
	}

	/** Ticks for {@code weapon} to recharge: 20 over its attacks a second (a fist's 4, a sword's 1.6). */
	private static int attackTicks(ItemStack weapon) {
		double speed = 4;
		var modifiers = weapon.get(net.minecraft.core.component.DataComponents.ATTRIBUTE_MODIFIERS);
		if (modifiers != null) {
			for (var entry : modifiers.modifiers()) {
				if (entry.attribute().is(Attributes.ATTACK_SPEED) && entry.modifier().operation() == net.minecraft.world.entity.ai.attributes.AttributeModifier.Operation.ADD_VALUE) {
					speed += entry.modifier().amount();
				}
			}
		}
		return Math.max(5, (int) Math.ceil(20 / Math.max(0.5, speed)));
	}

	/** An explosion at {@code center}: damages and pushes fake players as a real one would. Also used by Server Larp's local crystals. */
	public void onExplosion(Vec3 center, float power) {
		if (!isEnabled()) return;
		for (Fake fake : fakes) {
			RemotePlayer entity = fake.entity;
			if (entity == null || entity.isDeadOrDying() || entity.level() != mc.level) continue;
			// Blast protection and armor are already applied by the calculator
			float damage = DamageCalculator.explosionDamage(entity, entity.getBoundingBox(), center, power, false, false);
			if (damage > 0) damage(fake, damage, mc.level.damageSources().explosion(null, null));
			// The shove, as ServerExplosion: weaker further out and behind cover
			double reach = power * 2;
			double distance = Math.sqrt(entity.distanceToSqr(center)) / reach;
			if (distance > 1 || entity.isDeadOrDying()) continue;
			Vec3 away = new Vec3(entity.getX() - center.x, entity.getEyeY() - center.y, entity.getZ() - center.z);
			if (away.lengthSqr() < 1e-8) continue;
			double strength = (1 - distance) * ServerExplosion.getSeenPercent(center, entity)
				* (1 - entity.getAttributeValue(Attributes.EXPLOSION_KNOCKBACK_RESISTANCE));
			if (strength > 0) fake.wanderer.push(entity, mc.level, away.normalize().scale(strength));
		}
	}

	private Fake fakeOf(Entity target) {
		Fake fake = fakesById.get(target.getUUID());
		return fake != null && fake.entity == target ? fake : null;
	}

	/** Hurts a fake player; false if the hurt cooldown shrugged the hit off, as vanilla does (no knockback then either). */
	private boolean damage(Fake fake, float amount, DamageSource source) {
		RemotePlayer entity = fake.entity;
		// Vanilla hurt cooldown: within 10 ticks of a hit only damage above the last hit counts
		if (fake.invulnerableTicks > 10) {
			if (amount <= fake.lastDamage) return false;
			float extra = amount - fake.lastDamage;
			fake.lastDamage = amount;
			amount = extra;
		} else {
			fake.lastDamage = amount;
			fake.invulnerableTicks = 20;
			entity.handleDamageEvent(source);
		}

		if (invincible.get()) {
			playSound(entity, SoundEvents.PLAYER_HURT);
			return true;
		}
		float remaining = entity.getHealth() - amount;
		if (remaining > 0) {
			entity.setHealth(remaining);
			playSound(entity, SoundEvents.PLAYER_HURT);
			return true;
		}
		entity.setHealth(0);
		fake.deadTicks = 0;
		playSound(entity, SoundEvents.PLAYER_DEATH);
		return true;
	}

	/** Protection enchantment levels on the armor, which reduce melee damage. */
	private float getProtection(RemotePlayer entity) {
		int total = 0;
		for (EquipmentSlot slot : ARMOR_SLOTS) {
			for (Object2IntMap.Entry<Holder<Enchantment>> entry : entity.getItemBySlot(slot).getEnchantments().entrySet()) {
				if (entry.getKey().is(Enchantments.PROTECTION)) total += entry.getIntValue();
			}
		}
		return Mth.clamp(total, 0, 20);
	}

	private void spawn(Fake fake, Vec3 pos, float yaw) {
		despawn(fake);
		ClientLevel world = mc.level;
		RemotePlayer entity = new RemotePlayer(world, fake.profile);
		entity.setId(fake.id);
		entity.snapTo(pos.x, pos.y, pos.z, yaw, 0);
		entity.setYHeadRot(yaw);
		entity.setYBodyRot(yaw);
		entity.setHealth(health.getFloat());
		showOuterLayers(entity);
		if (copyArmor.get()) dress(entity);
		world.addEntity(entity);
		fake.entity = entity;
		fake.wanderer = new FakeWanderer();
		fake.spawnYaw = yaw;
		fake.lastDamage = 0;
		fake.invulnerableTicks = 0;
		fake.deadTicks = 0;
		fake.landing = true;
	}

	/** Shows the raised parts of the skin (hat, jacket, sleeves, trouser legs). Servers do this for real players; until then they are all hidden. */
	private static void showOuterLayers(RemotePlayer entity) {
		int parts = 0;
		for (PlayerModelPart part : PlayerModelPart.values()) parts |= part.getMask();
		entity.getEntityData().set(AvatarAccessor.femboyware$modelParts(), (byte) parts);
	}

	/** Puts the saved gear on, saving yours first if there's nothing saved yet. */
	private void dress(RemotePlayer entity) {
		Map<EquipmentSlot, ItemStack> gear = loadGear();
		if (gear == null) gear = saveGearFromYou();
		for (EquipmentSlot slot : EquipmentSlot.values()) entity.setItemSlot(slot, gear.getOrDefault(slot, ItemStack.EMPTY).copy());
	}

	/** Your armor and held items, kept as the fake players' gear from now on. */
	private Map<EquipmentSlot, ItemStack> saveGearFromYou() {
		Map<EquipmentSlot, ItemStack> gear = new java.util.EnumMap<>(EquipmentSlot.class);
		com.google.gson.JsonObject json = new com.google.gson.JsonObject();
		var ops = mc.level.registryAccess().createSerializationContext(com.mojang.serialization.JsonOps.INSTANCE);
		for (EquipmentSlot slot : EquipmentSlot.values()) {
			ItemStack stack = mc.player.getItemBySlot(slot);
			if (stack.isEmpty()) continue;
			gear.put(slot, stack.copy());
			ItemStack.CODEC.encodeStart(ops, stack).result().ifPresent(encoded -> json.add(slot.getName(), encoded));
		}
		savedGear.set(json.toString());
		return gear;
	}

	/** The saved gear, rebuilt for this world's registries; null if none has been saved yet. */
	private Map<EquipmentSlot, ItemStack> loadGear() {
		if (savedGear.get().isBlank()) return null;
		Map<EquipmentSlot, ItemStack> gear = new java.util.EnumMap<>(EquipmentSlot.class);
		try {
			com.google.gson.JsonObject json = com.google.gson.JsonParser.parseString(savedGear.get()).getAsJsonObject();
			var ops = mc.level.registryAccess().createSerializationContext(com.mojang.serialization.JsonOps.INSTANCE);
			for (EquipmentSlot slot : EquipmentSlot.values()) {
				if (!json.has(slot.getName())) continue;
				ItemStack.CODEC.parse(ops, json.get(slot.getName())).result().ifPresent(stack -> gear.put(slot, stack));
			}
		} catch (RuntimeException e) {
			return null;
		}
		return gear;
	}

	/** Takes your current gear as the fake players' gear and puts it on everyone already out. */
	private void resetGear() {
		if (mc.player == null || mc.level == null) {
			savedGear.set("");
			ChatUtil.info("Fake players will copy your gear next time they spawn");
			return;
		}
		Map<EquipmentSlot, ItemStack> gear = saveGearFromYou();
		for (Fake fake : fakes) {
			if (fake.entity == null) continue;
			for (EquipmentSlot slot : EquipmentSlot.values()) fake.entity.setItemSlot(slot, gear.getOrDefault(slot, ItemStack.EMPTY).copy());
		}
		ChatUtil.info(gear.isEmpty() ? "Fake players now wear nothing (you had nothing on)" : "Fake players now wear your current gear, and keep it");
	}

	private void despawn(Fake fake) {
		removeNametag(fake);
		if (fake.entity != null && mc.level != null && fake.entity.level() == mc.level) {
			mc.level.removeEntity(fake.entity.getId(), Entity.RemovalReason.DISCARDED);
		}
		fake.entity = null;
	}

	private void despawnAll() {
		for (Fake fake : fakes) despawn(fake);
		fakes.clear();
		fakesById.clear();
	}

	private void playSound(RemotePlayer entity, SoundEvent sound) {
		mc.level.playLocalSound(entity.getX(), entity.getY(), entity.getZ(), sound, SoundSource.PLAYERS, 1f, 1f, false);
	}
}
