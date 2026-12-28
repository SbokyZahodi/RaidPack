package com.raidpack.content.structures;

import com.raidpack.ExampleMod;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvent;
import net.minecraftforge.registries.RegistryObject;

/** Audio of the Granit special-storage doors and dungeon bulkhead airlock. */
public final class VaultSounds {
    /** Wax seal breaks and the locking bar lets go. */
    public static final RegistryObject<SoundEvent> UNSEAL = sound("vault_unseal");
    /** Heavy leaf swings clear of the opening. */
    public static final RegistryObject<SoundEvent> OPEN = sound("vault_open");
    /** Short dull refusal of a sealed door without a key. */
    public static final RegistryObject<SoundEvent> REFUSE = sound("vault_refuse");

    /** Seamless stereo airlock hatch transition cycle for the 7x5 Granit dungeon bulkhead. */
    public static final RegistryObject<SoundEvent> GRANIT_BULKHEAD_TRANSITION = sound("granit_bulkhead_transition");
    /** Mono 3D positional airlock opening cue heard by bystanders standing near the bulkhead. */
    public static final RegistryObject<SoundEvent> GRANIT_BULKHEAD_OPEN_WORLD = sound("granit_bulkhead_open_world");

    private VaultSounds() { }

    public static void register() {
    }

    private static RegistryObject<SoundEvent> sound(String name) {
        return ExampleMod.SOUND_EVENTS.register(name,
                () -> SoundEvent.createVariableRangeEvent(new ResourceLocation(ExampleMod.MODID, name)));
    }
}
