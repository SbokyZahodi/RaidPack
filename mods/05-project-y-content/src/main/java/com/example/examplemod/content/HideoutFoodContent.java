package com.example.examplemod.content;

import com.example.examplemod.ExampleMod;
import com.example.examplemod.content.food.FoodPresentation;
import com.example.examplemod.medical.HideoutMealEffects;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.food.FoodProperties;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.UseAnim;
import net.minecraft.world.level.Level;
import net.minecraftforge.registries.RegistryObject;

/** Prepared kitchen meals are physical consumables and remain ordinary raid loot. */
public final class HideoutFoodContent {
    public static final RegistryObject<Item> TRAIL = meal("trail_breakfast", Meal.TRAIL);
    public static final RegistryObject<Item> HEARTY = meal("hearty_stew", Meal.HEARTY);
    public static final RegistryObject<Item> PORRIDGE = meal("mushroom_buckwheat", Meal.PORRIDGE);
    public static final RegistryObject<Item> TEA = meal("berry_tea", Meal.TEA);

    /** Shared by the station, server issue action and consumables. */
    public enum Meal {
        TRAIL("trail", "trail_breakfast", "Походный завтрак", "Лёгкий шаг", "+5% к скорости передвижения",
                "Говядина и хлеб для дороги. Легче держать темп на длинном переходе.", 30, 10, .8F),
        HEARTY("hearty", "hearty_stew", "Сытное рагу", "Крепкий организм", "−5% получаемого урона",
                "Горячее мясное рагу с овощами. Сытная порция перед тяжёлым выходом.", 30, 10, .8F),
        PORRIDGE("porridge", "mushroom_buckwheat", "Гречка с грибами", "Запас сил", "+10% максимального здоровья",
                "Гречка, сушёные грибы и обжаренный лук в армейском котелке.", 30, 12, .9F),
        TEA("tea", "berry_tea", "Ягодный чай", "Восстановление", "+15% восстановления здоровья",
                "Крепкий чай с лесными ягодами. Усиливает лечение и естественное восстановление.", 30, 2, .3F);

        public final String id, itemId, title, effectTitle, bonus, description;
        public final int minutes, nutrition;
        public final float saturation;
        Meal(String id, String itemId, String title, String effectTitle, String bonus, String description,
             int minutes, int nutrition, float saturation) {
            this.id = id; this.itemId = itemId; this.title = title; this.effectTitle = effectTitle;
            this.bonus = bonus; this.description = description; this.minutes = minutes;
            this.nutrition = nutrition; this.saturation = saturation;
        }
        public MobEffect effect() {
            return switch (this) {
                case TRAIL -> HideoutMealEffects.TRAIL.get(); case HEARTY -> HideoutMealEffects.HEARTY.get();
                case PORRIDGE -> HideoutMealEffects.ENDURANCE.get(); case TEA -> HideoutMealEffects.RECOVERY.get();
            };
        }
        public ItemStack stack() {
            return new ItemStack(switch (this) {
                case TRAIL -> HideoutFoodContent.TRAIL.get(); case HEARTY -> HideoutFoodContent.HEARTY.get();
                case PORRIDGE -> HideoutFoodContent.PORRIDGE.get(); case TEA -> HideoutFoodContent.TEA.get();
            });
        }
        public String effectId() {
            return switch (this) {
                case TRAIL -> "meal_trail"; case HEARTY -> "meal_hearty";
                case PORRIDGE -> "meal_endurance"; case TEA -> "meal_recovery";
            };
        }
        public static Meal byId(String id) {
            for (Meal meal : values()) if (meal.id.equals(id)) return meal;
            return null;
        }
    }
    private HideoutFoodContent() { }
    public static void register() { }
    private static RegistryObject<Item> meal(String id, Meal meal) {
        return ExampleMod.ITEMS.register(id, () -> new MealItem(meal));
    }
    private static final class MealItem extends Item {
        private final Meal meal;
        MealItem(Meal meal) {
            super(new Item.Properties().stacksTo(1).food(new FoodProperties.Builder()
                    .nutrition(meal.nutrition).saturationMod(meal.saturation).alwaysEat().build()));
            this.meal = meal;
        }
        @Override public int getUseDuration(ItemStack stack) { return FoodPresentation.of(stack).ticks; }
        @Override public UseAnim getUseAnimation(ItemStack stack) { return meal == Meal.TEA ? UseAnim.DRINK : UseAnim.EAT; }
        @Override public ItemStack finishUsingItem(ItemStack stack, Level level, LivingEntity consumer) {
            ItemStack result = super.finishUsingItem(stack, level, consumer);
            if (!level.isClientSide) {
                HideoutMealEffects.clearMeals(consumer);
                consumer.addEffect(new MobEffectInstance(meal.effect(), meal.minutes * 60 * 20, 0, false, false, true));
            }
            return result;
        }
    }
}
