package com.raidpack.extraction;

import com.mojang.blaze3d.vertex.VertexConsumer;
import org.joml.Matrix4f;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * Pure-math procedural plume builder for extraction signal flares.
 * Builds camera-facing, back-to-front sorted smoke puffs along a wind-bent rising spine
 * that fades naturally into fog and rain at medium-to-far approach distances.
 */
public final class ExitFlareSmokeMesh {
    public static final double PLUME_HEIGHT = 30.0;
    public static final double MAX_RANGE = 112.0;
    public static final double CORE_MAX_RANGE = 64.0;
    static final int LOWER_PUFFS = 9;
    static final int UPPER_PUFFS = 28;

    private static final double LOWER_PERIOD = 3.0;
    private static final double UPPER_PERIOD = 12.0;
    private static final double WIND_DRIFT_PERIOD = 120.0;
    private static final double GUST_FAST_PERIOD = 6.0;
    private static final double GUST_SLOW_PERIOD = 10.0;
    private static final double GOLDEN_ANGLE = 2.399963229728653;

    public record Puff(double x, double y, double z,
                       double halfWidth, double halfHeight,
                       int red, int green, int blue, int alpha,
                       int variant, double distSq) {
    }

    private ExitFlareSmokeMesh() {
    }

    /**
     * Builds all visible puffs for one flare in flare-local coordinates (origin at canister nozzle).
     * {@code cameraLocal} is camera position minus flare origin; {@code seconds} is wrapped game seconds in [0, 1200).
     */
    public static List<Puff> buildPuffs(double camX, double camY, double camZ,
                                        double seconds, long seed, double maxRange) {
        double dist = Math.sqrt(camX * camX + camY * camY + camZ * camZ);
        if (!Double.isFinite(dist) || !Double.isFinite(maxRange) || maxRange <= 0.0) {
            return List.of();
        }
        double effectiveMax = Math.min(MAX_RANGE, maxRange);
        double farFade = distanceFade(dist, effectiveMax);
        if (farFade <= 0.004) {
            return List.of();
        }

        double widthMul = 1.0;
        double heightMul = 1.0;
        double alphaMul = farFade;

        double seedPhase = Math.floorMod(seed, 997L) * (Math.PI * 2.0 / 997.0);
        double seedFrac = Math.floorMod(seed, 997L) / 997.0;

        // Global wind slowly drifts in direction while gusts travel upward along each plume.
        double windAngle = 0.58 + 0.22 * Math.sin(seconds * (Math.PI * 2.0 / WIND_DRIFT_PERIOD));
        double windX = Math.cos(windAngle);
        double windZ = Math.sin(windAngle);

        List<Puff> puffs = new ArrayList<>(1 + LOWER_PUFFS + UPPER_PUFFS);

        // 1. Hot burning canister core right at the flare nozzle (variant 0).
        // Fades out earlier than the rising smoke plume so the ground flame does not read from afar.
        double coreMax = Math.min(effectiveMax * 0.65, CORE_MAX_RANGE);
        double coreFade = distanceFade(dist, coreMax);
        if (coreFade > 0.004) {
            double coreY = 0.16;
            double coreDistSq = sq(camX) + sq(camY - coreY) + sq(camZ);
            double coreNear = smoothstep(0.25, 0.90, Math.sqrt(coreDistSq));
            int coreAlpha = clampByte(0.92 * coreFade * coreNear * 255.0);
            if (coreAlpha > 0) {
                double coreRad = 0.36;
                puffs.add(new Puff(0.0, coreY, 0.0, coreRad, coreRad, 255, 110, 64, coreAlpha, 0, coreDistSq));
            }
        }

        // 2. Dense, fast-rising lower jet emerging directly from the stick.
        for (int i = 0; i < LOWER_PUFFS; i++) {
            double cycle = fract(seconds / LOWER_PERIOD + i / (double) LOWER_PUFFS + seedFrac);
            double rise = Math.pow(cycle, 0.92) * 0.24;
            double[] spine = spineOffset(rise, seconds, seedPhase, windX, windZ, heightMul);
            double swirlAngle = seedPhase + i * GOLDEN_ANGLE + cycle * 3.4;
            double swirlRad = (0.06 + cycle * 0.26) * (0.7 + 0.3 * Math.sin(i * 2.7));
            double px = spine[0] + Math.cos(swirlAngle) * swirlRad;
            double py = 0.18 + spine[1];
            double pz = spine[2] + Math.sin(swirlAngle) * swirlRad;

            double puffDistSq = sq(camX - px) + sq(camY - py) + sq(camZ - pz);
            double nearFade = smoothstep(0.35, 1.55, Math.sqrt(puffDistSq));
            double fadeIn = smoothstep(0.0, 0.10, cycle);
            double fadeOut = 1.0 - smoothstep(0.66, 1.0, cycle);
            int alpha = clampByte(0.78 * fadeIn * fadeOut * alphaMul * nearFade * 255.0);
            if (alpha <= 0) continue;

            double halfW = (0.34 + cycle * 0.88) * widthMul;
            double halfH = (0.40 + cycle * 0.82) * widthMul;
            double heat = 1.0 - smoothstep(0.0, 0.55, cycle);
            int r = clampByte(lerp(222.0, 248.0, heat));
            int g = clampByte(lerp(33.0, 66.0, heat));
            int b = clampByte(lerp(27.0, 36.0, heat));
            puffs.add(new Puff(px, py, pz, halfW, halfH, r, g, b, alpha, 1 + i, puffDistSq));
        }

        // 3. Tall, billowing wind-swept signal column visible above forest canopies.
        for (int i = 0; i < UPPER_PUFFS; i++) {
            double cycle = fract(seconds / UPPER_PERIOD + i / (double) UPPER_PUFFS + seedFrac * 1.37);
            double rise = 0.06 + Math.pow(cycle, 0.88) * 0.94;
            double[] spine = spineOffset(rise, seconds, seedPhase, windX, windZ, heightMul);
            double swirlAngle = seedPhase * 1.3 + i * GOLDEN_ANGLE + cycle * 2.6;
            double swirlRad = (0.18 + rise * 1.10) * (0.62 + 0.38 * Math.sin(i * 3.1));
            double px = spine[0] + Math.cos(swirlAngle) * swirlRad;
            double py = 0.25 + spine[1];
            double pz = spine[2] + Math.sin(swirlAngle) * swirlRad;

            double puffDistSq = sq(camX - px) + sq(camY - py) + sq(camZ - pz);
            double nearFade = smoothstep(0.45, 1.75, Math.sqrt(puffDistSq));
            double fadeIn = smoothstep(0.0, 0.12, cycle);
            double fadeOut = 1.0 - smoothstep(0.56, 1.0, cycle);
            int alpha = clampByte(0.68 * fadeIn * fadeOut * alphaMul * nearFade * 255.0);
            if (alpha <= 0) continue;

            double halfW = (0.82 + Math.pow(rise, 0.82) * 3.05) * widthMul;
            double halfH = (0.88 + Math.pow(rise, 0.85) * 2.48) * widthMul;
            double topMix = smoothstep(0.42, 1.0, rise);
            int r = clampByte(lerp(218.0, 194.0, topMix));
            int g = clampByte(lerp(31.0, 48.0, topMix));
            int b = clampByte(lerp(27.0, 46.0, topMix));
            puffs.add(new Puff(px, py, pz, halfW, halfH, r, g, b, alpha, 1 + LOWER_PUFFS + i, puffDistSq));
        }

        // Back-to-front ordering guarantees artifact-free alpha compositing without depth writes.
        puffs.sort(Comparator.comparingDouble(Puff::distSq).reversed());
        return puffs;
    }

    /** Emits all puffs for one flare as camera-facing quads into a POSITION_COLOR_TEX consumer. */
    public static void emit(VertexConsumer consumer, Matrix4f pose,
                            double camX, double camY, double camZ,
                            double seconds, long seed, double maxRange) {
        List<Puff> puffs = buildPuffs(camX, camY, camZ, seconds, seed, maxRange);
        for (Puff puff : puffs) {
            emitQuad(consumer, pose, camX, camY, camZ, puff);
        }
    }

    /** Computes the active visibility cutoff from render distance, world fog and rain. */
    public static double effectiveMaxRange(int renderDistanceChunks, float fogEnd, float rain) {
        double clampedRain = Math.max(0.0, Math.min(1.0, Float.isFinite(rain) ? rain : 0.0));
        double weatherScale = 1.0 - clampedRain * 0.28;
        double limit = MAX_RANGE * weatherScale;
        if (renderDistanceChunks > 0) {
            limit = Math.min(limit, renderDistanceChunks * 16.0 * 0.85 * weatherScale);
        }
        if (Float.isFinite(fogEnd) && fogEnd > 4.0F) {
            limit = Math.min(limit, fogEnd * 0.90);
        }
        return Math.max(0.0, limit);
    }

    /** Distant atmospheric haze blend factor that dissolves the plume into world fog and rain. */
    public static float hazeStrength(double distance, double maxRange, float rain) {
        if (!Double.isFinite(distance) || !Double.isFinite(maxRange) || maxRange <= 0.0) {
            return 1.0F;
        }
        double clampedRain = Math.max(0.0, Math.min(1.0, Float.isFinite(rain) ? rain : 0.0));
        double distHaze = smoothstep(maxRange * 0.25, maxRange * 0.95, distance);
        double rainHaze = clampedRain * 0.22 * smoothstep(14.0, Math.max(20.0, maxRange * 0.65), distance);
        return (float) Math.min(0.86, distHaze * 0.78 + rainHaze);
    }

    /** Smooth range fade-out over the outer portion of the visible distance. */
    public static double distanceFade(double distance, double maxRange) {
        if (!Double.isFinite(distance) || !Double.isFinite(maxRange) || maxRange <= 0.0 || distance >= maxRange) {
            return 0.0;
        }
        double fadeStart = maxRange * 0.42;
        if (distance <= fadeStart) return 1.0;
        return 1.0 - smoothstep(fadeStart, maxRange, distance);
    }

    static double[] spineOffset(double rise, double seconds, double seedPhase,
                                double windX, double windZ, double heightMul) {
        double bend = Math.pow(rise, 1.55) * 9.0;
        double gustCross = Math.sin(seconds * (Math.PI * 2.0 / GUST_FAST_PERIOD) - rise * 4.6 + seedPhase)
                * rise * 0.95;
        double gustAlong = Math.cos(seconds * (Math.PI * 2.0 / GUST_SLOW_PERIOD) - rise * 3.1 + seedPhase * 1.7)
                * rise * 0.65;
        double x = windX * (bend + gustAlong) - windZ * gustCross;
        double z = windZ * (bend + gustAlong) + windX * gustCross;
        double y = rise * PLUME_HEIGHT * heightMul;
        return new double[]{x, y, z};
    }

    private static void emitQuad(VertexConsumer consumer, Matrix4f pose,
                                 double camX, double camY, double camZ, Puff puff) {
        double toX = camX - puff.x();
        double toY = camY - puff.y();
        double toZ = camZ - puff.z();
        double toLenSq = toX * toX + toY * toY + toZ * toZ;
        if (toLenSq < 1e-8) return;
        double invToLen = 1.0 / Math.sqrt(toLenSq);
        double dirX = toX * invToLen;
        double dirY = toY * invToLen;
        double dirZ = toZ * invToLen;

        // Horizontal right axis perpendicular to view ray; fallback when looking straight down/up.
        double rightX = dirZ;
        double rightZ = -dirX;
        double rightLenSq = rightX * rightX + rightZ * rightZ;
        if (rightLenSq < 1e-6) {
            rightX = 1.0;
            rightZ = 0.0;
        } else {
            double invR = 1.0 / Math.sqrt(rightLenSq);
            rightX *= invR;
            rightZ *= invR;
        }

        // Camera-facing up axis = dir x right.
        double upX = dirY * rightZ;
        double upY = dirZ * rightX - dirX * rightZ;
        double upZ = -dirY * rightX;
        double upLenSq = upX * upX + upY * upY + upZ * upZ;
        if (upLenSq > 1e-8) {
            double invU = 1.0 / Math.sqrt(upLenSq);
            upX *= invU;
            upY *= invU;
            upZ *= invU;
        } else {
            upX = 0.0;
            upY = 1.0;
            upZ = 0.0;
        }

        double w = puff.halfWidth();
        double h = puff.halfHeight();
        int r = puff.red(), g = puff.green(), b = puff.blue(), a = puff.alpha();
        float uBase = puff.variant() * 2.0F;

        for (int corner = 0; corner < 4; corner++) {
            float u = (corner == 1 || corner == 2) ? 1.0F : 0.0F;
            float v = (corner >= 2) ? 1.0F : 0.0F;
            double across = (u * 2.0 - 1.0) * w;
            double vertical = (v * 2.0 - 1.0) * h;
            float vx = (float) (puff.x() + rightX * across + upX * vertical);
            float vy = (float) (puff.y() + upY * vertical);
            float vz = (float) (puff.z() + rightZ * across + upZ * vertical);
            consumer.vertex(pose, vx, vy, vz).color(r, g, b, a).uv(uBase + u, v).endVertex();
        }
    }

    private static double smoothstep(double edge0, double edge1, double x) {
        if (edge1 <= edge0) return x >= edge1 ? 1.0 : 0.0;
        double t = Math.max(0.0, Math.min(1.0, (x - edge0) / (edge1 - edge0)));
        return t * t * (3.0 - 2.0 * t);
    }

    private static double fract(double value) {
        return value - Math.floor(value);
    }

    private static double lerp(double a, double b, double t) {
        return a + (b - a) * t;
    }

    private static double sq(double v) {
        return v * v;
    }

    private static int clampByte(double value) {
        return Math.max(0, Math.min(255, (int) Math.round(value)));
    }
}
