package com.raidpack.inventory;

/**
 * Optical and phosphor parameters for a night-vision device.
 *
 * <p>Kept in core so the HUD shader pipeline and hover cards can inspect any
 * equipped NVG item without coupling to content implementations.</p>
 */
public record NvgProfile(
        String id,
        String generationKey,
        String spectrumKey,
        float tintR,
        float tintG,
        float tintB,
        float blurRadius,
        float gain,
        float noise,
        float vignette,
        float aberration,
        float ambientLift,
        HeadlampProfile irIlluminator
) {
    /**
     * Artisanal 1st-gen warm burnt-amber goggles: wide directional IR illuminator
     * plus a subtle low-light ambient lift so shadows keep 3D volume instead of
     * flattening into daytime night vision, while dark periphery remains legible.
     */
    public static final NvgProfile MAKESHIFT = new NvgProfile(
            "makeshift_nvg",
            "ui.raidpack.nvg.gen.makeshift",
            "ui.raidpack.nvg.spectrum.orange",
            0.96F, 0.56F, 0.24F,
            1.05F,
            1.12F,
            0.068F,
            0.64F,
            1.15F,
            0.075F,
            HeadlampProfile.MAKESHIFT_NVG_IR
    );
}
