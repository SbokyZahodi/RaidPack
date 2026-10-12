package com.example.examplemod.anomalies;

import com.example.examplemod.ExampleMod;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvent;
import net.minecraftforge.registries.DeferredRegister;
import net.minecraftforge.registries.RegistryObject;

import java.util.HashMap;
import java.util.Map;

/**
 * Sound events for the anomaly catalogue. Audio files were imported from the
 * reference StalCraft client; registration uses the shared Core register so
 * every anomaly sound lives under the single {@code examplemod} namespace.
 */
public final class AnomalySounds {
    private static final Map<String, RegistryObject<SoundEvent>> SOUNDS = new HashMap<>();

    private AnomalySounds() {
    }

    /** Called from the Core mod constructor before registry events fire. */
    public static void register(DeferredRegister<SoundEvent> soundEvents) {
        register(soundEvents, "anomaly_electra");
        register(soundEvents, "anomaly_electra_hit");
        register(soundEvents, "anomaly_kissel");
        register(soundEvents, "anomaly_kissel_hit");
        register(soundEvents, "anomaly_carousel");
        register(soundEvents, "anomaly_carousel_hit");
        register(soundEvents, "anomaly_carousel_bolt");
        register(soundEvents, "anomaly_trampoline");
        register(soundEvents, "anomaly_trampoline_hit");
        register(soundEvents, "anomaly_steam");
        register(soundEvents, "anomaly_steam_hit");
        register(soundEvents, "anomaly_funnel");
        register(soundEvents, "anomaly_funnel_hit");
        register(soundEvents, "anomaly_blackhole");
        register(soundEvents, "anomaly_blackhole_active");
        register(soundEvents, "anomaly_lighter");
        register(soundEvents, "anomaly_lighter_hit");
    }

    private static void register(DeferredRegister<SoundEvent> soundEvents, String name) {
        SOUNDS.put(name, soundEvents.register(name, () -> SoundEvent
                .createVariableRangeEvent(new ResourceLocation(ExampleMod.MODID, name))));
    }

    /** Returns the registered sound event, or null if the name is unknown. */
    public static SoundEvent get(String name) {
        RegistryObject<SoundEvent> entry = SOUNDS.get(name);
        return entry == null ? null : entry.get();
    }
}
