package com.raidpack.medical;

import com.raidpack.infection.PlayerToxicity;
import com.raidpack.infection.ToxicityRules;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Rarity;
import net.minecraft.world.level.Level;

/** Морфин: combat analgesic injector restoring health to full immediately with high toxicity. */
public final class MorphineItem extends MedicalItem {
    public MorphineItem() {
        super(0.0F, MedicalBalance.MORPHINE_USE_TICKS,
                null, null, null,
                "hud.raidpack.medical.morphine", "medcocktail", Rarity.RARE,
                0, 0, MedicalBalance.MORPHINE_HUNGER_PERCENT, MedicalBalance.MORPHINE_TOXICITY);
    }

    @Override
    public ItemStack finishUsingItem(ItemStack stack, Level level, LivingEntity entity) {
        if (!level.isClientSide && entity instanceof ServerPlayer player) {
            float missing = player.getMaxHealth() - player.getHealth();
            if (missing > 0.0F) {
                float efficiency = ToxicityRules.medicineEfficiencyMultiplier(PlayerToxicity.get(player));
                player.heal(missing * efficiency);
            }
        }
        return super.finishUsingItem(stack, level, entity);
    }
}
