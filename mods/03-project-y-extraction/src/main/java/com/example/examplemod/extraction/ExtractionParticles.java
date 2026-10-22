package com.example.examplemod.extraction;

import net.minecraft.core.particles.ParticleType;
import net.minecraft.core.particles.SimpleParticleType;
import net.minecraftforge.registries.DeferredRegister;
import net.minecraftforge.registries.RegistryObject;

import java.util.HashMap;
import java.util.Map;

public final class ExtractionParticles {
    public static final String FLARE_DUST = "flare_dust";

    private static final Map<String, RegistryObject<SimpleParticleType>> TYPES = new HashMap<>();

    private ExtractionParticles() {
    }

    public static void register(DeferredRegister<ParticleType<?>> particleTypes) {
        TYPES.put(FLARE_DUST, particleTypes.register(FLARE_DUST, () -> new SimpleParticleType(false)));
    }

    public static SimpleParticleType get(String name) {
        RegistryObject<SimpleParticleType> entry = TYPES.get(name);
        return entry == null ? null : entry.get();
    }
}
