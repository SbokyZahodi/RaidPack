package com.example.examplemod.inventory;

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
        float aberration
) {
    /** Artisanal 1st-gen orange-phosphor goggles: slightly blurry, warm amber-orange tube. */
    public static final NvgProfile MAKESHIFT = new NvgProfile(
            "makeshift_nvg",
            "ui.examplemod.nvg.gen.makeshift",
            "ui.examplemod.nvg.spectrum.orange",
            1.00F, 0.48F, 0.12F,
            1.35F,
            1.18F,
            0.065F,
            0.78F,
            1.35F
    );
}
