package com.raidpack.client;

import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.util.RandomSource;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;

import java.util.ArrayList;
import java.util.List;
import java.util.function.DoubleBinaryOperator;

/**
 * Procedural VFX meshes for anomaly fields: mitered camera-facing plasma bolts,
 * UV-mapped wind/dust ribbons, glowing plasma orbs, 3D tumbling debris shards,
 * terrain-draped ground fissures/halos, and outward-wound volume ellipsoids.
 */
public final class AnomalyBoltMesh {
    /** One bolt section in field-local coordinates. */
    public record Segment(Vec3 from, Vec3 to) {
    }

    private static final AnomalyLiquidSurface LIQUID_SURFACE = new AnomalyLiquidSurface();
    private static final List<Vec3> SCRATCH_PATH = new ArrayList<>(16);

    // Reusable render-thread scratch buffers for zero-allocation polylines and ground rings.
    private static double[] polyPx = new double[64];
    private static double[] polyPy = new double[64];
    private static double[] polyPz = new double[64];
    private static double[] polySx = new double[64];
    private static double[] polySy = new double[64];
    private static double[] polySz = new double[64];
    private static float[] polyAlong = new float[64];
    private static float[] polyTaperScale = new float[64];
    private static float[] polyTaperAlpha = new float[64];

    private static final int MAX_RING_VERTS = 5 * 33;
    private static final float[] RING_X = new float[MAX_RING_VERTS];
    private static final float[] RING_Y = new float[MAX_RING_VERTS];
    private static final float[] RING_Z = new float[MAX_RING_VERTS];
    private static final float[] RING_U = new float[MAX_RING_VERTS];
    private static final float[] RING_V = new float[MAX_RING_VERTS];

    private AnomalyBoltMesh() {
    }

    private static void ensurePolyCapacity(int count) {
        if (polyPx.length >= count) {
            return;
        }
        int next = Math.max(count, polyPx.length * 2);
        polyPx = new double[next];
        polyPy = new double[next];
        polyPz = new double[next];
        polySx = new double[next];
        polySy = new double[next];
        polySz = new double[next];
        polyAlong = new float[next];
        polyTaperScale = new float[next];
        polyTaperAlpha = new float[next];
    }

    /** Idle heat haze: near-transparent tall thin sheets of shimmering hot air over the spot. */
    public static void drawHeatHaze(VertexConsumer consumer, Matrix4f pose, double time, float fade) {
        drawHeatHaze(consumer, pose, time, fade, 40);
    }

    public static void drawHeatHaze(VertexConsumer consumer, Matrix4f pose, double time, float fade, int steps) {
        if (fade <= 0.0F) {
            return;
        }
        double t = time * Math.PI / 120;
        int alpha = (int) (fade * 58);
        if (alpha <= 0) {
            return;
        }
        int sheets = AnomalyRenderBudget.heatHazeSheets(steps);
        int segs = AnomalyRenderBudget.heatHazeSteps(steps);
        for (int i = 0; i < sheets; i++) {
            double angle = i * 2.399963 + 0.5;
            double radius = i < 3 ? 0.0 : 0.24;
            double cx = Math.cos(angle) * radius;
            double cz = Math.sin(angle) * radius;
            double yaw = angle + (i % 2) * Math.PI / 2 + 0.2 * Math.sin(t * 1.3 + angle);
            double height = 0.62 + 0.12 * Math.sin(t * 3.1 + angle * 2.0) + (i < 3 ? 0.14 : 0.0);
            hazeSheet(consumer, pose, cx, cz, yaw, height,
                    0.18 + 0.05 * Math.sin(angle * 4.0), t, angle * 1.9, segs, alpha);
        }
    }

    private static void hazeSheet(VertexConsumer consumer, Matrix4f pose,
                                  double cx, double cz, double yaw,
                                  double height, double halfW,
                                  double t, double phase, int steps, int alpha) {
        if (alpha <= 0 || height <= 0.0) {
            return;
        }
        double dx = Math.cos(yaw) * halfW, dz = Math.sin(yaw) * halfW;
        double t71 = t * 7.1 + phase;
        double t63 = t * 6.3 + phase;
        float v0 = 0.0F;
        float y0 = 0.02F;
        float lx0 = (float) (cx - dx), lz0 = (float) (cz - dz);
        float rx0 = (float) (cx + dx), rz0 = (float) (cz + dz);
        for (int step = 1; step <= steps; step++) {
            float v1 = step / (float) steps;
            double swayX = Math.sin(t71 + v1 * 7.0) * v1 * 0.05;
            double swayZ = Math.cos(t63 + v1 * 8.0) * v1 * 0.045;
            float y1 = (float) (0.02 + v1 * height);
            float lx1 = (float) (cx + swayX - dx), lz1 = (float) (cz + swayZ - dz);
            float rx1 = (float) (cx + swayX + dx), rz1 = (float) (cz + swayZ + dz);
            vertex(consumer, pose, lx0, y0, lz0, 255, 255, 255, alpha, 0.0F, v0);
            vertex(consumer, pose, rx0, y0, rz0, 255, 255, 255, alpha, 1.0F, v0);
            vertex(consumer, pose, rx1, y1, rz1, 255, 255, 255, alpha, 1.0F, v1);
            vertex(consumer, pose, lx1, y1, lz1, 255, 255, 255, alpha, 0.0F, v1);
            v0 = v1;
            y0 = y1;
            lx0 = lx1;
            lz0 = lz1;
            rx0 = rx1;
            rz0 = rz1;
        }
    }

    private static void smokeSheet(VertexConsumer consumer, Matrix4f pose,
                                   double cx, double cz, double yaw,
                                   double height, double halfW,
                                   double t, double phase, int steps, int alpha) {
        if (alpha <= 0) {
            return;
        }
        double dx = Math.cos(yaw) * halfW, dz = Math.sin(yaw) * halfW;
        double t18 = t * 1.8 + phase;
        double t15 = t * 1.5 + phase * 1.3;
        float v0 = 0.0F;
        float y0 = 0.06F;
        int a0 = 0;
        float lx0 = (float) (cx - dx * 0.72), lz0 = (float) (cz - dz * 0.72);
        float rx0 = (float) (cx + dx * 0.72), rz0 = (float) (cz + dz * 0.72);
        for (int step = 1; step <= steps; step++) {
            float v1 = step / (float) steps;
            double widen = 0.72 + v1 * 0.72;
            double swayX = Math.sin(t18 + v1 * 3.2) * v1 * 0.16;
            double swayZ = Math.cos(t15 + v1 * 2.7) * v1 * 0.13;
            float y1 = (float) (0.06 + v1 * height);
            int a1 = (int) (alpha * Math.sin(Math.PI * v1));
            float lx1 = (float) (cx + swayX - dx * widen), lz1 = (float) (cz + swayZ - dz * widen);
            float rx1 = (float) (cx + swayX + dx * widen), rz1 = (float) (cz + swayZ + dz * widen);
            vertex(consumer, pose, lx0, y0, lz0, 92, 86, 80, a0, 0.0F, v0);
            vertex(consumer, pose, rx0, y0, rz0, 92, 86, 80, a0, 1.0F, v0);
            vertex(consumer, pose, rx1, y1, rz1, 92, 86, 80, a1, 1.0F, v1);
            vertex(consumer, pose, lx1, y1, lz1, 92, 86, 80, a1, 0.0F, v1);
            v0 = v1;
            y0 = y1;
            a0 = a1;
            lx0 = lx1;
            lz0 = lz1;
            rx0 = rx1;
            rz0 = rz1;
        }
    }

    /** Stalker Burner at rest: low breathing pilot licks over hot magma fissures. */
    public static void drawZharkaIdleFire(VertexConsumer consumer, Matrix4f pose,
                                          double time, float fade, long seed) {
        if (fade <= 0.0F) {
            return;
        }
        double t = time * Math.PI / 120;
        double phase = (double) (seed & 1023L) / 1023.0 * Math.PI * 2.0;
        tongue(consumer, pose, 0.03, -0.02, 0.012, phase,
                0.19 + 0.04 * Math.sin(t * 5.0 + phase), 0.075, t, phase, 6,
                (int) (fade * 105));
        double wake = 0.5 + 0.5 * Math.sin(t * 0.9 + phase * 2.0);
        if (wake > 0.45) {
            tongue(consumer, pose, -0.05, 0.04, 0.012, phase + 1.1,
                    0.22 * wake + 0.06, 0.070, t, phase + 2.0, 6,
                    (int) (fade * 140 * wake));
        }
        double pulse = 0.5 + 0.5 * Math.sin(t * 1.7 + phase * 1.4);
        if (pulse > 0.62) {
            tongue(consumer, pose, 0.11, 0.08, 0.012, phase + 2.5,
                    0.12 + 0.15 * pulse, 0.055, t, phase + 3.4, 6,
                    (int) (fade * 95 * pulse));
        }
    }

    /** Idle smoke thread: two thin rising curls. */
    public static void drawZharkaIdleSmoke(VertexConsumer consumer, Matrix4f pose,
                                           double time, float fade, long seed) {
        drawZharkaIdleSmoke(consumer, pose, time, fade, seed, 40);
    }

    public static void drawZharkaIdleSmoke(VertexConsumer consumer, Matrix4f pose,
                                           double time, float fade, long seed, int steps) {
        if (fade <= 0.0F || steps < 16) {
            return;
        }
        double t = time * Math.PI / 120;
        double phase = (double) (seed & 1023L) / 1023.0 * Math.PI * 2.0;
        int alpha = (int) (fade * 24);
        if (alpha <= 0) {
            return;
        }
        int segs = steps >= 24 ? 6 : 5;
        smokeSheet(consumer, pose, 0.02, -0.01, phase, 0.72, 0.12, t, phase, segs, alpha);
        if (steps >= 24) {
            smokeSheet(consumer, pose, -0.03, 0.03, phase + 2.1, 0.64, 0.10, t, phase + 1.0, segs, alpha);
        }
    }

    public static void drawZharkaWindupFire(VertexConsumer consumer, Matrix4f pose,
                                            double time, float age, float fade) {
        if (fade <= 0.0F) {
            return;
        }
        double t = time * Math.PI / 120;
        int alpha = (int) (fade * (135 + age * 100));
        for (int i = 0; i < 5; i++) {
            double angle = i * 1.256637 + 0.5;
            double cx = Math.cos(angle) * 0.14;
            double cz = Math.sin(angle) * 0.14;
            double height = (0.34 + age * 0.78) * (0.92 + 0.08 * Math.sin(t * 5.0 + angle * 3.0));
            tongue(consumer, pose, cx, cz, 0.012, angle + Math.PI / 2,
                    height, 0.12, t, angle * 2.0, 10, alpha);
        }
    }

    public static void drawZharkaWindupField(VertexConsumer consumer, Matrix4f pose,
                                             double time, float age, float fade) {
        if (fade <= 0.0F) {
            return;
        }
        double t = time * Math.PI / 120;
        int alpha = (int) (fade * (28 + age * 45));
        for (int i = 0; i < 3; i++) {
            double angle = i * 2.094398 + 0.4;
            smokeSheet(consumer, pose, Math.cos(angle) * 0.08, Math.sin(angle) * 0.08,
                    angle + Math.PI * 0.5, 0.85, 0.14, t, angle * 1.7, 8, alpha);
        }
    }

    /**
     * Eruption: camera-facing layered flame sheets with turbulent rounded silhouettes +
     * sideways blast jets, avoiding flat '+' planes from any angle.
     */
    public static void drawZharkaEruptionFire(VertexConsumer consumer, Matrix4f pose, Vec3 camera,
                                              double time, float age, float fade) {
        if (fade <= 0.0F) {
            return;
        }
        double t = time * Math.PI / 120;
        float power = 1.0F - age;
        int alpha = (int) (fade * (165 + 75 * power));
        double hSq = camera.x * camera.x + camera.z * camera.z;
        double camYaw = hSq < 1.0E-6 ? 0.0 : Math.atan2(-camera.x, camera.z);
        for (int i = 0; i < 6; i++) {
            double ringAngle = i * (Math.PI * 2.0 / 6.0) + age * 1.4;
            double r = 0.14;
            double cx = Math.cos(ringAngle) * r;
            double cz = Math.sin(ringAngle) * r;
            double height = (1.15 + power * 0.70) * (0.92 + 0.10 * Math.sin(ringAngle * 3.0 + t * 2.4));
            tongue(consumer, pose, cx, cz, 0.012, camYaw + (i % 2 == 0 ? 0.15 : -0.15),
                    height, 0.24, t, ringAngle * 2.1, 14, (int) (alpha * 0.85F));
        }
        int coreAlpha = (int) (fade * (210 + 40 * power));
        for (int i = 0; i < 3; i++) {
            double off = (i - 1) * 0.06;
            double cx = Math.cos(camYaw) * off;
            double cz = Math.sin(camYaw) * off;
            double height = (1.40 + power * 0.72) * (0.94 + 0.08 * Math.sin(t * 6.4 + i * 2.1));
            tongue(consumer, pose, cx, cz, 0.012, camYaw,
                    height, 0.19 - Math.abs(off) * 0.3, t, i * 2.7, 14, coreAlpha);
        }
        float blast = Math.max(0.0F, 1.0F - age * 2.4F);
        for (int i = 0; i < 7; i++) {
            double angle = i * 2.399963 + 0.25 * Math.sin(i * 7.1);
            double spread = (0.45 + (i % 3) * 0.16) * (1.0 + age * 0.65);
            double height = (0.55 + (i % 4) * 0.18) * (0.8 + 0.2 * power);
            flameJet(consumer, pose, angle, spread, height, t, i * 1.37,
                    (int) (fade * blast * (130 + (i % 3) * 30)));
        }
    }

    public static void drawZharkaEruptionField(VertexConsumer consumer, Matrix4f pose,
                                               double time, float age, float fade) {
        if (fade <= 0.0F) {
            return;
        }
        double t = time * Math.PI / 120;
        float power = 1.0F - age;
        int smokeAlpha = (int) (fade * (45 + 65 * power));
        for (int i = 0; i < 6; i++) {
            double angle = i * 1.047197 + 0.35;
            double radius = 0.06 + (i % 3) * 0.11;
            smokeSheet(consumer, pose, Math.cos(angle) * radius, Math.sin(angle) * radius,
                    angle + Math.PI * 0.5, 1.15, 0.19 + (i % 2) * 0.05,
                    t, angle * 1.7, 10, smokeAlpha);
        }
    }

    private static void flameJet(VertexConsumer consumer, Matrix4f pose,
                                 double angle, double spread, double height,
                                 double t, double phase, int alpha) {
        if (alpha <= 0) {
            return;
        }
        double dx = Math.cos(angle), dz = Math.sin(angle);
        double sideX = -dz, sideZ = dx;
        int steps = 8;
        float v0 = 0.0F;
        float y0 = 0.04F;
        float lx0 = (float) (dx * 0.08 - sideX * 0.16), lz0 = (float) (dz * 0.08 - sideZ * 0.16);
        float rx0 = (float) (dx * 0.08 + sideX * 0.16), rz0 = (float) (dz * 0.08 + sideZ * 0.16);
        for (int step = 1; step <= steps; step++) {
            float v1 = step / (float) steps;
            double radial = 0.08 + spread * Math.pow(v1, 1.15);
            double sway = Math.sin(t * 5.3 + phase + v1 * 7.0) * 0.08 * v1;
            double width = 0.16 * (1.0 - v1 * 0.72);
            float y1 = (float) (0.04 + height * v1 * (1.0 - 0.22 * v1));
            float lx1 = (float) (dx * radial + sideX * (sway - width));
            float lz1 = (float) (dz * radial + sideZ * (sway - width));
            float rx1 = (float) (dx * radial + sideX * (sway + width));
            float rz1 = (float) (dz * radial + sideZ * (sway + width));
            vertex(consumer, pose, lx0, y0, lz0, 255, 255, 255, alpha, 0.0F, v0);
            vertex(consumer, pose, rx0, y0, rz0, 255, 255, 255, alpha, 1.0F, v0);
            vertex(consumer, pose, rx1, y1, rz1, 255, 255, 255, alpha, 1.0F, v1);
            vertex(consumer, pose, lx1, y1, lz1, 255, 255, 255, alpha, 0.0F, v1);
            v0 = v1;
            y0 = y1;
            lx0 = lx1;
            lz0 = lz1;
            rx0 = rx1;
            rz0 = rz1;
        }
    }

    private static void tongue(VertexConsumer consumer, Matrix4f pose,
                               double cx, double cz, double yBase, double yaw,
                               double height, double halfW,
                               double t, double phase, int steps, int alpha) {
        if (alpha <= 0 || height <= 0.0) {
            return;
        }
        double dx = Math.cos(yaw) * halfW, dz = Math.sin(yaw) * halfW;
        double t60 = t * 6.0 + phase;
        double t42 = t * 4.2 + phase;
        double t73 = t * 7.3 + phase * 1.7;
        double t36 = t * 3.6 + phase;
        float v0 = 0.0F;
        float y0 = (float) yBase;
        float lx0 = (float) (cx - dx), lz0 = (float) (cz - dz);
        float rx0 = (float) (cx + dx), rz0 = (float) (cz + dz);
        for (int step = 1; step <= steps; step++) {
            float v1 = step / (float) steps;
            double taper = 1.0 - v1 * 0.72;
            double breathe = 1.0 + 0.08 * Math.sin(t60 + v1 * 4.0);
            double swayX = Math.sin(t42 + v1 * 5.5) * v1 * 0.10
                    + Math.sin(t73 + v1 * 9.0) * v1 * 0.035;
            double swayZ = Math.cos(t36 + v1 * 6.2) * v1 * 0.09;
            float y1 = (float) (yBase + v1 * height * breathe);
            float lx1 = (float) (cx + swayX - dx * taper), lz1 = (float) (cz + swayZ - dz * taper);
            float rx1 = (float) (cx + swayX + dx * taper), rz1 = (float) (cz + swayZ + dz * taper);
            vertex(consumer, pose, lx0, y0, lz0, 255, 255, 255, alpha, 0.0F, v0);
            vertex(consumer, pose, rx0, y0, rz0, 255, 255, 255, alpha, 1.0F, v0);
            vertex(consumer, pose, rx1, y1, rz1, 255, 255, 255, alpha, 1.0F, v1);
            vertex(consumer, pose, lx1, y1, lz1, 255, 255, 255, alpha, 0.0F, v1);
            v0 = v1;
            y0 = y1;
            lx0 = lx1;
            lz0 = lz1;
            rx0 = rx1;
            rz0 = rz1;
        }
    }

    /** Irregular scorched soil with shader-driven ember cracks, draped to terrain. */
    public static void drawZharkaGround(VertexConsumer consumer, Matrix4f pose,
                                        float radius, float heat, float fade, long seed,
                                        DoubleBinaryOperator terrainOffset) {
        drawZharkaGround(consumer, pose, radius, heat, fade, seed, terrainOffset, 40);
    }

    public static void drawZharkaGround(VertexConsumer consumer, Matrix4f pose,
                                        float radius, float heat, float fade, long seed,
                                        DoubleBinaryOperator terrainOffset, int steps) {
        if (fade <= 0.0F) {
            return;
        }
        int segments = AnomalyRenderBudget.zharkaGroundSegments(steps);
        int bands = AnomalyRenderBudget.zharkaGroundBands(steps);
        int red = clamp8((int) (88 + heat * 135));
        int green = clamp8((int) (38 + heat * 44));
        int blue = clamp8((int) (24 + heat * 14));
        float invScale = 1.0F / (radius * 2.4F);
        int stride = segments + 1;
        double seedA = seed * 0.011;
        double seedB = seed * 0.007;
        for (int band = 0; band <= bands; band++) {
            float radial = band / (float) bands;
            int row = band * stride;
            for (int step = 0; step < segments; step++) {
                double angle = step * Math.PI * 2.0 / segments;
                double warp = 1.0 + 0.11 * Math.sin(angle * 5.0 + seedA)
                        + 0.06 * Math.sin(angle * 11.0 - seedB);
                float x = (float) (Math.cos(angle) * radial * radius * warp);
                float z = (float) (Math.sin(angle) * radial * radius * warp);
                float y = 0.018F + (float) terrainOffset.applyAsDouble(x, z);
                int idx = row + step;
                RING_X[idx] = x;
                RING_Y[idx] = y;
                RING_Z[idx] = z;
                RING_U[idx] = 0.5F + x * invScale;
                RING_V[idx] = 0.5F + z * invScale;
            }
            int wrap = row + segments;
            RING_X[wrap] = RING_X[row];
            RING_Y[wrap] = RING_Y[row];
            RING_Z[wrap] = RING_Z[row];
            RING_U[wrap] = RING_U[row];
            RING_V[wrap] = RING_V[row];
        }
        float baseAlpha = fade * (165.0F + heat * 65.0F);
        for (int band = 0; band < bands; band++) {
            float r0 = band / (float) bands;
            float r1 = (band + 1) / (float) bands;
            int a0 = clamp8((int) (baseAlpha * (1.0F - r0 * r0)));
            int a1 = clamp8((int) (baseAlpha * (1.0F - r1 * r1)));
            int row0 = band * stride;
            int row1 = row0 + stride;
            for (int step = 0; step < segments; step++) {
                int i00 = row0 + step;
                int i01 = row1 + step;
                int i11 = row1 + step + 1;
                int i10 = row0 + step + 1;
                vertex(consumer, pose, RING_X[i00], RING_Y[i00], RING_Z[i00], red, green, blue, a0, RING_U[i00], RING_V[i00]);
                vertex(consumer, pose, RING_X[i01], RING_Y[i01], RING_Z[i01], red, green, blue, a1, RING_U[i01], RING_V[i01]);
                vertex(consumer, pose, RING_X[i11], RING_Y[i11], RING_Z[i11], red, green, blue, a1, RING_U[i11], RING_V[i11]);
                vertex(consumer, pose, RING_X[i10], RING_Y[i10], RING_Z[i10], red, green, blue, a0, RING_U[i10], RING_V[i10]);
            }
        }
    }

    /** Terrain-draped soft radial halo (used for ozone ground corona & gravity cushion). */
    public static void drawGroundHalo(VertexConsumer consumer, Matrix4f pose,
                                      float radius, int r, int g, int b, int alpha,
                                      DoubleBinaryOperator terrainOffset) {
        drawGroundHalo(consumer, pose, radius, r, g, b, alpha, terrainOffset, 40);
    }

    public static void drawGroundHalo(VertexConsumer consumer, Matrix4f pose,
                                      float radius, int r, int g, int b, int alpha,
                                      DoubleBinaryOperator terrainOffset, int steps) {
        if (alpha <= 0 || radius <= 0.0F) {
            return;
        }
        int segments = AnomalyRenderBudget.haloSegments(steps);
        int bands = AnomalyRenderBudget.haloBands(steps);
        int stride = segments + 1;
        for (int band = 0; band <= bands; band++) {
            float radial = band / (float) bands;
            float dist = radial * radius;
            int row = band * stride;
            for (int step = 0; step < segments; step++) {
                double ang = step * Math.PI * 2.0 / segments;
                float x = (float) (Math.cos(ang) * dist);
                float z = (float) (Math.sin(ang) * dist);
                float y = 0.022F + (float) terrainOffset.applyAsDouble(x, z);
                int idx = row + step;
                RING_X[idx] = x;
                RING_Y[idx] = y;
                RING_Z[idx] = z;
                RING_U[idx] = 4.5F + x * 0.45F;
                RING_V[idx] = 0.5F + z * 0.45F;
            }
            int wrap = row + segments;
            RING_X[wrap] = RING_X[row];
            RING_Y[wrap] = RING_Y[row];
            RING_Z[wrap] = RING_Z[row];
            RING_U[wrap] = RING_U[row];
            RING_V[wrap] = RING_V[row];
        }
        for (int band = 0; band < bands; band++) {
            float r0 = band / (float) bands;
            float r1 = (band + 1) / (float) bands;
            float f0 = 1.0F - r0 * r0;
            float f1 = 1.0F - r1 * r1;
            int a0 = clamp8((int) (alpha * f0 * f0));
            int a1 = clamp8((int) (alpha * f1 * f1));
            int row0 = band * stride;
            int row1 = row0 + stride;
            for (int step = 0; step < segments; step++) {
                int i00 = row0 + step;
                int i01 = row1 + step;
                int i11 = row1 + step + 1;
                int i10 = row0 + step + 1;
                vertex(consumer, pose, RING_X[i00], RING_Y[i00], RING_Z[i00], r, g, b, a0, RING_U[i00], RING_V[i00]);
                vertex(consumer, pose, RING_X[i01], RING_Y[i01], RING_Z[i01], r, g, b, a1, RING_U[i01], RING_V[i01]);
                vertex(consumer, pose, RING_X[i11], RING_Y[i11], RING_Z[i11], r, g, b, a1, RING_U[i11], RING_V[i11]);
                vertex(consumer, pose, RING_X[i10], RING_Y[i10], RING_Z[i10], r, g, b, a0, RING_U[i10], RING_V[i10]);
            }
        }
    }

    /** Toxic kissel pool: vertex mesh generated by AnomalyLiquidSurface, shaded by anomaly_kissel. */
    public static void drawLiquid(VertexConsumer consumer, Matrix4f pose,
                                  double time, float fade, int steps,
                                  DoubleBinaryOperator terrainOffset) {
        LIQUID_SURFACE.update(time, fade, steps);
        LIQUID_SURFACE.drape(terrainOffset);
        int bands = LIQUID_SURFACE.bands();
        int stepCount = LIQUID_SURFACE.steps();
        for (int band = 0; band < bands; band++) {
            for (int step = 0; step < stepCount; step++) {
                int i00 = LIQUID_SURFACE.index(band, step);
                int i10 = LIQUID_SURFACE.index(band + 1, step);
                int i11 = LIQUID_SURFACE.index(band + 1, step + 1);
                int i01 = LIQUID_SURFACE.index(band, step + 1);
                emitLiquidVertex(consumer, pose, i00);
                emitLiquidVertex(consumer, pose, i10);
                emitLiquidVertex(consumer, pose, i11);
                emitLiquidVertex(consumer, pose, i01);
            }
        }
    }

    private static void emitLiquidVertex(VertexConsumer consumer, Matrix4f pose, int index) {
        int rgba = LIQUID_SURFACE.color(index);
        float x = LIQUID_SURFACE.x(index), y = LIQUID_SURFACE.y(index), z = LIQUID_SURFACE.z(index);
        vertex(consumer, pose, x, y, z, rgba >>> 24, rgba >>> 16 & 255,
                rgba >>> 8 & 255, rgba & 255, x * 3 + y, z * 3 + y * 2);
    }

    private static int clamp8(int value) {
        return value < 0 ? 0 : Math.min(255, value);
    }

    /** Curling acid vapour tendrils rising from the boiling Kissel pool (ribbon shader). */
    public static void drawKisselFumes(VertexConsumer consumer, Matrix4f pose, Vec3 camera,
                                       double time, float fade, long seed, int fadeAlpha) {
        drawKisselFumes(consumer, pose, camera, time, fade, seed, fadeAlpha, 40);
    }

    public static void drawKisselFumes(VertexConsumer consumer, Matrix4f pose, Vec3 camera,
                                       double time, float fade, long seed, int fadeAlpha, int steps) {
        if (fade <= 0.0F || steps < 16) {
            return;
        }
        double t = time * Math.PI / 120;
        double seedPhase = (double) (seed & 1023L) / 1023.0 * Math.PI * 2.0;
        int lanes = steps >= 40 ? 8 : steps >= 24 ? 5 : 3;
        int pts = steps >= 24 ? 5 : 4;
        double denom = pts - 1.0;
        for (int lane = 0; lane < lanes; lane++) {
            double phase = seedPhase + lane * 2.399963;
            double rise = (t * 0.45 + lane * 0.61803398875) % 1.0;
            double radius = 0.14 + 0.56 * ((lane * 0.37) % 1.0);
            double angle = phase + rise * 2.4 + 0.35 * Math.sin(t * 1.4 + phase);
            float life = (float) (Math.sin(Math.PI * Math.min(1.0, rise * 1.04)) * fade);
            int alpha = (int) (fadeAlpha * life * 0.48);
            if (alpha <= 2) continue;
            SCRATCH_PATH.clear();
            for (int step = 0; step < pts; step++) {
                double frac = step / denom;
                double y = 0.04 + rise * 0.16 + frac * 0.22;
                double a = angle + frac * 0.9;
                double r = radius + 0.04 * Math.sin(frac * Math.PI + t * 2.0 + phase);
                SCRATCH_PATH.add(new Vec3(Math.cos(a) * r, y, Math.sin(a) * r));
            }
            drawRibbonPolyline(consumer, pose, camera, SCRATCH_PATH, 0.030F,
                    108, 176, 44, alpha, false, true);
        }
    }

    /** Curved parabolic acid jets splashing radially on Kissel discharge. */
    public static void drawKisselDischarge(VertexConsumer ribbonMesh, VertexConsumer energyMesh,
                                           Matrix4f pose, Vec3 camera, float age, float fade) {
        if (fade <= 0.0F) {
            return;
        }
        float power = 1.0F - age;
        for (int lane = 0; lane < 22; lane++) {
            double angle = lane * 2.399963 + Math.sin(lane * 4.3) * 0.25;
            double cosA = Math.cos(angle), sinA = Math.sin(angle);
            double spread = 0.24 + (lane % 5) * 0.15;
            double peak = 0.28 + (lane % 4) * 0.16;
            int alpha = (int) (fade * power * power * (150 + (lane % 3) * 32));
            if (alpha <= 2) continue;
            SCRATCH_PATH.clear();
            for (int step = 0; step <= 5; step++) {
                double u = step / 5.0;
                double r = spread * (0.28 + u * (0.72 + age * 0.70));
                double y = 0.06 + peak * (1.25 * u - 0.65 * u * u) * (0.65 + age * 0.75);
                SCRATCH_PATH.add(new Vec3(cosA * r, y, sinA * r));
            }
            drawRibbonPolyline(ribbonMesh, pose, camera, SCRATCH_PATH, 0.055F * (0.6F + 0.4F * power),
                    124, 224, 36, alpha, false, true);
            Vec3 tip = SCRATCH_PATH.get(SCRATCH_PATH.size() - 1);
            drawEnergyOrb(energyMesh, pose, camera.x, camera.y, camera.z, tip.x, tip.y, tip.z,
                    0.055F, 195, 255, 88, (int) (alpha * 0.75F));
        }
    }

    private static int preparePolyline(Vec3 camera, List<Vec3> points, boolean taper) {
        int count = points.size();
        if (count < 2) {
            return 0;
        }
        ensurePolyCapacity(count);
        double camX = camera.x, camY = camera.y, camZ = camera.z;
        float invLast = 1.0F / (count - 1);
        for (int i = 0; i < count; i++) {
            Vec3 p = points.get(i);
            Vec3 prev = i > 0 ? points.get(i - 1) : p;
            Vec3 next = i < count - 1 ? points.get(i + 1) : p;
            double tx = next.x - prev.x;
            double ty = next.y - prev.y;
            double tz = next.z - prev.z;
            double tLenSq = tx * tx + ty * ty + tz * tz;
            if (tLenSq < 1.0E-10) {
                tx = 0.0;
                ty = 1.0;
                tz = 0.0;
                tLenSq = 1.0;
            }
            double vx = camX - p.x;
            double vy = camY - p.y;
            double vz = camZ - p.z;
            double sx = ty * vz - tz * vy;
            double sy = tz * vx - tx * vz;
            double sz = tx * vy - ty * vx;
            double sLenSq = sx * sx + sy * sy + sz * sz;
            if (sLenSq < 1.0E-10) {
                double invT = 1.0 / Math.sqrt(tLenSq);
                if (Math.abs(ty * invT) < 0.9) {
                    sx = -tz;
                    sy = 0.0;
                    sz = tx;
                } else {
                    sx = 0.0;
                    sy = tz;
                    sz = -ty;
                }
                sLenSq = sx * sx + sy * sy + sz * sz;
            }
            double invS = sLenSq > 1.0E-14 ? 1.0 / Math.sqrt(sLenSq) : 0.0;
            polyPx[i] = p.x;
            polyPy[i] = p.y;
            polyPz[i] = p.z;
            polySx[i] = sx * invS;
            polySy[i] = sy * invS;
            polySz[i] = sz * invS;
            float along = i * invLast;
            polyAlong[i] = along;
            if (taper) {
                double s = Math.sin(Math.PI * along);
                polyTaperScale[i] = (float) (0.20 + 0.80 * s);
                polyTaperAlpha[i] = (float) (0.30 + 0.70 * s);
            } else {
                polyTaperScale[i] = 1.0F;
                polyTaperAlpha[i] = 1.0F;
            }
        }
        return count;
    }

    private static void emitPolylinePass(VertexConsumer consumer, Matrix4f pose, int count,
                                         float width, int red, int green, int blue, int alpha,
                                         boolean connectedEnds, boolean taper) {
        if (alpha <= 0 || width <= 0.0F || count < 2) {
            return;
        }
        float uOff = connectedEnds ? 2.0F : 0.0F;
        double w0 = width * (taper ? polyTaperScale[0] : 1.0F);
        int a0 = taper ? (int) (alpha * polyTaperAlpha[0]) : alpha;
        float u0 = uOff + polyAlong[0];
        float lx0 = (float) (polyPx[0] - polySx[0] * w0);
        float ly0 = (float) (polyPy[0] - polySy[0] * w0);
        float lz0 = (float) (polyPz[0] - polySz[0] * w0);
        float rx0 = (float) (polyPx[0] + polySx[0] * w0);
        float ry0 = (float) (polyPy[0] + polySy[0] * w0);
        float rz0 = (float) (polyPz[0] + polySz[0] * w0);
        for (int i = 1; i < count; i++) {
            double w1 = width * (taper ? polyTaperScale[i] : 1.0F);
            int a1 = taper ? (int) (alpha * polyTaperAlpha[i]) : alpha;
            float u1 = uOff + polyAlong[i];
            float lx1 = (float) (polyPx[i] - polySx[i] * w1);
            float ly1 = (float) (polyPy[i] - polySy[i] * w1);
            float lz1 = (float) (polyPz[i] - polySz[i] * w1);
            float rx1 = (float) (polyPx[i] + polySx[i] * w1);
            float ry1 = (float) (polyPy[i] + polySy[i] * w1);
            float rz1 = (float) (polyPz[i] + polySz[i] * w1);
            vertex(consumer, pose, lx0, ly0, lz0, red, green, blue, a0, u0, 0.0F);
            vertex(consumer, pose, lx1, ly1, lz1, red, green, blue, a1, u1, 0.0F);
            vertex(consumer, pose, rx1, ry1, rz1, red, green, blue, a1, u1, 1.0F);
            vertex(consumer, pose, rx0, ry0, rz0, red, green, blue, a0, u0, 1.0F);
            a0 = a1;
            u0 = u1;
            lx0 = lx1;
            ly0 = ly1;
            lz0 = lz1;
            rx0 = rx1;
            ry0 = ry1;
            rz0 = rz1;
        }
    }

    /** Mitered camera-facing polyline with clean UV mapping (no corner gaps or noisy holes). */
    public static void drawRibbonPolyline(VertexConsumer consumer, Matrix4f pose, Vec3 camera,
                                          List<Vec3> points, float width,
                                          int red, int green, int blue, int alpha,
                                          boolean connectedEnds, boolean taper) {
        if (alpha <= 0 || width <= 0.0F || points.size() < 2) {
            return;
        }
        int count = preparePolyline(camera, points, taper);
        emitPolylinePass(consumer, pose, count, width, red, green, blue, alpha, connectedEnds, taper);
    }

    /** Two-pass mitered polyline computing billboard side vectors only once. */
    public static void drawRibbonPolyline2Pass(VertexConsumer consumer, Matrix4f pose, Vec3 camera,
                                        List<Vec3> points, boolean connectedEnds, boolean taper,
                                        float w1, int r1, int g1, int b1, int a1,
                                        float w2, int r2, int g2, int b2, int a2) {
        if (points.size() < 2 || (a1 <= 0 && a2 <= 0)) {
            return;
        }
        int count = preparePolyline(camera, points, taper);
        emitPolylinePass(consumer, pose, count, w1, r1, g1, b1, a1, connectedEnds, taper);
        emitPolylinePass(consumer, pose, count, w2, r2, g2, b2, a2, connectedEnds, taper);
    }

    /** Three-pass mitered polyline (aura + body + hot core) computing side vectors only once. */
    public static void drawRibbonPolyline3Pass(VertexConsumer consumer, Matrix4f pose, Vec3 camera,
                                        List<Vec3> points, boolean connectedEnds, boolean taper,
                                        float w1, int r1, int g1, int b1, int a1,
                                        float w2, int r2, int g2, int b2, int a2,
                                        float w3, int r3, int g3, int b3, int a3) {
        if (points.size() < 2 || (a1 <= 0 && a2 <= 0 && a3 <= 0)) {
            return;
        }
        int count = preparePolyline(camera, points, taper);
        emitPolylinePass(consumer, pose, count, w1, r1, g1, b1, a1, connectedEnds, taper);
        emitPolylinePass(consumer, pose, count, w2, r2, g2, b2, a2, connectedEnds, taper);
        emitPolylinePass(consumer, pose, count, w3, r3, g3, b3, a3, connectedEnds, taper);
    }

    /** Single camera-facing ribbon segment with explicit UVs across width (v: 0..1) and length. */
    public static void drawRibbonSegment(VertexConsumer consumer, Matrix4f pose, Vec3 camera,
                                         Vec3 from, Vec3 to, float widthFrom, float widthTo,
                                         float u0, float u1,
                                         int red, int green, int blue, int alphaFrom, int alphaTo) {
        drawRibbonSegment(consumer, pose, camera.x, camera.y, camera.z,
                from.x, from.y, from.z, to.x, to.y, to.z,
                widthFrom, widthTo, u0, u1, red, green, blue, alphaFrom, alphaTo);
    }

    static void drawRibbonSegment(VertexConsumer consumer, Matrix4f pose,
                                  double camX, double camY, double camZ,
                                  double fx, double fy, double fz,
                                  double tx, double ty, double tz,
                                  float widthFrom, float widthTo,
                                  float u0, float u1,
                                  int red, int green, int blue, int alphaFrom, int alphaTo) {
        if ((alphaFrom <= 0 && alphaTo <= 0) || (widthFrom <= 0 && widthTo <= 0)) {
            return;
        }
        double dx = tx - fx, dy = ty - fy, dz = tz - fz;
        double dLenSq = dx * dx + dy * dy + dz * dz;
        if (dLenSq < 1.0E-10) {
            return;
        }
        double vx = camX - (fx + tx) * 0.5;
        double vy = camY - (fy + ty) * 0.5;
        double vz = camZ - (fz + tz) * 0.5;
        double sx = dy * vz - dz * vy;
        double sy = dz * vx - dx * vz;
        double sz = dx * vy - dy * vx;
        double sLenSq = sx * sx + sy * sy + sz * sz;
        if (sLenSq < 1.0E-10) {
            double invD = 1.0 / Math.sqrt(dLenSq);
            if (Math.abs(dy * invD) < 0.9) {
                sx = -dz;
                sy = 0.0;
                sz = dx;
            } else {
                sx = 0.0;
                sy = dz;
                sz = -dy;
            }
            sLenSq = sx * sx + sy * sy + sz * sz;
        }
        double invS = 1.0 / Math.sqrt(sLenSq);
        double nsx = sx * invS, nsy = sy * invS, nsz = sz * invS;
        double sfx = nsx * widthFrom, sfy = nsy * widthFrom, sfz = nsz * widthFrom;
        double stx = nsx * widthTo, sty = nsy * widthTo, stz = nsz * widthTo;
        vertex(consumer, pose, (float) (fx - sfx), (float) (fy - sfy), (float) (fz - sfz), red, green, blue, alphaFrom, u0, 0.0F);
        vertex(consumer, pose, (float) (tx - stx), (float) (ty - sty), (float) (tz - stz), red, green, blue, alphaTo, u1, 0.0F);
        vertex(consumer, pose, (float) (tx + stx), (float) (ty + sty), (float) (tz + stz), red, green, blue, alphaTo, u1, 1.0F);
        vertex(consumer, pose, (float) (fx + sfx), (float) (fy + sfy), (float) (fz + sfz), red, green, blue, alphaFrom, u0, 1.0F);
    }

    /** Soft additive plasma orb / corona node (uses u in [4, 5] for anomaly_energy). */
    public static void drawEnergyOrb(VertexConsumer consumer, Matrix4f pose, Vec3 camera,
                                     Vec3 center, float radius,
                                     int red, int green, int blue, int alpha) {
        drawEnergyOrb(consumer, pose, camera.x, camera.y, camera.z,
                center.x, center.y, center.z, radius, red, green, blue, alpha);
    }

    static void drawEnergyOrb(VertexConsumer consumer, Matrix4f pose,
                              double camX, double camY, double camZ,
                              double cx, double cy, double cz, float radius,
                              int red, int green, int blue, int alpha) {
        if (alpha <= 0 || radius <= 0.0F) {
            return;
        }
        double tx = camX - cx, ty = camY - cy, tz = camZ - cz;
        double rLenSq = tz * tz + tx * tx;
        double rx, rz;
        if (rLenSq < 1.0E-8) {
            rx = 1.0;
            rz = 0.0;
        } else {
            double invR = 1.0 / Math.sqrt(rLenSq);
            rx = tz * invR;
            rz = -tx * invR;
        }
        double tLenSq = tx * tx + ty * ty + tz * tz;
        double ux, uy, uz;
        if (tLenSq < 1.0E-8) {
            ux = 0.0;
            uy = 1.0;
            uz = 0.0;
        } else {
            double invT = 1.0 / Math.sqrt(tLenSq);
            double ntx = tx * invT, nty = ty * invT, ntz = tz * invT;
            double ox = nty * rz;
            double oy = ntz * rx - ntx * rz;
            double oz = -nty * rx;
            double oLenSq = ox * ox + oy * oy + oz * oz;
            if (oLenSq < 1.0E-8) {
                ux = 0.0;
                uy = 1.0;
                uz = 0.0;
            } else {
                double invO = 1.0 / Math.sqrt(oLenSq);
                ux = ox * invO;
                uy = oy * invO;
                uz = oz * invO;
            }
        }
        double rwx = rx * radius, rwz = rz * radius;
        double uwx = ux * radius, uwy = uy * radius, uwz = uz * radius;
        vertex(consumer, pose, (float) (cx - rwx - uwx), (float) (cy - uwy), (float) (cz - rwz - uwz),
                red, green, blue, alpha, 4.0F, 0.0F);
        vertex(consumer, pose, (float) (cx + rwx - uwx), (float) (cy - uwy), (float) (cz + rwz - uwz),
                red, green, blue, alpha, 5.0F, 0.0F);
        vertex(consumer, pose, (float) (cx + rwx + uwx), (float) (cy + uwy), (float) (cz + rwz + uwz),
                red, green, blue, alpha, 5.0F, 1.0F);
        vertex(consumer, pose, (float) (cx - rwx + uwx), (float) (cy + uwy), (float) (cz - rwz + uwz),
                red, green, blue, alpha, 4.0F, 1.0F);
    }

    /** 3D tumbling debris/rock shard (uses u in [4, 5] for anomaly_ribbon shard mode). */
    public static void drawDebrisShard(VertexConsumer consumer, Matrix4f pose, Vec3 center,
                                       float size, float yaw, float pitch, float roll,
                                       int red, int green, int blue, int alpha) {
        drawDebrisShard(consumer, pose, (float) center.x, (float) center.y, (float) center.z,
                size, yaw, pitch, roll, red, green, blue, alpha);
    }

    static void drawDebrisShard(VertexConsumer consumer, Matrix4f pose,
                                float cx, float cy, float cz,
                                float size, float yaw, float pitch, float roll,
                                int red, int green, int blue, int alpha) {
        if (alpha <= 0 || size <= 0.0F) {
            return;
        }
        // Apply rotateY(yaw), then rotateX(pitch), then rotateZ(roll) in-place with zero allocations.
        float sy = (float) Math.sin(yaw), cyA = (float) Math.cos(yaw);
        float sp = (float) Math.sin(pitch), cp = (float) Math.cos(pitch);
        float sr = (float) Math.sin(roll), cr = (float) Math.cos(roll);

        // right starts as (size, 0, 0)
        float rx1 = size * cyA;
        float rz1 = -size * sy;
        float ry2 = -rz1 * sp;
        float rz2 = rz1 * cp;
        float rx = rx1 * cr - ry2 * sr;
        float ry = rx1 * sr + ry2 * cr;
        float rz = rz2;

        // up starts as (0, size * 0.72, 0)
        float uLen = size * 0.72F;
        float uy2 = uLen * cp;
        float uz2 = uLen * sp;
        float ux = -uy2 * sr;
        float uy = uy2 * cr;
        float uz = uz2;

        vertex(consumer, pose, cx - rx - ux, cy - ry - uy, cz - rz - uz, red, green, blue, alpha, 4.0F, 0.0F);
        vertex(consumer, pose, cx + rx - ux, cy + ry - uy, cz + rz - uz, red, green, blue, alpha, 5.0F, 0.0F);
        vertex(consumer, pose, cx + rx + ux, cy + ry + uy, cz + rz + uz, red, green, blue, alpha, 5.0F, 1.0F);
        vertex(consumer, pose, cx - rx + ux, cy - ry + uy, cz - rz + uz, red, green, blue, alpha, 4.0F, 1.0F);
    }

    /** Legacy soft segment helper (kept for compatibility). */
    public static void drawSoftSegment(VertexConsumer consumer, Matrix4f pose, Vec3 camera,
                                       Vec3 from, Vec3 to, float width,
                                       int red, int green, int blue, int alpha) {
        drawRibbonSegment(consumer, pose, camera, from, to, width * 1.35F, width * 1.35F,
                2.0F, 3.0F, red, green, blue, alpha, alpha);
    }

    /** Midpoint-displacement bolt points from top to bottom. */
    public static List<Vec3> generateBoltPoints(RandomSource random, Vec3 top, Vec3 bottom,
                                                int depth, double spread) {
        List<Vec3> points = new ArrayList<>();
        points.add(top);
        points.add(bottom);
        for (int level = 0; level < depth; level++) {
            List<Vec3> refined = new ArrayList<>(points.size() * 2 - 1);
            for (int i = 0; i < points.size() - 1; i++) {
                Vec3 a = points.get(i);
                Vec3 b = points.get(i + 1);
                refined.add(a);
                double dx = b.x - a.x, dy = b.y - a.y, dz = b.z - a.z;
                double lenSq = dx * dx + dy * dy + dz * dz;
                if (lenSq < 1.0E-8D) {
                    continue;
                }
                double length = Math.sqrt(lenSq);
                double invLen = 1.0D / length;
                double ax = dx * invLen, ay = dy * invLen, az = dz * invLen;
                double jx = random.nextDouble() - 0.5D;
                double jy = (random.nextDouble() - 0.5D) * 0.45D;
                double jz = random.nextDouble() - 0.5D;
                double dot = jx * ax + jy * ay + jz * az;
                double scale = length * spread;
                refined.add(new Vec3(
                        (a.x + b.x) * 0.5D + (jx - ax * dot) * scale,
                        (a.y + b.y) * 0.5D + (jy - ay * dot) * scale,
                        (a.z + b.z) * 0.5D + (jz - az * dot) * scale));
            }
            refined.add(points.get(points.size() - 1));
            points = refined;
        }
        return points;
    }

    public static List<Segment> generateBolt(RandomSource random, Vec3 top, Vec3 bottom,
                                             int depth, double spread) {
        List<Vec3> points = generateBoltPoints(random, top, bottom, depth, spread);
        List<Segment> segments = new ArrayList<>(points.size() - 1);
        for (int i = 0; i < points.size() - 1; i++) {
            segments.add(new Segment(points.get(i), points.get(i + 1)));
        }
        return segments;
    }

    public static List<List<Vec3>> generateBranchPolylines(RandomSource random, List<Vec3> main,
                                                           int count, double length, double spread) {
        List<List<Vec3>> branches = new ArrayList<>(count);
        if (main.size() < 4 || count <= 0) {
            return branches;
        }
        for (int i = 0; i < count; i++) {
            int idx = 1 + random.nextInt(main.size() - 2);
            Vec3 start = main.get(idx);
            double dx = random.nextDouble() - 0.5D;
            double dy = (random.nextDouble() - 0.7D) * 0.8D;
            double dz = random.nextDouble() - 0.5D;
            double len = Math.sqrt(dx * dx + dy * dy + dz * dz);
            double s = len > 1.0E-6D ? (length * (0.5D + random.nextDouble() * 0.5D)) / len : 0.0D;
            Vec3 tip = new Vec3(start.x + dx * s, start.y + dy * s, start.z + dz * s);
            branches.add(generateBoltPoints(random, start, tip, 2, spread));
        }
        return branches;
    }

    public static List<Segment> generateBranches(RandomSource random, List<Segment> main,
                                                 int count, double length, double spread) {
        List<Segment> branches = new ArrayList<>();
        if (main.size() < 3) {
            return branches;
        }
        for (int i = 0; i < count; i++) {
            Segment anchor = main.get(1 + random.nextInt(main.size() - 2));
            Vec3 start = anchor.from().add(anchor.to()).scale(0.5D);
            Vec3 tip = start.add(new Vec3(random.nextDouble() - 0.5D,
                    -random.nextDouble() * 0.7D, random.nextDouble() - 0.5D)
                    .normalize().scale(length * (0.5D + random.nextDouble() * 0.5D)));
            branches.addAll(generateBolt(random, start, tip, 2, spread));
        }
        return branches;
    }

    public static void vertex(VertexConsumer consumer, Matrix4f pose,
                       float x, float y, float z,
                       int red, int green, int blue, int alpha,
                       float u, float v) {
        if (consumer instanceof AnomalyFastBuffers.Batch fast) {
            fast.emit(pose, x, y, z, red, green, blue, alpha, u, v);
            return;
        }
        consumer.vertex(pose, x, y, z).color(red, green, blue, alpha).uv(u, v).endVertex();
    }

    /** Outward-wound ellipsoid shell for analytical volumetric refraction. */
    public static void drawVolumeEllipsoid(VertexConsumer consumer, AnomalyVolumeParams.Shape shape,
                                    int slices, int stacks, int red, int green, int blue, int alpha) {
        if (alpha <= 0 || slices < 3 || stacks < 2) {
            return;
        }
        float theta1 = shape.fullSphere() ? (float) Math.PI : (float) (Math.PI * 0.5);
        float rx = shape.rx(), ry = shape.ry(), rz = shape.rz(), yc = shape.yCenter();
        for (int stack = 0; stack < stacks; stack++) {
            float t0 = theta1 * stack / stacks;
            float t1 = theta1 * (stack + 1) / stacks;
            float st0 = (float) Math.sin(t0), ct0 = (float) Math.cos(t0);
            float st1 = (float) Math.sin(t1), ct1 = (float) Math.cos(t1);
            float y0 = yc + ry * ct0;
            float y1 = yc + ry * ct1;
            float rx0 = rx * st0, rz0 = rz * st0;
            float rx1 = rx * st1, rz1 = rz * st1;
            float cp0 = 1.0F, sp0 = 0.0F;
            for (int slice = 1; slice <= slices; slice++) {
                double p1 = Math.PI * 2.0 * slice / slices;
                float cp1 = (float) Math.cos(p1);
                float sp1 = (float) Math.sin(p1);
                volumeVertex(consumer, rx0 * cp0, y0, rz0 * sp0, red, green, blue, alpha);
                volumeVertex(consumer, rx0 * cp1, y0, rz0 * sp1, red, green, blue, alpha);
                volumeVertex(consumer, rx1 * cp1, y1, rz1 * sp1, red, green, blue, alpha);
                volumeVertex(consumer, rx1 * cp0, y1, rz1 * sp0, red, green, blue, alpha);
                cp0 = cp1;
                sp0 = sp1;
            }
        }
    }

    private static void volumeVertex(VertexConsumer consumer, float x, float y, float z,
                                     int red, int green, int blue, int alpha) {
        if (consumer instanceof AnomalyFastBuffers.Batch fast) {
            fast.emitRaw(x, y, z, red, green, blue, alpha, x, z);
            return;
        }
        consumer.vertex(x, y, z).color(red, green, blue, alpha).uv(x, z).endVertex();
    }
}
