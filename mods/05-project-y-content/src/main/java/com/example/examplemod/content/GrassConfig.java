package com.example.examplemod.content;

import com.example.examplemod.client.vegetation.GrassDensity;
import net.minecraftforge.common.ForgeConfigSpec;

/** Local graphics preferences, never synchronized from a server. */
public final class GrassConfig {
    public static final ForgeConfigSpec SPEC;
    public static final ForgeConfigSpec.DoubleValue DENSITY;
    static {
        ForgeConfigSpec.Builder builder = new ForgeConfigSpec.Builder();
        builder.push("naturalGrass");
        DENSITY = builder.comment("Blade density multiplier. 1 = base density, 3 = dense default. Applied without restarting.")
                .defineInRange("density", GrassDensity.DEFAULT, GrassDensity.MIN, GrassDensity.MAX);
        builder.pop();
        SPEC = builder.build();
    }
    private GrassConfig() { }
}
