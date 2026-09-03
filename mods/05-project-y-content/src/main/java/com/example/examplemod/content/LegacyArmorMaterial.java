package com.example.examplemod.content;

import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.item.ArmorItem;
import net.minecraft.world.item.ArmorMaterial;
import net.minecraft.world.item.crafting.Ingredient;

/** A neutral chest-armor material; gameplay stats can be split per suit later. */
public final class LegacyArmorMaterial implements ArmorMaterial {
    public static final LegacyArmorMaterial INSTANCE = new LegacyArmorMaterial();

    private LegacyArmorMaterial() {
    }

    @Override
    public int getDurabilityForType(ArmorItem.Type type) {
        return 500;
    }

    @Override
    public int getDefenseForType(ArmorItem.Type type) {
        return type == ArmorItem.Type.CHESTPLATE ? 6 : 0;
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
        return 2.0F;
    }

    @Override
    public float getKnockbackResistance() {
        return 0.05F;
    }
}
