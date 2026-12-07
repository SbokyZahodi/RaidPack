package com.example.examplemod.client;

import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.util.RandomSource;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.joml.Vector3f;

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

    private AnomalyBoltMesh() {
    }

    /** Idle heat haze: near-transparent tall thin sheets of shimmering hot air over the spot. */
    public static void drawHeatHaze(VertexConsumer consumer, Matrix4f pose, double time, float fade) {
        if (fade <= 0.0F) {
            return;
        }
        double t = time * Math.PI / 120;
        int alpha = (int) (fade * 58);
        for (int i = 0; i < 8; i++) {
            double angle = i * 2.399963 + 0.5;
            double radius = i < 3 ? 0.0 : 0.24;
            double cx = Math.cos(angle) * radius;
            double cz = Math.sin(angle) * radius;
            double yaw = angle + (i % 2) * Math.PI / 2 + 0.2 * Math.sin(t * 1.3 + angle);
            double height = 0.62 + 0.12 * Math.sin(t * 3.1 + angle * 2.0) + (i < 3 ? 0.14 : 0.0);
            hazeSheet(consumer, pose, cx, cz, yaw, height,
                    0.18 + 0.05 * Math.sin(angle * 4.0), t, angle * 1.9, 8, alpha);
        }
    }

    private static void hazeSheet(VertexConsumer consumer, Matrix4f pose,
                                  double cx, double cz, double yaw,
                                  double height, double halfW,
                                  double t, double phase, int steps, int alpha) {
        if (alpha <= 0 || height <= 0.0) {
            return;
        }
        double dx = Math.cos(yaw), dz = Math.sin(yaw);
        float[] us = {0.0F, 1.0F, 1.0F, 0.0F};
        for (int step = 0; step < steps; step++) {
            float v0 = step / (float) steps;
            float v1 = (step + 1) / (float) steps;
            float[] vs = {v0, v0, v1, v1};
            for (int corner = 0; corner < 4; corner++) {
                float v = vs[corner];
                float u = us[corner];
                double swayX = Math.sin(t * 7.1 + phase + v * 7.0) * v * 0.05;
                double swayZ = Math.cos(t * 6.3 + phase + v * 8.0) * v * 0.045;
                double across = (u * 2 - 1) * halfW;
                vertex(consumer, pose,
                        (float) (cx + swayX + dx * across),
                        (float) (0.02 + v * height),
                        (float) (cz + swayZ + dz * across),
                        255, 255, 255, alpha, u, v);
            }
        }
    }

    private static void smokeSheet(VertexConsumer consumer, Matrix4f pose,
                                   double cx, double cz, double yaw,
                                   double height, double halfW,
                                   double t, double phase, int steps, int alpha) {
        double dx = Math.cos(yaw), dz = Math.sin(yaw);
        for (int step = 0; step < steps; step++) {
            float v0 = step / (float) steps;
            float v1 = (step + 1) / (float) steps;
            for (int corner = 0; corner < 4; corner++) {
                float v = corner < 2 ? v0 : v1;
                float u = (corner == 0 || corner == 3) ? 0.0F : 1.0F;
                double widen = 0.72 + v * 0.72;
                double swayX = Math.sin(t * 1.8 + phase + v * 3.2) * v * 0.16;
                double swayZ = Math.cos(t * 1.5 + phase * 1.3 + v * 2.7) * v * 0.13;
                double across = (u * 2.0 - 1.0) * halfW * widen;
                int vertexAlpha = (int) (alpha * Math.sin(Math.PI * v));
                vertex(consumer, pose,
                        (float) (cx + swayX + dx * across),
                        (float) (0.06 + v * height),
                        (float) (cz + swayZ + dz * across),
                        92, 86, 80, vertexAlpha, u, v);
            }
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
        if (fade <= 0.0F) {
            return;
        }
        double t = time * Math.PI / 120;
        double phase = (double) (seed & 1023L) / 1023.0 * Math.PI * 2.0;
        int alpha = (int) (fade * 24);
        smokeSheet(consumer, pose, 0.02, -0.01, phase, 0.72, 0.12, t, phase, 8, alpha);
        smokeSheet(consumer, pose, -0.03, 0.03, phase + 2.1, 0.64, 0.10, t, phase + 1.0, 8, alpha);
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
        Vec3 horizontal = new Vec3(camera.x, 0.0, camera.z);
        double camYaw = horizontal.lengthSqr() < 1.0E-6 ? 0.0 : Math.atan2(-camera.x, camera.z);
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
        for (int step = 0; step < steps; step++) {
            for (int corner = 0; corner < 4; corner++) {
                float v = (step + (corner >= 2 ? 1 : 0)) / (float) steps;
                float u = (corner == 0 || corner == 3) ? 0.0F : 1.0F;
                double radial = spread * Math.pow(v, 1.15);
                double sway = Math.sin(t * 5.3 + phase + v * 7.0) * 0.08 * v;
                double width = 0.16 * (1.0 - v * 0.72);
                double across = (u * 2.0 - 1.0) * width;
                vertex(consumer, pose,
                        (float) (dx * (0.08 + radial) + sideX * (across + sway)),
                        (float) (0.04 + height * v * (1.0 - 0.22 * v)),
                        (float) (dz * (0.08 + radial) + sideZ * (across + sway)),
                        255, 255, 255, alpha, u, v);
            }
        }
    }

    private static void tongue(VertexConsumer consumer, Matrix4f pose,
                               double cx, double cz, double yBase, double yaw,
                               double height, double halfW,
                               double t, double phase, int steps, int alpha) {
        if (alpha <= 0 || height <= 0.0) {
            return;
        }
        double dx = Math.cos(yaw), dz = Math.sin(yaw);
        float[] us = {0.0F, 1.0F, 1.0F, 0.0F};
        for (int step = 0; step < steps; step++) {
            float v0 = step / (float) steps;
            float v1 = (step + 1) / (float) steps;
            float[] vs = {v0, v0, v1, v1};
            for (int corner = 0; corner < 4; corner++) {
                float v = vs[corner];
                float u = us[corner];
                double taper = 1.0 - v * 0.72;
                double breathe = 1.0 + 0.08 * Math.sin(t * 6.0 + phase + v * 4.0);
                double swayX = Math.sin(t * 4.2 + phase + v * 5.5) * v * 0.10
                        + Math.sin(t * 7.3 + phase * 1.7 + v * 9.0) * v * 0.035;
                double swayZ = Math.cos(t * 3.6 + phase + v * 6.2) * v * 0.09;
                double across = (u * 2 - 1) * halfW * taper;
                vertex(consumer, pose,
                        (float) (cx + swayX + dx * across),
                        (float) (yBase + v * height * breathe),
                        (float) (cz + swayZ + dz * across),
                        255, 255, 255, alpha, u, v);
            }
        }
    }

    /** Irregular scorched soil with shader-driven ember cracks, draped to terrain. */
    public static void drawZharkaGround(VertexConsumer consumer, Matrix4f pose,
                                        float radius, float heat, float fade, long seed,
                                        DoubleBinaryOperator terrainOffset) {
        if (fade <= 0.0F) {
            return;
        }
        int segments = 32;
        int bands = 4;
        int red = clamp8((int) (88 + heat * 135));
        int green = clamp8((int) (38 + heat * 44));
        int blue = clamp8((int) (24 + heat * 14));
        for (int band = 0; band < bands; band++) {
            float r0 = band / (float) bands;
            float r1 = (band + 1) / (float) bands;
            int a0 = clamp8((int) (fade * (165 + heat * 65) * (1.0F - r0 * r0)));
            int a1 = clamp8((int) (fade * (165 + heat * 65) * (1.0F - r1 * r1)));
            for (int step = 0; step < segments; step++) {
                double angle0 = step * Math.PI * 2.0 / segments;
                double angle1 = (step + 1) * Math.PI * 2.0 / segments;
                groundVertex(consumer, pose, angle0, r0, radius, seed, red, green, blue, a0, terrainOffset);
                groundVertex(consumer, pose, angle0, r1, radius, seed, red, green, blue, a1, terrainOffset);
                groundVertex(consumer, pose, angle1, r1, radius, seed, red, green, blue, a1, terrainOffset);
                groundVertex(consumer, pose, angle1, r0, radius, seed, red, green, blue, a0, terrainOffset);
            }
        }
    }

    private static void groundVertex(VertexConsumer consumer, Matrix4f pose, double angle,
                                     float radial, float radius, long seed,
                                     int red, int green, int blue, int alpha,
                                     DoubleBinaryOperator terrainOffset) {
        double warp = 1.0 + 0.11 * Math.sin(angle * 5.0 + seed * 0.011)
                + 0.06 * Math.sin(angle * 11.0 - seed * 0.007);
        float x = (float) (Math.cos(angle) * radial * radius * warp);
        float z = (float) (Math.sin(angle) * radial * radius * warp);
        float y = 0.018F + (float) terrainOffset.applyAsDouble(x, z);
        vertex(consumer, pose, x, y, z, red, green, blue, alpha,
                0.5F + x / (radius * 2.4F), 0.5F + z / (radius * 2.4F));
    }

    /** Terrain-draped soft radial halo (used for ozone ground corona & gravity cushion). */
    public static void drawGroundHalo(VertexConsumer consumer, Matrix4f pose,
                                      float radius, int r, int g, int b, int alpha,
                                      DoubleBinaryOperator terrainOffset) {
        if (alpha <= 0 || radius <= 0.0F) {
            return;
        }
        int segments = 24;
        int bands = 3;
        for (int band = 0; band < bands; band++) {
            float r0 = band / (float) bands;
            float r1 = (band + 1) / (float) bands;
            int a0 = clamp8((int) (alpha * (1.0F - r0 * r0)));
            int a1 = clamp8((int) (alpha * (1.0F - r1 * r1)));
            for (int step = 0; step < segments; step++) {
                double ang0 = step * Math.PI * 2.0 / segments;
                double ang1 = (step + 1) * Math.PI * 2.0 / segments;
                haloVertex(consumer, pose, ang0, r0, radius, r, g, b, a0, terrainOffset);
                haloVertex(consumer, pose, ang0, r1, radius, r, g, b, a1, terrainOffset);
                haloVertex(consumer, pose, ang1, r1, radius, r, g, b, a1, terrainOffset);
                haloVertex(consumer, pose, ang1, r0, radius, r, g, b, a0, terrainOffset);
            }
        }
    }

    private static void haloVertex(VertexConsumer consumer, Matrix4f pose, double angle,
                                   float radial, float radius, int r, int g, int b, int alpha,
                                   DoubleBinaryOperator terrainOffset) {
        float x = (float) (Math.cos(angle) * radial * radius);
        float z = (float) (Math.sin(angle) * radial * radius);
        float y = 0.022F + (float) terrainOffset.applyAsDouble(x, z);
        vertex(consumer, pose, x, y, z, r, g, b, alpha, 4.5F + x * 0.45F, 0.5F + z * 0.45F);
    }

    /** Toxic kissel pool: vertex mesh generated by AnomalyLiquidSurface, shaded by anomaly_kissel. */
    public static void drawLiquid(VertexConsumer consumer, Matrix4f pose,
                                  double time, float fade, int steps,
                                  DoubleBinaryOperator terrainOffset) {
        LIQUID_SURFACE.update(time, fade, steps);
        LIQUID_SURFACE.drape(terrainOffset);
        for (int band = 0; band < LIQUID_SURFACE.bands(); band++) {
            for (int step = 0; step < LIQUID_SURFACE.steps(); step++) {
                for (int corner = 0; corner < 4; corner++) {
                    int index = LIQUID_SURFACE.index(band + (corner == 1 || corner == 2 ? 1 : 0),
                            step + (corner >= 2 ? 1 : 0));
                    int rgba = LIQUID_SURFACE.color(index);
                    float x = LIQUID_SURFACE.x(index), y = LIQUID_SURFACE.y(index), z = LIQUID_SURFACE.z(index);
                    vertex(consumer, pose, x, y, z, rgba >>> 24, rgba >>> 16 & 255,
                            rgba >>> 8 & 255, rgba & 255, x * 3 + y, z * 3 + y * 2);
                }
            }
        }
    }

    private static final AnomalyLiquidSurface LIQUID_SURFACE = new AnomalyLiquidSurface();

    private static int clamp8(int value) {
        return value < 0 ? 0 : Math.min(255, value);
    }

    /** Curling acid vapour tendrils rising from the boiling Kissel pool (ribbon shader). */
    public static void drawKisselFumes(VertexConsumer consumer, Matrix4f pose, Vec3 camera,
                                       double time, float fade, long seed, int fadeAlpha) {
        if (fade <= 0.0F) {
            return;
        }
        double t = time * Math.PI / 120;
        double seedPhase = (double) (seed & 1023L) / 1023.0 * Math.PI * 2.0;
        List<Vec3> path = new ArrayList<>(5);
        for (int lane = 0; lane < 8; lane++) {
            double phase = seedPhase + lane * 2.399963;
            double rise = (t * 0.45 + lane * 0.61803398875) % 1.0;
            double radius = 0.14 + 0.56 * ((lane * 0.37) % 1.0);
            double angle = phase + rise * 2.4 + 0.35 * Math.sin(t * 1.4 + phase);
            float life = (float) (Math.sin(Math.PI * Math.min(1.0, rise * 1.04)) * fade);
            int alpha = (int) (fadeAlpha * life * 0.48);
            if (alpha <= 2) continue;
            path.clear();
            for (int step = 0; step < 5; step++) {
                double frac = step / 4.0;
                double y = 0.04 + rise * 0.16 + frac * 0.22;
                double a = angle + frac * 0.9;
                double r = radius + 0.04 * Math.sin(frac * Math.PI + t * 2.0 + phase);
                path.add(new Vec3(Math.cos(a) * r, y, Math.sin(a) * r));
            }
            drawRibbonPolyline(consumer, pose, camera, path, 0.030F,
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
        List<Vec3> jet = new ArrayList<>(6);
        for (int lane = 0; lane < 22; lane++) {
            double angle = lane * 2.399963 + Math.sin(lane * 4.3) * 0.25;
            double spread = 0.24 + (lane % 5) * 0.15;
            double peak = 0.28 + (lane % 4) * 0.16;
            int alpha = (int) (fade * power * power * (150 + (lane % 3) * 32));
            if (alpha <= 2) continue;
            jet.clear();
            for (int step = 0; step <= 5; step++) {
                double u = step / 5.0;
                double r = spread * (0.28 + u * (0.72 + age * 0.70));
                double y = 0.06 + peak * (1.25 * u - 0.65 * u * u) * (0.65 + age * 0.75);
                jet.add(new Vec3(Math.cos(angle) * r, y, Math.sin(angle) * r));
            }
            drawRibbonPolyline(ribbonMesh, pose, camera, jet, 0.055F * (0.6F + 0.4F * power),
                    124, 224, 36, alpha, false, true);
            Vec3 tip = jet.get(jet.size() - 1);
            drawEnergyOrb(energyMesh, pose, camera, tip, 0.055F, 195, 255, 88, (int) (alpha * 0.75F));
        }
    }

    /** Mitered camera-facing polyline with clean UV mapping (no corner gaps or noisy holes). */
    public static void drawRibbonPolyline(VertexConsumer consumer, Matrix4f pose, Vec3 camera,
                                          List<Vec3> points, float width,
                                          int red, int green, int blue, int alpha,
                                          boolean connectedEnds, boolean taper) {
        int count = points.size();
        if (alpha <= 0 || width <= 0.0F || count < 2) {
            return;
        }
        Vec3[] left = new Vec3[count];
        Vec3[] right = new Vec3[count];
        float[] us = new float[count];
        int[] alphas = new int[count];
        for (int i = 0; i < count; i++) {
            Vec3 p = points.get(i);
            Vec3 prev = i > 0 ? points.get(i - 1) : p;
            Vec3 next = i < count - 1 ? points.get(i + 1) : p;
            Vec3 tangent = next.subtract(prev);
            if (tangent.lengthSqr() < 1.0E-10) {
                tangent = new Vec3(0.0, 1.0, 0.0);
            }
            Vec3 view = camera.subtract(p);
            Vec3 side = tangent.cross(view);
            if (side.lengthSqr() < 1.0E-10) {
                side = tangent.cross(Math.abs(tangent.normalize().y) < 0.9
                        ? new Vec3(0.0, 1.0, 0.0) : new Vec3(1.0, 0.0, 0.0));
            }
            float along = i / (float) (count - 1);
            float scale = taper ? (float) (0.20 + 0.80 * Math.sin(Math.PI * along)) : 1.0F;
            side = side.normalize().scale(width * scale);
            left[i] = p.subtract(side);
            right[i] = p.add(side);
            us[i] = connectedEnds ? 2.0F + along : along;
            alphas[i] = taper ? (int) (alpha * (0.30 + 0.70 * Math.sin(Math.PI * along))) : alpha;
        }
        for (int i = 0; i < count - 1; i++) {
            vertex(consumer, pose, (float) left[i].x, (float) left[i].y, (float) left[i].z,
                    red, green, blue, alphas[i], us[i], 0.0F);
            vertex(consumer, pose, (float) left[i + 1].x, (float) left[i + 1].y, (float) left[i + 1].z,
                    red, green, blue, alphas[i + 1], us[i + 1], 0.0F);
            vertex(consumer, pose, (float) right[i + 1].x, (float) right[i + 1].y, (float) right[i + 1].z,
                    red, green, blue, alphas[i + 1], us[i + 1], 1.0F);
            vertex(consumer, pose, (float) right[i].x, (float) right[i].y, (float) right[i].z,
                    red, green, blue, alphas[i], us[i], 1.0F);
        }
    }

    /** Single camera-facing ribbon segment with explicit UVs across width (v: 0..1) and length. */
    public static void drawRibbonSegment(VertexConsumer consumer, Matrix4f pose, Vec3 camera,
                                         Vec3 from, Vec3 to, float widthFrom, float widthTo,
                                         float u0, float u1,
                                         int red, int green, int blue, int alphaFrom, int alphaTo) {
        Vec3 direction = to.subtract(from);
        if ((alphaFrom <= 0 && alphaTo <= 0) || (widthFrom <= 0 && widthTo <= 0)
                || direction.lengthSqr() < 1.0E-10) {
            return;
        }
        Vec3 mid = from.add(to).scale(0.5);
        Vec3 side = direction.cross(camera.subtract(mid));
        if (side.lengthSqr() < 1.0E-10) {
            side = direction.cross(Math.abs(direction.normalize().y) < 0.9
                    ? new Vec3(0.0, 1.0, 0.0) : new Vec3(1.0, 0.0, 0.0));
        }
        Vec3 dirNormSide = side.normalize();
        Vec3 sideFrom = dirNormSide.scale(widthFrom);
        Vec3 sideTo = dirNormSide.scale(widthTo);
        Vec3 fL = from.subtract(sideFrom);
        Vec3 tL = to.subtract(sideTo);
        Vec3 tR = to.add(sideTo);
        Vec3 fR = from.add(sideFrom);
        vertex(consumer, pose, (float) fL.x, (float) fL.y, (float) fL.z, red, green, blue, alphaFrom, u0, 0.0F);
        vertex(consumer, pose, (float) tL.x, (float) tL.y, (float) tL.z, red, green, blue, alphaTo, u1, 0.0F);
        vertex(consumer, pose, (float) tR.x, (float) tR.y, (float) tR.z, red, green, blue, alphaTo, u1, 1.0F);
        vertex(consumer, pose, (float) fR.x, (float) fR.y, (float) fR.z, red, green, blue, alphaFrom, u0, 1.0F);
    }

    /** Soft additive plasma orb / corona node (uses u in [4, 5] for anomaly_energy). */
    public static void drawEnergyOrb(VertexConsumer consumer, Matrix4f pose, Vec3 camera,
                                     Vec3 center, float radius,
                                     int red, int green, int blue, int alpha) {
        if (alpha <= 0 || radius <= 0.0F) {
            return;
        }
        Vec3 toCamera = camera.subtract(center);
        Vec3 right = new Vec3(toCamera.z, 0.0, -toCamera.x);
        right = right.lengthSqr() < 1.0E-8 ? new Vec3(1.0, 0.0, 0.0) : right.normalize();
        Vec3 up = toCamera.lengthSqr() < 1.0E-8 ? new Vec3(0.0, 1.0, 0.0)
                : toCamera.normalize().cross(right).normalize();
        for (int corner = 0; corner < 4; corner++) {
            float u = (corner == 1 || corner == 2) ? 1.0F : 0.0F;
            float v = corner >= 2 ? 1.0F : 0.0F;
            double ax = (u * 2.0 - 1.0) * radius;
            double ay = (v * 2.0 - 1.0) * radius;
            vertex(consumer, pose,
                    (float) (center.x + right.x * ax + up.x * ay),
                    (float) (center.y + right.y * ax + up.y * ay),
                    (float) (center.z + right.z * ax + up.z * ay),
                    red, green, blue, alpha, 4.0F + u, v);
        }
    }

    /** 3D tumbling debris/rock shard (uses u in [4, 5] for anomaly_ribbon shard mode). */
    public static void drawDebrisShard(VertexConsumer consumer, Matrix4f pose, Vec3 center,
                                       float size, float yaw, float pitch, float roll,
                                       int red, int green, int blue, int alpha) {
        if (alpha <= 0 || size <= 0.0F) {
            return;
        }
        Vector3f right = new Vector3f(size, 0.0F, 0.0F);
        Vector3f up = new Vector3f(0.0F, size * 0.72F, 0.0F);
        right.rotateY(yaw).rotateX(pitch).rotateZ(roll);
        up.rotateY(yaw).rotateX(pitch).rotateZ(roll);
        float cx = (float) center.x, cy = (float) center.y, cz = (float) center.z;
        vertex(consumer, pose, cx - right.x - up.x, cy - right.y - up.y, cz - right.z - up.z,
                red, green, blue, alpha, 4.0F, 0.0F);
        vertex(consumer, pose, cx + right.x - up.x, cy + right.y - up.y, cz + right.z - up.z,
                red, green, blue, alpha, 5.0F, 0.0F);
        vertex(consumer, pose, cx + right.x + up.x, cy + right.y + up.y, cz + right.z + up.z,
                red, green, blue, alpha, 5.0F, 1.0F);
        vertex(consumer, pose, cx - right.x + up.x, cy - right.y + up.y, cz - right.z + up.z,
                red, green, blue, alpha, 4.0F, 1.0F);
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
                Vec3 dir = b.subtract(a);
                double length = dir.length();
                if (length < 1.0E-4D) {
                    continue;
                }
                Vec3 jitter = new Vec3(random.nextDouble() - 0.5D,
                        (random.nextDouble() - 0.5D) * 0.45D,
                        random.nextDouble() - 0.5D);
                Vec3 axis = dir.normalize();
                jitter = jitter.subtract(axis.scale(jitter.dot(axis)));
                refined.add(a.add(b).scale(0.5D).add(jitter.scale(length * spread)));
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
        List<List<Vec3>> branches = new ArrayList<>();
        if (main.size() < 4) {
            return branches;
        }
        for (int i = 0; i < count; i++) {
            int idx = 1 + random.nextInt(main.size() - 2);
            Vec3 start = main.get(idx);
            Vec3 tip = start.add(new Vec3(random.nextDouble() - 0.5D,
                    (random.nextDouble() - 0.7D) * 0.8D, random.nextDouble() - 0.5D)
                    .normalize().scale(length * (0.5D + random.nextDouble() * 0.5D)));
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

    static void vertex(VertexConsumer consumer, Matrix4f pose,
                       float x, float y, float z,
                       int red, int green, int blue, int alpha,
                       float u, float v) {
        consumer.vertex(pose, x, y, z).color(red, green, blue, alpha).uv(u, v).endVertex();
    }

    /** Outward-wound ellipsoid shell for analytical volumetric refraction. */
    static void drawVolumeEllipsoid(VertexConsumer consumer, AnomalyVolumeParams.Shape shape,
                                    int slices, int stacks, int red, int green, int blue, int alpha) {
        if (alpha <= 0 || slices < 3 || stacks < 2) {
            return;
        }
        float theta0 = 0.0F;
        float theta1 = shape.fullSphere() ? (float) Math.PI : (float) (Math.PI * 0.5);
        for (int stack = 0; stack < stacks; stack++) {
            float t0 = theta0 + (theta1 - theta0) * stack / stacks;
            float t1 = theta0 + (theta1 - theta0) * (stack + 1) / stacks;
            for (int slice = 0; slice < slices; slice++) {
                float p0 = (float) (Math.PI * 2.0 * slice / slices);
                float p1 = (float) (Math.PI * 2.0 * (slice + 1) / slices);
                volumeVertex(consumer, ellipsoidPoint(shape, t0, p0), red, green, blue, alpha);
                volumeVertex(consumer, ellipsoidPoint(shape, t0, p1), red, green, blue, alpha);
                volumeVertex(consumer, ellipsoidPoint(shape, t1, p1), red, green, blue, alpha);
                volumeVertex(consumer, ellipsoidPoint(shape, t1, p0), red, green, blue, alpha);
            }
        }
    }

    private static Vec3 ellipsoidPoint(AnomalyVolumeParams.Shape shape, float theta, float phi) {
        double sinTheta = Math.sin(theta);
        return new Vec3(
                shape.rx() * sinTheta * Math.cos(phi),
                shape.yCenter() + shape.ry() * Math.cos(theta),
                shape.rz() * sinTheta * Math.sin(phi));
    }

    private static void volumeVertex(VertexConsumer consumer, Vec3 pos,
                                     int red, int green, int blue, int alpha) {
        consumer.vertex((float) pos.x, (float) pos.y, (float) pos.z)
                .color(red, green, blue, alpha)
                .uv((float) pos.x, (float) pos.z)
                .endVertex();
    }
}
