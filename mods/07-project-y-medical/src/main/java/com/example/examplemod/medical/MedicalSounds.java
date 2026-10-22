package com.example.examplemod.medical;

import com.example.examplemod.ExampleMod;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvent;
import net.minecraftforge.registries.RegistryObject;

/** Recorded medical foley, registered on the shared sound registry. */
public final class MedicalSounds {
    public static final RegistryObject<SoundEvent> MEDKIT_OPEN = sound("medical_medkit_open");
    public static final RegistryObject<SoundEvent> MEDKIT_CLOSE = sound("medical_medkit_close");
    public static final RegistryObject<SoundEvent> TABLETS_HANDLE = sound("medical_tablets_handle");
    public static final RegistryObject<SoundEvent> TABLETS_POP = sound("medical_tablets_pop");
    public static final RegistryObject<SoundEvent> TABLETS_SWALLOW = sound("medical_tablets_swallow");

    private MedicalSounds() {
    }

    private static RegistryObject<SoundEvent> sound(String name) {
        return ExampleMod.SOUND_EVENTS.register(name,
                () -> SoundEvent.createVariableRangeEvent(new ResourceLocation(ExampleMod.MODID, name)));
    }

    public static void register() {
        // Static initializers attach the events before registry loading.
    }
}
