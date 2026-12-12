package com.raidpack.infection;

import com.raidpack.ExampleMod;
import com.raidpack.inventory.ArtefactEquipment;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.UUID;

/**
 * Server-authoritative physical consequences of accumulated contamination and
 * drug toxicity: sluggish movement, slower arm handling, metabolic exhaustion
 * and sprint collapse at critical load.
 */
@Mod.EventBusSubscriber(modid = ExampleMod.MODID, bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class ContaminationConsequences {
    private static final UUID SPEED_PENALTY_ID =
            UUID.fromString("4d6b90c8-7a21-4e9c-9b34-18f2c7e5a041");
    private static final UUID ATTACK_SPEED_PENALTY_ID =
            UUID.fromString("9e3a51f2-1c84-4a67-8d19-62b4f0c3e718");

    private ContaminationConsequences() {
    }

    @SubscribeEvent
    public static void onPlayerTick(TickEvent.PlayerTickEvent event) {
        if (event.phase != TickEvent.Phase.END || !(event.player instanceof ServerPlayer player)) {
            return;
        }
        if (!player.isAlive() || player.isCreative() || player.isSpectator()) {
            setQuantizedPenalty(player.getAttribute(Attributes.MOVEMENT_SPEED),
                    SPEED_PENALTY_ID, "projecty_contamination_slow", 0.0F);
            setQuantizedPenalty(player.getAttribute(Attributes.ATTACK_SPEED),
                    ATTACK_SPEED_PENALTY_ID, "projecty_contamination_fatigue", 0.0F);
            return;
        }

        InfectionLevels levels = PlayerInfections.get(player);
        int toxicity = PlayerToxicity.get(player);

        float speedPenalty = ContaminationConsequencesRules.speedPenalty(levels, toxicity);
        float attackPenalty = ContaminationConsequencesRules.attackSpeedPenalty(levels, toxicity);
        setQuantizedPenalty(player.getAttribute(Attributes.MOVEMENT_SPEED),
                SPEED_PENALTY_ID, "projecty_contamination_slow", speedPenalty);
        setQuantizedPenalty(player.getAttribute(Attributes.ATTACK_SPEED),
                ATTACK_SPEED_PENALTY_ID, "projecty_contamination_fatigue", attackPenalty);

        if (ContaminationConsequencesRules.blocksSprint(levels, toxicity) && player.isSprinting()) {
            player.setSprinting(false);
        }

        float exhaustion = ContaminationConsequencesRules.foodExhaustionPerTick(levels, toxicity);
        if (exhaustion > 0.0F) {
            double drainScale = ArtefactEquipment.hungerDrainMultiplier(player);
            player.causeFoodExhaustion((float) (exhaustion * drainScale));
        }

        int weaknessAmp = ToxicityRules.weaknessAmplifier(toxicity);
        if (weaknessAmp >= 0) {
            maintainToxicityEffect(player, MobEffects.WEAKNESS, weaknessAmp);
        }
        if (ToxicityRules.hasFatigue(toxicity)) {
            maintainToxicityEffect(player, MobEffects.DIG_SLOWDOWN, 0);
        }
    }

    /** Keeps a short toxicity debuff active without overwriting longer or stronger effects. */
    private static void maintainToxicityEffect(ServerPlayer player, MobEffect effect, int amplifier) {
        MobEffectInstance existing = player.getEffect(effect);
        if (existing == null || existing.getAmplifier() < amplifier
                || (existing.getAmplifier() == amplifier && existing.getDuration() <= 30)) {
            player.addEffect(new MobEffectInstance(effect, 50, amplifier, true, false, false));
        }
    }

    /** Applies a transient MULTIPLY_TOTAL penalty quantized to 1% steps to avoid attribute packet churn. */
    private static void setQuantizedPenalty(AttributeInstance attribute, UUID id, String name, float penalty) {
        if (attribute == null) {
            return;
        }
        double quantized = -Math.round(Math.max(0.0F, penalty) * 100.0D) / 100.0D;
        AttributeModifier existing = attribute.getModifier(id);
        if (quantized >= -0.005D) {
            if (existing != null) {
                attribute.removeModifier(id);
            }
            return;
        }
        if (existing != null && Math.abs(existing.getAmount() - quantized) < 0.0001D) {
            return;
        }
        if (existing != null) {
            attribute.removeModifier(id);
        }
        attribute.addTransientModifier(new AttributeModifier(
                id, name, quantized, AttributeModifier.Operation.MULTIPLY_TOTAL));
    }
}
