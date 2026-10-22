package com.example.examplemod.content;

import com.example.examplemod.ExampleMod;
import com.example.examplemod.medical.HideoutMealEffects;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.food.FoodProperties;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraftforge.registries.RegistryObject;

/** Prepared kitchen meals are physical consumables and remain ordinary raid loot. */
public final class HideoutFoodContent {
    public static final RegistryObject<Item> TRAIL = ExampleMod.ITEMS.register("trail_breakfast", () -> new MealItem(false));
    public static final RegistryObject<Item> HEARTY = ExampleMod.ITEMS.register("hearty_stew", () -> new MealItem(true));
    private HideoutFoodContent() { }
    public static void register() { }
    private static final class MealItem extends Item {
        private final boolean hearty;
        MealItem(boolean hearty) {
            super(new Item.Properties().stacksTo(1).food(new FoodProperties.Builder()
                    .nutrition(10).saturationMod(0.8F).alwaysEat().build()));
            this.hearty = hearty;
        }
        @Override public ItemStack finishUsingItem(ItemStack stack, Level level, LivingEntity consumer) {
            ItemStack result = super.finishUsingItem(stack, level, consumer);
            if (!level.isClientSide) {
                consumer.removeEffect(HideoutMealEffects.TRAIL.get());
                consumer.removeEffect(HideoutMealEffects.HEARTY.get());
                consumer.addEffect(new MobEffectInstance(hearty ? HideoutMealEffects.HEARTY.get()
                        : HideoutMealEffects.TRAIL.get(), (hearty ? 120 : 60) * 60 * 20, 0, false, false, true));
            }
            return result;
        }
    }
}
