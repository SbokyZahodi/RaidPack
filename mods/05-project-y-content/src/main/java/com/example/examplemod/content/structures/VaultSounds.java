package com.example.examplemod.content.structures;

import com.example.examplemod.ExampleMod;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvent;
import net.minecraftforge.registries.RegistryObject;

/** Audio of the Granit special-storage door. */
public final class VaultSounds {
    /** Wax seal breaks and the locking bar lets go. */
    public static final RegistryObject<SoundEvent> UNSEAL = sound("vault_unseal");
    /** Heavy leaf swings clear of the opening. */
    public static final RegistryObject<SoundEvent> OPEN = sound("vault_open");
    /** Short dull refusal of a sealed door without a key. */
    public static final RegistryObject<SoundEvent> REFUSE = sound("vault_refuse");

    private VaultSounds() { }

    public static void register() {
    }

    private static RegistryObject<SoundEvent> sound(String name) {
        return ExampleMod.SOUND_EVENTS.register(name,
                () -> SoundEvent.createVariableRangeEvent(new ResourceLocation(ExampleMod.MODID, name)));
    }
}
