package com.raidpack.medical;

import com.raidpack.infection.PlayerToxicity;
import com.raidpack.infection.ToxicityRules;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Rarity;
import net.minecraft.world.level.Level;

/**
 * Adrenaline: stimulant injector that reuses the med cocktail jab animation.
 *
 * <p>The item channels with the {@code medcocktail} animation key, so the
 * first-person animator and the optional third-person pose replay the exact
 * same wrist-injection choreography; only the drawn model differs (the
 * injector selects its own body/plunger/dose models in
 * {@code MedCocktailVisual}). No healing — one injection grants twenty
 * minutes of Speed I (+20% movement speed).</p>
 */
public final class AdrenalineItem extends MedicalItem {
    public AdrenalineItem() {
        super(0.0F, MedicalBalance.ADRENALINE_USE_TICKS,
                null, null, null,
                "hud.raidpack.medical.adrenaline", "medcocktail", Rarity.UNCOMMON,
                0, 0, MedicalBalance.ADRENALINE_HUNGER_PERCENT, MedicalBalance.ADRENALINE_TOXICITY);
    }

    @Override
    public ItemStack finishUsingItem(ItemStack stack, Level level, LivingEntity entity) {
        if (!level.isClientSide && entity instanceof ServerPlayer player) {
            // Speed I multiplies movement speed by 1.2. Vanilla refreshes the
            // duration on a second dose without stacking modifiers.
            float efficiency = ToxicityRules.medicineEfficiencyMultiplier(PlayerToxicity.get(player));
            int duration = Math.max(40, Math.round(MedicalBalance.ADRENALINE_SPEED_TICKS * efficiency));
            player.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SPEED,
                    duration,
                    MedicalBalance.ADRENALINE_SPEED_AMPLIFIER, false, false, true));
        }
        return super.finishUsingItem(stack, level, entity);
    }
}
