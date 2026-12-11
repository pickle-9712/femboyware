package dev.femboyware.module.utility;

import dev.femboyware.event.Render3DEvent;
import dev.femboyware.module.Category;
import dev.femboyware.module.Module;
import dev.femboyware.module.donut.BeamLabels;
import dev.femboyware.setting.BoolSetting;
import dev.femboyware.setting.EnumSetting;
import dev.femboyware.setting.NumberSetting;
import dev.femboyware.util.ChatUtil;
import dev.femboyware.util.Mc;
import dev.femboyware.util.RenderUtil;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import net.fabricmc.fabric.api.client.item.v1.ItemTooltipCallback;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.TypedDataComponent;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.IntArrayTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.decoration.ItemFrame;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.Vec3;

/**
 * Reads everything the server sent about an item: every data component (the 1.20.5+ form of an
 * item's NBT), drawn as coloured NBT under its tooltip while you hold Shift, or in chat with
 * {@code .nbt}. Coordinates hidden in the data are picked out by name, like the flower each bee in
 * a bee nest or beehive last went to, or a lodestone compass's lodestone, with how far and which
 * way they are, and the item in your hand beams to them.
 */
public class ItemDataModule extends Module {
	public enum Show { SHIFT, ALWAYS, OFF }

	private static final int BEAM_COLOR = 0xFFFFC83D;
	private static final int BEAM_HEIGHT = 200;
	/** Past this many characters a compound or list is split over several lines. */
	private static final int WRAP = 48;

	private final EnumSetting<Show> tooltip = add(new EnumSetting<>("Tooltip", "When to show the full data under an item's tooltip: while you hold Shift, always, or never (.nbt still works)", Show.SHIFT));
	private final BoolSetting coordinates = add(new BoolSetting("Coordinates", "Always list coordinates found in an item's data in its tooltip, like each bee's flower in a bee nest, with how far and which way", true));
	private final BoolSetting beams = add(new BoolSetting("Beams", "Beacon beams at the coordinates in the item you're holding (in this dimension)", true));
	private final BoolSetting defaults = add(new BoolSetting("Show Defaults", "Also show the components every item of its kind has (max stack size, rarity and so on), in grey; off shows only what's special about this one", false));
	private final NumberSetting maxLines = add(new NumberSetting("Max Lines", "Most lines of data under a tooltip; .nbt in chat shows all of it", 40, 5, 200, 5));

	/** A position found in item data: what it is, where, and the dimension it's in if the data says. */
	public record Found(String label, BlockPos pos, String dimension) {}

	private ItemStack beamStack = ItemStack.EMPTY;
	private List<Found> beamTargets = List.of();
	private int beamTimer;

	public ItemDataModule() {
		super("Item Data", "Reads all of an item's data (NBT): hold Shift on a tooltip, or .nbt; finds coordinates in it, like a bee's last flower", Category.MISC);
		ItemTooltipCallback.EVENT.register((stack, context, flag, lines) -> {
			if (!isEnabled() || stack.isEmpty()) return;
			try {
				tooltip(stack, lines);
			} catch (RuntimeException e) {
				lines.add(Component.literal("Item Data: couldn't read this item (" + e.getClass().getSimpleName() + ")").withStyle(ChatFormatting.RED));
			}
		});
	}

	private void tooltip(ItemStack stack, List<Component> lines) {
		boolean full = tooltip.is(Show.ALWAYS) || tooltip.is(Show.SHIFT) && mc.hasShiftDown();
		if (coordinates.get() || full) {
			for (Found found : coordinates(stack)) lines.add(coordLine(found));
		}
		if (!full) return;
		List<Component> data = describe(stack, defaults.get());
		int max = maxLines.get().intValue();
		lines.add(Component.literal("Item data:").withStyle(ChatFormatting.DARK_GRAY));
		if (data.isEmpty()) lines.add(Component.literal(" nothing besides what every " + stack.getHoverName().getString() + " has").withStyle(ChatFormatting.GRAY));
		for (int i = 0; i < Math.min(max, data.size()); i++) lines.add(data.get(i));
		if (data.size() > max) lines.add(Component.literal(" ... " + (data.size() - max) + " more lines (.nbt shows them all)").withStyle(ChatFormatting.GRAY));
	}

	private Component coordLine(Found found) {
		MutableComponent line = Component.literal(found.label() + ": ").withStyle(ChatFormatting.GOLD)
			.append(Component.literal(ChatUtil.coords(found.pos())).withStyle(ChatFormatting.YELLOW));
		String here = mc.level == null ? null : mc.level.dimension().identifier().toString();
		if (found.dimension() != null && !found.dimension().equals(here)) {
			line.append(Component.literal(" (" + found.dimension().replace("minecraft:", "").replace('_', ' ') + ")").withStyle(ChatFormatting.GRAY));
		} else if (mc.player != null) {
			double dx = found.pos().getX() + 0.5 - mc.player.getX(), dz = found.pos().getZ() + 0.5 - mc.player.getZ();
			line.append(Component.literal(" (" + Math.round(Math.sqrt(dx * dx + dz * dz)) + "m " + ChatUtil.compass(dx, dz) + ")").withStyle(ChatFormatting.GRAY));
		}
		return line;
	}

	// ---------------------------------------------------------------- reading

	private static net.minecraft.resources.RegistryOps<Tag> ops() {
		var mc = net.minecraft.client.Minecraft.getInstance();
		if (mc.level != null) return mc.level.registryAccess().createSerializationContext(NbtOps.INSTANCE);
		return null;
	}

	/** Each component of {@code stack} as NBT, by name, in name order; only the special ones unless {@code withDefaults}. */
	public static List<Entry> components(ItemStack stack, boolean withDefaults) {
		List<Entry> out = new ArrayList<>();
		var ops = ops();
		for (TypedDataComponent<?> component : stack.getComponents()) {
			boolean standard = Objects.equals(component.value(), stack.getPrototype().get(component.type()));
			if (standard && !withDefaults) continue;
			var key = BuiltInRegistries.DATA_COMPONENT_TYPE.getKey(component.type());
			String name = key == null ? "?" : key.toString().replace("minecraft:", "");
			Tag tag = null;
			try {
				if (!component.type().isTransient()) tag = ops != null ? component.encodeValue(ops).result().orElse(null) : component.encodeValue(NbtOps.INSTANCE).result().orElse(null);
			} catch (RuntimeException ignored) {
			}
			out.add(new Entry(name, tag, standard));
		}
		// A default component this one has taken away
		for (var removed : stack.getComponentsPatch().split().removed()) {
			var key = BuiltInRegistries.DATA_COMPONENT_TYPE.getKey(removed);
			out.add(new Entry("!" + (key == null ? "?" : key.toString().replace("minecraft:", "")), null, false));
		}
		out.sort(Comparator.comparing(Entry::name));
		return out;
	}

	public record Entry(String name, Tag tag, boolean standard) {}

	/** The data of {@code stack} as coloured lines, compounds and lists split up once they get long. */
	public static List<Component> describe(ItemStack stack, boolean withDefaults) {
		List<Component> lines = new ArrayList<>();
		for (Entry entry : components(stack, withDefaults)) {
			if (entry.name().startsWith("!")) {
				lines.add(Component.literal(" " + entry.name().substring(1) + ": removed").withStyle(ChatFormatting.RED));
			} else if (entry.tag() == null) {
				lines.add(Component.literal(" " + entry.name() + ": (only kept while playing)").withStyle(ChatFormatting.GRAY));
			} else {
				lines(" ", entry.name(), entry.tag(), entry.standard(), lines);
			}
		}
		return lines;
	}

	private static void lines(String indent, String key, Tag tag, boolean dim, List<Component> out) {
		Component value = NbtUtils.toPrettyComponent(tag);
		MutableComponent name = Component.literal(indent + key + ": ").withStyle(dim ? ChatFormatting.DARK_GRAY : ChatFormatting.AQUA);
		boolean split = value.getString().length() > WRAP && (tag instanceof CompoundTag c && !c.isEmpty() || tag instanceof ListTag l && !l.isEmpty());
		if (!split) {
			out.add(name.append(dim ? Component.literal(value.getString()).withStyle(ChatFormatting.DARK_GRAY) : value));
			return;
		}
		if (tag instanceof CompoundTag compound) {
			out.add(name.append(Component.literal("{").withStyle(ChatFormatting.GRAY)));
			for (String child : compound.keySet().stream().sorted().toList()) lines(indent + "  ", child, compound.get(child), dim, out);
			out.add(Component.literal(indent + "}").withStyle(ChatFormatting.GRAY));
		} else if (tag instanceof ListTag list) {
			out.add(name.append(Component.literal("[" + list.size() + "]").withStyle(ChatFormatting.GRAY)));
			for (int i = 0; i < list.size(); i++) lines(indent + "  ", "#" + (i + 1), list.get(i), dim, out);
		}
	}

	/** Every position in {@code stack}'s data: int arrays of three under a key with "pos" in it, and {X, Y, Z} compounds. */
	public static List<Found> coordinates(ItemStack stack) {
		List<Found> out = new ArrayList<>();
		for (Entry entry : components(stack, false)) {
			if (entry.tag() != null) walk(entry.tag(), new ArrayList<>(List.of(entry.name())), entry.name(), null, out);
		}
		return out;
	}

	private static void walk(Tag tag, List<String> path, String key, String dimension, List<Found> out) {
		if (tag instanceof IntArrayTag array) {
			int[] xyz = array.getAsIntArray();
			if (xyz.length == 3 && key.toLowerCase(Locale.ROOT).contains("pos")) out.add(new Found(label(path), new BlockPos(xyz[0], xyz[1], xyz[2]), dimension));
		} else if (tag instanceof CompoundTag compound) {
			String dim = compound.getString("dimension").orElse(dimension);
			Integer x = number(compound, "X", "x"), y = number(compound, "Y", "y"), z = number(compound, "Z", "z");
			if (x != null && y != null && z != null) out.add(new Found(label(path), new BlockPos(x, y, z), dim));
			for (String child : compound.keySet().stream().sorted().toList()) {
				List<String> next = new ArrayList<>(path);
				next.add(child);
				walk(compound.get(child), next, child, dim, out);
			}
		} else if (tag instanceof ListTag list) {
			for (int i = 0; i < list.size(); i++) {
				List<String> next = new ArrayList<>(path);
				next.set(next.size() - 1, singular(path.get(path.size() - 1)) + " " + (i + 1));
				walk(list.get(i), next, key, dimension, out);
			}
		}
	}

	private static Integer number(CompoundTag tag, String upper, String lower) {
		Tag value = tag.get(upper);
		if (value == null) value = tag.get(lower);
		return value == null ? null : value.asNumber().map(Number::intValue).orElse(null);
	}

	private static String singular(String word) {
		if (word.endsWith("ies")) return word.substring(0, word.length() - 3) + "y";
		if (word.endsWith("s") && !word.endsWith("ss")) return word.substring(0, word.length() - 1);
		return word;
	}

	/** "bees", "bee 1", "entity_data", "flower_pos" reads as "Bee 1 flower". */
	private static String label(List<String> path) {
		List<String> words = new ArrayList<>();
		for (String part : path) {
			String p = part.replace("minecraft:", "");
			if (p.equals("entity_data") || p.equals("components") || p.equals("custom_data") || p.equals("data") || p.equals("value") || p.equals("tag")) continue;
			p = p.replaceAll("(?i)_?pos$", "").replace('_', ' ').trim();
			if (!p.isEmpty()) words.add(p);
		}
		String label = String.join(" ", words);
		if (label.isEmpty()) label = "position";
		return Character.toUpperCase(label.charAt(0)) + label.substring(1);
	}

	// ---------------------------------------------------------------- beams

	@Override
	protected void onEnable() {
		beamStack = ItemStack.EMPTY;
		beamTargets = List.of();
	}

	@Override
	public void onTick() {
		if (mc.player == null || !beams.get()) return;
		ItemStack held = mc.player.getMainHandItem();
		if (held.isEmpty() || coordinatesIn(held).isEmpty() && !mc.player.getOffhandItem().isEmpty()) held = mc.player.getOffhandItem();
		// Re-read when the stack in hand changes, and once a second in case its data did
		if (held != beamStack || ++beamTimer >= 20) {
			beamTimer = 0;
			beamStack = held;
			beamTargets = held.isEmpty() ? List.of() : coordinatesIn(held);
		}
	}

	private List<Found> coordinatesIn(ItemStack stack) {
		try {
			return coordinates(stack);
		} catch (RuntimeException e) {
			return List.of();
		}
	}

	@Override
	public void onRender3D(Render3DEvent event) {
		if (!beams.get() || mc.level == null || beamTargets.isEmpty()) return;
		String here = mc.level.dimension().identifier().toString();
		for (Found found : beamTargets) {
			if (found.dimension() != null && !found.dimension().equals(here)) continue;
			Vec3 base = Vec3.atBottomCenterOf(found.pos());
			RenderUtil.drawBeaconBeam(event, base, BEAM_COLOR, BEAM_HEIGHT);
			BeamLabels.add(new BeamLabels.Label(BeamLabels.anchor(event.camera().pos, base, base.y + BEAM_HEIGHT), beamStack, found.label(), BEAM_COLOR));
		}
	}

	@Override
	public void onRender2D(net.minecraft.client.gui.GuiGraphics context, float tickDelta) {
		BeamLabels.flush(context);
	}

	// ---------------------------------------------------------------- .nbt

	/** {@code .nbt [hand|offhand|look|copy]}: an item's whole data in chat, or copied as SNBT. */
	public void command(String[] args) {
		if (mc.player == null) return;
		String what = args.length > 1 ? args[1].toLowerCase(Locale.ROOT) : "hand";
		switch (what) {
			case "hand", "main", "mainhand" -> print("Your main hand", mc.player.getMainHandItem());
			case "offhand", "off" -> print("Your off hand", mc.player.getOffhandItem());
			case "look", "target", "entity" -> look();
			case "copy" -> copy(args.length > 2 && args[2].toLowerCase(Locale.ROOT).startsWith("off") ? mc.player.getOffhandItem() : mc.player.getMainHandItem());
			default -> ChatUtil.info("Usage: .nbt [hand|offhand|look|copy [offhand]]");
		}
	}

	private void look() {
		if (!(mc.hitResult instanceof EntityHitResult hit)) {
			ChatUtil.info("Look at a dropped item, an item frame, an armor stand, a player or a mob.");
			return;
		}
		Entity entity = hit.getEntity();
		String who = entity.getName().getString();
		if (entity instanceof ItemEntity item) print("Dropped item", item.getItem());
		else if (entity instanceof ItemFrame frame) print("Item frame", frame.getItem());
		else if (entity instanceof LivingEntity living) {
			boolean any = false;
			for (EquipmentSlot slot : EquipmentSlot.values()) {
				ItemStack stack;
				try {
					stack = living.getItemBySlot(slot);
				} catch (RuntimeException e) {
					continue;
				}
				if (stack.isEmpty()) continue;
				any = true;
				print(who + "'s " + slot.name().toLowerCase(Locale.ROOT).replace('_', ' '), stack);
			}
			if (!any) ChatUtil.info(who + " isn't holding or wearing anything.");
		} else ChatUtil.info("That " + who + " doesn't hold an item.");
	}

	private void print(String where, ItemStack stack) {
		if (stack.isEmpty()) {
			ChatUtil.info(where + ": nothing there.");
			return;
		}
		List<Component> data = describe(stack, defaults.get());
		ChatUtil.info(where + ": " + stack.getCount() + "x " + BuiltInRegistries.ITEM.getKey(stack.getItem()) + " (" + stack.getHoverName().getString() + "), "
			+ (data.isEmpty() ? "nothing besides what every one has" : "data:"));
		for (Component line : data) Mc.addChat(line);
		for (Found found : coordinates(stack)) Mc.addChat(Component.literal(" ").append(coordLine(found)));
	}

	private void copy(ItemStack stack) {
		if (stack.isEmpty()) {
			ChatUtil.info("Hold the item to copy.");
			return;
		}
		var ops = ops();
		Tag tag = ItemStack.CODEC.encodeStart(ops != null ? ops : NbtOps.INSTANCE, stack).result().orElse(null);
		if (tag == null) {
			ChatUtil.info("Couldn't write that item out.");
			return;
		}
		mc.keyboardHandler.setClipboard(tag.toString());
		ChatUtil.info("Copied " + stack.getHoverName().getString() + "'s data (" + tag.toString().length() + " characters) to your clipboard.");
	}
}
