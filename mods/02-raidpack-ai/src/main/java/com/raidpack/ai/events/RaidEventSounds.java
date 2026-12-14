package com.raidpack.ai.events;

import com.raidpack.ExampleMod;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvent;
import net.minecraftforge.registries.RegistryObject;

/** Original spatial event sounds; no vanilla firework or explosion substitutes. */
public final class RaidEventSounds {
    /** Enough range for a drop site 176–240 blocks out. */
    private static final int RANGE = 512;
    public static final RegistryObject<SoundEvent> AIRDROP_DESCENT = register("airdrop_descent");
    public static final RegistryObject<SoundEvent> AIRDROP_LAND = register("airdrop_land", 160);
    public static final RegistryObject<SoundEvent> AIRDROP_ROTOR = register("airdrop_rotor", 512);
    public static final RegistryObject<SoundEvent> AIRDROP_CANOPY = register("airdrop_canopy", 40);
    public static final RegistryObject<SoundEvent> AIRDROP_FABRIC_SETTLE = register("airdrop_fabric_settle", 48);
    public static final RegistryObject<SoundEvent> RIFT_IDLE = register("rift_idle", 24);
    public static final RegistryObject<SoundEvent> RIFT_RUNNING = register("rift_running", 40);
    public static final RegistryObject<SoundEvent> RIFT_START = register("rift_start", 40);
    public static final RegistryObject<SoundEvent> RIFT_WAVE = register("rift_wave", 24);
    public static final RegistryObject<SoundEvent> RIFT_FINISH = register("rift_finish", 40);
    public static final RegistryObject<SoundEvent> SCANNER_LOCK = register("scanner_lock", 16);
    public static final RegistryObject<SoundEvent> SCANNER_PULSE = register("scanner_pulse", 16);
    public static final RegistryObject<SoundEvent> SCANNER_COMPLETE = register("scanner_complete", 20);
    public static final RegistryObject<SoundEvent> SCANNER_BEACON = register("scanner_beacon", 22);
    private static RegistryObject<SoundEvent> register(String name) {
        return register(name, RANGE);
    }
    private static RegistryObject<SoundEvent> register(String name, int range) {
        return ExampleMod.SOUND_EVENTS.register(name,
                () -> SoundEvent.createFixedRangeEvent(new ResourceLocation(ExampleMod.MODID, name), range));
    }
    public static void register() { }
    private RaidEventSounds() { }
}
