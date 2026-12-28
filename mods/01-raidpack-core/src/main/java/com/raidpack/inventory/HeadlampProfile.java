package com.raidpack.inventory;

/**
 * Optical and beam parameters for a wearable headlamp accepted by the head
 * device slot alongside night-vision goggles.
 */
public record HeadlampProfile(
        String id,
        String typeKey,
        String beamKey,
        float range,
        float innerCos,
        float outerCos,
        float spillRange,
        float spillOuterCos,
        float coreR,
        float coreG,
        float coreB,
        float intensity,
        float spillIntensity,
        float dustScatter
) {
    /**
     * Compact tactical LED headlamp (~4600K warm-neutral emitter, TIR optics):
     * focused 28 m core beam with a wide 14 m peripheral flood for comfortable
     * underground exploration without harsh glare or tunnel vision.
     */
    public static final HeadlampProfile STALKER_LED = new HeadlampProfile(
            "headlamp",
            "ui.raidpack.headlamp.type.led",
            "ui.raidpack.headlamp.range.28m",
            28.0F,
            0.986F,   // ~9.6 deg bright hotspot plateau
            0.915F,   // ~23.8 deg smooth hotspot edge
            14.5F,
            0.665F,   // ~48.3 deg wide peripheral spill
            1.00F, 0.96F, 0.89F,
            2.15F,
            0.52F,
            0.015F
    );

    /**
     * Built-in wide infrared illuminator for 1st-gen makeshift NVG optics:
     * neutral in the G-buffer (amber phosphor grading happens in hud_nvg.fsh),
     * much wider and softer than the focused LED headlamp so periphery walls
     * stay legible while deep pillar shadows and 3D relief remain intact.
     */
    public static final HeadlampProfile MAKESHIFT_NVG_IR = new HeadlampProfile(
            "makeshift_nvg_ir",
            "ui.raidpack.nvg.gen.makeshift",
            "ui.raidpack.nvg.spectrum.orange",
            36.0F,
            0.910F,   // ~24.5 deg broad soft center plateau (no narrow LED hotspot)
            0.520F,   // ~58.7 deg wide smooth cone edge
            26.0F,
            0.180F,   // ~79.6 deg panoramic peripheral fill across 16:9 view
            0.98F, 0.96F, 0.92F,
            1.15F,
            0.65F,
            0.004F
    );
}
