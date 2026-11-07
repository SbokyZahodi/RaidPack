package com.example.examplemod.medical;

import com.example.examplemod.ExampleMod;
import com.example.examplemod.infection.InfectionType;
import com.example.examplemod.infection.PlayerInfections;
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
                entity.heal(MedicalBalance.treatmentHealPerTick(entity.getMaxHealth(), amplifier));
                if (entity instanceof ServerPlayer player
                        && entity.tickCount % MedicalBalance.TREATMENT_CURE_PERIOD_TICKS == 0) {
                    // Passive trickle, not an instant cleanse: the dose must
                    // still outrun this thin per-second drain to matter.
                    int radiation = MedicalBalance.treatmentRadiationPerSecond(amplifier);
                    if (radiation > 0) {
                        PlayerInfections.reduce(player, InfectionType.RADIATION, radiation);
                    }
                    if (amplifier == 3) {
                        PlayerInfections.reduce(player, InfectionType.BIO, MedicalBalance.SCI_MEDKIT_CURE_PER_SECOND);
                        PlayerInfections.reduce(player, InfectionType.PSI, MedicalBalance.SCI_MEDKIT_CURE_PER_SECOND);
                    }
                }
            }
        }
    }
}
