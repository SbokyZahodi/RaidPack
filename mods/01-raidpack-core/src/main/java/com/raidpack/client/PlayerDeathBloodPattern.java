package com.raidpack.client;

import java.util.Random;

/**
 * Deterministic torn-edge scarlet blood mask and pixel tinting for the dying
 * player model (both suit atlases and standard 64x64 player skin overlays).
 */
public final class PlayerDeathBloodPattern {
    public static final int VARIANTS = 3;

    private PlayerDeathBloodPattern() {
    }

    /** Generates an alpha mask [0..255] across a full 64x64 player UV or an armor texture atlas. */
    public static byte[] mask(int width, int height, int variant, boolean playerSkin) {
        byte[] mask = new byte[Math.multiplyExact(width, height)];
        Random random = new Random(0x5CA71E7L + variant * 7919L);
        if (playerSkin) {
            float uvHeight = width == height * 2 ? 32F : 64F;
            // Torso front & back (inner + jacket layers)
            float chestX = 22F + random.nextFloat() * 3F;
            float chestY = 24F + random.nextFloat() * 3F;
            cluster(mask, width, height, chestX / 64F, chestY / uvHeight, 3.0F / 64F, 3.6F / uvHeight, 110 + variant);
            cluster(mask, width, height, chestX / 64F, (chestY + 16F) / uvHeight, 3.0F / 64F, 3.6F / uvHeight, 110 + variant);
            for (float y : new float[]{25F, 41F}) {
                cluster(mask, width, height, 34F / 64F, y / uvHeight, 2.8F / 64F, 3.4F / uvHeight, 220 + variant);
            }
            // Head & helmet layer
            for (float x : new float[]{12F, 44F}) {
                cluster(mask, width, height, x / 64F, 12F / uvHeight, 2.0F / 64F, 1.8F / uvHeight, 330 + variant);
            }
            // Right arm/sleeve & right leg
            for (float y : new float[]{25F, 41F}) {
                cluster(mask, width, height, 46F / 64F, y / uvHeight, 2.0F / 64F, 3.2F / uvHeight, 440 + variant);
                cluster(mask, width, height, 6F / 64F, (y + 2F) / uvHeight, 1.8F / 64F, 2.8F / uvHeight, 550 + variant);
            }
            // Left arm/sleeve & left leg (lower 64x64 half)
            if (uvHeight >= 64F) {
                for (float x : new float[]{38F, 54F}) {
                    cluster(mask, width, height, x / 64F, 56F / uvHeight, 2.0F / 64F, 3.2F / uvHeight, 660 + variant);
                }
                for (float x : new float[]{8F, 24F}) {
                    cluster(mask, width, height, x / 64F, 57F / uvHeight, 1.8F / 64F, 2.8F / uvHeight, 770 + variant);
                }
            }
        } else {
            // Suit/armor texture atlas: distribute fresh scarlet patches across all islands
            for (int i = 0; i < 24; i++) {
                float radius = 0.040F + random.nextFloat() * 0.042F;
                cluster(mask, width, height,
                        0.04F + random.nextFloat() * 0.92F,
                        0.04F + random.nextFloat() * 0.92F,
                        radius,
                        radius * (1.0F + random.nextFloat() * 0.7F),
                        random.nextInt());
            }
        }
        return mask;
    }

    /**
     * Tints an existing NativeImage ABGR pixel with fresh bright scarlet blood
     * while preserving transparency exactly.
     */
    public static int stainScarlet(int abgr, int opacity) {
        if ((abgr >>> 24) == 0 || opacity <= 0) {
            return abgr;
        }
        int red = abgr & 255;
        int green = (abgr >>> 8) & 255;
        int blue = (abgr >>> 16) & 255;
        int shade = (red * 3 + green * 6 + blue) / 10;
        // Fresh bright scarlet («алый»), noticeably livelier than dried dark NPC blood.
        int bloodRed = Math.min(240, 178 + shade / 4);
        int bloodGreen = Math.min(64, 16 + shade / 16);
        int bloodBlue = Math.min(68, 20 + shade / 15);
        int clamped = Math.min(255, opacity);
        red += (bloodRed - red) * clamped / 255;
        green += (bloodGreen - green) * clamped / 255;
        blue += (bloodBlue - blue) * clamped / 255;
        return (abgr & 0xFF000000) | (blue << 16) | (green << 8) | red;
    }

    /** Produces a standalone ABGR scarlet overlay pixel for dynamic player skin overlays. */
    public static int overlayScarlet(int x, int y, int opacity, int variant) {
        if (opacity <= 0) {
            return 0;
        }
        float grain = noise(x * 3, y * 3, 900 + variant);
        int r = Math.min(242, Math.round(182 + grain * 44));
        int g = Math.min(60, Math.round(18 + grain * 16));
        int b = Math.min(64, Math.round(22 + grain * 14));
        int a = Math.min(242, Math.round(opacity * 0.92F));
        return (a << 24) | (b << 16) | (g << 8) | r;
    }

    private static void cluster(byte[] mask, int width, int height, float u, float v,
                                float ru, float rv, int seed) {
        Random random = new Random(seed);
        dab(mask, width, height, u, v, ru, rv, seed);
        for (int i = 0; i < 12; i++) {
            float size = 0.08F + random.nextFloat() * 0.22F;
            dab(mask, width, height,
                    u + (random.nextFloat() * 2.0F - 1.0F) * ru * 1.85F,
                    v + (random.nextFloat() * 2.0F - 1.0F) * rv * 1.85F,
                    ru * size, rv * size, seed + i + 1);
        }
    }

    private static void dab(byte[] mask, int width, int height, float u, float v,
                            float ru, float rv, int seed) {
        int x0 = Math.max(0, (int) Math.floor((u - ru * 1.25F) * width));
        int x1 = Math.min(width - 1, (int) Math.ceil((u + ru * 1.25F) * width));
        int y0 = Math.max(0, (int) Math.floor((v - rv * 1.25F) * height));
        int y1 = Math.min(height - 1, (int) Math.ceil((v + rv * 1.25F) * height));
        for (int y = y0; y <= y1; y++) {
            for (int x = x0; x <= x1; x++) {
                float dx = ((x + 0.5F) / width - u) / ru;
                float dy = ((y + 0.5F) / height - v) / rv;
                float edge = noise((int) (x * 128F / width), (int) (y * 128F / height), seed);
                float strength = Math.max(0.0F, Math.min(1.0F,
                        (1.0F - dx * dx - dy * dy + (edge - 0.5F) * 0.48F) * 3.8F));
                int opacity = (int) (strength * (195 + noise(x, y, seed) * 55));
                int index = y * width + x;
                mask[index] = (byte) Math.max(mask[index] & 255, opacity);
            }
        }
    }

    private static float noise(int x, int y, int seed) {
        int value = x * 374761393 + y * 668265263 + seed * 1274126177;
        value = (value ^ (value >>> 13)) * 1274126177;
        return ((value ^ (value >>> 16)) & 65535) / 65535F;
    }
}
