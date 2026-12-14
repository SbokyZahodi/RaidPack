package com.raidpack.client;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/**
 * Pure procedural geometry and flicker curves for blowout lightning bolts and
 * atmospheric wind particles. Kept free of Minecraft/OpenGL types so it can be
 * exercised directly in standalone unit tests.
 */
public final class BlowoutEffectsMath {
    private BlowoutEffectsMath() {
    }

    /** One illuminated 3D ribbon segment of a lightning trunk or fork branch. */
    public record Segment(
            float x0, float y0, float z0,
            float x1, float y1, float z1,
            float width,
            float brightness
    ) { }

    /**
     * Realistic double-pulse lightning flicker envelope over normalized lifetime {@code u in [0, 1]}.
     * Blazes immediately, dips briefly, restrikes, then decays cleanly.
     */
    public static float boltFlicker(float u) {
        if (!Float.isFinite(u) || u < 0.0F || u >= 1.0F) {
            return 0.0F;
        }
        if (u < 0.14F) {
            return 1.0F;
        }
        if (u < 0.28F) {
            float t = (u - 0.14F) / 0.14F;
            return 1.0F - 0.72F * t;
        }
        if (u < 0.44F) {
            float t = (u - 0.28F) / 0.16F;
            return 0.28F + 0.64F * t;
        }
        float t = (u - 0.44F) / 0.56F;
        float rem = 1.0F - t;
        return 0.92F * rem * rem;
    }

    /** Generates a jagged main lightning trunk plus 2-4 downward branches from cloud top to ground. */
    public static List<Segment> buildBolt(
            float topX, float topY, float topZ,
            float botX, float botY, float botZ,
            float baseWidth,
            Random random
    ) {
        int steps = 14;
        float[] px = new float[steps + 1];
        float[] py = new float[steps + 1];
        float[] pz = new float[steps + 1];

        float height = Math.max(10.0F, Math.abs(topY - botY));
        float lateralScale = Math.min(18.0F, height * 0.14F);
        float driftX = 0.0F;
        float driftZ = 0.0F;

        for (int i = 0; i <= steps; i++) {
            float f = i / (float) steps;
            float envelope = (float) Math.sin(f * Math.PI);
            if (i > 0 && i < steps) {
                driftX = driftX * 0.65F + (random.nextFloat() * 2.0F - 1.0F) * lateralScale * 0.42F;
                driftZ = driftZ * 0.65F + (random.nextFloat() * 2.0F - 1.0F) * lateralScale * 0.42F;
            } else {
                driftX = 0.0F;
                driftZ = 0.0F;
            }
            px[i] = topX + (botX - topX) * f + driftX * (0.35F + 0.65F * envelope);
            py[i] = topY + (botY - topY) * f;
            pz[i] = topZ + (botZ - topZ) * f + driftZ * (0.35F + 0.65F * envelope);
        }

        List<Segment> segments = new ArrayList<>(steps + 20);
        for (int i = 0; i < steps; i++) {
            float f = i / (float) steps;
            float w = baseWidth * (1.05F - 0.35F * f);
            segments.add(new Segment(px[i], py[i], pz[i], px[i + 1], py[i + 1], pz[i + 1], w, 1.0F));
        }

        int branches = 2 + random.nextInt(3);
        for (int b = 0; b < branches; b++) {
            int anchor = 2 + random.nextInt(steps - 4);
            int branchSteps = 4 + random.nextInt(3);
            double angle = random.nextDouble() * Math.PI * 2.0D;
            float dirX = (float) Math.cos(angle);
            float dirZ = (float) Math.sin(angle);
            float bx = px[anchor];
            float by = py[anchor];
            float bz = pz[anchor];
            float stepDown = (height / steps) * (0.85F + random.nextFloat() * 0.45F);
            float stepOut = stepDown * (0.45F + random.nextFloat() * 0.45F);

            for (int s = 0; s < branchSteps; s++) {
                float taper = 1.0F - s / (float) branchSteps;
                float nx = bx + dirX * stepOut + (random.nextFloat() * 2.0F - 1.0F) * 2.2F;
                float ny = by - stepDown * (0.75F + random.nextFloat() * 0.45F);
                float nz = bz + dirZ * stepOut + (random.nextFloat() * 2.0F - 1.0F) * 2.2F;
                segments.add(new Segment(bx, by, bz, nx, ny, nz,
                        baseWidth * (0.28F + 0.30F * taper), 0.58F + 0.32F * taper));
                bx = nx;
                by = ny;
                bz = nz;
            }
        }
        return segments;
    }

    /** Speed-of-sound delay in ticks (~340 m/s -> ~17-18 blocks/tick) between flash and thunderclap. */
    public static int boltSoundDelayTicks(double distanceBlocks) {
        if (!Double.isFinite(distanceBlocks) || distanceBlocks <= 0.0D) {
            return 1;
        }
        return Math.max(1, Math.min(10, (int) Math.round(distanceBlocks / 18.0D)));
    }

    /**
     * Explicit distance-attenuated volume for a 3D directional mono bolt clip played
     * with {@code Attenuation.NONE} right beside the listener's head (bypasses Sound
     * Physics Remastered's inverse-square &amp; wall-raycast silencing while preserving
     * full OpenAL directional panning).
     */
    public static float boltSoundVolume(double distanceBlocks, float strength, boolean sheltered) {
        float s = Float.isFinite(strength) ? Math.max(0.0F, Math.min(1.0F, strength)) : 0.5F;
        double d = Double.isFinite(distanceBlocks) ? Math.max(30.0D, Math.min(150.0D, distanceBlocks)) : 80.0D;
        // Close strikes (40-55m) slam at full presence; distant strikes (120-135m) roll softer.
        float distFactor = 1.0F - 0.52F * (float) ((d - 35.0D) / 105.0D);
        distFactor = Math.max(0.45F, Math.min(1.08F, distFactor));
        float base = (0.76F + 0.28F * s) * distFactor * (sheltered ? 0.72F : 1.0F);
        return Math.max(0.28F, Math.min(1.10F, base));
    }

    /** Distance-shaped pitch: close bolts snap crisper/higher, distant bolts roll deeper. */
    public static float boltSoundPitch(double distanceBlocks, float randomUnit) {
        double d = Double.isFinite(distanceBlocks) ? Math.max(35.0D, Math.min(140.0D, distanceBlocks)) : 80.0D;
        float r = Float.isFinite(randomUnit) ? Math.max(0.0F, Math.min(1.0F, randomUnit)) : 0.5F;
        float t = (float) ((d - 35.0D) / 105.0D);
        float base = 1.03F - 0.14F * t;
        return base + (r * 2.0F - 1.0F) * 0.05F;
    }
}
