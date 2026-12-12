package com.raidpack.medical;

import com.raidpack.ExampleMod;
import com.raidpack.infection.InfectionType;
import com.raidpack.infection.PlayerInfections;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.effect.MobEffectCategory;
import net.minecraft.world.entity.LivingEntity;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.registries.DeferredRegister;
import net.minecraftforge.registries.ForgeRegistries;
import net.minecraftforge.registries.RegistryObject;

/** Server-authoritative treatment with vanilla effect synchronization and persistence. */
public final class MedicalEffects {
    public static final String TREATMENT_SPEED_KEY = "project_y_treatment_speed";
    public static final String TREATMENT_EFFICIENCY_KEY = "project_y_treatment_efficiency";
    private static final DeferredRegister<MobEffect> EFFECTS =
            DeferredRegister.create(ForgeRegistries.MOB_EFFECTS, ExampleMod.MODID);
    public static final RegistryObject<MobEffect> HEALING = EFFECTS.register("healing", Healing::new);

    private MedicalEffects() { }

    public static void register(IEventBus bus) {
        EFFECTS.register(bus);
    }

    private static final class Healing extends MobEffect {
        private Healing() {
            super(MobEffectCategory.BENEFICIAL, 0xFFAF32);
        }

        @Override
        public boolean isDurationEffectTick(int duration, int amplifier) {
            return duration > 0;
        }

        @Override
        public void applyEffectTick(LivingEntity entity, int amplifier) {
            if (!entity.level().isClientSide) {
                float lining = entity instanceof ServerPlayer player ? player.getPersistentData()
                        .getFloat(com.raidpack.armor.ArmorProgression.TREATMENT_BONUS_KEY) : 0;
                if (!Float.isFinite(lining)) lining = 0;
                float speed = 1.0F;
                float efficiency = 1.0F;
                if (entity instanceof ServerPlayer player) {
                    var data = player.getPersistentData();
                    if (data.contains(TREATMENT_SPEED_KEY)) {
                        float stored = data.getFloat(TREATMENT_SPEED_KEY);
                        if (Float.isFinite(stored) && stored > 0.0F) {
                            speed = Math.max(0.35F, Math.min(2.00F, stored));
                        }
                    }
                    if (data.contains(TREATMENT_EFFICIENCY_KEY)) {
                        float stored = data.getFloat(TREATMENT_EFFICIENCY_KEY);
                        if (Float.isFinite(stored) && stored > 0.0F) {
                            efficiency = Math.max(com.raidpack.infection.ToxicityRules.MIN_MEDICINE_EFFICIENCY,
                                    Math.min(1.00F, stored));
                        }
                    }
                }
                float healing = MedicalBalance.treatmentHealPerTick(entity.getMaxHealth(), amplifier)
                        * (1 + Math.max(0, Math.min(.18F, lining)))
                        * speed
                        * efficiency;
                entity.heal(healing);
                if (entity instanceof ServerPlayer player && amplifier == 3
                        && entity.tickCount % (MedicalBalance.TREATMENT_CURE_PERIOD_TICKS
                                / MedicalBalance.SCI_MEDKIT_CURE_PER_SECOND) == 0) {
                    PlayerInfections.reduce(player, InfectionType.RADIATION, 1);
                    PlayerInfections.reduce(player, InfectionType.BIO, 1);
                } else if (entity instanceof ServerPlayer player && amplifier != 3
                        && entity.tickCount % MedicalBalance.TREATMENT_CURE_PERIOD_TICKS == 0) {
                    int radiation = MedicalBalance.treatmentRadiationPerSecond(amplifier);
                    if (radiation > 0) {
                        PlayerInfections.reduce(player, InfectionType.RADIATION, radiation);
                    }
                }
            }
        }
    }
}
