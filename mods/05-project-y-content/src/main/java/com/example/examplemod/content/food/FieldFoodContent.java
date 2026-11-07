package com.example.examplemod.content.food;

import com.example.examplemod.ExampleMod;
import net.minecraft.world.food.FoodProperties;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.registries.RegistryObject;

/**
 * Project Y field foods: a second tin can (sweet corn), a chocolate bar and a
 * protein bar.
 *
 * <p>All three use authored Project Y meshes from {@link FoodPresentation} and
 * the shared use scenes in {@link FoodUseMotion}. The corn tin is the stew can
 * with another label, so it keeps the lid pull and the spoon; the two bars are
 * eaten down from the top exactly like the loaf and the sausage, which is why
 * they ship bitten meshes instead of an open variant.</p>
 */
public final class FieldFoodContent {
    private FieldFoodContent() { }

    /** Sweet corn in brine: a proper tin meal, not a snack. */
    public static final int CORN_NUTRITION = 6;
    public static final float CORN_SATURATION = 0.5F;
    /** Chocolate is a small sweet: two bites, little hunger value. */
    public static final int CHOCOLATE_NUTRITION = 4;
    public static final float CHOCOLATE_SATURATION = 0.35F;
    /** The protein bar is the most filling of the three sweets. */
    public static final int PROTEIN_NUTRITION = 7;
    public static final float PROTEIN_SATURATION = 0.55F;
    /** Field food stacks like bottles, not like prepared meals. */
    public static final int STACK_SIZE = 16;

    public static final RegistryObject<Item> CANNED_CORN = ExampleMod.ITEMS.register(
            FoodPresentation.CORN.itemId.getPath(), () -> new FieldFood(
                    CORN_NUTRITION, CORN_SATURATION, FoodPresentation.CORN.ticks));
    public static final RegistryObject<Item> CHOCOLATE = ExampleMod.ITEMS.register(
            FoodPresentation.CHOCOLATE.itemId.getPath(), () -> new FieldFood(
                    CHOCOLATE_NUTRITION, CHOCOLATE_SATURATION, FoodPresentation.CHOCOLATE.ticks));
    public static final RegistryObject<Item> PROTEIN_BAR = ExampleMod.ITEMS.register(
            FoodPresentation.PROTEIN.itemId.getPath(), () -> new FieldFood(
                    PROTEIN_NUTRITION, PROTEIN_SATURATION, FoodPresentation.PROTEIN.ticks));

    public static void register() { }

    /** Ordinary edible field food; the shared food scene owns hands and timer. */
    public static final class FieldFood extends Item {
        private final int useTicks;

        public FieldFood(int nutrition, float saturation, int useTicks) {
            super(new Item.Properties().stacksTo(STACK_SIZE).food(
                    new FoodProperties.Builder()
                            .nutrition(nutrition).saturationMod(saturation).alwaysEat()
                            .build()));
            this.useTicks = useTicks;
        }

        @Override
        public int getUseDuration(ItemStack stack) {
            return useTicks;
        }
    }
}
