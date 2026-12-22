package com.raidpack.medical;

import com.raidpack.ExampleMod;
import com.raidpack.infection.InfectionType;
import com.raidpack.infection.PlayerInfections;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.effect.MobEffectCategory;
import net.minecraft.world.entity.LivingEntity;
import net.minecraftforge.event.entity.living.LivingHealEvent;
import net.minecraftforge.event.entity.living.LivingHurtEvent;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.registries.DeferredRegister;
import net.minecraftforge.registries.ForgeRegistries;
import net.minecraftforge.registries.RegistryObject;

/** Server-authoritative treatment and medbay prophylaxis with vanilla effect synchronization. */
@Mod.EventBusSubscriber(modid = ExampleMod.MODID)
public final class MedicalEffects {
    public static final String TREATMENT_SPEED_KEY = "project_y_treatment_speed";
    public static final String TREATMENT_EFFICIENCY_KEY = "project_y_treatment_efficiency";
    public static final int PROPHYLAXIS_DURATION_MINUTES = 5;
    public static final int PROPHYLAXIS_DURATION_TICKS = PROPHYLAXIS_DURATION_MINUTES * 60 * 20;
    public static final int PROPHYLAXIS_HEAL_BONUS_PERCENT = 15;
    public static final int PROPHYLAXIS_DAMAGE_REDUCTION_PERCENT = 5;
    private static final DeferredRegister<MobEffect> EFFECTS =
            DeferredRegister.create(ForgeRegistries.MOB_EFFECTS, ExampleMod.MODID);
    public static final RegistryObject<MobEffect> HEALING = EFFECTS.register("healing", Healing::new);
    public static final RegistryObject<MobEffect> PROPHYLAXIS = EFFECTS.register("prophylaxis", Prophylaxis::new);

    private MedicalEffects() { }

    public static void register(IEventBus bus) {
        EFFECTS.register(bus);
    }

    public static float applyProphylaxisHeal(float amount) {
        return amount * (1.0F + PROPHYLAXIS_HEAL_BONUS_PERCENT / 100.0F);
    }

    public static float applyProphylaxisDamage(float amount) {
        return amount * (1.0F - PROPHYLAXIS_DAMAGE_REDUCTION_PERCENT / 100.0F);
    }

    @SubscribeEvent
    public static void onHeal(LivingHealEvent event) {
        if (!event.getEntity().level().isClientSide && event.getEntity().hasEffect(PROPHYLAXIS.get())) {
            event.setAmount(applyProphylaxisHeal(event.getAmount()));
        }
    }

    @SubscribeEvent
    public static void onHurt(LivingHurtEvent event) {
        if (!event.getEntity().level().isClientSide
                && event.getEntity().hasEffect(PROPHYLAXIS.get())
                && !event.getSource().is(DamageTypeTags.BYPASSES_INVULNERABILITY)) {
            event.setAmount(applyProphylaxisDamage(event.getAmount()));
        }
    }

    private static final class Prophylaxis extends MobEffect {
        private Prophylaxis() {
            super(MobEffectCategory.BENEFICIAL, 0x7EB88A);
        }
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
