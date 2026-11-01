package com.example.examplemod.ai.corpse;

import java.util.Random;

/** Deterministic UV stains. No world, renderer, or per-frame random state. */
public final class CorpseBloodPattern {
    public static final int VARIANTS = 3;

    private CorpseBloodPattern() { }

    public static byte[] mask(int width, int height, int variant, boolean playerSkin) {
        byte[] mask = new byte[Math.multiplyExact(width, height)];
        Random random = new Random(0xB100DL + variant * 7919L);
        if (playerSkin) {
            // Standard player UVs, including the matching outer clothing layers.
            // Coordinates use a 64x64 skin; legacy 64x32 skins use the upper half.
            float uvHeight = width == height * 2 ? 32F : 64F;
            float chestX = 23F + random.nextFloat() * 2;
            float chestY = 24F + random.nextFloat() * 3;
            cluster(mask, width, height, chestX / 64, chestY / uvHeight,
                    2.6F / 64, 3.3F / uvHeight, 110 + variant);
            cluster(mask, width, height, chestX / 64, (chestY + 16) / uvHeight,
                    2.6F / 64, 3.3F / uvHeight, 110 + variant);
            for (float y : new float[]{25, 41}) {
                cluster(mask, width, height, 35F / 64, y / uvHeight,
                        2.5F / 64, 3.1F / uvHeight, 220 + variant);
            }
            for (float x : new float[]{12, 44}) {
                cluster(mask, width, height, x / 64, 12F / uvHeight,
                        1.8F / 64, 1.6F / uvHeight, 330 + variant);
            }
            for (float y : new float[]{26, 42}) {
                cluster(mask, width, height, 46F / 64, y / uvHeight,
                        1.5F / 64, 2.5F / uvHeight, 440 + variant);
                cluster(mask, width, height, 6F / 64, (y + 2) / uvHeight,
                        1.4F / 64, 2.3F / uvHeight, 550 + variant);
            }
            for (float x : new float[]{38, 54}) {
                cluster(mask, width, height, x / 64, 57F / uvHeight,
                        1.5F / 64, 2.6F / uvHeight, 660 + variant);
            }
        } else {
            // Imported armor and mutant meshes have their own UV islands.
            // Spread separate patches across the atlas rather than tinting the whole mesh.
            for (int i = 0; i < 18; i++) {
                float radius = .035F + random.nextFloat() * .035F;
                cluster(mask, width, height, .04F + random.nextFloat() * .92F,
                        .04F + random.nextFloat() * .92F, radius,
                        radius * (1 + random.nextFloat() * .7F), random.nextInt());
            }
        }
        return mask;
    }

    private static void cluster(byte[] mask, int width, int height, float u, float v,
                                float ru, float rv, int seed) {
        Random random = new Random(seed);
        dab(mask, width, height, u, v, ru, rv, seed);
        for (int i = 0; i < 12; i++) {
            float size = .06F + random.nextFloat() * .2F;
            dab(mask, width, height, u + (random.nextFloat() * 2 - 1) * ru * 1.8F,
                    v + (random.nextFloat() * 2 - 1) * rv * 1.8F,
                    ru * size, rv * size, seed + i + 1);
        }
    }

    private static void dab(byte[] mask, int width, int height, float u, float v,
                            float ru, float rv, int seed) {
        int x0 = Math.max(0, (int) Math.floor((u - ru * 1.2F) * width));
        int x1 = Math.min(width - 1, (int) Math.ceil((u + ru * 1.2F) * width));
        int y0 = Math.max(0, (int) Math.floor((v - rv * 1.2F) * height));
        int y1 = Math.min(height - 1, (int) Math.ceil((v + rv * 1.2F) * height));
        for (int y = y0; y <= y1; y++) {
            for (int x = x0; x <= x1; x++) {
                float dx = ((x + .5F) / width - u) / ru;
                float dy = ((y + .5F) / height - v) / rv;
                // Coarse noise gives torn edges; fine grain breaks up the soaked centre.
                float edge = noise((int) (x * 128F / width), (int) (y * 128F / height), seed);
                float strength = Math.max(0, Math.min(1, (1 - dx * dx - dy * dy
                        + (edge - .5F) * .45F) * 4));
                int opacity = (int) (strength * (185 + noise(x, y, seed) * 55));
                int index = y * width + x;
                mask[index] = (byte) Math.max(mask[index] & 255, opacity);
            }
        }
    }

    /** NativeImage uses ABGR. Preserve alpha exactly, including cutout fur and clothing. */
    public static int stain(int abgr, int opacity) {
        if ((abgr >>> 24) == 0 || opacity == 0) return abgr;
        int red = abgr & 255, green = abgr >>> 8 & 255, blue = abgr >>> 16 & 255;
        int shade = (red * 3 + green * 6 + blue) / 10;
        int bloodRed = 58 + shade / 4;
        int bloodGreen = 5 + shade / 28;
        int bloodBlue = 8 + shade / 24;
        red += (bloodRed - red) * opacity / 255;
        green += (bloodGreen - green) * opacity / 255;
        blue += (bloodBlue - blue) * opacity / 255;
        return abgr & 0xFF000000 | blue << 16 | green << 8 | red;
    }

    private static float noise(int x, int y, int seed) {
        int value = x * 374761393 + y * 668265263 + seed * 1274126177;
        value = (value ^ value >>> 13) * 1274126177;
        return ((value ^ value >>> 16) & 65535) / 65535F;
    }
}
