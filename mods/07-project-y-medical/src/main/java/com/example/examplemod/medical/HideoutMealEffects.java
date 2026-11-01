package com.example.examplemod.medical;

import com.example.examplemod.ExampleMod;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.effect.MobEffectCategory;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraftforge.event.entity.living.LivingHurtEvent;
import net.minecraftforge.event.entity.living.LivingHealEvent;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.AttributeMap;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.registries.DeferredRegister;
import net.minecraftforge.registries.ForgeRegistries;
import net.minecraftforge.registries.RegistryObject;

/** Meal effects have their own identity; eating never clears unrelated medicine. */
@Mod.EventBusSubscriber(modid = ExampleMod.MODID)
public final class HideoutMealEffects {
    private static final DeferredRegister<MobEffect> EFFECTS = DeferredRegister.create(ForgeRegistries.MOB_EFFECTS, ExampleMod.MODID);
    public static final RegistryObject<MobEffect> TRAIL = EFFECTS.register("meal_trail", () ->
            new MealEffect().addAttributeModifier(Attributes.MOVEMENT_SPEED,
                    "7843ed97-97a5-4f82-ab4d-09acc7d578db", 0.05, AttributeModifier.Operation.MULTIPLY_TOTAL));
    public static final RegistryObject<MobEffect> HEARTY = EFFECTS.register("meal_hearty", MealEffect::new);
    public static final RegistryObject<MobEffect> ENDURANCE = EFFECTS.register("meal_endurance", () ->
            new EnduranceEffect().addAttributeModifier(Attributes.MAX_HEALTH,
                    "f918a6c5-bfea-4bc0-9de2-2b6abe399428", 0.10, AttributeModifier.Operation.MULTIPLY_TOTAL));
    public static final RegistryObject<MobEffect> RECOVERY = EFFECTS.register("meal_recovery", MealEffect::new);
    private HideoutMealEffects() { }
    public static void register(IEventBus bus) { EFFECTS.register(bus); }
    public static void clearMeals(LivingEntity consumer) {
        consumer.removeEffect(TRAIL.get());
        consumer.removeEffect(HEARTY.get());
        consumer.removeEffect(ENDURANCE.get());
        consumer.removeEffect(RECOVERY.get());
    }
    @SubscribeEvent
    public static void onHeal(LivingHealEvent event) {
        if (!event.getEntity().level().isClientSide && event.getEntity().hasEffect(RECOVERY.get()))
            event.setAmount(event.getAmount() * 1.15F);
    }
    private static class MealEffect extends MobEffect {
        MealEffect() { super(MobEffectCategory.BENEFICIAL, 0xE2AA52); }
    }
    private static final class EnduranceEffect extends MealEffect {
        @Override public void removeAttributeModifiers(LivingEntity entity, AttributeMap attributes, int amplifier) {
            super.removeAttributeModifiers(entity, attributes, amplifier);
            if (entity.getHealth() > entity.getMaxHealth()) entity.setHealth(entity.getMaxHealth());
        }
    }
    @SubscribeEvent
    public static void onHurt(LivingHurtEvent event) {
        if (!event.getEntity().level().isClientSide && event.getEntity().hasEffect(HEARTY.get())
                && !event.getSource().is(net.minecraft.tags.DamageTypeTags.BYPASSES_INVULNERABILITY))
            event.setAmount(event.getAmount() * 0.95F);
    }
}
