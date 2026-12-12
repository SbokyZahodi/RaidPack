package com.raidpack.medical;

import com.raidpack.infection.PlayerToxicity;
import com.raidpack.infection.ToxicityRules;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Rarity;
import net.minecraft.world.level.Level;

/** Oral stimulant using the shared medical channel and consumption rules. */
public final class CaffeineTabletsItem extends MedicalItem {
    public CaffeineTabletsItem() {
        super(0.0F, MedicalBalance.CAFFEINE_USE_TICKS,
                null, null, null,
                "hud.raidpack.medical.caffeine_tablets", "tablets", Rarity.UNCOMMON,
                0, 0, MedicalBalance.CAFFEINE_HUNGER_PERCENT, MedicalBalance.CAFFEINE_TOXICITY);
    }

    @Override
    public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        InteractionResultHolder<ItemStack> result = super.use(level, player, hand);
        if (!level.isClientSide) {
            level.playSound(null, player.getX(), player.getY(), player.getZ(),
                    MedicalSounds.TABLETS_HANDLE.get(), player.getSoundSource(), 0.45F, 1.0F);
        }
        return result;
    }

    @Override
    public void onUseTick(Level level, LivingEntity entity, ItemStack stack, int count) {
        if (level.isClientSide) {
            return;
        }
        int elapsed = getUseDuration(stack) - count;
        if (elapsed == CaffeineUseSequence.POP_TICK || elapsed == CaffeineUseSequence.SWALLOW_TICK) {
            level.playSound(null, entity.getX(), entity.getY(), entity.getZ(),
                    elapsed == CaffeineUseSequence.POP_TICK
                            ? MedicalSounds.TABLETS_POP.get() : MedicalSounds.TABLETS_SWALLOW.get(),
                    entity.getSoundSource(), 0.45F, 1.0F);
        }
    }

    @Override
    public ItemStack finishUsingItem(ItemStack stack, Level level, LivingEntity entity) {
        if (!level.isClientSide && entity instanceof ServerPlayer player) {
            // Speed I multiplies movement speed by 1.2. Vanilla merges repeated
            // applications by refreshing duration, without stacking modifiers;
            // stronger existing speed effects retain their usual priority.
            float efficiency = ToxicityRules.medicineEfficiencyMultiplier(PlayerToxicity.get(player));
            int duration = Math.max(40, Math.round(MedicalBalance.CAFFEINE_SPEED_TICKS * efficiency));
            player.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SPEED,
                    duration,
                    MedicalBalance.CAFFEINE_SPEED_AMPLIFIER, false, false, true));
        }
        return super.finishUsingItem(stack, level, entity);
    }
}
