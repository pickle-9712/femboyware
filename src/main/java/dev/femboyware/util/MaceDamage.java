package dev.femboyware.util;

import net.minecraft.core.component.DataComponents;
import net.minecraft.core.Holder;
import net.minecraft.util.Mth;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.Attribute;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.ItemAttributeModifiers;
import net.minecraft.world.item.enchantment.Enchantments;

/**
 * What a mace smash does, worked out the way the server does it (Player.attack, MaceItem,
 * CombatRules, LivingEntity): the fall bonus is added to the swing, a crit multiplies both by 1.5,
 * then the target's armor (with toughness, less 15% a Breach level), Resistance and Protection
 * take their share.
 */
public final class MaceDamage {
	private static final EquipmentSlot[] ARMOR = {EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET};
	/** A smash needs more fall than this. */
	public static final double MIN_FALL = 1.5;

	private MaceDamage() {
	}

	/** The smash's fall bonus: 4 a block for the first 3, 2 a block up to 8, then 1 a block, plus half a point a block for each Density level. */
	public static double smashBonus(double fall, int density) {
		if (fall <= MIN_FALL) return 0;
		double bonus = fall <= 3 ? 4 * fall : fall <= 8 ? 12 + 2 * (fall - 3) : 22 + (fall - 8);
		return bonus + 0.5 * density * fall;
	}

	/**
	 * Your swing with {@code mace} held: a fist's 1, the mace's attack damage, Strength's 3 a level and
	 * less Weakness's 4 a level (the attribute itself isn't synced to us, so it's added up here).
	 */
	public static double swing(Player attacker, ItemStack mace) {
		double damage = attacker.getAttributeBaseValue(Attributes.ATTACK_DAMAGE) + added(mace, Attributes.ATTACK_DAMAGE);
		if (attacker.hasEffect(MobEffects.STRENGTH)) damage += 3 * (attacker.getEffect(MobEffects.STRENGTH).getAmplifier() + 1);
		if (attacker.hasEffect(MobEffects.WEAKNESS)) damage -= 4 * (attacker.getEffect(MobEffects.WEAKNESS).getAmplifier() + 1);
		return Math.max(0, damage);
	}

	/** The hit before the target's defences. */
	public static double raw(Player attacker, ItemStack mace, double fall, boolean crit) {
		return raw(swing(attacker, mace), mace, fall, crit);
	}

	/** The hit before the target's defences, from a swing of {@code swing} (already scaled for attack cooldown). */
	public static double raw(double swing, ItemStack mace, double fall, boolean crit) {
		double damage = swing + smashBonus(fall, InventoryUtil.getEnchantmentLevel(mace, Enchantments.DENSITY));
		return crit ? damage * 1.5 : damage;
	}

	/** What reaches the target's health (and absorption). */
	public static double dealt(Player attacker, LivingEntity target, ItemStack mace, double fall, boolean crit) {
		return defended(target, mace, raw(attacker, mace, fall, crit));
	}

	/** What of {@code damage} (before defences) gets past the target's armor, Resistance and Protection. */
	public static double defended(LivingEntity target, ItemStack mace, double damage) {
		if (damage <= 0) return 0;
		// Armor, softened by damage over toughness, cut by Breach
		double armor = Math.max(target.getArmorValue(), worn(target, Attributes.ARMOR));
		double toughness = Math.max(target.getAttributeValue(Attributes.ARMOR_TOUGHNESS), worn(target, Attributes.ARMOR_TOUGHNESS));
		double realArmor = Mth.clamp(armor - damage / (2 + toughness / 4), armor * 0.2, 20);
		double fraction = Mth.clamp(realArmor / 25 - 0.15 * InventoryUtil.getEnchantmentLevel(mace, Enchantments.BREACH), 0, 1);
		damage *= 1 - fraction;
		// Resistance, when we can see it
		if (target.hasEffect(MobEffects.RESISTANCE)) {
			int amplifier = target.getEffect(MobEffects.RESISTANCE).getAmplifier();
			damage = Math.max(0, damage * (25 - (amplifier + 1) * 5) / 25);
		}
		// Protection: one point a level, at most 20
		int protection = 0;
		for (EquipmentSlot slot : ARMOR) protection += InventoryUtil.getEnchantmentLevel(target.getItemBySlot(slot), Enchantments.PROTECTION);
		damage *= 1 - Math.min(20, protection) / 25.0;
		return damage;
	}

	public static double health(LivingEntity target) {
		return target.getHealth() + target.getAbsorptionAmount();
	}

	/** Holding a totem: a lethal hit pops it instead. */
	public static boolean totem(LivingEntity target) {
		return target.getMainHandItem().is(Items.TOTEM_OF_UNDYING) || target.getOffhandItem().is(Items.TOTEM_OF_UNDYING);
	}

	/** The least fall that kills (or pops) them, or NaN if even {@code max} blocks won't. */
	public static double fallToKill(Player attacker, LivingEntity target, ItemStack mace, boolean crit, double max) {
		double health = health(target);
		if (dealt(attacker, target, mace, max, crit) < health) return Double.NaN;
		double low = MIN_FALL, high = max;
		if (dealt(attacker, target, mace, low + 0.01, crit) >= health) return low + 0.01;
		for (int i = 0; i < 30; i++) {
			double mid = (low + high) / 2;
			if (dealt(attacker, target, mace, mid, crit) >= health) high = mid;
			else low = mid;
		}
		return high;
	}

	/** Crits need you falling, not sprinting, not in water or on a ladder. */
	public static boolean canCrit(Player attacker) {
		return attacker.fallDistance > 0 && !attacker.onGround() && !attacker.onClimbable() && !attacker.isInWater()
			&& !attacker.isPassenger() && !attacker.isSprinting();
	}

	/** The mace in your hotbar that hits {@code target} hardest from {@code fall}, or -1. */
	public static int bestMace(Player attacker, LivingEntity target, double fall) {
		int best = -1;
		double most = -1;
		for (int i = 0; i < 9; i++) {
			ItemStack stack = attacker.getInventory().getItem(i);
			if (!stack.is(Items.MACE)) continue;
			double damage = target == null ? raw(attacker, stack, fall, true) : dealt(attacker, target, stack, fall, true);
			if (damage > most) {
				most = damage;
				best = i;
			}
		}
		return best;
	}

	/** The flat amount {@code stack} adds to {@code attribute}. */
	private static double added(ItemStack stack, Holder<Attribute> attribute) {
		ItemAttributeModifiers modifiers = stack.get(DataComponents.ATTRIBUTE_MODIFIERS);
		if (modifiers == null) return 0;
		double sum = 0;
		for (ItemAttributeModifiers.Entry entry : modifiers.modifiers()) {
			if (entry.attribute().is(attribute) && entry.modifier().operation() == AttributeModifier.Operation.ADD_VALUE) sum += entry.modifier().amount();
		}
		return sum;
	}

	/** Armor or toughness from the pieces they wear (other players' attributes aren't always up to date on our side). */
	private static double worn(LivingEntity target, Holder<Attribute> attribute) {
		double sum = 0;
		for (EquipmentSlot slot : ARMOR) {
			ItemStack stack = target.getItemBySlot(slot);
			if (stack.isEmpty()) continue;
			ItemAttributeModifiers modifiers = stack.get(DataComponents.ATTRIBUTE_MODIFIERS);
			if (modifiers == null) continue;
			for (ItemAttributeModifiers.Entry entry : modifiers.modifiers()) {
				if (entry.attribute().is(attribute) && entry.modifier().operation() == AttributeModifier.Operation.ADD_VALUE && entry.slot().test(slot)) {
					sum += entry.modifier().amount();
				}
			}
		}
		return sum;
	}
}
