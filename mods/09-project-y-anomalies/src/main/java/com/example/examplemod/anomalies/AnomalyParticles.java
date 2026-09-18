package com.example.examplemod.anomalies;

import net.minecraft.core.particles.ParticleType;
import net.minecraft.core.particles.SimpleParticleType;
import net.minecraftforge.registries.DeferredRegister;
import net.minecraftforge.registries.RegistryObject;

import java.util.HashMap;
import java.util.Map;

/**
 * Texture-backed particle types for anomaly fields. Sprites come from the
 * reference StalCraft client (see {@code assets/examplemod/particles/}):
 * spark and arc flashes, flame tongues, dust motes, steam wisps and glow.
 * Vanilla particle engine renders them, so Embeddium and Oculus stay
 * compatible; providers live in {@code com.example.examplemod.client}.
 */
public final class AnomalyParticles {
    public static final String SPARK = "anomaly_spark";
    public static final String FLAME = "anomaly_flame";
    public static final String DUST = "anomaly_dust";
    public static final String STEAM = "anomaly_steam";
    public static final String SMOKE = "anomaly_smoke";
    public static final String ARC = "anomaly_arc";
    public static final String GLOW = "anomaly_glow";
    public static final String TOXIC = "anomaly_toxic";

    private static final Map<String, RegistryObject<SimpleParticleType>> TYPES = new HashMap<>();

    private AnomalyParticles() {
    }

    /** Called from the Core mod constructor before registry events fire. */
    public static void register(DeferredRegister<ParticleType<?>> particleTypes) {
        register(particleTypes, SPARK);
        register(particleTypes, FLAME);
        register(particleTypes, DUST);
        register(particleTypes, STEAM);
        register(particleTypes, SMOKE);
        register(particleTypes, ARC);
        register(particleTypes, GLOW);
        register(particleTypes, TOXIC);
    }

    private static void register(DeferredRegister<ParticleType<?>> particleTypes, String name) {
        TYPES.put(name, particleTypes.register(name, () -> new SimpleParticleType(false)));
    }

    /** Returns the registered particle type, or null if the name is unknown. */
    public static SimpleParticleType get(String name) {
        RegistryObject<SimpleParticleType> entry = TYPES.get(name);
        return entry == null ? null : entry.get();
    }
}
