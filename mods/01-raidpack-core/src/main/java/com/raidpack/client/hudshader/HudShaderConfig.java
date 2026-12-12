package com.raidpack.client.hudshader;

import net.minecraftforge.common.ForgeConfigSpec;

/** Local visual preferences; no gameplay or server state. */
public final class HudShaderConfig {
    public static final ForgeConfigSpec SPEC;
    public static final ForgeConfigSpec.BooleanValue ENABLED;
    public static final ForgeConfigSpec.BooleanValue RAIN_ENABLED;
    public static final ForgeConfigSpec.DoubleValue RAIN_STRENGTH;
    public static final ForgeConfigSpec.BooleanValue BIO_ENABLED;
    public static final ForgeConfigSpec.DoubleValue BIO_STRENGTH;
    public static final ForgeConfigSpec.BooleanValue THERMAL_ENABLED;
    public static final ForgeConfigSpec.DoubleValue THERMAL_STRENGTH;
    public static final ForgeConfigSpec.BooleanValue RADIATION_ENABLED;
    public static final ForgeConfigSpec.DoubleValue RADIATION_STRENGTH;
    public static final ForgeConfigSpec.BooleanValue PSI_ENABLED;
    public static final ForgeConfigSpec.DoubleValue PSI_STRENGTH;
    public static final ForgeConfigSpec.BooleanValue LOW_HEALTH_ENABLED;
    public static final ForgeConfigSpec.DoubleValue LOW_HEALTH_STRENGTH;
    public static final ForgeConfigSpec.BooleanValue NVG_ENABLED;
    public static final ForgeConfigSpec.DoubleValue NVG_BLUR_SCALE;

    static {
        ForgeConfigSpec.Builder builder = new ForgeConfigSpec.Builder();
        ENABLED = builder.comment("Enable the HUD shader effects pipeline.").define("enabled", true);
        builder.push("rain");
        RAIN_ENABLED = builder.comment("Rain droplets on the first-person view when exposed to rain.")
                .define("enabled", true);
        RAIN_STRENGTH = builder.comment("Droplet visibility and refraction strength. 0 disables the effect.")
                .defineInRange("strength", 0.7D, 0.0D, 1.5D);
        builder.pop();
        builder.push("bio");
        BIO_ENABLED = builder.comment("Acidic droplets, spore haze, sickly grading and peripheral distortion from bio contamination.")
                .define("enabled", true);
        BIO_STRENGTH = builder.comment("Visual intensity multiplier; does not change contamination or protection.")
                .defineInRange("strength", 1.0D, 0.0D, 1.5D);
        builder.pop();
        builder.push("thermal");
        THERMAL_ENABLED = builder.comment("Convective heat haze, scorched bloom, embers and peripheral burn from thermal contamination.")
                .define("enabled", true);
        THERMAL_STRENGTH = builder.defineInRange("strength", 1.0D, 0.0D, 1.5D);
        builder.pop();
        builder.push("radiation");
        RADIATION_ENABLED = builder.comment("Radioactive scintillation static, film grain, bleached color drain and vignette from radiation.")
                .define("enabled", true);
        RADIATION_STRENGTH = builder.defineInRange("strength", 1.0D, 0.0D, 1.5D);
        builder.pop();
        builder.push("psi");
        PSI_ENABLED = builder.comment("Hallucinatory double vision, chromatic split, reality warp and dread static from psi exposure.")
                .define("enabled", true);
        PSI_STRENGTH = builder.defineInRange("strength", 1.0D, 0.0D, 1.5D);
        builder.pop();
        builder.push("low_health");
        LOW_HEALTH_ENABLED = builder.comment("Desaturation toward grey, darkening and pulsing tunnel vignette at low health.")
                .define("enabled", true);
        LOW_HEALTH_STRENGTH = builder.defineInRange("strength", 1.0D, 0.0D, 1.5D);
        builder.pop();
        builder.push("nvg");
        NVG_ENABLED = builder.comment("Enable the optical HUD shader when night vision goggles are switched on.")
                .define("enabled", true);
        NVG_BLUR_SCALE = builder.comment("Softness multiplier for NVG lens blur.")
                .defineInRange("blur_scale", 1.0D, 0.0D, 2.0D);
        builder.pop();
        SPEC = builder.build();
    }

    private HudShaderConfig() { }
}
