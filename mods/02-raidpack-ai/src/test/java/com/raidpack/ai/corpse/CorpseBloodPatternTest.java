package com.raidpack.ai.corpse;

import java.util.Arrays;

/** Offline texture checks: cutout alpha, repeatable stains, skin UV coverage, and detail retention. */
public final class CorpseBloodPatternTest {
    public static void main(String[] args) {
        CorpseTextureCacheTest.main(args);
        for (boolean skin : new boolean[]{false, true}) {
            for (int[] size : new int[][]{{64, 64}, {128, 128}, {64, 32}, {256, 128}}) {
                byte[] previous = null;
                for (int variant = 0; variant < CorpseBloodPattern.VARIANTS; variant++) {
                    byte[] mask = CorpseBloodPattern.mask(size[0], size[1], variant, skin);
                    require(mask.length == size[0] * size[1], "Mask matches the source resolution");
                    require(Arrays.equals(mask, CorpseBloodPattern.mask(size[0], size[1], variant, skin)),
                            "Re-entering view and resource reloads keep the stain pattern");
                    int covered = 0;
                    for (byte value : mask) if ((value & 255) > 0) covered++;
                    require(covered > mask.length * .02 && covered < mask.length * .55,
                            "Separate visible stains, with most of the original texture intact: " + covered);
                    if (previous != null) require(!Arrays.equals(mask, previous), "Bodies can use different patterns");
                    previous = mask;
                }
            }
        }
        for (int variant = 0; variant < CorpseBloodPattern.VARIANTS; variant++) {
            byte[] skin = CorpseBloodPattern.mask(128, 128, variant, true);
            require(covered(skin, 128, 40, 44, 56, 64), "Chest is stained");
            require(covered(skin, 128, 40, 76, 56, 96), "Outer jacket is stained too");
            require(covered(skin, 128, 16, 16, 32, 32), "Face is stained");
            require(covered(skin, 128, 80, 16, 96, 32), "Outer head layer is stained too");
        }
        for (int alpha = 0; alpha < 256; alpha++) {
            for (int opacity = 0; opacity < 256; opacity++) {
                int original = alpha << 24 | 0xC0A080;
                int stained = CorpseBloodPattern.stain(original, opacity);
                require(stained >>> 24 == alpha, "Blood never fills transparent fur/clothing or changes cutout edges");
                if (alpha == 0 || opacity == 0) require(stained == original, "Unstained pixels stay unchanged");
            }
        }
        int bright = CorpseBloodPattern.stain(0xFFFFFFFF, 230);
        int dark = CorpseBloodPattern.stain(0xFF202020, 230);
        require((bright & 255) > (dark & 255), "Source shading remains visible inside the stain");
        require((bright & 255) > (bright >>> 8 & 255) * 2, "Blood stays dark red in NativeImage ABGR order");

        // labPBR 1.3 specular staining and corpse eye tapetum dimming checks
        require("textures/krovosos/krovosos_n.png".equals(
                CorpseBloodPattern.appendPbrSuffix("textures/krovosos/krovosos.png", "_n")),
                "Normal suffix inserted before .png");
        require("textures/krovosos/krovosos_s.png".equals(
                CorpseBloodPattern.appendPbrSuffix("textures/krovosos/krovosos.png", "_s")),
                "Specular suffix inserted before .png");
        int unstainedSkin = 0xFF000A62; // A=255, B=0, G=10 (F0=0.04), R=98
        require(CorpseBloodPattern.stainSpecular(unstainedSkin, 0) == unstainedSkin,
                "Unstained non-eye specular pixel is preserved");
        int bloodySkin = CorpseBloodPattern.stainSpecular(unstainedSkin, 230);
        require((bloodySkin >>> 24) == 255, "LabPBR emission alpha stays 255 (no emission)");
        require((bloodySkin & 255) > 200, "Fresh blood stain increases smoothness for wet gloss");
        require(((bloodySkin >>> 8) & 255) == 14 || ((bloodySkin >>> 8) & 255) == 15,
                "Fresh blood raises dielectric F0 toward wet blood");
        int liveEye = 0xFF00D9F7; // A=255, B=0, G=217 (tapetum marker), R=247
        int deadEye = CorpseBloodPattern.stainSpecular(liveEye, 0);
        require(((deadEye >>> 8) & 255) == 15, "Dead mutant eye clears live tapetum marker to cornea F0");
        require((deadEye & 255) <= 232 && (deadEye & 255) >= 200, "Dead eye stays moist without live shine");
        int bloodyMetal = CorpseBloodPattern.stainSpecular(0xFF00E6B4, 240); // G=230 Iron metal under heavy blood
        require(((bloodyMetal >>> 8) & 255) < 100, "Heavy blood dampens metallic F0 toward dielectric blood");
        System.out.println("CorpseBloodPatternTest passed");
    }

    private static boolean covered(byte[] mask, int width, int x0, int y0, int x1, int y1) {
        for (int y = y0; y < y1; y++) {
            for (int x = x0; x < x1; x++) if ((mask[y * width + x] & 255) > 0) return true;
        }
        return false;
    }

    private static void require(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
