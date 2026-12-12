package com.raidpack.medical;

import com.raidpack.infection.InfectionDetox;
import com.raidpack.infection.InfectionType;
import com.raidpack.infection.PlayerToxicity;
import com.raidpack.infection.ToxicityRules;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Rarity;
import net.minecraft.world.level.Level;

/**
 * Specialized detox tablets: clear 300 contamination over 15 seconds while
 * raising player toxicity and imposing mild side-effect costs.
 */
public final class InfectionTabletItem extends MedicalItem {
    public record Spec(
            String statusKey,
            Rarity rarity,
            int hungerPercent,
            InfectionType detoxType,
            int detoxUnits,
            int detoxDurationTicks,
            int toxicityDose,
            int slownessTicks,
            int weaknessTicks,
            int nauseaTicks) {
    }

    private final Spec spec;

    public InfectionTabletItem(Spec spec) {
        super(0.0F, MedicalBalance.INFECTION_TABLET_USE_TICKS,
                null, null, null,
                spec.statusKey(), "tablets", spec.rarity(),
                0, 0, spec.hungerPercent());
        this.spec = spec;
    }

    public Spec spec() {
        return spec;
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
            if (spec.detoxType() != null && spec.detoxUnits() > 0 && spec.detoxDurationTicks() > 0) {
                float efficiency = ToxicityRules.medicineEfficiencyMultiplier(PlayerToxicity.get(player));
                int effectiveUnits = Math.max(1, Math.round(spec.detoxUnits() * efficiency));
                InfectionDetox.start(player, spec.detoxType(), effectiveUnits, spec.detoxDurationTicks());
            }
            if (spec.toxicityDose() > 0) {
                PlayerToxicity.add(player, spec.toxicityDose());
            }
            if (spec.slownessTicks() > 0) {
                player.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SLOWDOWN,
                        spec.slownessTicks(), 0, false, false, true));
            }
            if (spec.weaknessTicks() > 0) {
                player.addEffect(new MobEffectInstance(MobEffects.WEAKNESS,
                        spec.weaknessTicks(), 0, false, false, true));
            }
            if (spec.nauseaTicks() > 0) {
                player.addEffect(new MobEffectInstance(MobEffects.CONFUSION,
                        spec.nauseaTicks(), 0, false, false, true));
            }
        }
        return super.finishUsingItem(stack, level, entity);
    }

    public static InfectionTabletItem antirad() {
        return new InfectionTabletItem(new Spec(
                "hud.raidpack.medical.antirad_tablets", Rarity.UNCOMMON,
                MedicalBalance.ANTIRAD_HUNGER_PERCENT,
                InfectionType.RADIATION,
                MedicalBalance.DETOX_CURE_AMOUNT,
                MedicalBalance.DETOX_DURATION_TICKS,
                MedicalBalance.DETOX_TOXICITY_DOSE,
                0,
                MedicalBalance.ANTIRAD_WEAKNESS_TICKS,
                0));
    }

    public static InfectionTabletItem bioSorbent() {
        return new InfectionTabletItem(new Spec(
                "hud.raidpack.medical.bio_sorbent_tablets", Rarity.UNCOMMON,
                MedicalBalance.BIO_SORBENT_HUNGER_PERCENT,
                InfectionType.BIO,
                MedicalBalance.DETOX_CURE_AMOUNT,
                MedicalBalance.DETOX_DURATION_TICKS,
                MedicalBalance.DETOX_TOXICITY_DOSE,
                MedicalBalance.BIO_SORBENT_SLOWNESS_TICKS,
                0,
                0));
    }

    public static InfectionTabletItem psiBlocker() {
        return new InfectionTabletItem(new Spec(
                "hud.raidpack.medical.psi_blocker_tablets", Rarity.UNCOMMON,
                MedicalBalance.PSI_BLOCKER_HUNGER_PERCENT,
                InfectionType.PSI,
                MedicalBalance.DETOX_CURE_AMOUNT,
                MedicalBalance.DETOX_DURATION_TICKS,
                MedicalBalance.DETOX_TOXICITY_DOSE,
                0,
                MedicalBalance.PSI_BLOCKER_WEAKNESS_TICKS,
                MedicalBalance.PSI_BLOCKER_NAUSEA_TICKS));
    }
}
