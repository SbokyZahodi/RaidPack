package com.example.examplemod.content.food;

import com.example.examplemod.ExampleMod;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.food.FoodProperties;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.UseAnim;
import net.minecraft.world.level.Level;
import net.minecraftforge.registries.RegistryObject;

/**
 * Canned field stimulant as a real Project Y item instead of the vanilla milk
 * bucket stand-in.
 *
 * <p>The can keeps the authored drinking scene and the Project Y OBJ mesh from
 * {@link FoodPresentation#ENERGY}; the stack itself is a normal consumable that
 * restores a little hunger and grants a short speed boost. Vanilla milk is no
 * longer borrowed or re-skinned by the food system.</p>
 */
public final class EnergyDrinkContent {
    /** Hunger points restored by one can. */
    public static final int NUTRITION = 2;
    public static final float SATURATION = 0.4F;
    /** Field drinks stack like bottles, not like meals. */
    public static final int STACK_SIZE = 16;
    /** Speed I for a minute, the cheap everyday counterpart of caffeine tablets. */
    public static final int SPEED_TICKS = 60 * 20;
    public static final int SPEED_AMPLIFIER = 0;
    /** Held-to-mouth time; stays equal to the authored drinking scene. */
    public static final int USE_TICKS = FoodPresentation.ENERGY.ticks;

    /** Registry id and path are owned by the presentation entry, so they cannot drift. */
    public static final RegistryObject<Item> ENERGY_DRINK = ExampleMod.ITEMS.register(
            FoodPresentation.ENERGY.itemId.getPath(), EnergyDrinkItem::new);

    private EnergyDrinkContent() { }

    public static void register() { }

    /** Ordinary drinkable can: the shared food scene owns the hands and the can timer. */
    public static final class EnergyDrinkItem extends Item {
        public EnergyDrinkItem() {
            super(new Item.Properties().stacksTo(STACK_SIZE).food(new FoodProperties.Builder()
                    .nutrition(NUTRITION).saturationMod(SATURATION).alwaysEat().build()));
        }

        @Override
        public UseAnim getUseAnimation(ItemStack stack) {
            return UseAnim.DRINK;
        }

        @Override
        public int getUseDuration(ItemStack stack) {
            return USE_TICKS;
        }

        @Override
        public ItemStack finishUsingItem(ItemStack stack, Level level, LivingEntity consumer) {
            ItemStack result = super.finishUsingItem(stack, level, consumer);
            if (!level.isClientSide) {
                consumer.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SPEED,
                        SPEED_TICKS, SPEED_AMPLIFIER, false, false, true));
            }
            return result;
        }
    }
}
