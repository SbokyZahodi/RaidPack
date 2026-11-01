package com.example.examplemod.content.food;

import com.example.examplemod.ExampleMod;
import net.minecraft.world.food.FoodProperties;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.registries.RegistryObject;

/**
 * Project Y field foods: a second tin can (sweet corn), a chocolate bar, a
 * protein bar and the individual field ration box.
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
    /** The ration box is a whole day of food: it fills the whole hunger bar. */
    public static final int IRP_NUTRITION = 20;
    public static final float IRP_SATURATION = 1.0F;
    /** Field food stacks like bottles, not like prepared meals. */
    public static final int STACK_SIZE = 16;
    /** One ration box is a single-issue kit: it is carried one at a time. */
    public static final int IRP_STACK_SIZE = 1;

    public static final RegistryObject<Item> CANNED_CORN = ExampleMod.ITEMS.register(
            FoodPresentation.CORN.itemId.getPath(), () -> new FieldFood(
                    CORN_NUTRITION, CORN_SATURATION, FoodPresentation.CORN.ticks));
    public static final RegistryObject<Item> CHOCOLATE = ExampleMod.ITEMS.register(
            FoodPresentation.CHOCOLATE.itemId.getPath(), () -> new FieldFood(
                    CHOCOLATE_NUTRITION, CHOCOLATE_SATURATION, FoodPresentation.CHOCOLATE.ticks));
    public static final RegistryObject<Item> PROTEIN_BAR = ExampleMod.ITEMS.register(
            FoodPresentation.PROTEIN.itemId.getPath(), () -> new FieldFood(
                    PROTEIN_NUTRITION, PROTEIN_SATURATION, FoodPresentation.PROTEIN.ticks));
    public static final RegistryObject<Item> IRP = ExampleMod.ITEMS.register(
            FoodPresentation.IRP.itemId.getPath(), () -> new FieldFood(
                    IRP_NUTRITION, IRP_SATURATION, FoodPresentation.IRP.ticks, IRP_STACK_SIZE,
                    false));

    public static void register() { }

    /** Ordinary edible field food; the shared food scene owns hands and timer. */
    public static final class FieldFood extends Item {
        private final int useTicks;

        public FieldFood(int nutrition, float saturation, int useTicks) {
            this(nutrition, saturation, useTicks, STACK_SIZE, true);
        }

        public FieldFood(int nutrition, float saturation, int useTicks, int stackSize) {
            this(nutrition, saturation, useTicks, stackSize, true);
        }

        /**
         * @param alwaysEat whether the item may also be used on a full hunger bar;
         *                  the ration box fills the whole bar, so it is only
         *                  started when the player is actually hungry
         */
        public FieldFood(int nutrition, float saturation, int useTicks, int stackSize,
                         boolean alwaysEat) {
            super(new Item.Properties().stacksTo(stackSize).food(
                    food(nutrition, saturation, alwaysEat)));
            this.useTicks = useTicks;
        }

        private static FoodProperties food(int nutrition, float saturation, boolean alwaysEat) {
            FoodProperties.Builder builder = new FoodProperties.Builder()
                    .nutrition(nutrition).saturationMod(saturation);
            if (alwaysEat) {
                builder.alwaysEat();
            }
            return builder.build();
        }

        @Override
        public int getUseDuration(ItemStack stack) {
            return useTicks;
        }
    }
}
