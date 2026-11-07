package com.example.examplemod.content.food;

import com.example.examplemod.ExampleMod;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.network.chat.Component;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.food.FoodProperties;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Rarity;
import net.minecraft.world.item.UseAnim;
import net.minecraft.world.level.Level;
import net.minecraftforge.registries.RegistryObject;

/** Long-acting bottled stimulant with an authored screw-cap drinking scene. */
public final class SyntheticDrinkContent {
    public static final int SPEED_TICKS = 5 * 60 * 20;
    /** Speed I, the same +20% movement bonus as caffeine. */
    public static final int SPEED_AMPLIFIER = 0;
    public static final int USE_TICKS = FoodPresentation.SYNTHETIC.ticks;

    public static final RegistryObject<Item> SYNTHETIC = ExampleMod.ITEMS.register(
            FoodPresentation.SYNTHETIC.itemId.getPath(), SyntheticDrinkItem::new);

    private SyntheticDrinkContent() { }

    public static void register() { }

    public static final class SyntheticDrinkItem extends Item {
        public SyntheticDrinkItem() {
            // A stimulant can be used at full hunger and supplies no meal buff.
            super(new Item.Properties().stacksTo(16).rarity(Rarity.UNCOMMON).food(
                    new FoodProperties.Builder().nutrition(0).saturationMod(0).alwaysEat().build()));
        }

        @Override
        public UseAnim getUseAnimation(ItemStack stack) { return UseAnim.DRINK; }

        @Override
        public int getUseDuration(ItemStack stack) { return USE_TICKS; }

        @Override
        public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
            if (!player.getItemInHand(hand == InteractionHand.MAIN_HAND
                    ? InteractionHand.OFF_HAND : InteractionHand.MAIN_HAND).isEmpty()) {
                if (!level.isClientSide) player.displayClientMessage(
                        Component.translatable("item.examplemod.synthetic.free_hand"), true);
                return InteractionResultHolder.fail(player.getItemInHand(hand));
            }
            return super.use(level, player, hand);
        }

        @Override
        public void onUseTick(Level level, LivingEntity entity, ItemStack stack, int count) {
            if (entity instanceof Player player && !player.getItemInHand(
                    player.getUsedItemHand() == InteractionHand.MAIN_HAND
                            ? InteractionHand.OFF_HAND : InteractionHand.MAIN_HAND).isEmpty()) {
                entity.stopUsingItem();
            }
        }

        @Override
        public ItemStack finishUsingItem(ItemStack stack, Level level, LivingEntity consumer) {
            ItemStack result = super.finishUsingItem(stack, level, consumer);
            if (!level.isClientSide) {
                // Vanilla merges durations with caffeine/other Speed I sources;
                // drinking again never stacks another movement modifier.
                consumer.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SPEED,
                        SPEED_TICKS, SPEED_AMPLIFIER, false, false, true));
            }
            return result;
        }
    }
}
