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
}
