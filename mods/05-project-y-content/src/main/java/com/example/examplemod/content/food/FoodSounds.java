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

    private FoodSounds() { }

    public static void register() {
    }

    public static SoundEvent of(FoodPresentation food) {
        return switch (food) {
            case BREAD -> BREAD.get();
            case SAUSAGE -> SAUSAGE.get();
            case STEW -> STEW.get();
            case ENERGY -> ENERGY.get();
        };
    }


    private static RegistryObject<SoundEvent> sound(String name) {
        return ExampleMod.SOUND_EVENTS.register(name,
                () -> SoundEvent.createVariableRangeEvent(new ResourceLocation(ExampleMod.MODID, name)));
    }
}
