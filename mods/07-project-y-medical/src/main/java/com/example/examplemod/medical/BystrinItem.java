package com.example.examplemod.medical;

import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Rarity;
import net.minecraft.world.level.Level;

/**
 * Быстрин: stimulant injector that reuses the med cocktail jab animation.
 *
 * <p>The item channels with the {@code medcocktail} animation key, so the
 * first-person animator and the optional third-person pose replay the exact
 * same wrist-injection choreography; only the drawn model differs (the
 * injector selects its own body/plunger/dose models in
 * {@code MedCocktailVisual}). No healing — one injection grants five minutes
 * of Speed I (+20% movement speed).</p>
 */
public final class BystrinItem extends MedicalItem {
    public BystrinItem() {
        super(0.0F, MedicalBalance.BYSTRIN_USE_TICKS,
                null, null, null,
                "hud.examplemod.medical.bystrin", "medcocktail", Rarity.UNCOMMON,
                0, 0, MedicalBalance.BYSTRIN_HUNGER_PERCENT);
    }

    @Override
    public ItemStack finishUsingItem(ItemStack stack, Level level, LivingEntity entity) {
        if (!level.isClientSide && entity instanceof ServerPlayer player) {
            // Speed I multiplies movement speed by 1.2. Vanilla refreshes the
            // duration on a second dose without stacking modifiers.
            player.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SPEED,
                    MedicalBalance.BYSTRIN_SPEED_TICKS,
                    MedicalBalance.BYSTRIN_SPEED_AMPLIFIER, false, false, true));
        }
        return super.finishUsingItem(stack, level, entity);
    }
}
