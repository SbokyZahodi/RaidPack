package com.example.examplemod.content;

import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.item.ArmorItem;
import net.minecraft.world.item.ArmorMaterial;
import net.minecraft.world.item.crafting.Ingredient;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Per-suit chest-armor material: each of the 25 suits carries its own
 * knockback/durability from the balance table instead of sharing one flat
 * value. Suits carry no vanilla defense/toughness points — damage reduction
 * lives solely in the {@code ArmorProtectionEvents} split, so the vanilla
 * armor bar stays empty.
 */
public final class LegacyArmorMaterial implements ArmorMaterial {
    /** Fallback for unknown suits (rookie-jacket level). */
    public static final LegacyArmorMaterial INSTANCE = new LegacyArmorMaterial(0.0F, 250);

    private static final Map<String, LegacyArmorMaterial> BY_SUIT = new ConcurrentHashMap<>();

    private final float knockbackResistance;
    private final int durability;

    public LegacyArmorMaterial(float knockbackResistance, int durability) {
        this.knockbackResistance = knockbackResistance;
        this.durability = durability;
    }

    /** Cached material for one suit definition. */
    public static LegacyArmorMaterial forDefinition(LegacyArmorDefinition definition) {
        if (definition == null || definition.stats() == null) {
            return INSTANCE;
        }
        return BY_SUIT.computeIfAbsent(definition.id(), id -> new LegacyArmorMaterial(
                definition.stats().knockbackResistance(),
                definition.stats().durability()));
    }

    @Override
    public int getDurabilityForType(ArmorItem.Type type) {
        return durability;
    }

    @Override
    public int getDefenseForType(ArmorItem.Type type) {
        return 0;
    }

    @Override
    public int getEnchantmentValue() {
        return 10;
    }

    @Override
    public net.minecraft.sounds.SoundEvent getEquipSound() {
        return SoundEvents.ARMOR_EQUIP_IRON;
    }

    @Override
    public Ingredient getRepairIngredient() {
        return Ingredient.of(net.minecraft.world.item.Items.IRON_INGOT);
    }

    @Override
    public String getName() {
        return "examplemod:legacy_armor";
    }

    @Override
    public float getToughness() {
        return 0.0F;
    }

    @Override
    public float getKnockbackResistance() {
        return knockbackResistance;
    }
}
