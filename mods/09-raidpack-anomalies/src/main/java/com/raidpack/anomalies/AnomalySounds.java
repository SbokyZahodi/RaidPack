package com.raidpack.anomalies;

import com.raidpack.ExampleMod;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvent;
import net.minecraftforge.registries.DeferredRegister;
import net.minecraftforge.registries.RegistryObject;

import java.util.HashMap;
import java.util.Map;

/**
 * Sound events for the anomaly catalogue. Audio files were imported from the
 * reference StalCraft client; registration uses the shared Core register so
 * every anomaly sound lives under the single {@code raidpack} namespace.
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
        register(soundEvents, "anomaly_carousel_spin");
        register(soundEvents, "anomaly_carousel_bolt");
        register(soundEvents, "anomaly_trampoline");
        register(soundEvents, "anomaly_trampoline_hit");
        register(soundEvents, "anomaly_steam");
        register(soundEvents, "anomaly_steam_hit");
        register(soundEvents, "anomaly_blackhole");
        register(soundEvents, "anomaly_blackhole_active");
        register(soundEvents, "anomaly_lighter");
        register(soundEvents, "anomaly_lighter_hit");
        // Roaming predator anomaly cues (Katun, Ball Lightning, Mole, Vortex)
        register(soundEvents, "predator_katun_loop");
        register(soundEvents, "predator_katun_telegraph");
        register(soundEvents, "predator_katun_bounce");
        register(soundEvents, "predator_katun_strike");
        register(soundEvents, "predator_katun_cooldown");
        register(soundEvents, "predator_ball_lightning_loop");
        register(soundEvents, "predator_ball_lightning_crackle");
        register(soundEvents, "predator_ball_lightning_telegraph");
        register(soundEvents, "predator_ball_lightning_strike");
        register(soundEvents, "predator_mole_loop");
        register(soundEvents, "predator_mole_telegraph");
        register(soundEvents, "predator_mole_churn");
        register(soundEvents, "predator_mole_erupt");
        register(soundEvents, "predator_mole_subside");
        register(soundEvents, "predator_vortex_loop");
        register(soundEvents, "predator_vortex_pull");
        register(soundEvents, "predator_vortex_spin");
        register(soundEvents, "predator_vortex_throw");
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
