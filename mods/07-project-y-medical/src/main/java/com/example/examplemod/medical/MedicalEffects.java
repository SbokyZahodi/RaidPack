package com.example.examplemod.medical;

import com.example.examplemod.ExampleMod;
import com.example.examplemod.content.artefact.ArtefactProperties.Stat;
import com.example.examplemod.infection.InfectionType;
import com.example.examplemod.infection.PlayerInfections;
import com.example.examplemod.inventory.ArtefactEquipment;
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
                float lining = entity instanceof ServerPlayer player ? player.getPersistentData()
                        .getFloat(com.example.examplemod.armor.ArmorProgression.TREATMENT_BONUS_KEY) : 0;
                if (!Float.isFinite(lining)) lining = 0;
                float healing = MedicalBalance.treatmentHealPerTick(entity.getMaxHealth(), amplifier)
                        * (1 + Math.max(0, Math.min(.18F, lining)));
                if (entity instanceof ServerPlayer player) {
                    healing = ArtefactEquipment.scale(player, Stat.HEALING, healing);
                }
                entity.heal(healing);
                if (entity instanceof ServerPlayer player && amplifier == 3
                        && entity.tickCount % (MedicalBalance.TREATMENT_CURE_PERIOD_TICKS
                                / MedicalBalance.SCI_MEDKIT_CURE_PER_SECOND) == 0) {
                    PlayerInfections.reduce(player, InfectionType.RADIATION, 1);
                    PlayerInfections.reduce(player, InfectionType.BIO, 1);
                } else if (entity instanceof ServerPlayer player && amplifier != 3
                        && entity.tickCount % MedicalBalance.TREATMENT_CURE_PERIOD_TICKS == 0) {
                    // Passive trickle, not an instant cleanse: the dose must
                    // still outrun this thin per-second drain to matter.
                    int radiation = MedicalBalance.treatmentRadiationPerSecond(amplifier);
                    if (radiation > 0) {
                        PlayerInfections.reduce(player, InfectionType.RADIATION, radiation);
                    }
                }
            }
        }
    }
}
