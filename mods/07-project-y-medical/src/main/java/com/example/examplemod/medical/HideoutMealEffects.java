package com.example.examplemod.medical;

import com.example.examplemod.ExampleMod;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.effect.MobEffectCategory;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraftforge.event.entity.living.LivingHurtEvent;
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
                    "7843ed97-97a5-4f82-ab4d-09acc7d578db", 0.10, AttributeModifier.Operation.MULTIPLY_TOTAL));
    public static final RegistryObject<MobEffect> HEARTY = EFFECTS.register("meal_hearty", MealEffect::new);
    private HideoutMealEffects() { }
    public static void register(IEventBus bus) { EFFECTS.register(bus); }
    private static final class MealEffect extends MobEffect {
        MealEffect() { super(MobEffectCategory.BENEFICIAL, 0xE2AA52); }
    }
    @SubscribeEvent
    public static void onHurt(LivingHurtEvent event) {
        if (!event.getEntity().level().isClientSide && event.getEntity().hasEffect(HEARTY.get())
                && !event.getSource().is(net.minecraft.tags.DamageTypeTags.BYPASSES_INVULNERABILITY))
            event.setAmount(event.getAmount() * 0.90F);
    }
}
