package com.raidpack.medical;

import com.raidpack.infection.PlayerToxicity;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Rarity;
import net.minecraft.world.level.Level;

/** Энтеросорбент: blister tablets that actively purge accumulated toxicity over 30 seconds. */
public final class EnterosorbentTabletsItem extends MedicalItem {
    public EnterosorbentTabletsItem() {
        super(0.0F, MedicalBalance.ENTEROSORBENT_USE_TICKS,
                null, null, null,
                "hud.raidpack.medical.enterosorbent_tablets", "tablets", Rarity.COMMON,
                0, 0, MedicalBalance.ENTEROSORBENT_HUNGER_PERCENT, 0);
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
            PlayerToxicity.startDetox(player,
                    MedicalBalance.ENTEROSORBENT_CURE_AMOUNT,
                    MedicalBalance.ENTEROSORBENT_DURATION_TICKS);
        }
        return super.finishUsingItem(stack, level, entity);
    }
}
