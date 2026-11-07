package com.example.examplemod.content.food;

import com.example.examplemod.ExampleMod;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvent;
import net.minecraftforge.registries.RegistryObject;

public final class FoodSounds {
    public static final RegistryObject<SoundEvent> BREAD = sound("food_bread");
    public static final RegistryObject<SoundEvent> SAUSAGE = sound("food_sausage");
    public static final RegistryObject<SoundEvent> STEW = sound("food_stew");
    public static final RegistryObject<SoundEvent> ENERGY = sound("food_energy");
    public static final RegistryObject<SoundEvent> SYNTHETIC = sound("food_synthetic");
    public static final RegistryObject<SoundEvent> PORRIDGE = sound("food_porridge");
    public static final RegistryObject<SoundEvent> TEA = sound("food_tea");

    private FoodSounds() { }

    public static void register() {
    }

    public static SoundEvent of(FoodPresentation food) {
        return switch (food) {
            case BREAD, CHOCOLATE -> BREAD.get();
            case SAUSAGE, PROTEIN -> SAUSAGE.get();
            case STEW, TRAIL, CORN -> STEW.get();
            case ENERGY -> ENERGY.get();
            case SYNTHETIC -> SYNTHETIC.get();
            case HEARTY, PORRIDGE -> PORRIDGE.get();
            case TEA -> TEA.get();
        };
    }

    private static RegistryObject<SoundEvent> sound(String name) {
        return ExampleMod.SOUND_EVENTS.register(name,
                () -> SoundEvent.createVariableRangeEvent(new ResourceLocation(ExampleMod.MODID, name)));
    }
}
